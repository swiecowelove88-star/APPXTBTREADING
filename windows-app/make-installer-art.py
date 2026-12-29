from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont


ROOT = Path(__file__).parent
ICONS = ROOT / "src-tauri" / "icons"
ICONS.mkdir(parents=True, exist_ok=True)


def font(size: int, bold: bool = False):
    name = "seguisb.ttf" if bold else "segoeui.ttf"
    path = Path("C:/Windows/Fonts") / name
    if path.exists():
        return ImageFont.truetype(str(path), size)
    return ImageFont.load_default(size=size)


def chart_mark(size: int) -> Image.Image:
    scale = size / 128
    image = Image.new("RGBA", (size, size), (8, 8, 10, 255))
    draw = ImageDraw.Draw(image)

    def p(value: float) -> int:
        return round(value * scale)

    draw.rounded_rectangle((p(3), p(3), p(125), p(125)), radius=p(25), outline="#e11d36", width=max(1, p(4)))
    candles = [
        (34, 30, 95, 50, 77, "#ef233c"),
        (64, 18, 106, 34, 68, "#22c55e"),
        (94, 37, 91, 48, 71, "#ef233c"),
    ]
    for x, top, bottom, body_top, body_bottom, color in candles:
        draw.line((p(x), p(top), p(x), p(bottom)), fill=color, width=max(2, p(5)))
        draw.rounded_rectangle(
            (p(x - 10), p(body_top), p(x + 10), p(body_bottom)),
            radius=p(3),
            fill=color,
        )
    return image


icon = chart_mark(256)
icon.save(ICONS / "icon.ico", format="ICO", sizes=[(256, 256), (128, 128), (64, 64), (48, 48), (32, 32), (16, 16)])
icon.save(ROOT / "installer" / "xtb-mark.png")

header = Image.new("RGB", (150, 57), (12, 12, 16))
draw = ImageDraw.Draw(header)
for x in range(header.width):
    blend = x / max(1, header.width - 1)
    draw.line((x, 0, x, header.height), fill=(int(15 + blend * 24), 12, int(18 + blend * 22)))
header.paste(chart_mark(38), (8, 9))
draw.text((51, 15), "XTB Analizator", font=font(18, True), fill=(246, 245, 248))
header.save(ICONS / "installer-header.bmp")

sidebar = Image.new("RGB", (164, 314), (9, 9, 12))
glow = Image.new("RGBA", sidebar.size, (0, 0, 0, 0))
ImageDraw.Draw(glow).ellipse((12, 45, 154, 185), fill=(220, 29, 54, 100))
sidebar = Image.alpha_composite(sidebar.convert("RGBA"), glow.filter(ImageFilter.GaussianBlur(34)))
mark = chart_mark(116)
sidebar.alpha_composite(mark, ((164 - mark.width) // 2, 55))
draw = ImageDraw.Draw(sidebar)
draw.text((18, 184), "XTB Analizator", font=font(17, True), fill=(247, 245, 247, 255))
draw.line((18, 215, 146, 215), fill=(77, 45, 53, 255), width=1)
draw.text((18, 231), "WYKRESY  /  RYNEK", font=font(9, True), fill=(240, 91, 111, 255))
draw.text((18, 250), "AI  /  NARZĘDZIA", font=font(9, True), fill=(165, 157, 168, 255))
draw.text((18, 284), "WINDOWS 10 / 11", font=font(8, True), fill=(145, 137, 148, 255))
sidebar.convert("RGB").save(ICONS / "installer-sidebar.bmp")
