"""Anivio splash animation. Renders frames as SVG -> PNG and encodes a preview.
The timeline here is mirrored 1:1 in AnivioSplash.kt."""
import sys, os, math, random, io, subprocess
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import cairosvg
from mark import eye_parts, PAL, RAW_CX, RAW_CY
from wordmark import letter_paths, CAP

W, H = 1080, 2340          # design canvas (portrait phone)
BG = "#020200"   # same as the app's AvSplashBackground
DURATION = 2.6

def clamp(v): return max(0.0, min(1.0, v))
def prog(t, s, d): return clamp((t - s) / d)
def eo3(x): return 1 - (1 - x) ** 3
def eio3(x): return 4 * x**3 if x < .5 else 1 - (-2 * x + 2) ** 3 / 2
def eback(x, s=1.7):
    if x <= 0: return 0.0
    if x >= 1: return 1.0
    return 1 + (s + 1) * (x - 1) ** 3 + s * (x - 1) ** 2
def lerp(a, b, k): return a + (b - a) * k

# layout (design units)
MARK_START_SCALE = 0.62
MARK_END_SCALE = 0.42
WORD_SCALE = 0.58
WORD_PATHS, WORD_W = letter_paths()
MARK_END_W = 660 * MARK_END_SCALE         # raw eye width ~ 660
GAP = 26
LOCK_W = MARK_END_W + GAP + WORD_W * WORD_SCALE
LOCK_X0 = W / 2 - LOCK_W / 2
MARK_END_CX = LOCK_X0 + MARK_END_W / 2
WORD_X0 = LOCK_X0 + MARK_END_W + GAP

rnd = random.Random(11)
LINES = [(2 * math.pi * i / 36 + rnd.uniform(-.04, .04), rnd.uniform(.75, 1.25), rnd.uniform(5, 10)) for i in range(36)]

def state(t):
    """All animated values at time t (seconds). Kept in sync with Kotlin."""
    return dict(
        lash=eo3(prog(t, 0.00, 0.40)),
        open=eback(prog(t, 0.28, 0.42), 1.4),
        lower=eo3(prog(t, 0.45, 0.30)),
        pupil=eback(prog(t, 0.62, 0.30)),
        hlBig=eback(prog(t, 0.78, 0.25), 2.2),
        hlSmall=eback(prog(t, 0.86, 0.22), 2.2),
        burst=prog(t, 0.80, 0.55),
        move=eio3(prog(t, 1.30, 0.55)),
        word=[eo3(prog(t, 1.48 + 0.05 * i, 0.45)) for i in range(6)],
        fade=1 - prog(t, 2.35, 0.25),
    )

def frame_svg(t):
    s = state(t); e = eye_parts(); p = PAL
    scale = lerp(MARK_START_SCALE, MARK_END_SCALE, s["move"])
    cx = lerp(W / 2, MARK_END_CX, s["move"]); cy = H / 2
    T = f"translate({cx:.2f} {cy:.2f}) scale({scale:.4f}) translate({-RAW_CX} {-RAW_CY})"
    out = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{W}" height="{H}">',
           f'<rect width="{W}" height="{H}" fill="{BG}"/>', f'<g opacity="{s["fade"]:.3f}">']
    # focus-line burst (screen space, around mark centre)
    b = s["burst"]
    if 0 < b < 1:
        k = eo3(b); a = 1 - b
        for ang, lk, wd in LINES:
            r0 = (230 + 260 * k) * lk; r1 = r0 + 170 * (1 - k) * lk + 10
            ca, sa = math.cos(ang), math.sin(ang)
            tip = (cx + ca * r0, cy + sa * r0)
            e1 = (cx + ca * r1 - sa * wd, cy + sa * r1 + ca * wd); e2 = (cx + ca * r1 + sa * wd, cy + sa * r1 - ca * wd)
            out.append(f'<polygon points="{tip[0]:.1f},{tip[1]:.1f} {e1[0]:.1f},{e1[1]:.1f} {e2[0]:.1f},{e2[1]:.1f}" fill="{p["ivory"]}" opacity="{0.55*a:.3f}"/>')
    out.append(f'<g transform="{T}">')
    out.append(f'<defs><clipPath id="ic"><path d="{e["iris"]}"/></clipPath>'
               f'<clipPath id="lw"><rect x="200" y="250" width="{720*s["lash"]:.1f}" height="320"/></clipPath>'
               f'<clipPath id="lo"><rect x="{800-240*s["lower"]:.1f}" y="640" width="{240*s["lower"]:.1f}" height="120"/></clipPath></defs>')
    # iris group opens from under the lid (anchored at lid line y=418)
    o = s["open"]
    if o > 0:
        out.append(f'<g transform="translate(0 418) scale(1 {o:.4f}) translate(0 -418)">')
        out.append(f'<path d="{e["iris"]}" fill="{p["iris"]}"/>'
                   f'<g clip-path="url(#ic)"><path d="{e["dark"]}" fill="{p["irisDark"]}"/><path d="{e["light"]}" fill="{p["irisLight"]}"/></g>')
        pu = s["pupil"]
        if pu > 0:
            out.append(f'<g transform="translate(552 566) rotate({-120*(1-pu):.2f}) scale({pu:.4f}) translate(-552 -566)">'
                       f'<path d="{e["pupil"]}" fill="{p["ink"]}" stroke="{p["ink"]}" stroke-width="22" stroke-linejoin="round"/></g>')
        for key, cxh, cyh, frag in (("hlBig", 468, 482, e["hl_big"]), ("hlSmall", 626, 652, e["hl_small"])):
            v = s[key]
            if v > 0:
                out.append(f'<g fill="{p["ivory"]}" transform="translate({cxh} {cyh}) scale({v:.4f}) translate({-cxh} {-cyh})">{frag}</g>')
        out.append('</g>')
    out.append(f'<g clip-path="url(#lw)"><path d="{e["lash"]}" fill="{p["ivory"]}"/></g>')
    out.append(f'<g clip-path="url(#lo)"><path d="{e["lower"]}" fill="{p["ivory"]}"/></g>')
    out.append('</g>')
    # wordmark
    xs = []; x = 0
    wy = H / 2 - CAP * WORD_SCALE / 2
    for i, d in enumerate(WORD_PATHS):
        v = s["word"][i]
        if v <= 0: continue
        out.append(f'<g opacity="{v:.3f}" transform="translate({WORD_X0:.2f} {wy + 36*(1-v):.2f}) scale({WORD_SCALE})">'
                   f'<path d="{d}" fill="{p["ivory"]}" fill-rule="nonzero"/></g>')
    out.append('</g></svg>')
    return "".join(out)

if __name__ == "__main__":
    outdir = sys.argv[1]; fps = int(sys.argv[2]) if len(sys.argv) > 2 else 60
    fdir = os.path.join(outdir, "_frames"); os.makedirs(fdir, exist_ok=True)
    n = int(DURATION * fps) + 1
    for i in range(n):
        cairosvg.svg2png(bytestring=frame_svg(i / fps).encode(), write_to=f"{fdir}/f{i:04d}.png", output_width=540)
    for t, name in ((0.5, "mid-open"), (1.1, "burst"), (2.0, "lockup")):
        cairosvg.svg2png(bytestring=frame_svg(t).encode(), write_to=f"{outdir}/splash-still-{name}.png", output_width=540)
    print(n, "frames")
