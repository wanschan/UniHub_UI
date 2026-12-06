#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把 Kotlin 解析出来的课表画成手机效果图（不装 App 也能看）。

数据来自 `app/build/timetable-parsed.json`——它由 `TimetableParserTest.导出解析结果快照`
在单测里写出来，是 App 真正会拿到的那份解析结果，不是这里另写一套解析。

生成的 HTML 复刻 `TimetablePage` 的排布：7 天列 + 左侧节次时间轴 + 12 节 +
6 组色板 + 同格多课竖向均分。

用法：
    export JAVA_HOME="D:/Android/Android Studio/jbr"
    ./gradlew testDebugUnitTest            # 先产出 app/build/timetable-parsed.json
    python tools/preview_timetable.py      # → design/preview-timetable-import.png
"""

import argparse
import json
import os
import shutil
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

BROWSER_CANDIDATES = [
    r"C:/Program Files/Google/Chrome/Application/chrome.exe",
    r"C:/Program Files (x86)/Google/Chrome/Application/chrome.exe",
    r"C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe",
    r"C:/Program Files/Microsoft/Edge/Application/msedge.exe",
]

# 与 res/values/colors.xml 对齐
PALETTE = [
    ("#DFE7F5", "#26374F"),
    ("#ECE1F6", "#463264"),
    ("#FDF0CD", "#6A530D"),
    ("#FBE2DA", "#7A3823"),
    ("#DCECDF", "#255034"),
    ("#F8DBE4", "#7A2740"),
]

SLOTS = [
    ("08:00", "08:50"), ("09:00", "09:50"), ("10:10", "11:00"), ("11:10", "12:00"),
    ("14:00", "14:50"), ("15:00", "15:50"), ("16:10", "17:00"), ("17:10", "18:00"),
    ("19:00", "19:50"), ("20:00", "20:50"), ("21:00", "21:50"), ("22:00", "22:50"),
]

CELL_H = 64          # dp，与 TimetablePage.cellH 一致
TIME_COL = 40        # dp
PHONE_W = 393        # dp（Pixel 8 / 常见 1080p@2.75x）


def find_browser() -> str:
    for p in BROWSER_CANDIDATES:
        if os.path.isfile(p):
            return p
    raise SystemExit("没找到 Chrome / Edge，改 BROWSER_CANDIDATES")


def load_courses(path: str):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def period_count(courses) -> int:
    top = max((c["start"] + c["span"] - 1 for c in courses), default=8)
    return max(8, min(12, top))


def esc(s: str) -> str:
    return (s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"))


def render_html(courses, dark: bool) -> str:
    n = period_count(courses)
    bg, ink, ink2, ink3, ink4, line = (
        ("#0D0F13", "#F4F5F7", "#A7ACB4", "#70757D", "#6D727A", "#282C33") if dark
        else ("#FFFFFF", "#111214", "#4A4D52", "#9A9EA5", "#B6BAC1", "#E6E7EA")
    )
    # 同一「星期 + 起始节」可能有多门课：竖着均分
    blocks = {}
    for i, c in enumerate(courses):
        blocks.setdefault((c["day"], c["start"]), []).append((i, c))

    cards = []
    for (day, start), group in blocks.items():
        head = group[0][1]
        h = CELL_H * head["span"] - 3
        top = (start - 1) * CELL_H + 1.5
        left = (day - 1) * 100.0 / 7
        inner = []
        for idx, (pal_i, c) in enumerate(group):
            b, f = PALETTE[pal_i % 6]
            compact = len(group) > 1
            inner.append(
                '<div class="card%s" style="background:%s;color:%s">'
                '<div class="nm">%s</div>%s<div class="pl">%s</div></div>'
                % (
                    " compact" if compact else "",
                    b, f, esc(c["name"]),
                    "" if compact else '<div class="star">★</div>',
                    esc(c["place"]),
                )
            )
        cards.append(
            '<div class="slot" style="left:calc(%.4f%% + 1.5px);top:%.1fpx;height:%.1fpx;">%s</div>'
            % (left, top, h, "".join(inner))
        )

    grid_rows = "".join('<div class="row" style="height:%dpx"></div>' % CELL_H for _ in range(n))
    times = "".join(
        '<div class="t" style="height:%dpx"><b>%d</b><span>%s<br/>%s</span></div>'
        % (CELL_H, i + 1, SLOTS[i][0], SLOTS[i][1])
        for i in range(n)
    )
    days = "".join(
        '<div class="d%s"><b>%s</b><i>%d</i></div>' % (" today" if i == 3 else "", w, 15 + i)
        for i, w in enumerate("一二三四五六日")
    )

    return """<!DOCTYPE html>
