# -*- coding: utf-8 -*-
"""把 plugin_repo/ 发布到 GitHub Pages 的 /plugins/ 子目录（wanschan/unihub）。

在线地址：https://wanschan.github.io/unihub/plugins/
文件：manifest.json（插件清单 + version）、index.html（在线插件库）、
      p/<id>/index.html（每个网页插件本体）。

凭据：读 Windows 凭据管理器里的 git:https://github.com（classic PAT，repo scope）。
流程：删除 REMOVED 里列出的远端文件 → 逐文件 PUT Contents API（已存在先取 sha 覆盖）
      → 触发 Pages 构建 → 等 built → 验站。
幂等：可反复跑。下架插件时把它的文件加进 REMOVED，脚本会自动从远端删掉。

    python tools/plugin_repo_deploy.py
"""
import base64
import ctypes
import ctypes.wintypes as wt
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

API = 'https://api.github.com'
OWNER = 'wanschan'
REPO = 'unihub'
BRANCH = 'main'
REMOTE_DIR = 'plugins'
SITE = f'https://{OWNER}.github.io/{REPO}/{REMOTE_DIR}/'

# 已从仓库移除、需要从线上删掉的文件（相对 REMOTE_DIR）。
# 下架插件时在这里加一行，跑一次脚本即会从远端删除；删完可留着（幂等）。
REMOVED = [
    'p/notes/index.html',
    'p/countdown/index.html',
    'p/timetable/index.html',
]
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, 'plugin_repo')


class C(ctypes.Structure):
    _fields_ = [
        ('Flags', wt.DWORD), ('Type', wt.DWORD), ('TargetName', wt.LPWSTR),
        ('Comment', wt.LPWSTR), ('LastWritten', wt.FILETIME),
        ('CredentialBlobSize', wt.DWORD),
        ('CredentialBlob', ctypes.POINTER(ctypes.c_byte)),
        ('Persist', wt.DWORD), ('AttributeCount', wt.DWORD),
        ('Attributes', ctypes.c_void_p), ('TargetAlias', wt.LPWSTR),
        ('UserName', wt.LPWSTR),
    ]


a = ctypes.WinDLL('advapi32', use_last_error=True)
a.CredReadW.argtypes = [wt.LPCWSTR, wt.DWORD, wt.DWORD, ctypes.POINTER(ctypes.POINTER(C))]
a.CredReadW.restype = wt.BOOL
a.CredFree.argtypes = [ctypes.POINTER(C)]


def token():
    p = ctypes.POINTER(C)()
    if not a.CredReadW('git:https://github.com', 1, 0, ctypes.byref(p)):
        raise SystemExit('凭据管理器里没有 git:https://github.com')
    try:
        raw = ctypes.string_at(p.contents.CredentialBlob, p.contents.CredentialBlobSize)
    finally:
        a.CredFree(p)
    blob = raw.decode('utf-16-le', 'ignore')
    for line in blob.replace('\r', '\n').split('\n'):
        if line.strip().startswith('password='):
            return line.strip()[9:]
    return blob.strip()


TOK = token()


def req(url, method='GET', data=None):
    body = json.dumps(data).encode() if data is not None else None
    last = None
    for attempt in range(4):
        r = urllib.request.Request(url, data=body, method=method)
        r.add_header('Accept', 'application/vnd.github+json')
        r.add_header('User-Agent', 'unihub-plugin-repo')
        r.add_header('Authorization', 'Bearer ' + TOK)
        if body:
            r.add_header('Content-Type', 'application/json')
        try:
            with urllib.request.urlopen(r, timeout=60) as resp:
                return resp.status, json.loads(resp.read().decode() or '{}')
        except urllib.error.HTTPError as e:
            txt = e.read().decode()
            try:
                return e.code, json.loads(txt or '{}')
            except Exception:
                return e.code, {'raw': txt[:300]}
        except (urllib.error.URLError, TimeoutError, OSError) as e:
            last = e
            if attempt == 3:
                break
            print(f'    网络抖动，重试 {attempt + 1}/3：{e}')
            time.sleep(2 + attempt * 2)
    raise SystemExit(f'请求失败：{method} {url}\n  {last}')


def walk(base):
    for root, _, files in os.walk(base):
        for fn in sorted(files):
            full = os.path.join(root, fn)
            yield os.path.relpath(full, base).replace(os.sep, '/'), full


