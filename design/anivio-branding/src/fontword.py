"""ANIVIO set in the app's own font (JetBrains Sans Bold), converted to SVG path data."""
import sys
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.pens.boundsPen import BoundsPen

def word_path(font_path, text="ANIVIO", tracking=0.06):
    f = TTFont(font_path); gs = f.getGlyphSet(); cmap = f.getBestCmap(); upm = f["head"].unitsPerEm
    cap = f["OS/2"].sCapHeight or 0.7 * upm
    pen = SVGPathPen(gs); x = 0
    for ch in text:
        g = cmap[ord(ch)]
        # flip y so caps sit between y=0 (top) and y=cap (baseline)
        gs[g].draw(TransformPen(pen, (1, 0, 0, -1, x, cap)))
        x += gs[g].width + tracking * upm
    bp = BoundsPen(gs); x = 0
    for ch in text:
        g = cmap[ord(ch)]; gs[g].draw(TransformPen(bp, (1, 0, 0, -1, x, cap))); x += gs[g].width + tracking * upm
    xmin, ymin, xmax, ymax = bp.bounds
    return pen.getCommands(), (xmin, ymin, xmax, ymax), cap

if __name__ == "__main__":
    d, b, cap = word_path(sys.argv[1]); print(b, cap); print(d[:200])
