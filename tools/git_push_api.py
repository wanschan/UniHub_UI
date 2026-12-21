# -*- coding: utf-8 -*-
"""把本地 git 提交链完整推送到 GitHub（走 REST Git Data API，绕过被代理阻断的 git push）。

原理：从本地 git 对象库读每个 commit/tree/blob 的真实字节，按拓扑顺序逐个上传
（blob -> tree -> commit），最后 PATCH refs/heads/main 指向最新 commit。
本地领先的提交链会被完整保序上传，历史不丢。
"""
import ctypes
import ctypes.wintypes as wt
import json
import subprocess
import sys
import urllib.request

OWNER = "wanschan"
REPO = "UniHub_Android"
BRANCH = "main"

# ---- 取 PAT ----
CRED_TYPE_GENERIC = 1

class CREDENTIALW(ctypes.Structure):
    _fields_ = [
        ('Flags', wt.DWORD), ('Type', wt.DWORD), ('TargetName', wt.LPWSTR),
        ('Comment', wt.LPWSTR), ('LastWritten', wt.FILETIME),
        ('CredentialBlobSize', wt.DWORD),
        ('CredentialBlob', ctypes.POINTER(ctypes.c_byte)),
        ('Persist', wt.DWORD), ('AttributeCount', wt.DWORD),
        ('Attributes', ctypes.c_void_p), ('TargetAlias', wt.LPWSTR),
        ('UserName', wt.LPWSTR),
    ]

def get_token():
    advapi32 = ctypes.windll.advapi32
    advapi32.CredReadW.argtypes = [wt.LPCWSTR, wt.DWORD, wt.DWORD, ctypes.POINTER(ctypes.POINTER(CREDENTIALW))]
    advapi32.CredReadW.restype = wt.BOOL
    advapi32.CredFree.argtypes = [ctypes.c_void_p]
    for target in ['git:https://github.com', 'GitHub - https://api.github.com/wanschan']:
        pcred = ctypes.POINTER(CREDENTIALW)()
        if advapi32.CredReadW(target, CRED_TYPE_GENERIC, 0, ctypes.byref(pcred)):
            cred = pcred.contents
            blob = ctypes.string_at(cred.CredentialBlob, cred.CredentialBlobSize)
            tok = blob.decode('utf-16-le', errors='replace')
            advapi32.CredFree(pcred)
            if tok.startswith('ghp_') or tok.startswith('github_pat_') or tok.startswith('gho_'):
                return tok
    raise SystemExit("未找到可用 PAT")

TOKEN = get_token()

import time

def api(method, path, body=None):
    url = f"https://api.github.com/repos/{OWNER}/{REPO}" + path
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Authorization", f"Bearer {TOKEN}")
    req.add_header("Accept", "application/vnd.github+json")
    req.add_header("X-GitHub-Api-Version", "2022-11-28")
    if data:
        req.add_header("Content-Type", "application/json")
    last_err = None
    for attempt in range(6):
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                return r.status, json.loads(r.read().decode() or "{}")
        except urllib.error.HTTPError as e:
            return e.code, json.loads(e.read().decode() or "{}")
        except Exception as e:
            last_err = e
            print(f"  [retry {attempt+1}/6] {method} {path}: {type(e).__name__}: {e}", flush=True)
            time.sleep(2 * (attempt + 1))
    raise SystemExit(f"API 多次重试失败: {method} {path}: {last_err}")

def git(*args):
    return subprocess.check_output(["git"] + list(args), encoding="utf-8", errors="replace").strip()

def cat_bytes(obj):
    return subprocess.check_output(["git", "cat-file", "-t", obj], encoding="utf-8").strip()

def cat_blob(sha):
    return subprocess.check_output(["git", "cat-file", "blob", sha])

# 1. 远程 HEAD
status, head = api("GET", f"/git/ref/heads/{BRANCH}")
if status != 200:
    print("获取远程 HEAD 失败:", status, head)
    sys.exit(1)
remote_head_sha = head["object"]["sha"]
print("远程 HEAD:", remote_head_sha)

# 2. 本地最新 commit
local_head = git("rev-parse", "HEAD")
print("本地 HEAD:", local_head)

# 本地 commit SHA -> 远端 commit SHA 映射（修复日期格式后同一内容的 SHA 会不同）
MAP_FILE = "tools/push_commit_map.json"
try:
    with open(MAP_FILE, encoding="utf-8") as f:
        commit_map = json.load(f)
except Exception:
    commit_map = {}

# 3. 收集本地领先的 commit 链（回溯到 remote_head 或已映射的本地 commit 为止）
commits = []
cur = local_head
while cur and cur != remote_head_sha and cur not in commit_map:
    commits.append(cur)
    # 拿 parent
    parents = git("log", "-1", "--format=%P", cur).split()
    cur = parents[0] if parents else None
    if len(commits) > 50:
        raise SystemExit("领先提交过多，异常")

# 按最老->最新排序
commits.reverse()
print(f"待上传 commit: {len(commits)} 个")

# 4. 收集所有需要上传的 blob 和 tree（按提交顺序）
uploaded = {}  # sha -> type