def push(rel, full):
    remote = f'{REMOTE_DIR}/{rel}'
    url = f'{API}/repos/{OWNER}/{REPO}/contents/{urllib.parse.quote(remote)}'
    with open(full, 'rb') as f:
        content = base64.b64encode(f.read()).decode()
    payload = {'message': f'plugin repo: {remote}', 'content': content, 'branch': BRANCH}
    st, d = req(url, 'PUT', payload)
    if st in (409, 422):
        st2, cur = req(url + f'?ref={BRANCH}')
        if st2 == 200 and 'sha' in cur:
            payload['sha'] = cur['sha']
            payload['message'] = f'plugin repo update: {remote}'
            st, d = req(url, 'PUT', payload)
    ok = st in (200, 201)
    print(f'  {"OK " if ok else "ERR"} {remote:38s} {os.path.getsize(full)/1024:6.1f} KB  {st}')
    if not ok:
        print('   ', d)
    return ok


def remove_remote(rel):
    """从远端删掉一个已下架文件；不存在视为已删除（404 也算成功）。"""
    remote = f'{REMOTE_DIR}/{rel}'
    url = f'{API}/repos/{OWNER}/{REPO}/contents/{urllib.parse.quote(remote)}'
    st, cur = req(url + f'?ref={BRANCH}')
    if st == 404:
        print(f'  GONE {remote:38s} 已不存在')
        return True
    if st != 200 or 'sha' not in cur:
        print(f'  ERR  {remote:38s} 读取 sha 失败 {st}', cur)
        return False
    st, d = req(url, 'DELETE', {
        'message': f'plugin repo remove: {remote}',
        'sha': cur['sha'],
        'branch': BRANCH,
    })
    ok = st in (200, 204)
    print(f'  {"DEL " if ok else "ERR "} {remote:38s} {st}')
    if not ok:
        print('   ', d)
    return ok


def wait_build(limit=360):
    t0 = time.time()
    last = None
    while time.time() - t0 < limit:
        st, d = req(f'{API}/repos/{OWNER}/{REPO}/pages/builds/latest')
        if st == 200:
            status = d.get('status')
            if status != last:
                print(f'  构建状态：{status}  ({int(time.time() - t0)}s)')
                last = status
            if status == 'built':
                print('  构建完成：', (d.get('commit') or '')[:12], d.get('duration'))
                return True
            if status == 'errored':
                print('  构建失败：', d.get('error', {}).get('message'))
                return False
        time.sleep(6)
    print('  等待超时')
    return False


def verify():
    # 按本地 plugin_repo 实际文件生成校验清单：上新插件后自动覆盖，
    # 不用再手写文件列表（手写清单漏掉过新插件，导致「发布成功但页面 404」看不出来）。
    checks = ['manifest.json', 'index.html']
    local_p = os.path.join(SRC, 'p')
    if os.path.isdir(local_p):
        for pid in sorted(os.listdir(local_p)):
            rel = f'p/{pid}/index.html'
            if os.path.isfile(os.path.join(SRC, rel)):
                checks.append(rel)
    good = True
    for rel in checks:
        url = SITE + rel + f'?cb={int(time.time())}'
        for _ in range(6):
            try:
                r = urllib.request.Request(url)
                r.add_header('User-Agent', 'unihub-plugin-repo')
                with urllib.request.urlopen(r, timeout=30) as resp:
                    body = resp.read().decode('utf-8', 'ignore')
                    ok = resp.status == 200 and len(body) > 0
                    print(f'  GET {rel:24s} -> {resp.status}  {len(body)}B')
                    good = good and ok
                    break
            except urllib.error.HTTPError as e:
                print(f'  GET {rel:24s} -> {e.code}')
                good = False
            time.sleep(6)
        else:
            good = False
    return good


def main():
    if not os.path.isdir(SRC):
        raise SystemExit(f'没有 {SRC}')
    ok = True
    if REMOVED:
        print(f'== 删掉 {len(REMOVED)} 个下架文件')
        for rel in REMOVED:
            ok = remove_remote(rel) and ok
    files = list(walk(SRC))
    print(f'== 上传 {len(files)} 个文件到 {SITE}')
    for rel, full in files:
        ok = push(rel, full) and ok
    print('== 等 Pages 构建')
    built = wait_build()
    print('== 验证在线文件')
    good = verify()
    print('\n结果：', 'LIVE ' + SITE if (ok and built and good) else 'FAILED（上传/构建/验证见上）')
    return 0 if (ok and built and good) else 1


if __name__ == '__main__':
    sys.exit(main())