<html lang="zh-CN"><head><meta charset="utf-8"/>
<style>
  *{box-sizing:border-box;-webkit-font-smoothing:antialiased}
  body{margin:0;background:%(bg)s;color:%(ink)s;width:%(w)dpx;
       font-family:-apple-system,"Noto Sans SC","PingFang SC",system-ui,sans-serif;}
  .pad{padding:14px 16px 28px}
  .kicker{font:600 10px ui-monospace,Menlo,monospace;letter-spacing:.16em;color:%(ink3)s}
  .h1{font-size:30px;line-height:1.1;margin:6px 0 2px;letter-spacing:-.02em;font-weight:600}
  .src{display:flex;align-items:center;justify-content:space-between;margin:14px 0 0}
  .src .l b{font:600 12px ui-monospace,Menlo,monospace;color:%(ink)s}
  .src .l span{display:block;margin-top:4px;font:10px ui-monospace,Menlo,monospace;color:%(ink4)s}
  .src .btn{background:%(ink)s;color:%(bg)s;border-radius:999px;padding:8px 15px;font-size:13px;font-weight:600}
  .head{display:flex;align-items:flex-end;padding:12px 0 8px;margin-top:10px}
  .head .m{width:%(tc)dpx;text-align:center;font:12px ui-monospace,Menlo,monospace;color:%(ink3)s;line-height:1.05}
  .head .d{flex:1;text-align:center}
  .head .d b{display:block;font:12px ui-monospace,Menlo,monospace;color:%(ink3)s}
  .head .d i{display:block;font-style:normal;font:14px ui-monospace,Menlo,monospace;color:%(ink2)s;padding:2px 0 4px}
  .head .d.today b,.head .d.today i{color:%(ink)s;font-weight:700}
  .body{display:flex}
  .times{width:%(tc)dpx;flex:none}
  .t{display:flex;flex-direction:column;align-items:center;justify-content:center;gap:1px}
  .t b{font:13px ui-monospace,Menlo,monospace;color:%(ink2)s}
  .t span{font:9.5px/1.05 ui-monospace,Menlo,monospace;color:%(ink4)s;text-align:center}
  .grid{position:relative;flex:1}
  .row{border-bottom:1px solid %(line)s}
  .slot{position:absolute;width:calc(100%%/7 - 3px);display:flex;flex-direction:column;gap:2px}
  .card{flex:1;min-width:0;border-radius:9px;display:flex;flex-direction:column;align-items:center;
        justify-content:center;padding:5px 2px;text-align:center;overflow:hidden}
  .card.compact{padding:3px 2px}
  .nm,.pl{width:100%%;display:-webkit-box;-webkit-box-orient:vertical;overflow:hidden;word-break:break-all}
  .nm{font-weight:700;font-size:10px;line-height:1.26;-webkit-line-clamp:5}
  .card.compact .nm{font-size:9px;-webkit-line-clamp:3}
  .star{font-size:8px;opacity:.6;padding-top:2px}
  .pl{font-size:9px;opacity:.78;line-height:1.3;-webkit-line-clamp:3;margin-top:1px}
  .card.compact .pl{font-size:8px;-webkit-line-clamp:1}
</style></head>
<body><div class="pad">
  <div class="kicker">TIMETABLE</div>
  <div class="h1">我的课表</div>
  <div class="src">
    <div class="l"><b>第 12 周 · %(count)d 门课</b><span>导入于 11-26 19:28</span></div>
    <div class="btn">导入课表</div>
  </div>
  <div class="head"><div class="m">11<br/>月</div>%(days)s</div>
  <div class="body">
    <div class="times">%(times)s</div>
    <div class="grid">%(rows)s%(cards)s</div>
  </div>
</div></body></html>
""" % dict(
        bg=bg, ink=ink, ink2=ink2, ink3=ink3, ink4=ink4, line=line,
        w=PHONE_W, tc=TIME_COL, days=days, times=times,
        rows=grid_rows, cards="".join(cards), count=len(courses),
    )


def shoot(html_path: str, png_path: str, height: int, scale: int = 2):
    exe = find_browser()
    tmp = tempfile.mkdtemp(prefix="shot-")
    try:
        url = "file:///" + html_path.replace("\\", "/").lstrip("/")
        subprocess.run(
            [
                exe, "--headless=new", "--disable-gpu", "--no-sandbox", "--hide-scrollbars",
                "--force-device-scale-factor=%d" % scale,
                "--window-size=%d,%d" % (PHONE_W, height),
                "--user-data-dir=" + tmp,
                "--screenshot=" + png_path,
                url,
            ],
            capture_output=True, timeout=120,
        )
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


def trim_bottom(png_path: str, bg_rgb, pad: int = 48):
    """截图高度是按最长情况估的，末尾常留一块白：按背景色扫掉多余的行。"""
    try:
        from PIL import Image
    except ImportError:
        return
    im = Image.open(png_path).convert("RGB")
    w, h = im.size
    px = im.load()
    last = h - 1
    while last > 0:
        row_hit = False
        for x in range(0, w, 3):
            if px[x, last] != bg_rgb:
                row_hit = True
                break
        if row_hit:
            break
        last -= 1
    keep = min(h, last + 1 + pad)
    if keep < h:
        im.crop((0, 0, w, keep)).save(png_path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--json", default=os.path.join(ROOT, "app", "build", "timetable-parsed.json"))
    ap.add_argument("--out", default=os.path.join(ROOT, "design", "preview-timetable-import.png"))
    ap.add_argument("--dark", action="store_true")
    args = ap.parse_args()

    if not os.path.isfile(args.json):
        raise SystemExit(
            "先跑单测产出解析快照：\n"
            '  export JAVA_HOME="D:/Android/Android Studio/jbr"\n'
            "  ./gradlew testDebugUnitTest\n"
            "找不到：" + args.json
        )

    courses = load_courses(args.json)
    if not courses:
        raise SystemExit("解析快照是空的：" + args.json)

    n = period_count(courses)
    html = render_html(courses, args.dark)
    html_path = os.path.join(ROOT, "build", "timetable-preview.html")
    os.makedirs(os.path.dirname(html_path), exist_ok=True)
    with open(html_path, "w", encoding="utf-8") as f:
        f.write(html)

    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    height = 260 + n * CELL_H
    shoot(html_path, args.out, height)
    trim_bottom(args.out, (13, 15, 19) if args.dark else (255, 255, 255))
    print("cards=%d periods=%d -> %s" % (len(courses), n, args.out))
    return 0


if __name__ == "__main__":
    sys.exit(main())
