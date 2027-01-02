"""Draws the background of the other clients (`PlysTheme.kt`, `style.css`) as a picture: a radial glow, then the brand mark as
a watermark in staggered rows. React Native has no radial gradient on Vega. From the repository root:

docker run --rm -v "$PWD/apps/vega:/app" -w /app python:3.13-slim sh -c "pip install -q numpy pillow && python scripts/background.py"
"""
import numpy as np
from PIL import Image

W, H = 1920, 1080
SURFACE_950 = np.array([0x10, 0x14, 0x1B], dtype=np.float64)
ACCENT_600 = np.array([0x3D, 0x94, 0xBA], dtype=np.float64)
GLOW, WATERMARK = 0.15, 0.02
CELL, MARK = 88, 44

y, x = np.mgrid[0:H, 0:W] + 0.5
glow = GLOW * (1 - np.hypot(x - W / 2, y - H / 2) / (np.hypot(W, H) / 2))[..., None]
picture = SURFACE_950 * (1 - glow) + ACCENT_600 * glow

tile = Image.new("L", (2 * CELL, 2 * CELL))
mark = Image.open("src/images/brand_mark.png").convert("RGBA").getchannel("A").resize((MARK, MARK), Image.Resampling.LANCZOS)
for start in (0, CELL):
    tile.paste(mark, (start + (CELL - MARK) // 2,) * 2)
rows, columns = -(-H // tile.height), -(-W // tile.width)
watermark = WATERMARK * np.tile(np.asarray(tile) / 255, (rows, columns))[:H, :W, None]
picture = picture * (1 - watermark) + 255 * watermark

# The glow spans a dozen dark levels over the whole screen, which shows as bands once rounded: each pixel takes one of its two
# nearest levels instead, through an 8x8 Bayer matrix.
bayer = np.zeros((1, 1))
for _ in range(3):
    bayer = np.block([[4 * bayer, 4 * bayer + 2], [4 * bayer + 3, 4 * bayer + 1]])
threshold = np.tile((bayer + 0.5) / 64, (H // 8, W // 8))[..., None]
Image.fromarray(np.floor(picture + threshold).astype(np.uint8), "RGB").save("src/images/background.png", optimize=True)
