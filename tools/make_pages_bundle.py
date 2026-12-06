#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""把 design/intro.html 打成可发布到 GitHub Pages 的自包含目录。

design/ 里的页面靠 `../screenshots/` 引用截图、靠 `../app/src/main/res/` 引用 Logo，
放到 Pages 根目录这些相对路径就断了。这个脚本干三件事：

1. 重写引用（截图 → shots/*.webp，Logo → logo.png）
2. 截图按 620px 宽重采样、转 webp（原图 1240×2772，一张 300KB~1MB，5 张太重）
3. 补 `.nojekyll`，避免 Pages 走 Jekyll 处理

用法：
    python tools/make_pages_bundle.py            # 输出到 build/pages/
    python tools/make_pages_bundle.py --out DIR  # 指定输出目录
"""
import os
import shutil
import sys

from PIL import Image

ROOT = r"C:\Users\DELL\AndroidStudioProjects\applicationOneApp"
SRC_HTML = os.path.join(ROOT, "design", "intro.html")
SHOT_DIR = os.path.join(ROOT, "screenshots")
LOGO = os.path.join(ROOT, "app", "src", "main", "res", "drawable-xxhdpi", "ic_logo_mark.png")

# 页面里的原路径 -> 发布包里的相对路径
SHOTS = {
    "../screenshots/20-home-26w49a.png": "shots/home.webp",
    "../screenshots/19-timetable-26w49a.png": "shots/timetable.webp",
    "../screenshots/23-campus-26w49a.png": "shots/campus.webp",
    "../screenshots/21-circles-26w49a.png": "shots/circles.webp",
    "../screenshots/22-me-26w49a.png": "shots/me.webp",
}
LOGO_FROM = "../app/src/main/res/drawable-xxhdpi/ic_logo_mark.png"
LOGO_TO = "logo.png"

SHOT_W = 620      # 页面里卡片宽 148px，手机上 2~3 倍屏，620 足够
WEBP_Q = 88


def out_dir(argv):
    if "--out" in argv:
        return argv[argv.index("--out") + 1]
    return os.path.join(ROOT, "build", "pages")


def main():
    out = out_dir(sys.argv[1:])
    if os.path.isdir(out):
        shutil.rmtree(out)
    os.makedirs(os.path.join(out, "shots"), exist_ok=True)

    with open(SRC_HTML, "r", encoding="utf-8") as f:
        html = f.read()

    for src, dst in SHOTS.items():
        path = os.path.join(ROOT, src.replace("../", ""))
        im = Image.open(path).convert("RGB")
        w, h = im.size
        im = im.resize((SHOT_W, round(h * SHOT_W / w)), Image.LANCZOS)
        target = os.path.join(out, dst.replace("/", os.sep))
        im.save(target, "WEBP", quality=WEBP_Q, method=6)
        html = html.replace(src, dst)
        print(f"  {dst:24s} {im.size[0]}x{im.size[1]}  {os.path.getsize(target)/1024:.0f} KB")

    html = html.replace(LOGO_FROM, LOGO_TO)
    shutil.copyfile(LOGO, os.path.join(out, LOGO_TO))
    print(f"  {LOGO_TO:24s} {os.path.getsize(os.path.join(out, LOGO_TO))/1024:.0f} KB")

    left = [s for s in SHOTS if s in html] + ([LOGO_FROM] if LOGO_FROM in html else [])
    if left:
        raise SystemExit("还有没替换掉的引用：" + ", ".join(left))

    with open(os.path.join(out, "index.html"), "w", encoding="utf-8", newline="\n") as f:
        f.write(html)
    open(os.path.join(out, ".nojekyll"), "w").close()

    total = 0
    for base, _, files in os.walk(out):
        for fn in files:
            total += os.path.getsize(os.path.join(base, fn))
    print(f"\n{out}  共 {total/1024:.0f} KB")


if __name__ == "__main__":
    main()
