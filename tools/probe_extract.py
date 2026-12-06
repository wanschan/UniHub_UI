#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""用本机 Chrome 无头跑一遍 BrowserActivity.EXTRACT_JS，检查它从给定课表页里抓出来的网格。

用途：改 EXTRACT_JS 或改样例页之后，不用装 App 也能先确认「取格子」这一步是对的。
解析规则在 Kotlin 侧（TimetableParser），这里只验网格与 JSON 结构。

用法：
    python tools/probe_extract.py app/src/main/assets/timetable_zf_sample.html
    python tools/probe_extract.py "C:/Users/DELL/Desktop/个人课表查询.html" --dump build/zf.json
"""

import argparse
import html
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from html.parser import HTMLParser

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BROWSER_KT = os.path.join(
    ROOT, "app", "src", "main", "java", "com", "example",
    "applicationoneapp", "ui", "BrowserActivity.kt",
)

CHROME_CANDIDATES = [
    r"C:/Program Files/Google/Chrome/Application/chrome.exe",
    r"C:/Program Files (x86)/Google/Chrome/Application/chrome.exe",
    r"C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe",
    r"C:/Program Files/Microsoft/Edge/Application/msedge.exe",
]


def find_browser() -> str:
    for p in CHROME_CANDIDATES:
        if os.path.isfile(p):
            return p
    raise SystemExit("没找到 Chrome / Edge，改 CHROME_CANDIDATES 里加一条")


def read_extract_js() -> str:
    src = open(BROWSER_KT, encoding="utf-8").read()
    m = re.search(r'EXTRACT_JS\s*=\s*"""(.*?)"""', src, re.S)
    if not m:
        raise SystemExit("BrowserActivity.kt 里没找到 EXTRACT_JS 常量")
    return m.group(1)


class ProbeParser(HTMLParser):
    """只取 <textarea id="probe"> 的文本内容"""

    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.depth = 0
        self.capturing = False
        self.buf = []

    def handle_starttag(self, tag, attrs):
        if tag == "textarea":
            attrs = dict(attrs)
            if attrs.get("id") == "probe":
                self.capturing = True
        elif self.capturing and tag == "textarea":
            self.depth += 1

    def handle_endtag(self, tag):
        if tag == "textarea" and self.capturing:
            if self.depth == 0:
                self.capturing = False
            else:
                self.depth -= 1

    def handle_data(self, data):
        if self.capturing:
            self.buf.append(data)

    @property
    def text(self):
        return "".join(self.buf)


def build_probe(page_html: str, extract_js: str) -> str:
    """把 EXTRACT_JS 原样插进页面，结果写进 textarea#probe。

    关键：只做 `var out = <EXTRACT_JS>;` —— EXTRACT_JS 自己是完整表达式
    `(function(){...})()`，再包一层 `(function(){...})()` 会多出一个 `})()` 直接语法错误。
    """
    inject = (
        "<script>\n"
        "window.addEventListener('load', function () {\n"
        "  var out = '';\n"
        "  try {\n"
        "    out = " + extract_js + ";\n"
        "  } catch (e) {\n"
        "    out = JSON.stringify({ rows: 0, cols: 0, cells: [], error: String(e) });\n"
        "  }\n"
        "  var ta = document.createElement('textarea');\n"
        "  ta.id = 'probe';\n"
        "  /* 必须写 textContent：textarea.value 是 property，--dump-dom 序列化时看不到 */\n"
        "  ta.textContent = out;\n"
        "  document.body.appendChild(ta);\n"
        "});\n"
        "</script>\n"
    )
    if "</body>" in page_html:
        return page_html.replace("</body>", inject + "</body>", 1)
    return page_html + inject


def run_browser(page_path: str) -> str:
    exe = find_browser()
    tmp = tempfile.mkdtemp(prefix="probe-")
    try:
        url = "file:///" + page_path.replace("\\", "/").lstrip("/")
        out = subprocess.run(
            [
                exe, "--headless=new", "--disable-gpu", "--no-sandbox",
                "--allow-file-access-from-files", "--virtual-time-budget=3000",
                "--user-data-dir=" + tmp, "--dump-dom", url,
            ],
            capture_output=True, timeout=120,
        )
        return out.stdout.decode("utf-8", "replace")
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def summarize(grid: dict) -> str:
    cells = grid.get("cells") or []
    filled = [c for c in cells if (c.get("t") or "").strip()]
    days = sorted({
        c["c"] for c in cells
        if re.search(r"星期[一二三四五六日天]|周[一二三四五六日天]", c.get("t") or "")
    })
    lines = [
        "rows=%s cols=%s cells=%d filled=%d diag=%s"
        % (grid.get("rows"), grid.get("cols"), len(cells), len(filled),
           json.dumps(grid.get("diag"), ensure_ascii=False)),
        "detected day-columns: %s" % (days or "none"),
    ]
    if grid.get("error"):
        lines.append("JS ERROR: " + str(grid["error"]))
    # 头几行铺开看一眼，确认表头和节次列都在
    for c in cells:
        if c["r"] <= 2 and (c.get("t") or "").strip():
            lines.append("  r%d c%d %s" % (c["r"], c["c"], (c["t"] or "").replace("\n", " / ")))
    return "\n".join(lines)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("page", help="要探测的课表页 HTML")
    ap.add_argument("--dump", help="把抓到的 JSON 写到这个路径")
    ap.add_argument("--keep", help="保留 probe 页到该路径")
    ap.add_argument("--local", action="store_true",
                    help="把 probe 页放在页面同目录，让 <iframe src> 等相对路径能加载（页面自带 JS 会被执行）")
    args = ap.parse_args()

    page = os.path.abspath(args.page)
    if not os.path.isfile(page):
        raise SystemExit("页面不存在: " + page)

    page_html = open(page, encoding="utf-8", errors="replace").read()
    probe_html = build_probe(page_html, read_extract_js())

    # 探针页放哪：
    #  - 默认放 build/：页面里的 <script src>、<link href> 全部 404，保存下来的静态 DOM 不会被页面自己的 JS 重排；
    #  - --local 放页面同目录：需要 iframe / 图片按相对路径加载时用（`<iframe src="x.html">` 只能这样解析）。
    if args.keep:
        probe_path = args.keep
        os.makedirs(os.path.dirname(os.path.abspath(probe_path)) or ".", exist_ok=True)
        cleanup = False
    elif args.local:
        probe_path = os.path.join(os.path.dirname(page), ".probe-%s" % os.path.basename(page))
        cleanup = True
    else:
        probe_path = os.path.join(ROOT, "build", "probe-%s.html" % os.path.basename(page))
        os.makedirs(os.path.dirname(probe_path), exist_ok=True)
        cleanup = False
    with open(probe_path, "w", encoding="utf-8") as f:
        f.write(probe_html)

    try:
        dom = run_browser(probe_path)
    finally:
        if cleanup:
            try:
                os.remove(probe_path)
            except OSError:
                pass
    p = ProbeParser()
    p.feed(dom)
    raw = p.text.strip()
    if not raw:
        print("probe 是空的：注入脚本没执行完，看 %s" % probe_path)
        print("DOM 长度 %d，是否含 textarea#probe: %s" % (len(dom), 'id="probe"' in dom))
        return 1

    raw = html.unescape(raw)
    try:
        grid = json.loads(raw)
    except json.JSONDecodeError as e:
        print("probe 内容不是 JSON: %s" % e)
        print(raw[:600])
        return 1

    print(summarize(grid))
    if args.dump:
        os.makedirs(os.path.dirname(os.path.abspath(args.dump)), exist_ok=True)
        with open(args.dump, "w", encoding="utf-8") as f:
            json.dump(grid, f, ensure_ascii=False, indent=2)
        print("wrote %s" % args.dump)
    return 0 if (grid.get("cells") and not grid.get("error")) else 2


if __name__ == "__main__":
    sys.exit(main())
