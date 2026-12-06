#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""在**真实 Android WebView** 里执行 JS，拿回结果 —— 用来查「Chrome 能跑、App 里不行」。

前置（都在本机跑，模拟器或真机已连上）：

    adb shell am start -n com.example.applicationoneapp/.ui.BrowserActivity \\
        -e extra_url file:///android_asset/timetable_zf_sample.html
    adb shell "cat /proc/net/unix | grep webview_devtools_remote"
    adb forward tcp:9222 localabstract:webview_devtools_remote_<pid>

然后：

    python tools/webview_eval.py --extract          # 跑 EXTRACT_JS，打印抓到的网格
    python tools/webview_eval.py --extract --save build/webview_grid.json
    python tools/webview_eval.py --js "document.title"
    python tools/webview_eval.py --js "typeof window.getComputedStyle"

打开页面后如果 target 列表是空的，等 2 秒再试（WebView 首帧之后才注册）。
"""

import argparse
import json
import os
import re
import sys
import time
import urllib.request

try:
    import websocket  # websocket-client
except ImportError:
    raise SystemExit("缺 websocket-client：pip install websocket-client")

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BROWSER_KT = os.path.join(
    ROOT, "app", "src", "main", "java", "com", "example",
    "applicationoneapp", "ui", "BrowserActivity.kt",
)


def read_extract_js() -> str:
    src = open(BROWSER_KT, encoding="utf-8").read()
    m = re.search(r'EXTRACT_JS\s*=\s*"""(.*?)"""', src, re.S)
    if not m:
        raise SystemExit("BrowserActivity.kt 里没找到 EXTRACT_JS 常量")
    return m.group(1)


def targets(port: int):
    for _ in range(20):
        try:
            with urllib.request.urlopen("http://127.0.0.1:%d/json" % port, timeout=2) as r:
                items = json.loads(r.read().decode("utf-8"))
            pages = [t for t in items if t.get("type") == "page"]
            if pages:
                return pages
        except Exception:
            pass
        time.sleep(0.5)
    raise SystemExit("没有拿到 CDP target：确认 adb forward 到的是 webview_devtools_remote_<pid>")


def evaluate(ws_url: str, expr: str, timeout: float = 90.0):
    ws = websocket.create_connection(ws_url, timeout=timeout, suppress_origin=True)
    try:
        ws.send(json.dumps({
            "id": 1,
            "method": "Runtime.evaluate",
            "params": {
                "expression": expr,
                "returnByValue": True,
                "awaitPromise": False,
                "userGesture": True,
            },
        }))
        while True:
            msg = json.loads(ws.recv())
            if msg.get("id") == 1:
                if "error" in msg:
                    raise SystemExit("CDP error: %s" % msg["error"])
                res = msg.get("result", {})
                if "exceptionDetails" in res:
                    d = res["exceptionDetails"]
                    raise SystemExit("JS 异常: %s" % json.dumps(d, ensure_ascii=False)[:800])
                return res.get("result", {}).get("value")
    finally:
        ws.close()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--port", type=int, default=9222)
    ap.add_argument("--js", help="要执行的表达式")
    ap.add_argument("--extract", action="store_true", help="执行 BrowserActivity.EXTRACT_JS")
    ap.add_argument("--save", help="把返回值（字符串）写到这个路径")
    ap.add_argument("--raw", action="store_true", help="原样打印返回值，不做 JSON 美化")
    ap.add_argument("--shim", help="先把这个属性打成空实现再跑，模拟被页面 shim 覆盖的情况，"
                                   "可选 textContent / innerText，逗号分隔")
    args = ap.parse_args()

    if not args.js and not args.extract:
        raise SystemExit("给 --js 或 --extract")

    expr = args.js if args.js else read_extract_js()
    page = targets(args.port)[0]
    print("target: %s  (%s)" % (page.get("title"), page.get("url")), file=sys.stderr)

    if args.shim:
        names = [n.strip() for n in args.shim.split(",") if n.strip()]
        for n in names:
            proto = "Node.prototype" if n == "textContent" else "HTMLElement.prototype"
            js = ("(function(){try{Object.defineProperty(%s,'%s',"
                  "{get:function(){return '';},configurable:true});return 'shimmed';}"
                  "catch(e){return String(e);}})()" % (proto, n))
            print("%s -> %s" % (n, evaluate(page["webSocketDebuggerUrl"], js)), file=sys.stderr)

    value = evaluate(page["webSocketDebuggerUrl"], expr)

    if args.save and isinstance(value, str):
        os.makedirs(os.path.dirname(os.path.abspath(args.save)), exist_ok=True)
        open(args.save, "w", encoding="utf-8").write(value)
        print("wrote %s (%d chars)" % (args.save, len(value)), file=sys.stderr)

    if args.raw or not isinstance(value, str):
        print(value if value is not None else "null")
        return 0

    try:
        grid = json.loads(value)
    except json.JSONDecodeError:
        print(value)
        return 0

    cells = grid.get("cells") or []
    filled = [c for c in cells if (c.get("t") or "").strip()]
    print("rows=%s cols=%s cells=%d filled=%d" % (grid.get("rows"), grid.get("cols"), len(cells), len(filled)))
    print("diag=%s" % json.dumps(grid.get("diag"), ensure_ascii=False))
    for c in filled[:8]:
        print("  r%d c%d %s" % (c["r"], c["c"], (c["t"] or "").replace("\n", " / ")[:70]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
