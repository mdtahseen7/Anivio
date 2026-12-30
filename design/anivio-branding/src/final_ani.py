"""Final Anivio branding: アニ mark, white rounded strokes, red play wedge.
Writes icon exports in repo paths, the Compose splash (code-generated from the same geometry),
and a preview video. Usage: final_ani.py <out_dir> <app_font.ttf>"""
import sys, os, io, json, subprocess, shutil, re
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import cairosvg
from PIL import Image, ImageDraw
import ani
from fontword import word_path
from splash import prog, eo3, eio3, eback, lerp
from fontTools.ttLib import TTFont
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen

OUT, FONT = sys.argv[1], sys.argv[2]
BG = ani.APP_BG; FG = ani.WHITE; ACC = ani.RED
SPLASH_BG = "#020200"          # AvSplashBackground in the app (kept, a test asserts it)
ICON_SCALE, ICON_SOFT = 0.66, 35.2
IOS_SCALE = 0.80
P = ani.P
def path(*a):
    p = os.path.join(OUT, *a); os.makedirs(os.path.dirname(p), exist_ok=True); return p
def render(svg, w): return Image.open(io.BytesIO(cairosvg.svg2png(bytestring=svg.encode(), output_width=w))).convert("RGBA")
def masked(im, kind):
    s = im.size[0]; m = Image.new("L", (s*4, s*4), 0); d = ImageDraw.Draw(m)
    if kind == "round": d.ellipse((0, 0, s*4-1, s*4-1), fill=255)
    else: d.rounded_rectangle((0, 0, s*4-1, s*4-1), radius=int(s*4*0.2), fill=255)
    m = m.resize((s, s), Image.LANCZOS); o = Image.new("RGBA", (s, s), (0, 0, 0, 0)); o.paste(im, (0, 0), m); return o

# ------------------------------------------------------------------ icons
RES = "drop-in/composeApp/src/androidMain/res"
pr = ani.parts("wedge")
def poly_d(pts): return "M " + " L ".join(f"{x:g},{y:g}" for x, y in pts) + " Z"
SHAPES = [("a_bar", poly_d(pr["a_bar"]), "fg"), ("a_hook", poly_d(pr["a_hook"]), "fg"), ("a_leg", pr["a_leg"], "fg"),
          ("n_top", poly_d(pr["n_top"]), "fg"), ("n_low", poly_d(pr["n_low"]), "acc")]
grp = (f'android:pivotX="{ani.BBOX_CX}" android:pivotY="{ani.BBOX_CY}" android:scaleX="{ICON_SCALE}" android:scaleY="{ICON_SCALE}" '
       f'android:translateX="{512-ani.BBOX_CX}" android:translateY="{512-ani.BBOX_CY}"')
head = ('<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" '
        'android:viewportWidth="1024" android:viewportHeight="1024">\n')
def vd(colors):
    body = "".join(f'        <path android:fillColor="{colors[c]}" android:strokeColor="{colors[c]}" android:strokeWidth="{ICON_SOFT}" '
                   f'android:strokeLineJoin="round" android:pathData="{d}" />\n' for _, d, c in SHAPES)
    return head + f"    <group {grp}>\n" + body + "    </group>\n</vector>\n"
open(path(RES, "drawable", "ic_launcher_anivio_foreground.xml"), "w").write(vd({"fg": FG, "acc": ACC}))
open(path(RES, "drawable", "ic_launcher_anivio_monochrome.xml"), "w").write(vd({"fg": "#FFFFFFFF", "acc": "#FFFFFFFF"}))
open(path(RES, "mipmap-anydpi-v26", "ic_launcher_anivio.xml"), "w").write(
    '<?xml version="1.0" encoding="utf-8"?>\n<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
    '    <background android:drawable="@color/anivio_icon_background" />\n'
    '    <foreground android:drawable="@drawable/ic_launcher_anivio_foreground" />\n'
    '    <monochrome android:drawable="@drawable/ic_launcher_anivio_monochrome" />\n</adaptive-icon>\n')
