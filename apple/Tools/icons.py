#!/usr/bin/env python3
"""画应用图标：一圈走到七成的环，和应用里的标志一样。Mac 的带边距和阴影，iPhone 的铺满，圆角由系统切。

    python3 apple/Tools/icons.py
"""
import json, math, pathlib
from PIL import Image, ImageChops, ImageDraw, ImageFilter

ROOT = pathlib.Path(__file__).parent.parent
K = 4  # 先画大再缩小，边缘才平滑


def squircle(size, n=5):
    """苹果那种连续圆角。"""
    mask = Image.new("L", (size, size), 0)
    half = size / 2
    points = []
    for i in range(1440):
        a = math.tau * i / 1440
        c, s = math.cos(a), math.sin(a)
        points.append((half + half * math.copysign(abs(c) ** (2 / n), c), half + half * math.copysign(abs(s) ** (2 / n), s)))
    ImageDraw.Draw(mask).polygon(points, fill=255)
    return mask


def ring(size, ink, faint):
    """圆环占底板的 56%，实的走 255 度，剩下的细一半、淡一些。"""
    layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    d = size * 0.56
    w = d * 0.17
    r = (d - w) / 2
    half = size / 2
    box = lambda rad: (half - rad, half - rad, half + rad, half + rad)
    thin = w * 0.5
    draw.arc(box(r + thin / 2), 0, 360, fill=ink + (faint,), width=round(thin))
    draw.arc(box(r + w / 2), -90, 165, fill=ink + (255,), width=round(w))
    for a in (-90, 165):
        x, y = half + r * math.cos(math.radians(a)), half + r * math.sin(math.radians(a))
        draw.ellipse((x - w / 2, y - w / 2, x + w / 2, y + w / 2), fill=ink + (255,))
    return layer


def plate(size, top, bottom):
    column = Image.new("RGB", (1, size))
    for y in range(size):
        t = y / (size - 1)
        column.putpixel((0, y), tuple(round(a + (b - a) * t) for a, b in zip(top, bottom)))
    return column.resize((size, size)).convert("RGBA")


def mac(px):
    size = 1024 * K // 2
    body = round(size * 824 / 1024)
    at = (size - body) // 2
    art = plate(body, (0x2B, 0x2E, 0x34), (0x12, 0x14, 0x17))
    art.alpha_composite(ring(body, (255, 255, 255), 64))
    shape = squircle(body)
    # 顶上一道细高光，深色桌面上也看得清边
    edge = ImageChops.subtract(shape, ImageChops.offset(shape.filter(ImageFilter.MinFilter(5)), 0, 0)).point(lambda v: v * 46 // 255)
    art.paste((255, 255, 255, 255), mask=edge)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    shade = Image.new("L", (size, size), 0)
    shade.paste(shape.point(lambda v: v * 90 // 255), (at, at + size * 10 // 1024))
    out.paste((0, 0, 0, 255), mask=shade.filter(ImageFilter.GaussianBlur(size * 10 / 1024)))
    top = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    top.paste(art, (at, at), shape)
    out.alpha_composite(top)
    return out.resize((px, px), Image.LANCZOS)


def phone(kind):
    size = 1024 * 2
    if kind == "light":
        art = plate(size, (0x2B, 0x2E, 0x34), (0x12, 0x14, 0x17))
        art.alpha_composite(ring(size, (255, 255, 255), 64))
        return art.convert("RGB").resize((1024, 1024), Image.LANCZOS)
    if kind == "dark":  # 底色由系统给
        return ring(size, (255, 255, 255), 64).resize((1024, 1024), Image.LANCZOS)
    art = Image.new("RGBA", (size, size), (0, 0, 0, 255))
    art.alpha_composite(ring(size, (255, 255, 255), 90))
    return art.convert("L").resize((1024, 1024), Image.LANCZOS)


def contents(folder, images):
    (folder / "Contents.json").write_text(json.dumps({"images": images, "info": {"author": "xcode", "version": 1}}, indent=2) + "\n")


icons = ROOT / "Mac/Assets.xcassets/AppIcon.appiconset"
images = []
for point in (16, 32, 128, 256, 512):
    for scale in (1, 2):
        px = point * scale
        mac(px).save(icons / f"{px}.png", optimize=True)
        images.append({"filename": f"{px}.png", "idiom": "mac", "scale": f"{scale}x", "size": f"{point}x{point}"})
contents(icons, images)

icons = ROOT / "Phone/Assets.xcassets/AppIcon.appiconset"
images = []
for kind in ("light", "dark", "tinted"):
    phone(kind).save(icons / f"{kind}.png", optimize=True)
    image = {"filename": f"{kind}.png", "idiom": "universal", "platform": "ios", "size": "1024x1024"}
    if kind != "light":
        image["appearances"] = [{"appearance": "luminosity", "value": kind}]
    images.append(image)
contents(icons, images)