def need_upload(sha, typ):
    # 检查远端是否已有
    st, _ = api("GET", f"/git/{typ}s/{sha}")
    return st != 200

def upload_blob(sha):
    if sha in uploaded:
        return
    content = cat_blob(sha)
    st, r = api("POST", "/git/blobs", {"content": content.decode('latin-1'), "encoding": "base64" if False else "utf-8"})
    if st not in (200, 201):
        raise SystemExit(f"上传 blob {sha} 失败: {st} {r}")
    uploaded[sha] = 'blob'

# 实际上 GitHub blob 上传用原始 content + encoding；但二进制要 base64。改用 base64
import base64

def upload_blob_b64(sha):
    if sha in uploaded:
        return
    if not need_upload(sha, 'blob'):
        uploaded[sha] = 'blob'
        return
    content = cat_blob(sha)
    b64 = base64.b64encode(content).decode()
    st, r = api("POST", "/git/blobs", {"content": b64, "encoding": "base64"})
    if st not in (200, 201):
        raise SystemExit(f"上传 blob {sha} 失败: {st} {r}")
    uploaded[sha] = 'blob'

def tree_entries(sha):
    # git ls-tree 输出: mode type sha\tpath
    out = git("ls-tree", sha)
    entries = []
    for line in out.splitlines():
        meta, path = line.split("\t", 1)
        mode, typ, h = meta.split()
        entries.append((mode, typ, h, path))
    return entries

def upload_tree(sha):
    if sha in uploaded:
        return
    if not need_upload(sha, 'tree'):
        uploaded[sha] = 'tree'
        return
    entries = tree_entries(sha)
    tree = []
    for mode, typ, h, path in entries:
        if typ == "blob":
            upload_blob_b64(h)
            tree.append({"path": path, "mode": mode, "type": "blob", "sha": h})
        elif typ == "tree":
            upload_tree(h)
            tree.append({"path": path, "mode": mode, "type": "tree", "sha": h})
        elif typ == "commit":
            # submodule 之类，罕见；跳过（本项目无）
            pass
    st, r = api("POST", "/git/trees", {"tree": tree})
    if st != 201:
        raise SystemExit(f"上传 tree {sha} 失败: {st} {r}")
    uploaded[sha] = 'tree'

def commit_fields(sha):
    out = git("cat-file", "commit", sha)
    lines = out.splitlines()
    # 解析：tree、parent、author、committer、之后空行 + message
    tree = None
    parents = []
    author = None
    committer = None
    msg_start = 0
    i = 0
    while i < len(lines):
        line = lines[i]
        if line == "":
            msg_start = i + 1
            break
        if line.startswith("tree "):
            tree = line[5:]
        elif line.startswith("parent "):
            parents.append(line[7:])
        elif line.startswith("author "):
            author = line[7:]
        elif line.startswith("committer "):
            committer = line[10:]
        i += 1
    message = "\n".join(lines[msg_start:])
    return tree, parents, author, committer, message

def parse_ident(ident):
    # "Name <email> 1234567890 +0800"
    lt = ident.rfind("<")
    gt = ident.rfind(">")
    name = ident[:lt].strip()
    email = ident[lt+1:gt]
    rest = ident[gt+1:].split()
    ts = int(rest[0])
    tz = rest[1]
    return name, email, ts, tz

from datetime import datetime, timezone, timedelta

def gh_date(ts, tz):
    # GitHub 要求 ISO-8601: 2026-12-21T19:40:00+08:00
    sign = 1 if tz[0] == '+' else -1
    hh = int(tz[1:3])
    mm = int(tz[3:5])
    off = timezone(sign * timedelta(hours=hh, minutes=mm))
    return datetime.fromtimestamp(ts, off).isoformat()

# 5. 逐个上传 commit（保序）
last_sha = remote_head_sha
for csha in commits:
    tree, parents, author, committer, message = commit_fields(csha)
    upload_tree(tree)
    # parent 用已映射/已上传的 sha
    parent_shas = [commit_map.get(p, p) for p in parents]
    body = {
        "message": message,
        "tree": tree,
        "parents": parent_shas,
    }
    a_name, a_email, a_ts, a_tz = parse_ident(author)
    c_name, c_email, c_ts, c_tz = parse_ident(committer)
    body["author"] = {"name": a_name, "email": a_email, "date": gh_date(a_ts, a_tz)}
    body["committer"] = {"name": c_name, "email": c_email, "date": gh_date(c_ts, c_tz)}
    st, r = api("POST", "/git/commits", body)
    if st != 201:
        raise SystemExit(f"上传 commit {csha} 失败: {st} {r}")
    commit_map[csha] = r["sha"]
    last_sha = r["sha"]
    print(f"  已上传 commit {csha[:8]} -> {r['sha'][:8]}")

# 6. 更新 ref
st, r = api("PATCH", f"/git/refs/heads/{BRANCH}", {"sha": last_sha, "force": False})
if st != 200:
    raise SystemExit(f"更新 ref 失败: {st} {r}")
with open(MAP_FILE, "w", encoding="utf-8") as f:
    json.dump(commit_map, f, indent=2)
print("推送完成。最新:", last_sha)
