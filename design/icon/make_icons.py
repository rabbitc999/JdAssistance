"""把生成图处理成自适应图标资源（v2：完整场景 + 纯色底）。

生成模型返回的是 RGB 图（没有真透明），所以这里按 "很亮 + 低饱和" 判定背景，
从四边 flood fill 只吃掉连通到边缘的区域；被深色描边包住的内部白色
（兔子肚子、桌面、马克杯）不会受影响。右下角的水印不在主体范围内，直接清空。
"""

import os
import sys
from collections import deque

from PIL import Image

RES = "../../app/src/main/res"
BG = (234, 245, 252, 255)  # #EAF5FC，和 MetroAndroid 的背景色一致
DENSITIES = {"mdpi": 108, "hdpi": 162, "xhdpi": 216, "xxhdpi": 324, "xxxhdpi": 432}
CONTENT_RATIO = 0.64  # 自适应图标可见圆只有画布 72/108，按这个反算才不会裁到耳朵

# 水印区域（原图坐标），整块清空
WATERMARK_BOX = (860, 915, 1024, 1024)


def sample_bg(im: Image.Image):
    """从四角各取一小块求平均，作为纯色底色的基准。"""
    px = im.load()
    w, h = im.size
    acc = [0, 0, 0]
    n = 0
    for cx, cy in ((0, 0), (w - 24, 0), (0, h - 24), (w - 24, h - 24)):
        for x in range(max(0, cx), min(w, cx + 24)):
            for y in range(max(0, cy), min(h, cy + 24)):
                r, g, b = px[x, y][:3]
                acc[0] += r
                acc[1] += g
                acc[2] += b
                n += 1
    return tuple(v // n for v in acc)


def key_out_background(im: Image.Image) -> Image.Image:
    im = im.convert("RGBA")
    w, h = im.size
    px = im.load()
    base = sample_bg(im)
    print("bg sample:", base)

    def is_bg(p):
        r, g, b, _ = p
        return ((r - base[0]) ** 2 + (g - base[1]) ** 2 + (b - base[2]) ** 2) ** 0.5 <= 34

    seen = bytearray(w * h)
    q = deque()
    for x in range(w):
        for y in (0, h - 1):
            if is_bg(px[x, y]) and not seen[y * w + x]:
                seen[y * w + x] = 1
                q.append((x, y))
    for y in range(h):
        for x in (0, w - 1):
            if is_bg(px[x, y]) and not seen[y * w + x]:
                seen[y * w + x] = 1
                q.append((x, y))

    while q:
        x, y = q.popleft()
        for nx, ny in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
            if 0 <= nx < w and 0 <= ny < h:
                i = ny * w + nx
                if not seen[i] and is_bg(px[nx, ny]):
                    seen[i] = 1
                    q.append((nx, ny))

    out = im.copy()
    opx = out.load()
    for y in range(h):
        row = y * w
        for x in range(w):
            if seen[row + x]:
                opx[x, y] = (0, 0, 0, 0)
    x0, y0, x1, y1 = WATERMARK_BOX
    for y in range(y0, y1):
        for x in range(x0, x1):
            opx[x, y] = (0, 0, 0, 0)
    return out


def fit_square(im: Image.Image, size: int, ratio: float) -> Image.Image:
    bbox = im.getbbox()
    if bbox:
        im = im.crop(bbox)
    w, h = im.size
    target = int(round(size * ratio))
    scale = min(target / w, target / h)
    nw, nh = max(1, int(round(w * scale))), max(1, int(round(h * scale)))
    im = im.resize((nw, nh), Image.LANCZOS)
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    canvas.paste(im, ((size - nw) // 2, (size - nh) // 2), im)
    return canvas


def main() -> None:
    src = sys.argv[1]
    art = key_out_background(Image.open(src))
    art.save("foreground_master.png")
    print("master bbox:", art.getbbox())

    for name, size in DENSITIES.items():
        d = os.path.join(RES, f"mipmap-{name}")
        os.makedirs(d, exist_ok=True)
        fitted = fit_square(art, size, CONTENT_RATIO)
        fitted.save(os.path.join(d, "ic_launcher_foreground.png"))
        for tag, color in (("brand", BG), ("white", (255, 255, 255, 255))):
            canvas = Image.new("RGBA", (size, size), color)
            canvas.alpha_composite(fitted)
            canvas.save(os.path.join("preview", f"{size}_{tag}.png"))
    print("done")


if __name__ == "__main__":
    os.makedirs("preview", exist_ok=True)
    main()
