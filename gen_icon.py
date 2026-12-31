#!/usr/bin/env python3
"""生成应用图标：紫色渐变底 + 白色大写 M + 右上角加号（MaimaiHelper Plus）。

字形使用 Poppins ExtraBold（SIL OFL 1.1，见 tools/OFL-Poppins.txt），
比几何线段更饱满、圆润。

输出：
  app/res/mipmap-*/ic_launcher.png                  各密度位图（API < 26）
  app/res/drawable-nodpi/ic_launcher_foreground.png 自适应图标前景（108dp 视口）
  app/res/drawable/ic_launcher_bg.xml               自适应图标背景渐变
  app/res/mipmap-anydpi-v26/ic_launcher.xml         自适应图标
"""
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(ROOT, "app", "res")
FONT_PATH = os.path.join(ROOT, "tools", "Poppins-ExtraBold.ttf")

# 以 108 为设计视口，所有坐标都按这个尺度写，位图与自适应前景共用同一套几何
VIEW = 108.0
M_SIZE = 37.0
M_CENTER = (45.5, 61.0)
PLUS_SIZE = 22.0
PLUS_CENTER = (73.5, 34.5)

TOP = (139, 110, 241)
BOTTOM = (78, 52, 178)
GLOW = (255, 255, 255, 38)


def _text_layer(size, text, font_size, center, fill=(255, 255, 255, 255)):
    """把字形画到透明图层，按实际笔迹居中。"""
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    font = ImageFont.truetype(FONT_PATH, int(round(font_size * size / VIEW)))
    bbox = draw.textbbox((0, 0), text, font=font)
    x = center[0] * size / VIEW - (bbox[0] + bbox[2]) / 2.0
    y = center[1] * size / VIEW - (bbox[1] + bbox[3]) / 2.0
    draw.text((x, y), text, font=font, fill=fill)
    return layer


def _glyphs(size, with_shadow=True):
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    if with_shadow:
        shadow = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        shadow.alpha_composite(_text_layer(size, "M", M_SIZE,
                                           (M_CENTER[0], M_CENTER[1] + 2)))
        shadow.alpha_composite(_text_layer(size, "+", PLUS_SIZE,
                                           (PLUS_CENTER[0], PLUS_CENTER[1] + 2)))
        alpha = shadow.split()[3].point(lambda a: int(a * 0.35))
        shadow.putalpha(alpha)
        layer.alpha_composite(shadow.filter(
            ImageFilter.GaussianBlur(max(1, int(size * 0.012)))))
    layer.alpha_composite(_text_layer(size, "M", M_SIZE, M_CENTER))
    layer.alpha_composite(_text_layer(size, "+", PLUS_SIZE, PLUS_CENTER))
    return layer


def _background(size):
    # 对角渐变：左上偏亮紫，右下偏深紫
    small = Image.new("RGB", (2, 2))
    small.putpixel((0, 0), TOP)
    small.putpixel((1, 0), tuple(int(TOP[i] + (BOTTOM[i] - TOP[i]) * 0.45) for i in range(3)))
    small.putpixel((0, 1), tuple(int(TOP[i] + (BOTTOM[i] - TOP[i]) * 0.55) for i in range(3)))
    small.putpixel((1, 1), BOTTOM)
    grad = small.resize((size, size), Image.BICUBIC)

    # 左上角柔光，避免整块纯渐变显得平
    glow = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(glow)
    r = int(size * 0.62)
    d.ellipse([-r // 2, -r // 2, r, r], fill=GLOW)
    glow = glow.filter(ImageFilter.GaussianBlur(int(size * 0.10)))
    grad = grad.convert("RGBA")
    grad.alpha_composite(glow)
    return grad.convert("RGB")


def render_legacy(size):
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, size - 1, size - 1], radius=int(size * 0.232), fill=255)
    img.paste(_background(size), (0, 0), mask)
    img.alpha_composite(_glyphs(size))
    return img


def render_foreground(size):
    # 自适应图标：只有字形，背景由 ic_launcher_bg 提供
    return _glyphs(size, with_shadow=False)


def write_pngs():
    base = render_legacy(768)
    for folder, px in [
        ("mipmap-mdpi", 48),
        ("mipmap-hdpi", 72),
        ("mipmap-xhdpi", 96),
        ("mipmap-xxhdpi", 144),
        ("mipmap-xxxhdpi", 192),
    ]:
        out = os.path.join(RES, folder, "ic_launcher.png")
        os.makedirs(os.path.dirname(out), exist_ok=True)
        base.resize((px, px), Image.LANCZOS).save(out)

    fg_dir = os.path.join(RES, "drawable-nodpi")
    os.makedirs(fg_dir, exist_ok=True)
    render_foreground(432).save(os.path.join(fg_dir, "ic_launcher_foreground.png"))

    legacy = os.path.join(RES, "drawable", "ic_launcher_foreground.xml")
    if os.path.exists(legacy):
        os.remove(legacy)


def write_drawables():
    bg = """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android"
    android:shape="rectangle">
    <gradient
        android:angle="315"
        android:endColor="#FF4E34B2"
        android:startColor="#FF8B6EF1" />
</shape>
"""
    open(os.path.join(RES, "drawable", "ic_launcher_bg.xml"), "w",
         encoding="utf-8").write(bg)

    adaptive = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_bg" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
"""
    out = os.path.join(RES, "mipmap-anydpi-v26", "ic_launcher.xml")
    os.makedirs(os.path.dirname(out), exist_ok=True)
    open(out, "w", encoding="utf-8").write(adaptive)


if __name__ == "__main__":
    write_pngs()
    write_drawables()
    print("图标已生成")