open(path(RES, "values", "colors_anivio_icon.xml"), "w").write(
    f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <color name="anivio_icon_background">{BG}</color>\n</resources>\n')
full = render(ani.icon(BG, FG, ACC, ICON_SCALE, "wedge", soft=ICON_SOFT), 1024)
c = int(1024*18/108); legacy = full.crop((c, c, 1024-c, 1024-c))
for dens, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
    big = legacy.resize((px, px), Image.LANCZOS)
    masked(big, "square").save(path(RES, f"mipmap-{dens}", "ic_launcher_anivio.png"))
    masked(big, "round").save(path(RES, f"mipmap-{dens}", "ic_launcher_anivio_round.png"))
legacy.resize((512, 512), Image.LANCZOS).convert("RGB").save(path("drop-in/store", "anivio-play-store-512.png"))
legacy.resize((512, 512), Image.LANCZOS).convert("RGB").save(path("drop-in/composeApp/src/commonMain/composeResources/drawable", "app_icon_anivio.png"))
ios_dir = "drop-in/iosApp/iosApp/Assets.xcassets/AppIconAnivio.appiconset"
render(ani.icon(BG, FG, ACC, IOS_SCALE, "wedge", soft=ICON_SOFT), 1024).convert("RGB").save(path(ios_dir, "app-icon-1024.png"))
json.dump({"images": [{"filename": "app-icon-1024.png", "idiom": "universal", "platform": "ios", "size": "1024x1024"},
                      {"appearances": [{"appearance": "luminosity", "value": "dark"}], "idiom": "universal", "platform": "ios", "size": "1024x1024"},
                      {"appearances": [{"appearance": "luminosity", "value": "tinted"}], "idiom": "universal", "platform": "ios", "size": "1024x1024"}],
           "info": {"author": "xcode", "version": 1}}, open(path(ios_dir, "Contents.json"), "w"), indent=2)
open(path("svg", "anivio-icon-full.svg"), "w").write(ani.icon(BG, FG, ACC, ICON_SCALE, "wedge", soft=ICON_SOFT))
open(path("svg", "anivio-icon-foreground.svg"), "w").write(ani.icon(None, FG, ACC, ICON_SCALE, "wedge", soft=ICON_SOFT))
open(path("svg", "anivio-icon-monochrome.svg"), "w").write(ani.icon(None, "#FFFFFF", "#FFFFFF", ICON_SCALE, "wedge", soft=ICON_SOFT))
open(path("svg", "anivio-mark.svg"), "w").write(ani.icon(None, FG, ACC, 1.5, "wedge", soft=ICON_SOFT))

# ------------------------------------------------------------------ splash geometry + timeline
W, H = 1080, 2340
SOFT = 22.0
START, END = 0.62, 0.62
f = TTFont(FONT); gs = f.getGlyphSet(); cmap = f.getBestCmap(); upm = f["head"].unitsPerEm; CAP = 1400.0
TRACK = 0.06 * upm
letters = []; x = 0.0
for ch in "ANIVIO":
    g = cmap[ord(ch)]; pen = SVGPathPen(gs); gs[g].draw(TransformPen(pen, (1, 0, 0, -1, x, CAP)))
    # make the implicit lineto after a moveto explicit, for strict path parsers
    letters.append(re.sub(r'M(-?[\d.]+) (-?[\d.]+) (?=-?\d)', r'M\1 \2L', pen.getCommands())); x += gs[g].width + TRACK
_, WB, _ = word_path(FONT)
WS = 120.0 / CAP                       # wordmark cap height 120 design px
WORD_W = (WB[2] - WB[0]) * WS
MARK_W = 600 * END; GAP = 44
LOCK_W = MARK_W + GAP + WORD_W
MARK_END_DX = -LOCK_W / 2 + MARK_W / 2            # relative to screen centre
WORD_DX = -LOCK_W / 2 + MARK_W + GAP - WB[0] * WS
CLIPS = dict(a_bar=(230, 300, 350, 120, "x"), a_hook=(380, 390, 210, 145, "y"), a_leg=(220, 390, 240, 375, "y"),
             n_top=(610, 400, 185, 110, "x"))
def state(t):
    # only the アニ mark: written in stroke order, wedge shoots out, a short hold, then fade
    return dict(a_bar=eo3(prog(t, 0.05, 0.20)), a_hook=eo3(prog(t, 0.20, 0.16)), a_leg=eo3(prog(t, 0.30, 0.28)),
                n_top=eo3(prog(t, 0.55, 0.15)), n_low=eback(prog(t, 0.68, 0.30), 2.0),
                move=0.0, word=[0.0]*6, fade=1 - prog(t, 1.60, 0.25))  # keep in sync with FADE_START / FADE_LEN
DURATION = 1.9
FADE_START, FADE_LEN = 1.60, 0.25

def frame_svg(t):
    s = state(t); sc = lerp(START, END, s["move"]); cx = W/2 + MARK_END_DX * s["move"]; cy = H/2
    T = f"translate({cx:.2f} {cy:.2f}) scale({sc:.4f}) translate({-ani.BBOX_CX} {-ani.BBOX_CY})"
    o = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{W}" height="{H}"><rect width="{W}" height="{H}" fill="{SPLASH_BG}"/>',
         f'<g opacity="{s["fade"]:.3f}"><g transform="{T}"><defs>']
    for k, (x0, y0, w, h, ax) in CLIPS.items():
        v = s[k]; ww, hh = (w*v, h) if ax == "x" else (w, h*v)
        o.append(f'<clipPath id="c_{k}"><rect x="{x0}" y="{y0}" width="{ww:.2f}" height="{hh:.2f}"/></clipPath>')
    o.append('</defs>')
    for k, d, col in SHAPES[:4]:
        o.append(f'<g clip-path="url(#c_{k})"><path d="{d}" fill="{FG}" stroke="{FG}" stroke-width="{SOFT}" stroke-linejoin="round"/></g>')
    v = s["n_low"]
    if v > 0:
        o.append(f'<g transform="translate(596 680) scale({v:.4f} 1) translate(-596 -680)"><path d="{SHAPES[4][1]}" fill="{ACC}" stroke="{ACC}" stroke-width="{SOFT}" stroke-linejoin="round"/></g>')
    o.append('</g>')
    wy = cy - 60
    for i, d in enumerate(letters):
        k = s["word"][i]
        if k > 0:
            o.append(f'<g opacity="{k:.3f}" transform="translate({W/2 + WORD_DX:.2f} {wy + 36*(1-k):.2f}) scale({WS:.6f})"><path d="{d}" fill="{FG}"/></g>')
    o.append('</g></svg>')
    return "".join(o)

