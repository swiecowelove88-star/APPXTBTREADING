"""Generate a multi-resolution Windows icon matching the app favicon."""

from pathlib import Path

from PIL import Image, ImageDraw


def render(size: int) -> Image.Image:
    scale = size / 64
    image = Image.new("RGBA", (size, size), (8, 8, 10, 255))
    draw = ImageDraw.Draw(image)

    def box(coords: tuple[float, float, float, float]) -> tuple[int, int, int, int]:
        return tuple(round(value * scale) for value in coords)  # type: ignore[return-value]

    draw.rounded_rectangle(box((1.5, 1.5, 62.5, 62.5)), radius=round(13 * scale), outline="#d91c2b", width=max(1, round(2.5 * scale)))
    candles = [
        (18, 16, 48, 26, 40, 10, "#ef233c"),
        (32, 12, 50, 19, 37, 10, "#22c55e"),
        (46, 18, 46, 23, 37, 10, "#d91c2b"),
    ]
    for x, top, bottom, body_top, body_bottom, width, color in candles:
        draw.line((round(x * scale), round(top * scale), round(x * scale), round(bottom * scale)), fill=color, width=max(2, round(3 * scale)))
        draw.rounded_rectangle(
            box((x - width / 2, body_top, x + width / 2, body_bottom)),
            radius=max(1, round(2 * scale)),
            fill=color,
        )
    return image


if __name__ == "__main__":
    output = Path(__file__).with_name("icon.ico")
    render(256).save(output, format="ICO", sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])
    print(output)
