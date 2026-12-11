"""Regenerate the launcher icon resources from ic_launcher_source.png.

The source is a pre-rendered 1254x1254 "app tile": a dark squircle with a gold/teal
paint splatter, two crossed brushes and a paint pot. Android wants three differently
framed things out of that one image, so the numbers below are measured off the source
rather than guessed:

  * The squircle outline is traced per row. A squircle is horizontally convex, so
    filling each row from its first lit pixel to its last reproduces the shape exactly
    — unlike a luminance threshold, which would punch holes in the black brush handles.
  * The radius of the *structural* artwork (brushes and pot) is measured to decide how
    large the tile can be drawn before the adaptive-icon mask starts biting into it.
    Structural means desaturated cream linework, inside an eroded outline: that
    deliberately ignores the tile's own rim bevel, which is the same cream colour but
    hugs the edge, and the saturated gold flecks of the splatter, which are texture and
    are meant to run off the edge.

The adaptive layers are built as tile-over-field rather than as one flattened image.
The tile keeps its bevel and rounded corners, which every round or squircle mask hides
entirely; the field underneath is the tile's own interior colours smeared outward, so
the rare square-ish mask that reaches past the tile corners lands on matching dark
tones instead of on a hard edge.

Outputs (run from anywhere; paths resolve relative to this file):
  mipmap-*/ic_launcher.webp            legacy square icon, API 24-25
  mipmap-*/ic_launcher_round.webp      legacy round icon, API 24-25
  mipmap-*/ic_launcher_background.webp  adaptive background layer
  mipmap-*/ic_launcher_foreground.webp  adaptive foreground layer
  mipmap-*/ic_launcher_monochrome.webp themed-icon layer, API 33+

Requires Pillow and numpy:  python -m pip install Pillow numpy
"""

from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

HERE = Path(__file__).resolve().parent
SOURCE = HERE / "ic_launcher_source.png"
PROJECT = HERE.parent.parent
RES = PROJECT / "app" / "src" / "main" / "res"

# Density buckets: (directory suffix, scale relative to mdpi).
DENSITIES = [("mdpi", 1.0), ("hdpi", 1.5), ("xhdpi", 2.0), ("xxhdpi", 3.0), ("xxxhdpi", 4.0)]

LEGACY_DP = 48     # launcher icon baseline
ADAPTIVE_DP = 108  # adaptive layer baseline
SAFE_CIRCLE_DP = 66  # the mask may crop anything outside this centred circle

OUTLINE_THRESHOLD = 12.0  # luminance floor separating the tile from the black frame
ART_THRESHOLD = 140.0     # luminance floor for the cream brush/pot linework
ART_MAX_SATURATION = 0.30  # above this a bright pixel is splatter, not linework
MONO_THRESHOLD = 110.0    # looser floor, so the outlines close up for the glyph fill
MONO_COVERAGE_LIMIT = 0.60  # a glyph covering more of the tile than this means a leak
RIM_EROSION = 0.05        # inset that clears the tile's rim bevel, in tile widths
FIELD_INSET = 0.14        # inset for the interior crop the background field smears out
TILE_FEATHER = 0.015      # alpha falloff on the adaptive tile edge, in tile widths


def luminance(rgb: np.ndarray) -> np.ndarray:
    return 0.2126 * rgb[..., 0] + 0.7152 * rgb[..., 1] + 0.0722 * rgb[..., 2]


def saturation(rgb: np.ndarray) -> np.ndarray:
    hi, lo = rgb.max(axis=2), rgb.min(axis=2)
    return np.where(hi > 0, (hi - lo) / np.maximum(hi, 1.0), 0.0)


def trace_tile(lum: np.ndarray) -> tuple[np.ndarray, tuple[int, int, int, int]]:
    """Return an alpha mask of the squircle plus its bounding box."""
    mask = np.zeros(lum.shape, np.uint8)
    for y in range(lum.shape[0]):
        xs = np.flatnonzero(lum[y] > OUTLINE_THRESHOLD)
        if xs.size:
            mask[y, xs.min() : xs.max() + 1] = 255
    ys, xs = np.nonzero(mask)
    return mask, (int(xs.min()), int(ys.min()), int(xs.max()) + 1, int(ys.max()) + 1)


def eroded_mask(mask: np.ndarray, inset: float) -> np.ndarray:
    """Shrink the tile mask inward by `inset` of its width.

    Insetting each row's span and each column's span, then intersecting, follows the
    curved outline all the way around — which a rectangular crop cannot do, because the
    rim bevel cuts across the corners.
    """
    edge = round(inset * mask.shape[1])
    rows = np.zeros(mask.shape, bool)
    for y in range(mask.shape[0]):
        xs = np.flatnonzero(mask[y])
        if xs.size > 2 * edge:
            rows[y, xs.min() + edge : xs.max() + 1 - edge] = True
    cols = np.zeros(mask.shape, bool)
    for x in range(mask.shape[1]):
        ys = np.flatnonzero(mask[:, x])
        if ys.size > 2 * edge:
            cols[ys.min() + edge : ys.max() + 1 - edge, x] = True
    return rows & cols