fd = path("splash", "_frames", "x"); fd = os.path.dirname(fd)
for i in range(int(DURATION*60) + 1):
    cairosvg.svg2png(bytestring=frame_svg(i/60).encode(), write_to=f"{fd}/f{i:04d}.png", output_width=540)
for t, n in ((0.45, "writing"), (0.78, "wedge"), (1.3, "final")):
    cairosvg.svg2png(bytestring=frame_svg(t).encode(), write_to=path("splash", f"splash-still-{n}.png"), output_width=540)
sd = os.path.join(OUT, "splash")
subprocess.run(["ffmpeg", "-v", "error", "-y", "-framerate", "60", "-i", f"{fd}/f%04d.png", "-c:v", "libx264", "-pix_fmt", "yuv420p",
                "-crf", "18", "-movflags", "+faststart", f"{sd}/anivio-splash-preview.mp4"], check=True)
subprocess.run(["ffmpeg", "-v", "error", "-y", "-framerate", "60", "-i", f"{fd}/f%04d.png", "-vf",
                "fps=30,scale=360:-1:flags=lanczos,split[a][b];[a]palettegen=max_colors=32[p];[b][p]paletteuse", f"{sd}/anivio-splash-preview.gif"], check=True)
shutil.rmtree(fd, ignore_errors=True)

# ------------------------------------------------------------------ Kotlin (generated from the same numbers)
def kpts(pts): return ", ".join(f"{x:g}f, {y:g}f" for x, y in pts)
clip_lines = "\n".join(f'    ClipReveal({x0}f, {y0}f, {w}f, {h}f, horizontal = {"true" if ax == "x" else "false"}),' for (x0, y0, w, h, ax) in CLIPS.values())
letter_lines = "\n".join(f'    "{d}",' for d in letters)
kt = open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "AnivioSplash.kt.tmpl")).read()
for k, v in dict(BBOX_CX=f"{ani.BBOX_CX:g}", BBOX_CY=f"{ani.BBOX_CY:g}", START=f"{START}", END=f"{END}",
                 MARK_END_DX=f"{MARK_END_DX:.2f}", WORD_DX=f"{WORD_DX:.2f}", WS=f"{WS:.6f}", SOFT=f"{SOFT:g}",
                 A_BAR=kpts(pr["a_bar"]), A_HOOK=kpts(pr["a_hook"]), N_TOP=kpts(pr["n_top"]), N_LOW=kpts(pr["n_low"]),
                 A_LEG=pr["a_leg"], CLIPS=clip_lines).items():
    kt = kt.replace("{{" + k + "}}", v)
assert "{{" not in kt
open(path("drop-in/composeApp/src/commonMain/kotlin/com/nuvio/app/core/ui", "AnivioSplash.kt"), "w").write(kt)
print("ok", MARK_END_DX, WORD_DX)
