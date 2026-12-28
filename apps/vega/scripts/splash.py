"""Draws the intro of the Android TV app (`SplashScreen.kt`) as a picture, which Vega shows while the app starts.

It also writes the archive that the system reads: one frame, repeated. From the repository root:

docker run --rm -v "$PWD/apps:/apps" -w /apps/vega python:3.13-slim sh -c "pip install -q numpy pillow && python scripts/splash.py"
"""
import io
import zipfile

import numpy as np
from PIL import Image, ImageDraw, ImageFont

W, H, DP = 1920, 1080, 2
RES = "../android-tv/app/src/main/res/drawable-nodpi/"
y, x = np.mgrid[0:H, 0:W].astype(np.float64) + 0.5
canvas = np.zeros((H, W, 3))


def ramp(t, stops):
    """Colour and opacity at `t`, between stops of (position, 0xRRGGBB, alpha), mixed premultiplied like Compose does."""
    places = [stop[0] for stop in stops]
    alpha = np.interp(t, places, [stop[2] for stop in stops])
    channels = [np.interp(t, places, [(stop[1] >> shift & 255) * stop[2] for stop in stops]) for shift in (16, 8, 0)]
    return np.stack(channels, -1), alpha[..., None]


def paint(layer, mask=1.0):
    global canvas
    colour, alpha = layer
    mask = np.asarray(mask)[..., None] if np.ndim(mask) else mask
    canvas = colour * mask + canvas * (1 - alpha * mask)


def paste(image, left, top, fade=1.0):
    pixels = np.asarray(image.convert("RGBA"), dtype=np.float64)
    alpha = pixels[..., 3:] / 255 * fade
    box = np.s_[top : top + image.height, left : left + image.width]
    canvas[box] = pixels[..., :3] * alpha + canvas[box] * (1 - alpha)


def load(name):
    return Image.open(RES + name).convert("RGBA")


def curve(points):
    p = np.array(points) * (W, H)
    t = np.linspace(0, 1, 2000)[:, None]
    return (1 - t) ** 3 * p[0] + 3 * (1 - t) ** 2 * t * p[1] + 3 * (1 - t) * t**2 * p[2] + t**3 * p[3]


paint(ramp(y / H, [(0, 0x071A2C, 1), (0.5, 0x0B2A47, 1), (1, 0x06182A, 1)]))
paint(ramp(np.hypot(x - W / 2, y - H / 2) / 1500, [(0, 0x1B5A83, 0.72), (0.5, 0x0B2A47, 0.18), (1, 0, 0)]))
paint(ramp(y / (250 * DP), [(0, 0x1474A8, 0.12), (1, 0x1474A8, 0)]))

# The wave, at the top: Android draws it upside down.
glow = load("splash_wave_glow.png").resize((W, round(H * 0.32)), Image.LANCZOS)
fade = np.interp(np.arange(W) / W, [0, 0.5, 1], [0.08, 1, 0.08])[None, :, None]
paste(glow.transpose(Image.FLIP_TOP_BOTTOM), 0, 0, fade)
below = H - y
paint(
    ramp(
        np.hypot(x - W * 0.52, below - H * 0.98) / (W * 0.38),
        [(0, 0x159FE6, 0.38), (0.5, 0x0B578E, 0.14), (1, 0, 0)],
    )
)
points = np.concatenate(
    [
        curve([(0, 0.88), (0.22, 0.90), (0.35, 0.98), (0.62, 0.98)]),
        curve([(0.62, 0.98), (0.78, 0.98), (0.89, 0.95), (1, 0.94)]),
    ]
)
wave = np.interp(x[0], points[:, 0], points[:, 1])[None, :]
paint(ramp((below / H - 0.88) / 0.12, [(0, 0x0C4F80, 0.28), (1, 0x031426, 0.38)]), np.clip(below - wave + 0.5, 0, 1))
stroke = np.clip(1.5 * DP / 2 + 0.5 - np.abs(below - wave), 0, 1)
paint(ramp(x / W, [(0, 0x37A9E8, 0.08), (0.5, 0x70D2FF, 0.8), (1, 0x1F8CCB, 0.12)]), stroke)

# The glow under the logo.
centre = H / 2 + 82 * DP
radius = 90 * DP
paint(
    ramp(
        np.hypot(x - W / 2, (y - centre) / 0.16) / radius,
        [(0, 0x62C9FA, 0.7), (0.5, 0x1787C3, 0.25), (1, 0, 0)],
    )
)
line = (np.abs(x - W / 2) < 46 * DP) & (np.abs(y - centre) < 1.5 * DP)
paint(ramp((x - W / 2) / (92 * DP) + 0.5, [(0, 0x5EB3DA, 0), (0.5, 0x5EB3DA, 1), (1, 0x5EB3DA, 0)]), line.astype(float))
size = 184 * DP
paste(load("brand_mark.png").resize((size, size), Image.LANCZOS), (W - size) // 2, (H - size) // 2)

image = Image.fromarray(np.clip(canvas + 0.5, 0, 255).astype(np.uint8))
font = ImageFont.truetype("assets/fonts/Nunito800.ttf", 57 * DP)
ImageDraw.Draw(image).text((W / 2, H / 2 + (92 + 16 + 32) * DP), "Plys", font=font, fill="#F4FAFF", anchor="mm")

png = io.BytesIO()
image.save(png, "PNG", optimize=True)
with open("src/images/splash.png", "wb") as file:
    file.write(png.getvalue())
with zipfile.ZipFile("assets/raw/SplashScreenImages.zip", "w", zipfile.ZIP_DEFLATED) as archive:
    archive.writestr("_loop/loop00000.png", png.getvalue())
    archive.writestr("desc.txt", f"{W} {H} 30\nc 0 0 _loop\n")
