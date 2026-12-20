#!/usr/bin/env python3
"""检查 Supabase 资料库后端是否就绪：library_items 表 + Storage bucket `library`。

用法（仓库根目录）：
    C:\\Users\\DELL\\.workbuddy\\binaries\\python\\versions\\3.13.12\\python.exe tools/check_supabase_library.py

读取 local.properties 的 supabase.url / supabase.anonKey（不打印密钥）。
就绪返回 0；缺表或缺少/不可写 bucket 返回 1，并提示要执行的 SQL。
"""
import json
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SQL_REL = "supabase/migrations/20261220140000_library_items.sql"


def load_cfg():
    cfg = {}
    for line in (ROOT / "local.properties").read_text(encoding="utf-8").splitlines():
        if "=" not in line or line.lstrip().startswith("#"):
            continue
        k, v = line.split("=", 1)
        cfg[k.strip()] = v.strip()
    return cfg.get("supabase.url", "").rstrip("/"), cfg.get("supabase.anonKey", "")


def call(url, key, method, path, body=None, ctype="application/json"):
    data = body if isinstance(body, bytes) else (body.encode("utf-8") if body is not None else None)
    headers = {"apikey": key, "Accept": "application/json"}
    # Storage 的 DELETE 不接受空 body 还带 Content-Type: application/json（Fastify 会 400）
    if data is not None:
        headers["Content-Type"] = ctype
    req = urllib.request.Request(
        url + path,
        data=data,
        method=method,
        headers=headers,
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            return r.status, r.read(400).decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read(400).decode("utf-8", "replace")
    except Exception as e:  # noqa: BLE001
        return -1, f"{type(e).__name__}: {e}"


def main():
    url, key = load_cfg()
    if not url or not key or "YOUR_" in url or "YOUR_" in key:
        print("未配置 supabase.url / supabase.anonKey（local.properties）")
        return 1

    problems = []

    # 1) 表：GET 能返回 200 说明表存在（RLS 只读开放）
    code, text = call(url, key, "GET", "/rest/v1/library_items?select=id&limit=1")
    if code == 200:
        print("[ok]   table public.library_items 存在")
    else:
        print(f"[FAIL] table public.library_items: HTTP {code} {text[:160]}")
        problems.append("表 public.library_items 不存在")

    # 2) Storage bucket：上传一个探针文件再立刻删掉，验证 bucket + 写入策略
    probe = f".probe-{int(time.time() * 1000)}.txt"
    code, text = call(
        url, key, "POST", f"/storage/v1/object/library/{probe}",
        body=b"ok", ctype="text/plain",
    )
    if code in (200, 201):
        dcode, dtext = call(url, key, "DELETE", f"/storage/v1/object/library/{probe}")
        if dcode in (200, 204):
            print("[ok]   bucket library 可写可删")
        else:
            print(f"[WARN] bucket library 可写，但删除探针失败: HTTP {dcode} {dtext[:160]}")
            print("       说明缺少 storage.objects 的 DELETE 策略，需要执行 SQL 里的 library_storage_delete")
            problems.append("bucket library 删除策略缺失")
    else:
        print(f"[FAIL] bucket library 写入探测: HTTP {code} {text[:160]}")
        problems.append("bucket library 不存在或不可写")

    if problems:
        print("\n需要处理：")
        for p in problems:
            print(" -", p)
        print(f"\n请在 Supabase 控制台 → SQL Editor 运行：{SQL_REL}")
        return 1
    print("\n资料库服务端已就绪。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
