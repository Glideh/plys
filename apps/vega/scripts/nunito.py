"""Cuts the variable Nunito of the Android TV app into one file per face: Vega neither picks a weight in a variable font
nor slants the text in italics. The slant is the one that Android simulates.

Vega finds a font by its family, which must also be the name of its file. From the repository root:

docker run --rm -v "$PWD/apps:/apps" python:3.13-slim sh -c "pip install -q fonttools && python /apps/vega/scripts/nunito.py"
"""
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

SOURCE = "/apps/android-tv/app/src/main/res/font/nunito.ttf"
FAMILY, STYLE, UNIQUE_ID, FULL_NAME, POSTSCRIPT_NAME = 1, 2, 3, 4, 6
TYPOGRAPHIC_NAMES = (16, 17, 21, 22, 25)
SLANT = 0.25


def slant(font):
    glyphs = font["glyf"]
    for name in glyphs.keys():
        glyph = glyphs[name]
        if glyph.isComposite():
            for part in glyph.components:
                part.x = round(part.x + SLANT * part.y)
        elif glyph.numberOfContours > 0:
            glyph.coordinates.transform(((1, 0), (SLANT, 1)))
            glyph.coordinates.toInt()
    for name in glyphs.keys():
        glyph = glyphs[name]
        glyph.recalcBounds(glyphs)
        # The side bearing places the outline: left as it was, it would undo the slant unevenly.
        font["hmtx"][name] = (font["hmtx"][name][0], getattr(glyph, "xMin", 0))


for weight, italic in ((400, False), (600, False), (700, False), (800, False), (400, True), (800, True)):
    font = instancer.instantiateVariableFont(TTFont(SOURCE), {"wght": weight})
    family = f"Nunito{weight}" + ("Italic" if italic else "")
    if italic:
        slant(font)
    names = font["name"]
    replaced = {FAMILY: family, STYLE: "Regular", UNIQUE_ID: family, FULL_NAME: family, POSTSCRIPT_NAME: family}
    names.names = [name for name in names.names if name.nameID not in (*replaced, *TYPOGRAPHIC_NAMES)]
    for name_id, value in replaced.items():
        names.setName(value, name_id, 3, 1, 0x409)
    # Each family has a single, regular face: bold must not be asked of it nor simulated.
    font["OS/2"].usWeightClass = 400
    font["OS/2"].fsSelection = font["OS/2"].fsSelection & ~0x21 | 0x40
    font["head"].macStyle = 0
    font.save(f"/apps/vega/assets/fonts/{family}.ttf")