def linework(rgb: np.ndarray, interior: np.ndarray) -> np.ndarray:
    """Mask of the cream brush/pot outlines: bright, desaturated, clear of the rim."""
    return (luminance(rgb) > ART_THRESHOLD) & (saturation(rgb) < ART_MAX_SATURATION) & interior


def art_radius(rgb: np.ndarray, interior: np.ndarray) -> float:
    """Distance from centre to the outermost linework pixel, in tile widths."""
    h, w = interior.shape
    ys, xs = np.nonzero(linework(rgb, interior))
    radii = np.hypot(xs - w / 2.0, ys - h / 2.0)
    # 99.9th percentile, so stray antialiasing along an edge can't inflate the result.
    return float(np.percentile(radii, 99.9)) / w


def square(image: Image.Image) -> Image.Image:
    """Pad to a square around the centre, so density scaling never distorts the tile."""
    side = max(image.size)
    out = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    out.paste(image, ((side - image.width) // 2, (side - image.height) // 2))
    return out


def scaled(image: Image.Image, target_px: float) -> Image.Image:
    scale = target_px / max(image.size)
    return image.resize(
        (max(1, round(image.width * scale)), max(1, round(image.height * scale))),
        Image.LANCZOS,
    )


def centred(layer: Image.Image, size: int) -> Image.Image:
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    canvas.paste(layer, ((size - layer.width) // 2, (size - layer.height) // 2), layer)
    return canvas


def field(interior: Image.Image, size: int, inner_px: float, blur: float) -> Image.Image:
    """`interior` scaled to `inner_px` and edge-clamped outward to fill `size`.

    Clamping the border pixels outward fills the margin with the colour the artwork
    already had there, so the layer is opaque edge to edge and any mask lands on real
    background tones. The blur keeps the brushes from reading as a sharp ghost if a
    launcher ever pulls the two layers apart.
    """
    inner = scaled(interior, inner_px)
    px = np.asarray(inner.convert("RGB"))
    off_x, off_y = (size - inner.width) / 2.0, (size - inner.height) / 2.0
    cols = np.clip(np.round(np.arange(size) - off_x).astype(int), 0, inner.width - 1)
    rows = np.clip(np.round(np.arange(size) - off_y).astype(int), 0, inner.height - 1)
    out = Image.fromarray(px[np.ix_(rows, cols)], "RGB")
    if blur > 0:
        out = out.filter(ImageFilter.GaussianBlur(radius=blur))
    return out.convert("RGBA")


def feathered(tile: Image.Image, width_px: float) -> Image.Image:
    """Soften the tile's outer edge so its bevel dissolves into the layer below.

    Only the adaptive foreground gets this. Round and squircle masks crop well inside
    the tile, so it changes nothing there; under a hard square mask, which reaches the
    tile edge, it stops the bright bevel from reading as a stray outline. The legacy
    bitmaps keep the crisp edge, since there the bevel *is* the icon's edge.
    """
    alpha = tile.getchannel("A").filter(ImageFilter.GaussianBlur(radius=width_px))
    # Blurring alone would also bleed the edge outward; keep it inside the original
    # silhouette by taking the darker of the two.
    inside = np.minimum(np.asarray(alpha), np.asarray(tile.getchannel("A")))
    out = tile.copy()
    out.putalpha(Image.fromarray(inside, "L"))
    return out


def round_icon(tile: Image.Image, size: int) -> Image.Image:
    """Legacy round icon: the tile filling the circle, then circle-masked.

    The artwork sits well inside the tile, so the circle crops only dark background and
    the outer reaches of the splatter.
    """
    scaled_tile = square(tile).resize((size, size), Image.LANCZOS)
    ss = 4  # supersample so the circle edge stays smooth even at mdpi
    circle = Image.new("L", (size * ss, size * ss), 0)
    ImageDraw.Draw(circle).ellipse((0, 0, size * ss - 1, size * ss - 1), fill=255)
    circle = circle.resize((size, size), Image.LANCZOS)
    alpha = np.minimum(np.asarray(scaled_tile.getchannel("A")), np.asarray(circle))
    scaled_tile.putalpha(Image.fromarray(alpha, "L"))
    return scaled_tile


def enclosed(ink: np.ndarray, step: int = 3) -> np.ndarray:
    """Everything the outlines in `ink` close off from the edge of the frame.

    Grows a flood from the border through non-ink pixels until it stops changing;
    whatever it never reaches is inside a shape. Run on every `step`-th pixel, because
    the fill only decides which side of an outline a region is on and does not need to
    be pixel-exact — the outlines themselves are added back at full resolution.
    """
    free = ~ink[::step, ::step]
    reached = np.zeros_like(free)
    reached[0, :], reached[-1, :] = free[0, :], free[-1, :]
    reached[:, 0], reached[:, -1] = free[:, 0], free[:, -1]
    while True:
        grown = reached.copy()
        grown[1:, :] |= reached[:-1, :]
        grown[:-1, :] |= reached[1:, :]
        grown[:, 1:] |= reached[:, :-1]
        grown[:, :-1] |= reached[:, 1:]
        grown &= free
        if np.array_equal(grown, reached):
            break
        reached = grown
    grown = np.repeat(np.repeat(~reached, step, axis=0), step, axis=1)
    return grown[: ink.shape[0], : ink.shape[1]]


def monochrome(tile: Image.Image, interior: np.ndarray, size: int, tile_px: float) -> Image.Image:
    """A solid black glyph of the brushes, pot and tubes, for themed icons.

    Themed icons use only the alpha channel, and Android draws them as a single flat
    shape, so the cream outlines are filled in rather than left hollow: the outlines are
    closed contours, so anything they seal off from the edge of the frame is inside a
    shape. The splatter and the rim bevel stay out of it, since neither is part of the
    glyph — the splatter is texture and the bevel is the tile, not the artwork.
    """
    rgb = np.asarray(tile.convert("RGB"), np.float32)
    desaturated = saturation(rgb) < ART_MAX_SATURATION
    ink = (luminance(rgb) > MONO_THRESHOLD) & desaturated & interior
    glyph = (ink | enclosed(ink)) & interior
    if glyph.mean() > MONO_COVERAGE_LIMIT * interior.mean():
        # The outlines had a gap and the fill escaped into the background; the hollow
        # linework is a worse glyph but an honest one.
        print(f"  note: glyph fill leaked ({glyph.mean():.2f} coverage), using outlines only")
        glyph = ink
    layer = Image.new("RGBA", tile.size, (0, 0, 0, 255))
    layer.putalpha(Image.fromarray((glyph * 255).astype(np.uint8), "L"))
    return centred(scaled(square(layer), tile_px), size)


def main() -> None:
    source = Image.open(SOURCE).convert("RGB")
    lum = luminance(np.asarray(source, np.float32))
    mask, box = trace_tile(lum)

    tile = source.convert("RGBA")
    tile.putalpha(Image.fromarray(mask, "L"))
    tile = tile.crop(box)
    x0, y0, x1, y1 = box
    interior = eroded_mask(mask, RIM_EROSION)[y0:y1, x0:x1]
    radius = art_radius(np.asarray(tile.convert("RGB"), np.float32), interior)

    # The linework sits `radius` tile-widths from centre, so the tile may occupy at most
    # (safe radius / radius) dp before a mask starts cutting into the brushes.
    tile_dp = (SAFE_CIRCLE_DP / 2.0) / radius
    soft_tile = feathered(tile, TILE_FEATHER * tile.width)
    inset = round(FIELD_INSET * max(tile.size))
    field_crop = tile.crop((inset, inset, tile.width - inset, tile.height - inset)).convert("RGB")
    # The crop has to land at the same scale as the tile it was cut from, or the field
    # would smear the wrong colours out to the layer edge.
    field_dp = tile_dp * max(field_crop.size) / max(tile.size)

    print(f"tile {tile.width}x{tile.height}px, linework radius {radius:.4f} tile-widths")
    print(f"tile drawn at {tile_dp:.1f}dp of {ADAPTIVE_DP}dp -> linework reaches "
          f"{radius * tile_dp:.1f}dp (safe limit {SAFE_CIRCLE_DP / 2}dp); tile half-extent "
          f"{tile_dp / 2:.1f}dp covers the {ADAPTIVE_DP * 2 / 3:.0f}dp mask window")

    written = []
    for suffix, factor in DENSITIES:
        out_dir = RES / f"mipmap-{suffix}"
        out_dir.mkdir(parents=True, exist_ok=True)
        legacy = round(LEGACY_DP * factor)
        adaptive = round(ADAPTIVE_DP * factor)

        for name, image in [
            ("ic_launcher.webp", square(tile).resize((legacy, legacy), Image.LANCZOS)),
            ("ic_launcher_round.webp", round_icon(tile, legacy)),
            ("ic_launcher_background.webp",
             field(field_crop, adaptive, field_dp * factor, blur=adaptive * 0.04)),
            ("ic_launcher_foreground.webp", centred(scaled(square(soft_tile), tile_dp * factor), adaptive)),
            ("ic_launcher_monochrome.webp", monochrome(tile, interior, adaptive, tile_dp * factor)),
        ]:
            path = out_dir / name
            image.save(path, "WEBP", lossless=True, quality=100, method=6)
            written.append(path)

    total = sum(p.stat().st_size for p in written)
    for path in written:
        print(f"  {path.relative_to(PROJECT)}  {path.stat().st_size / 1024:.1f} KiB")
    print(f"{len(written)} files, {total / 1024:.0f} KiB total")


if __name__ == "__main__":
    main()
