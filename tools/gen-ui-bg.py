#!/usr/bin/env python3
"""Generate the CS2/COD-style tactical background for the HHFPS main menu."""
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

W, H = 1920, 1080
rng = np.random.default_rng(7)

# ---- vertical gradient base (deep blue-black) ----
top = np.array([18, 23, 33], dtype=float)
mid = np.array([26, 33, 45], dtype=float)
bot = np.array([34, 43, 57], dtype=float)
y = np.linspace(0, 1, H)[:, None, None]
grad = np.where(y < 0.55, top + (mid - top) * (y / 0.55), mid + (bot - mid) * ((y - 0.55) / 0.45))
img = np.tile(grad, (1, W, 1))

# ---- subtle diagonal light panels (top-right) ----
panels = Image.new("RGBA", (W, H), (0, 0, 0, 0))
pd = ImageDraw.Draw(panels)
for i, (x0, a) in enumerate([(1250, 44), (1420, 34), (1600, 26), (1760, 18)]):
    pd.polygon([(x0, 0), (x0 + 260, 0), (x0 - 240, H), (x0 - 500, H)], fill=(255, 122, 26, a))
img = np.asarray(Image.fromarray(np.clip(img, 0, 255).astype(np.uint8)).convert("RGBA"), dtype=float)
img = img * (1 - 0.0)  # keep
base = Image.fromarray(np.clip(img, 0, 255).astype(np.uint8)).convert("RGBA")
base = Image.alpha_composite(base, panels)

# ---- horizon glow (warm tactical light) ----
horizon_glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
hg = ImageDraw.Draw(horizon_glow)
for i in range(120):
    a = int(38 * (1 - i / 120))
    hg.line([(0, 640 - i), (W, 640 - i)], fill=(255, 140, 60, a), width=1)
    hg.line([(0, 640 + i), (W, 640 + i)], fill=(255, 140, 60, a), width=1)
horizon_glow = horizon_glow.filter(ImageFilter.GaussianBlur(6))
base = Image.alpha_composite(base, horizon_glow)

# ---- perspective floor grid ----
floor = Image.new("RGBA", (W, H), (0, 0, 0, 0))
fd = ImageDraw.Draw(floor)
horizon = 640
van_x, van_y = W // 2, horizon
for i in range(-24, 25):
    x_at_bottom = van_x + i * 190
    fd.line([(van_x, van_y), (x_at_bottom, H + 60)], fill=(120, 160, 200, 34), width=2)
for k in range(1, 16):
    t = k / 15
    yy = int(horizon + (H - horizon) * (t ** 1.7))
    a = int(14 + 46 * t)
    fd.line([(0, yy), (W, yy)], fill=(120, 160, 200, a), width=2)
base = Image.alpha_composite(base, floor)

# ---- orange accent glow lines (left edge + bottom) ----
glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
gd = ImageDraw.Draw(glow)
gd.line([(34, 0), (34, H)], fill=(255, 122, 26, 220), width=3)
gd.line([(0, H - 6), (W, H - 6)], fill=(255, 122, 26, 90), width=2)
gd.rectangle([(0, 0), (W, 3)], fill=(255, 122, 26, 200))
glow = glow.filter(ImageFilter.GaussianBlur(2))
base = Image.alpha_composite(base, glow)
glow2 = Image.new("RGBA", (W, H), (0, 0, 0, 0))
gd = ImageDraw.Draw(glow2)
gd.line([(34, 0), (34, H)], fill=(255, 140, 60, 70), width=18)
glow2 = glow2.filter(ImageFilter.GaussianBlur(14))
base = Image.alpha_composite(base, glow2)

# ---- left-side readability wash ----
wash = Image.new("RGBA", (W, H), (0, 0, 0, 0))
wd = ImageDraw.Draw(wash)
for x in range(0, 760, 2):
    a = int(120 * (1 - x / 760) ** 2)
    wd.line([(x, 0), (x, H)], fill=(4, 6, 10, a))
base = Image.alpha_composite(base, wash)

# ---- vignette ----
yy, xx = np.mgrid[0:H, 0:W]
d = np.sqrt(((xx - W / 2) / (W / 2)) ** 2 + ((yy - H / 2) / (H / 2)) ** 2)
vign = np.clip(1 - (d - 0.6) * 0.85, 0.45, 1)[..., None]
arr = np.asarray(base, dtype=float)
arr[..., :3] *= vign
base = Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8))

# ---- faint speckles ----
sp = Image.new("RGBA", (W, H), (0, 0, 0, 0))
sd = ImageDraw.Draw(sp)
for _ in range(420):
    x, y = rng.integers(0, W), rng.integers(0, H)
    r = int(rng.integers(1, 3))
    a = int(rng.integers(6, 26))
    sd.ellipse([(x, y), (x + r, y + r)], fill=(180, 200, 220, a))
base = Image.alpha_composite(base, sp)

# ---- save ----
out = "src/main/resources/assets/hhfps/textures/gui/menu_bg.png"
base.convert("RGB").save(out, optimize=True)
print("saved", out, base.size)
