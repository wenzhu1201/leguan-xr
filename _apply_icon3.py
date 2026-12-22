# -*- coding: utf-8 -*-
"""用新图重做图标：锐化 + 收紧裁切，小尺寸更清楚"""
from PIL import Image, ImageFilter, ImageEnhance
import os, sys

TMP = os.environ["TEMP"]
SRC = os.path.join(TMP, "lepu_icon2_src.png")
PC = r"D:\soft\AI_soft\乐铺 软件\乐铺PC-电脑版"
SHOW = os.path.join(PC, "展示图")
RES = r"C:\Users\Administrator\DoubaoWork\chats\2026-12-15\new-chat-3\ItemShop\app\src\main\res"

im = Image.open(SRC).convert("RGB")
im = ImageEnhance.Contrast(im).enhance(1.10)
im = ImageEnhance.Color(im).enhance(1.08)

def make_icon(size):
    zoom = 1.0
    if size <= 32:
        zoom = 1.55
    elif size <= 64:
        zoom = 1.35
    elif size <= 128:
        zoom = 1.16
    elif size <= 256:
        zoom = 1.05
    w, h = im.size
    cw, ch = int(w / zoom), int(h / zoom)
    left = (w - cw) // 2
    top = int((h - ch) * 0.42)
    out = im.crop((left, top, left + cw, top + ch)).resize((size, size), Image.LANCZOS)
    # 小尺寸额外锐化
    r = 1.1 if size >= 128 else 1.6
    pct = 130 if size >= 128 else 190
    return out.filter(ImageFilter.UnsharpMask(radius=r, percent=pct, threshold=2))

icon1024 = make_icon(1024)
icon1024.save(os.path.join(PC, "logo.png"))
icon1024.save(os.path.join(PC, "web", "logo.png"))
icon1024.save(os.path.join(SHOW, "乐铺XR-图标-1024.png"))
make_icon(512).save(os.path.join(SHOW, "乐铺XR-图标-512.png"))
Image.open(SRC).save(os.path.join(SHOW, "乐铺XR-图标-原图1536.png"))

sizes = [16, 24, 32, 48, 64, 128, 256]
make_icon(256).save(os.path.join(PC, "logo.ico"), format="ICO", sizes=[(s, s) for s in sizes])
print("ico", os.path.getsize(os.path.join(PC, "logo.ico")))

for t in [
    os.path.join(RES, "mipmap-xxxhdpi", "ic_spatial_launcher.png"),
    os.path.join(RES, "drawable", "ic_launcher_foreground.png"),
    os.path.join(RES, "drawable", "icon_3d_layer_0.png"),
    os.path.join(RES, "drawable", "icon_3d_layer_1.png"),
    os.path.join(RES, "drawable", "icon_3d_sdf_0.png"),
    os.path.join(RES, "drawable", "icon_3d_sdf_1.png"),
]:
    if os.path.exists(t):
        icon1024.save(t)
print("res ok")

cv = Image.new("RGB", (760, 300), (14, 20, 32))
x = 30
for s in (256, 128, 64, 48, 32):
    cv.paste(make_icon(s), (x, (300 - s) // 2))
    x += s + 34
cv.save(os.path.join(SHOW, "乐铺XR-图标-尺寸预览.png"))
print("preview ok")
