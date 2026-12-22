# -*- coding: utf-8 -*-
"""重做图标：不加深色边框，直接满图缩；小尺寸自动缩景裁紧"""
from PIL import Image
import os

TMP = os.environ["TEMP"]
RAW = os.path.join(TMP, "lepu_icon_src.png")
PC = r"D:\soft\AI_soft\乐铺 软件\乐铺PC-电脑版"
SHOW = os.path.join(PC, "展示图")
RES = r"C:\Users\Administrator\DoubaoWork\chats\2026-12-15\new-chat-3\ItemShop\app\src\main\res"

im = Image.open(RAW).convert("RGB")

def make_icon(size):
    # 小尺寸把画面往里收一点，主体更清楚
    zoom = 1.0
    if size <= 32:
        zoom = 1.30
    elif size <= 64:
        zoom = 1.18
    elif size <= 128:
        zoom = 1.06
    w, h = im.size
    cw, ch = int(w / zoom), int(h / zoom)
    box = ((w - cw) // 2, int((h - ch) * 0.46), (w - cw) // 2 + cw, int((h - ch) * 0.46) + ch)
    return im.crop(box).resize((size, size), Image.LANCZOS)

icon1024 = make_icon(1024)
icon1024.save(os.path.join(PC, "logo.png"))
icon1024.save(os.path.join(PC, "web", "logo.png"))
icon1024.save(os.path.join(SHOW, "乐铺XR-图标-1024.png"))
make_icon(512).save(os.path.join(SHOW, "乐铺XR-图标-512.png"))
print("show ok")

sizes = [16, 24, 32, 48, 64, 128, 256]
base = make_icon(256)
frames = [] 
for s in sizes:
    frames.append((make_icon(s), s))
frames[-1][0].save(os.path.join(PC, "logo.ico"), format="ICO", sizes=[(s, s) for s in sizes])
print("ico", os.path.getsize(os.path.join(PC, "logo.ico")))

targets = [
    os.path.join(RES, "mipmap-xxxhdpi", "ic_spatial_launcher.png"),
    os.path.join(RES, "drawable", "ic_launcher_foreground.png"),
    os.path.join(RES, "drawable", "icon_3d_layer_0.png"),
    os.path.join(RES, "drawable", "icon_3d_layer_1.png"),
    os.path.join(RES, "drawable", "icon_3d_sdf_0.png"),
    os.path.join(RES, "drawable", "icon_3d_sdf_1.png"),
]
for t in targets:
    if os.path.exists(t):
        icon1024.save(t)
print("res ok")

# 尺寸预览条
cv = Image.new("RGB", (760, 300), (18, 30, 46))
x = 30
for s in (256, 128, 64, 48, 32):
    cv.paste(make_icon(s), (x, (300 - s) // 2))
    x += s + 34
cv.save(os.path.join(SHOW, "乐铺XR-图标-尺寸预览.png"))
print("preview ok")
