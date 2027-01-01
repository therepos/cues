#!/usr/bin/env python3
"""Makes the Google Play pictures in store/images from the emulator screenshots.

    python3 store/make-images.py <folder with the emulator screenshots>

The folder is emulator36/ of the ci-build-output branch (the Android 16 walkthrough), e.g.
    git fetch origin ci-build-output
    mkdir -p /tmp/shots && for f in 02_land_digital ...; do
      git show origin/ci-build-output:emulator36/$f.png > /tmp/shots/$f.png; done

Google Play's rules for these pictures:
  icon            512 x 512 PNG, at most 1 MB; Google rounds the corners itself
  feature graphic 1024 x 500, no transparency
  screenshots     no transparency, each side 320-3840 px, long side at most twice the short
                  side. The emulator's 2400 x 1080 screen is longer than that, so each one is
                  centred at 16:9 (2400 x 1350) on the colour of the screen's own edge.
Needs Pillow.
"""
import os
import sys

from PIL import Image, ImageDraw, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "images")
FONT = os.path.join(HERE, "fonts", "space_grotesk.ttf")  # only for the banner's title

ACCENT = (0xF2, 0xB5, 0x44)
WHITE = (0xF2, 0xF2, 0xF2)
GREY = (0xB8, 0xB8, 0xB8)
DIM = (0x9A, 0x9A, 0x9A)

# Upload order, with what each one shows.
SCREENSHOTS = [
    "02_land_digital",                  # sideways: clock, next events, messages
    "05_land_analog_pomodoro_running",  # sideways: analog clock, second city, focus timer
    "12_port_digital",                  # upright
    "14_port_analog_pomodoro",          # upright: analog clock and focus timer
    "03_land_digital_pomodoro",         # sideways: digital clock and focus timer
    "01_setup",                         # the setup list
]


def font(size, weight):
    f = ImageFont.truetype(FONT, size)
    f.set_variation_by_axes([weight])
    return f


MARK = [(0xF2, 0xB5, 0x44), (0xB9, 0x8A, 0x33), (0x7D, 0x5D, 0x22), (0x46, 0x34, 0x13)]  # top, right, bottom, left
DOT = (0xFF, 0x5A, 0x4F)  # the red of what is happening now
TILE = [(0x30, 0x30, 0x33), (0x0C, 0x0C, 0x0E)]  # res/drawable/ic_launcher_bg.xml, top and bottom


def draw_mark(img, cx, cy, unit):
    """Draws the launcher artwork (res/drawable/ic_launcher_fg.xml) centred on cx, cy.

    unit is the size in pixels of one unit of the drawable's 108-unit canvas. The numbers are
    the drawable's own, which is drawn on a 24-unit grid at twice the size.
    """
    d = ImageDraw.Draw(img)
    radius, width, apart, dot = 8.176 * 2 * unit, 3.808 * 2 * unit, 0.56 * 2 * unit, 2.24 * 2 * unit
    outer = radius + width / 2
    # Each quarter is pushed out from the centre a little, which leaves straight cuts between them.
    for (dx, dy), start, colour in zip([(0, -1), (1, 0), (0, 1), (-1, 0)], [225, 315, 45, 135], MARK):
        x, y = cx + dx * apart, cy + dy * apart
        d.arc([x - outer, y - outer, x + outer, y + outer], start, start + 90, fill=colour, width=round(width))
    d.ellipse([cx - dot, cy - dot, cx + dot, cy + dot], fill=DOT)


def make_icon():
    big = 2048
    # The tile fades over the whole 108 units; the launcher shows the middle 72 of them.
    img = Image.new("RGBA", (big, big), (0, 0, 0, 255))
    d = ImageDraw.Draw(img)
    for y in range(big):
        t = (18 + 72 * y / big) / 108
        d.line([(0, y), (big, y)], fill=tuple(round(a + (b - a) * t) for a, b in zip(*TILE)) + (255,))
    draw_mark(img, big / 2, big / 2, big / 72)
    img.resize((512, 512), Image.LANCZOS).save(os.path.join(OUT, "icon-512.png"))


def make_feature(shots):
    s = 4
    w, h = 1024 * s, 500 * s
    img = Image.new("RGB", (w, h), (0, 0, 0))
    d = ImageDraw.Draw(img)

    # Left: the mark, the name and one line on what it does.
    draw_mark(img, 120 * s, 150 * s, 1.4 * s)
    d.text((56 * s, 205 * s), "Cues", font=font(84 * s, 700), fill=WHITE)
    tag = font(28 * s, 400)
    d.text((58 * s, 318 * s), "Your phone as a clock", font=tag, fill=GREY)
    d.text((58 * s, 354 * s), "while it charges", font=tag, fill=GREY)

    # Right: the sideways charging screen in a phone outline.
    shot = Image.open(os.path.join(shots, "02_land_digital.png")).convert("RGB")
    sw, sh = 540 * s, round(540 * s * shot.height / shot.width)
    bezel = 12 * s
    fx1 = w - 40 * s
    fx0 = fx1 - sw - 2 * bezel
    fy0 = (h - sh) // 2 - bezel
    fy1 = fy0 + sh + 2 * bezel
    d.rounded_rectangle([fx0, fy0, fx1, fy1], radius=40 * s, fill=(0x14, 0x14, 0x14),
                        outline=(0x3A, 0x3A, 0x3A), width=3 * s)
    screen = shot.resize((sw, sh), Image.LANCZOS)
    mask = Image.new("L", (sw, sh), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, sw - 1, sh - 1], radius=28 * s, fill=255)
    img.paste(screen, (fx0 + bezel, fy0 + bezel), mask)

    img.resize((1024, 500), Image.LANCZOS).save(os.path.join(OUT, "feature-graphic.png"))


def make_screenshots(shots):
    folder = os.path.join(OUT, "screenshots")
    os.makedirs(folder, exist_ok=True)
    for old in os.listdir(folder):
        os.remove(os.path.join(folder, old))
    for i, name in enumerate(SCREENSHOTS, 1):
        shot = Image.open(os.path.join(shots, name + ".png")).convert("RGB")
        long_side, short_side = max(shot.size), min(shot.size)
        short_side = max(short_side, round(long_side * 9 / 16))
        size = (long_side, short_side) if shot.width > shot.height else (short_side, long_side)
        # Fill with the screen's own edge colour so the added strips do not show.
        edge = shot.getpixel((2, shot.height // 2)) if shot.width < shot.height else shot.getpixel((shot.width // 2, 2))
        canvas = Image.new("RGB", size, edge)
        canvas.paste(shot, ((size[0] - shot.width) // 2, (size[1] - shot.height) // 2))
        canvas.save(os.path.join(folder, f"{i}-{name.split('_', 1)[1]}.png"))


def main():
    if len(sys.argv) != 2:
        print(__doc__)
        return 1
    shots = sys.argv[1]
    os.makedirs(OUT, exist_ok=True)
    make_icon()
    make_feature(shots)
    make_screenshots(shots)
    for root, _, files in os.walk(OUT):
        for f in sorted(files):
            path = os.path.join(root, f)
            im = Image.open(path)
            print(f"{os.path.relpath(path, HERE)}: {im.size[0]}x{im.size[1]} {im.mode}, "
                  f"{os.path.getsize(path) // 1024} KB")
    return 0


if __name__ == "__main__":
    sys.exit(main())
