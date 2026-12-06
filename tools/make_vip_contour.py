#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""生成「订阅卡」背景：近黑底 + 金色等高线条纹（参考 user 给的截图）。

纯 numpy + PIL，不依赖 scipy / matplotlib。
做法：先造一个光滑标量场（径向距离 + 低频噪声扭曲），再沿等值线按像素等宽描线。
每根等高线的亮度随机（多数暗铜、少数亮金），再叠一层模糊做辉光。

用法：
    python tools/make_vip_contour.py            # 覆盖写入 res/drawable-xxhdpi/vip_contour.png
    python tools/make_vip_contour.py --preview  # 额外输出 build/vip-contour-preview.png
"""
import os
import sys

import numpy as np
from PIL import Image

RES = r"C:\Users\DELL\AndroidStudioProjects\applicationOneApp\app\src\main\res"
BUILD = r"C:\Users\DELL\AndroidStudioProjects\applicationOneApp\build"
OUT_DIR = os.path.join(RES, "drawable-xxhdpi")
OUT = os.path.join(OUT_DIR, "vip_contour.webp")

# 卡片在 392dp 基准下约 352×158 dp，宽高比 ≈ 2.23；直接按 2.23 生成，避免拉伸变形
W, H = 1400, 628
SS = 2                      # 超采样倍数（抗锯齿）
DELTA = 0.0128              # 等高线间距（场单位）
HALFW = 1.55                # 线半宽（超采样像素）
SEED = 20261113

BG = (18, 17, 16)           # 近黑，略带暖调（对齐参考图的 #141414 底）
GOLD = (248, 198, 146)      # 亮金
COPPER = (128, 88, 54)      # 暗铜
TILT = -0.32                # 整体倾斜（弧度），让线条斜着扫过去


def smooth_noise(h, w, cells, rng):
    """低频噪声：小网格随机数 -> 双三次放大，值域归一到 0..1。"""
    small = rng.random((cells, max(2, int(cells * w / h)))).astype(np.float32)
    img = Image.fromarray((small * 255).astype(np.uint8))
    img = img.resize((w, h), Image.BICUBIC)
    a = np.asarray(img, dtype=np.float32) / 255.0
    a -= a.min()
    a /= max(a.max(), 1e-6)
    return a


def box_blur(a, r):
    """积分图实现的方框模糊，可重复几次近似高斯。"""
    for _ in range(3):
        c = np.cumsum(np.cumsum(a, axis=0), axis=1)
        c = np.pad(c, ((1, 0), (1, 0)))
        h, w = a.shape
        ys = np.arange(h)
        y0 = np.clip(ys - r, 0, h)
        y1 = np.clip(ys + r + 1, 0, h)
        xs = np.arange(w)
        x0 = np.clip(xs - r, 0, w)
        x1 = np.clip(xs + r + 1, 0, w)
        s = (c[np.ix_(y1, x1)] - c[np.ix_(y0, x1)] - c[np.ix_(y1, x0)] + c[np.ix_(y0, x0)])
        area = ((y1 - y0)[:, None] * (x1 - x0)[None, :]).astype(np.float32)
        a = s / np.maximum(area, 1)
    return a


def main():
    rng = np.random.default_rng(SEED)
    w, h = W * SS, H * SS

    # ---- 标量场：以画外左上角为中心的径向距离 + 噪声扭曲
    ys, xs = np.mgrid[0:h, 0:w].astype(np.float32)
    nx = xs / h
    ny = ys / h
    # 先在旋转后的坐标系里算距离，线条就会斜着走
    ca, sa = np.cos(TILT), np.sin(TILT)
    rx = nx * ca - ny * sa
    ry = nx * sa + ny * ca
    cx, cy = -0.26, -0.30          # 圆心在画外左上，等高线就是从左上扇形扫出去
    r = np.sqrt((rx - cx) ** 2 + (ry - cy) ** 2)

    warp = smooth_noise(h, w, 5, rng) - 0.5
    warp2 = smooth_noise(h, w, 13, rng) - 0.5
    field = r * 1.0 + warp * 0.150 + warp2 * 0.042

    # 两处「洼地」：等值线绕过去会收成闭合的同心环，画面才不只是一味平行扫过去
    for bx, by, amp, sg in ((0.06, 1.12, 0.30, 0.26), (0.62, 1.55, 0.22, 0.20)):
        field -= amp * np.exp(-(((nx - bx) ** 2 + (ny - by) ** 2) / (2 * sg * sg)))

    del warp, warp2, r, rx, ry, nx, ny, xs, ys

    # ---- 等值线按「像素等宽」描出来：|t - round(t)| * delta / |∇f|
    gx, gy = np.gradient(field)
    grad = np.sqrt(gx * gx + gy * gy).astype(np.float32)
    del gx, gy
    grad = np.maximum(grad, 1e-7)

    f0 = float(field.min()) + DELTA * 0.5
    t = (field - f0) / DELTA
    n = np.rint(t)
    dist_px = np.abs(t - n) * DELTA / grad
    del t, grad, field

    prof = np.clip(1.0 - dist_px / HALFW, 0.0, 1.0).astype(np.float32)
    prof = prof * prof * (3.0 - 2.0 * prof)          # smoothstep，边缘更干净

    # ---- 每根线的亮度：多数暗、少数亮；再叠一层慢变的空间调制
    i0 = int(n.min())
    nidx = (n - i0).astype(np.int32)
    ndel = int(nidx.max()) + 1
    per_line = (rng.random(ndel) ** 2.4) * 1.35      # 幂次越大亮线越少
    bright = per_line[nidx].astype(np.float32)
    del n, nidx

    spatial = 0.42 + 0.95 * smooth_noise(h, w, 4, rng)
    core = prof * bright * spatial
    del prof, bright, spatial

    # ---- 辉光
    glow = box_blur(core, max(2, int(3.4 * SS))) * 0.55
    core = np.clip(core + glow, 0.0, 1.6)

    # ---- 合成
    col = np.empty((h, w, 3), dtype=np.float32)
    for i in range(3):
        dim = COPPER[i] / 255.0
        lit = GOLD[i] / 255.0
        col[..., i] = BG[i] / 255.0 + core * (dim + (lit - dim) * np.clip(core, 0, 1))

    out = Image.fromarray((np.clip(col, 0, 1) * 255).astype(np.uint8), "RGB")
    out = out.resize((W, H), Image.LANCZOS)

    os.makedirs(OUT_DIR, exist_ok=True)
    out.save(OUT, "WEBP", quality=92, method=6)
    print("wrote", OUT, out.size, f"{os.path.getsize(OUT)/1024:.0f} KB")

    if "--preview" in sys.argv:
        os.makedirs(BUILD, exist_ok=True)
        p = os.path.join(BUILD, "vip-contour-preview.png")
        out.save(p)
        print("preview", p)


if __name__ == "__main__":
    main()
