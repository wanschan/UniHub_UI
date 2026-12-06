# -*- coding: utf-8 -*-
"""把 build/pages 发布到 GitHub Pages（wanschan/unihub）。

前置：先跑 `python tools/make_pages_bundle.py` 生成 build/pages/。
凭据：读 Windows 凭据管理器里的 `git:https://github.com`（GCM 存的是 classic PAT，
      需要 repo scope；建仓、提交、开 Pages 都走它）。
流程：建仓（已存在则复用）→ Contents API 逐文件提交 → 开/更新 Pages → 等构建 → 验站。
幂等：可以反复跑；文件已存在时自动取 sha 覆盖。

    python tools/pages_deploy.py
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
SITE = f'https://{OWNER}.github.io/{REPO}/'
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, 'build', 'pages')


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
    last_err = None
    # 本机走代理，偶发 CONNECT 502，重试三次再放弃
    for attempt in range(4):
        r = urllib.request.Request(url, data=body, method=method)
        r.add_header('Accept', 'application/vnd.github+json')
        r.add_header('User-Agent', 'unihub-pages')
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
            last_err = e
            if attempt == 3:
                break
            print(f'    网络抖动，重试 {attempt + 1}/3：{e}')
            time.sleep(2 + attempt * 2)
    raise SystemExit(f'请求失败：{method} {url}\n  {last_err}')


def ensure_repo():
    st, d = req(f'{API}/repos/{OWNER}/{REPO}')
    if st == 200:
        print(f'仓库已存在：{d["full_name"]}（{d.get("default_branch")}）')
        return
    st, d = req(f'{API}/user/repos', 'POST', {
        'name': REPO,
        'description': 'UniHub · 校园通 项目介绍页（GitHub Pages）',
        'homepage': SITE,
        'private': False,
        'has_issues': False,
        'has_wiki': False,
        'has_projects': False,
        'auto_init': False,
    })
    if st not in (200, 201):
        raise SystemExit(f'建仓失败 {st}: {d}')
    print(f'建仓成功：{d["full_name"]}')


def walk(base):
    for root, _, files in os.walk(base):
        for fn in sorted(files):
            full = os.path.join(root, fn)
            yield os.path.relpath(full, base).replace(os.sep, '/'), full


def push_file(rel, full):
    with open(full, 'rb') as f:
        content = base64.b64encode(f.read()).decode()
    url = f'{API}/repos/{OWNER}/{REPO}/contents/{urllib.parse.quote(rel)}'
    payload = {'message': f'add {rel}', 'content': content, 'branch': BRANCH}
    st, d = req(url, 'PUT', payload)
    if st in (409, 422):
        st2, cur = req(url + f'?ref={BRANCH}')
        if st2 == 200 and 'sha' in cur:
            payload['sha'] = cur['sha']
            payload['message'] = f'update {rel}'
            st, d = req(url, 'PUT', payload)
    ok = st in (200, 201)
    print(f'  {"OK " if ok else "ERR"} {rel:26s} {os.path.getsize(full)/1024:6.1f} KB  {st}')
    if not ok:
        print('   ', d)
    return ok


def ensure_pages():
    st, d = req(f'{API}/repos/{OWNER}/{REPO}/pages')
    if st == 200:
        print(f'Pages 已开启：{d.get("html_url")}  status={d.get("status")}')
        req(f'{API}/repos/{OWNER}/{REPO}/pages', 'PUT',
            {'source': {'branch': BRANCH, 'path': '/'}})
        return
    st, d = req(f'{API}/repos/{OWNER}/{REPO}/pages', 'POST',
                {'source': {'branch': BRANCH, 'path': '/'}})
    print('开启 Pages ->', st, d.get('html_url') or d.get('message'))


def wait_build(limit=300):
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
    for _ in range(6):
        r = urllib.request.Request(SITE + f'?cb={int(time.time())}')
        r.add_header('User-Agent', 'unihub-pages')
        try:
            with urllib.request.urlopen(r, timeout=30) as resp:
                body = resp.read().decode('utf-8', 'ignore')
                print(f'  GET {SITE} -> {resp.status}  {len(body)} bytes  '
                      f'{"UniHub" in body}')
                if resp.status == 200 and 'UniHub' in body:
                    return True
        except urllib.error.HTTPError as e:
            print(f'  GET {SITE} -> {e.code}')
        time.sleep(8)
    return False


def main():
    if not os.path.isdir(SRC):
        raise SystemExit(f'没有 {SRC}，先跑 python tools/make_pages_bundle.py')
    print('== 1. 仓库')
    ensure_repo()
    print('== 2. 上传')
    ok = True
    for rel, full in walk(SRC):
        ok = push_file(rel, full) and ok
    print('== 3. Pages')
    ensure_pages()
    print('== 4. 构建')
    wait_build()
    print('== 5. 验证')
    good = verify()
    print('\n结果：', 'LIVE ' + SITE if good else 'FAILED')
    return 0 if (ok and good) else 1


if __name__ == '__main__':
    sys.exit(main())
