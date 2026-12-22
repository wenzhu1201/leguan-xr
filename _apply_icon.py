# -*- coding: utf-8 -*-
"""把选定的「圆台+人偶」图做成整套图标：1024/512 源图、七档 ico、头显 6 个资源"""
from PIL import Image
import os, shutil

TMP = os.environ["TEMP"]
SRC_URL = "https://aka.doubaocdn.com/s/bnSqR73nV0"
RAW = os.path.join(TMP, "lepu_icon_src.png")

PC = r"D:\soft\AI_soft\乐铺 软件\乐铺PC-电脑版"
SHOW = os.path.join(PC, "展示图")
RES = r"C:\Users\Administrator\DoubaoWork\chats\2026-12-15\new-chat-3\ItemShop\app\src\main\res"

os.makedirs(SHOW, exist_ok=True)

im = Image.open(RAW).convert("RGB")
print("源图", im.size)

# 角落取色当填充底（深蓝），四周留 4% 余量，防止圆形裁切切到主体
px = im.load()
corners = [px[8, 8], px[im.size[0] - 9, 8], px[8, im.size[1] - 9], px[im.size[0] - 9, im.size[1] - 9]]
bg = tuple(sum(c[i] for c in corners) // 4 for i in range(3))
print("底色", bg)

def make_icon(size, inset=0.96):
    inner = int(size * inset)
    canvas = Image.new("RGB", (size, size), bg)
    canvas.paste(im.resize((inner, inner), Image.LANCZOS), ((size - inner) // 2, (size - inner) // 2))
    return canvas

icon1024 = make_icon(1024)
icon1024.save(os.path.join(PC, "logo.png"))
icon1024.save(os.path.join(PC, "web", "logo.png"))
icon1024.save(os.path.join(SHOW, "乐铺XR-图标-1024.png"))
make_icon(512).save(os.path.join(SHOW, "乐铺XR-图标-512.png"))
im.save(os.path.join(SHOW, "乐铺XR-图标-原图1536.png"))
print("展示图已存", SHOW)

# ico 七档
sizes = [16, 24, 32, 48, 64, 128, 256]
frames = [make_icon(s, inset=0.94 if s < 64 else 0.96) for s in sizes]
frames[-1].save(os.path.join(PC, "logo.ico"), format="ICO", sizes=[(s, s) for s in sizes])
print("ico ok", os.path.getsize(os.path.join(PC, "logo.ico")), "bytes")

# 头显资源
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
        make_icon(1024).save(t)
        print("替换", os.path.basename(t))
print("done")
