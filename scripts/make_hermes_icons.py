"""Generate ic_hermes_face and hermes_avatar drawables from docs/brand/hermes-source.png."""
from pathlib import Path
from PIL import Image, ImageChops, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "docs" / "brand" / "hermes-source.png"
RES = ROOT / "android" / "app" / "src" / "main" / "res"

DENSITIES = {
    "mdpi": 1,
    "hdpi": 1.5,
    "xhdpi": 2,
    "xxhdpi": 3,
    "xxxhdpi": 4,
}

INK = (0x2E, 0x29, 0x25)
CREAM = (0xF5, 0xEF, 0xE6)
RING = (0xE8, 0x74, 0x3B, 255)


def load_grayscale(path: Path) -> Image.Image:
    im = Image.open(path).convert("RGBA")
    bg = Image.new("RGBA", im.size, (255, 255, 255, 255))
    return Image.alpha_composite(bg, im).convert("L")


def crop_head_square(gray: Image.Image) -> Image.Image:
    w, h = gray.size
    side = int(round(min(w, h) * 0.84))
    head = gray.crop((0, 0, w, side))

    # Center horizontally around the ink bounding box within the upper head slice.
    mask = head.point(lambda p: 255 if p < 200 else 0)
    bbox = mask.getbbox() or (0, 0, w, side)
    cx = (bbox[0] + bbox[2]) / 2.0
    x0 = max(0, min(w - side, round(cx - side / 2.0)))
    return gray.crop((x0, 0, x0 + side, side))


def make_nav_icon(head_gray: Image.Image, size_px: int) -> Image.Image:
    pad = max(1, round(size_px * 2 / 24))
    inner = max(1, size_px - 2 * pad)
    ss = inner * 4
    scaled = head_gray.resize((ss, ss), Image.Resampling.LANCZOS)
    # Smooth anti-aliased silhouette mask: black (<85) -> 255, white (>170) -> 0.
    alpha_ss = scaled.point(lambda p: 255 if p <= 85 else (0 if p >= 170 else round(255 * (170 - p) / 85)))
    alpha = alpha_ss.resize((inner, inner), Image.Resampling.LANCZOS)

    out = Image.new("RGBA", (size_px, size_px), (0, 0, 0, 0))
    fg = Image.new("RGBA", (inner, inner), (0, 0, 0, 255))
    fg.putalpha(alpha)
    out.paste(fg, (pad, pad), fg)
    return out


def make_avatar(full_gray: Image.Image, size_px: int) -> Image.Image:
    ss = size_px * 4
    scaled = full_gray.resize((ss, ss), Image.Resampling.LANCZOS)

    r_ch = scaled.point(lambda p: round(INK[0] + (CREAM[0] - INK[0]) * p / 255.0))
    g_ch = scaled.point(lambda p: round(INK[1] + (CREAM[1] - INK[1]) * p / 255.0))
    b_ch = scaled.point(lambda p: round(INK[2] + (CREAM[2] - INK[2]) * p / 255.0))
    duotone = Image.merge("RGBA", (r_ch, g_ch, b_ch, Image.new("L", (ss, ss), 255)))

    ring_w = max(4, round(size_px * 4 * 2 / 40))
    circle_mask = Image.new("L", (ss, ss), 0)
    ImageDraw.Draw(circle_mask).ellipse((0, 0, ss - 1, ss - 1), fill=255)

    bordered = Image.new("RGBA", (ss, ss), (0, 0, 0, 0))
    bordered.paste(duotone, (0, 0), circle_mask)

    draw = ImageDraw.Draw(bordered)
    draw.ellipse((0, 0, ss - 1, ss - 1), outline=RING, width=ring_w)

    final_alpha = ImageChops.darker(bordered.getchannel("A"), circle_mask)
    bordered.putalpha(final_alpha)
    return bordered.resize((size_px, size_px), Image.Resampling.LANCZOS)


def main() -> None:
    gray = load_grayscale(SRC)
    head = crop_head_square(gray)
    for density, scale in DENSITIES.items():
        folder = RES / f"drawable-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        nav_px = round(24 * scale)
        avatar_px = round(40 * scale)
        make_nav_icon(head, nav_px).save(folder / "ic_hermes_face.png", format="PNG")
        make_avatar(gray, avatar_px).save(folder / "hermes_avatar.png", format="PNG")
        print(f"wrote {density}: ic_hermes_face={nav_px}px, hermes_avatar={avatar_px}px")


if __name__ == "__main__":
    main()
