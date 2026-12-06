#!/usr/bin/env python3
"""把真实教务系统抓到的网格（app/src/test/resources/zf_kb_grid.json）
还原成一份可以离线打开的课表页，用来在 App 里端到端验证导入链路。

生成物：app/src/main/assets/timetable_zf_sample.html

用法：
    python tools/make_timetable_sample.py
"""
from __future__ import annotations

import html
import json
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
SRC = ROOT / "app/src/test/resources/zf_kb_grid.json"
DST = ROOT / "app/src/main/assets/timetable_zf_sample.html"


def cell_html(text: str, rs: int, cs: int) -> str:
    attrs = []
    if rs > 1:
        attrs.append(f'rowspan="{rs}"')
    if cs > 1:
        attrs.append(f'colspan="{cs}"')
    body = "<br>".join(html.escape(line) for line in text.split("\n")) if text else "&nbsp;"
    return f'<td {" ".join(attrs)}>{body}</td>'.replace("<td >", "<td>")


def build_table(grid: dict) -> str:
    rows = int(grid["rows"])
    cols = int(grid["cols"])
    occupied = [[False] * cols for _ in range(rows)]
    placed: dict[tuple[int, int], dict] = {}

    for cell in grid["cells"]:
        r, c = int(cell["r"]), int(cell["c"])
        if r < rows and c < cols:
            placed[(r, c)] = cell
            for dr in range(int(cell.get("rs", 1))):
                for dc in range(int(cell.get("cs", 1))):
                    if r + dr < rows and c + dc < cols:
                        occupied[r + dr][c + dc] = True

    out = ['<table id="kbgrid_table_0" class="kb">']
    for r in range(rows):
        out.append("<tr>")
        c = 0
        while c < cols:
            cell = placed.get((r, c))
            if cell is not None:
                out.append(cell_html(cell.get("t", ""), int(cell.get("rs", 1)), int(cell.get("cs", 1))))
                c += int(cell.get("cs", 1))
            else:
                if not occupied[r][c]:
                    out.append("<td>&nbsp;</td>")
                c += 1
        out.append("</tr>")
    out.append("</table>")
    return "\n".join(out)


TEMPLATE = """<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover"/>
<title>个人课表查询</title>
<style>
  :root{{ --bg:#fff; --ink:#333; --ink2:#666; --line:#ddd; --brand:#0f74d8; --head:#eef4fb; }}
  body.dark{{ --bg:#0d0f13; --ink:#e8eaee; --ink2:#9aa0a8; --line:#2a2e35; --brand:#3d8ee0; --head:#161b22; }}
  *{{box-sizing:border-box}}
  body{{margin:0;background:var(--bg);color:var(--ink);
    font-family:-apple-system,"Noto Sans SC","PingFang SC",system-ui,sans-serif;font-size:13px}}
  .bar{{background:var(--brand);color:#fff;padding:14px 16px;font-size:16px}}
  .wrap{{padding:14px}}
  .card{{border:1px solid var(--line);border-radius:6px;padding:12px;margin-bottom:12px}}
  .row{{margin:8px 0;color:var(--ink2)}}
  .val{{display:inline-block;min-width:150px;padding:5px 8px;border:1px solid var(--line);border-radius:4px;color:var(--ink)}}
  .btn{{display:inline-block;background:var(--brand);color:#fff;border:0;border-radius:4px;padding:6px 14px}}
  .tabs{{display:flex;gap:8px;margin:12px 0;color:var(--ink2)}}
  .tabs span{{padding:6px 12px;border:1px solid var(--line);border-radius:4px}}
  .tabs span.on{{background:#2f6fb0;color:#fff;border-color:#2f6fb0}}
  .title{{text-align:center;padding:10px 0 6px;font-size:19px;color:var(--ink)}}
  .legend{{display:flex;justify-content:space-between;font-size:11px;color:var(--ink2);padding:0 2px 8px}}
  .note{{color:#c22;font-style:italic}}
  table.kb{{width:100%;border-collapse:collapse;table-layout:fixed}}
  table.kb td{{border:1px solid var(--line);padding:4px 3px;vertical-align:top;
    font-size:10.5px;line-height:1.5;word-break:break-all}}
  table.kb tr:first-child td{{text-align:center;color:var(--ink2)}}
  table.kb td[colspan]{{text-align:left}}
  .foot{{margin:18px 0 40px;font-size:11px;color:var(--ink2);text-align:center;
    font-family:ui-monospace,Menlo,monospace}}
</style>
</head>
<body>
<div class="bar">个人课表查询</div>
<div class="wrap">
  <div class="card">
    <div class="row">*学年　<span class="val">2026-2027</span></div>
    <div class="row">*学期　<span class="val">1</span></div>
    <div class="row" style="text-align:right"><button class="btn">查询</button></div>
  </div>

  <div class="tabs"><span>输出PDF</span><span class="on">表格</span><span>列表</span></div>

  <div class="title">李郎迅的课表</div>
  <div class="legend">
    <span>★-理论 ☆-实验 〇-其他 ■-实践 ◆-上机</span>
    <span class="note">注：红色斜体为待筛选，蓝色为已选上</span>
  </div>

{__TABLE__}
  <div class="foot">本地样例 · 结构与正方教务系统「个人课表查询」一致</div>
</div>
<script>
  if (location.search.indexOf('dark=1') >= 0) document.body.classList.add('dark');
</script>
</body>
</html>
"""


def main() -> int:
    grid = json.loads(SRC.read_text(encoding="utf-8"))
    DST.write_text(TEMPLATE.replace("{__TABLE__}", build_table(grid)), encoding="utf-8")
    print(f"wrote {DST.relative_to(ROOT)} ({DST.stat().st_size} bytes)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
