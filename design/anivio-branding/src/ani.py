"""'アニ' ligature mark: the katakana for "ani", built from straight strokes.
The lower bar of ニ is a play wedge in the accent colour. 1024 canvas."""
PAPER = "#F2EDE3"; INK = "#121016"; RED = "#E8412C"
S = 78  # stroke

def P(pts): return " ".join(f"{x:.1f},{y:.1f}" for x, y in pts)

def parts(variant="wedge"):
    a_bar = [(244, 318), (566, 318), (566, 318 + S), (244, 318 + S)]
    a_hook = [(494, 318 + S - 2), (566, 318 + S - 2), (468, 516), (402, 482)]
    a_leg = "M 356 392 L 436 392 C 432 566 384 662 298 744 L 240 690 C 318 616 354 536 356 392 Z"
    n_top = [(626, 420), (778, 420), (778, 420 + S), (626, 420 + S)]
    if variant == "wedge":
        n_low = [(596, 626), (626, 620), (838, 680), (626, 740), (596, 734)]
    else:
        n_low = [(596, 642), (790, 642), (828, 642 + S / 2), (790, 642 + S), (596, 642 + S)]
    return dict(a_bar=a_bar, a_hook=a_hook, a_leg=a_leg, n_top=n_top, n_low=n_low)

BBOX_CX, BBOX_CY = (240 + 838) / 2, (318 + 744) / 2   # 539, 531

def group(fg, acc, scale=0.86, variant="wedge", cx=512, cy=512, joins=True, soft=0):
    """soft > 0 rounds every corner (the app's UI is fully rounded)."""
    p = parts(variant)
    w = soft if soft else 6
    j = f'stroke-linejoin="round" stroke-width="{w}"' if joins else ""
    rf = f'stroke="{fg}" stroke-linejoin="round" stroke-width="{soft}"' if soft else ""
    t = f"translate({cx} {cy}) scale({scale}) translate({-BBOX_CX} {-BBOX_CY})"
    return (f'<g transform="{t}">'
            f'<polygon points="{P(p["a_bar"])}" fill="{fg}" {rf}/>'
            f'<polygon points="{P(p["a_hook"])}" fill="{fg}" {rf}/>'
            f'<path d="{p["a_leg"]}" fill="{fg}" {rf}/>'
            f'<polygon points="{P(p["n_top"])}" fill="{fg}" {rf}/>'
            f'<polygon points="{P(p["n_low"])}" fill="{acc}" stroke="{acc}" {j}/></g>')

def icon(bg=PAPER, fg=INK, acc=RED, scale=0.86, variant="wedge", soft=0):
    rect = f'<rect width="1024" height="1024" fill="{bg}"/>' if bg else ""
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024">{rect}{group(fg, acc, scale, variant, soft=soft)}</svg>'

APP_BG = "#0C0D0F"; WHITE = "#FFFFFF"
