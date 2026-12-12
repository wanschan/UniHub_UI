#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""用本机 Chrome/Edge 无头跑 GRADE_EXTRACT_JS，检查它从成绩页抓出来的行。

和 probe_extract.py 同款做法：把 BrowserActivity.kt 里的 GRADE_EXTRACT_JS 原样
注入页面，结果写进 textarea#probe，再 --dump-dom 读回来。

用法：
    python tools/probe_grade_extract.py "C:/Users/DELL/Downloads/学生成绩查询.html"
    python tools/probe_grade_extract.py <page> --dump build/grade.json
"""

import argparse
import json
import os
import re
import shutil
import subprocess
import tempfile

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
    raise SystemExit("没找到 Chrome / Edge")


def read_grade_js() -> str:
    src = open(BROWSER_KT, encoding="utf-8").read()
    m = re.search(r'GRADE_EXTRACT_JS\s*=\s*"""(.*?)"""', src, re.S)
    if not m:
        raise SystemExit("BrowserActivity.kt 里没找到 GRADE_EXTRACT_JS 常量")
    return m.group(1)


def strip_scripts(page_html: str) -> str:
    """保存下来的静态页在浏览器里重放时，jqGrid 脚本会把原始数据表重绘成空壳。

    真实 App 里是「登录 → 点查询 → 服务器返回数据 → jqGrid 填表」，填完的 DOM 跟
    这份快照的原始表格一致。所以验证抓取逻辑时先把页面自带脚本全部移除，只留表格，
    等价于「查询已完成」那一刻的 DOM。
    """
    return re.sub(r"<script\b[^>]*>.*?</script>", "", page_html, flags=re.S | re.I)


def build_probe(page_html: str, js: str) -> str:
    inject = (
        "<script>\n"
        "window.addEventListener('load', function () {\n"
        "  var out = '';\n"
        "  try { out = " + js + "; }\n"
        "  catch (e) { out = JSON.stringify({rows:[],diag:{},error:String(e)}); }\n"
        "  var ta = document.createElement('textarea');\n"
        "  ta.id = 'probe';\n"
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
    tmp = tempfile.mkdtemp(prefix="gradeprobe-")
    try:
        # 把页面和资源目录拷进临时目录，避免中文/空格路径在 file:// 下出问题
        page = os.path.join(tmp, "page.html")
        shutil.copyfile(page_path, page)
        src_dir = os.path.join(os.path.dirname(page_path), "学生成绩查询_files")
        if os.path.isdir(src_dir):
            shutil.copytree(src_dir, os.path.join(tmp, "学生成绩查询_files"), dirs_exist_ok=True)
        url = "file:///" + page.replace("\\", "/").lstrip("/")
        out = subprocess.run(
            [exe, "--headless", "--disable-gpu", "--no-first-run", "--no-default-browser-check",
             "--virtual-time-budget=4000", "--dump-dom", url],
            capture_output=True, timeout=60,
        )
        return out.stdout.decode("utf-8", "replace")
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def extract_probe(dom: str) -> str:
    m = re.search(r'<textarea id="probe">(.*?)</textarea>', dom, re.S)
    if not m:
        raise SystemExit("页面里没找到 #probe，脚本可能没执行")
    import html
    return html.unescape(m.group(1))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("page", help="本地成绩查询页 HTML")
    ap.add_argument("--dump", help="把抓取 JSON 写入文件")
    args = ap.parse_args()

    page_html = open(args.page, encoding="utf-8", errors="replace").read()
    js = read_grade_js()
    probe_html = build_probe(strip_scripts(page_html), js)
    tmp = os.path.join(tempfile.gettempdir(), "grade_probe_page.html")
    open(tmp, "w", encoding="utf-8").write(probe_html)
    # 资源目录用相对路径，复制到同目录
    src_dir = os.path.join(os.path.dirname(args.page), "学生成绩查询_files")
    dst_dir = os.path.join(os.path.dirname(tmp), "学生成绩查询_files")
    if os.path.isdir(src_dir) and not os.path.isdir(dst_dir):
        shutil.copytree(src_dir, dst_dir, dirs_exist_ok=True)

    dom = run_browser(tmp)
    raw = extract_probe(dom)
    try:
        obj = json.loads(raw)
    except Exception:
        obj = {"raw": raw[:2000]}
    rows = obj.get("rows", [])
    print("表格数:", obj.get("diag", {}).get("tables"))
    print("选中表:", obj.get("diag", {}).get("picked"))
    print("样例键:", obj.get("diag", {}).get("sampleKeys"))
    print("抓取行数:", len(rows))
    for r in rows[:3]:
        keep = {k: r.get(k, "") for k in ("kcmc", "kch", "xf", "cj", "jd", "xnmmc", "xqmmc", "jsxm") if k in r}
        print("  ", keep)
    if args.dump:
        os.makedirs(os.path.dirname(args.dump) or ".", exist_ok=True)
        open(args.dump, "w", encoding="utf-8").write(raw)
        print("已写入", args.dump)


if __name__ == "__main__":
    main()
