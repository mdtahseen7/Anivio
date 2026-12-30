"""Anivio 'Gaze' mark: a cel-shaded anime eye whose pupil is a play button.
Pure vector geometry, 1024 design canvas, centred on (512,512)."""

PAL = dict(ink="#0E0C15", ivory="#F6EEFF", iris="#A98BFF", irisDark="#5B3FD0", irisLight="#D9CCFF", accent="#FF5A4E")

def eye_parts(p=PAL):
    """Returns dict of named SVG fragments in the raw (untransformed) eye space."""
    lash = ('M 226 522 C 300 396 480 316 650 328 C 742 334 796 350 834 334 '
            'L 890 312 L 850 368 C 856 402 852 440 836 478 '
            'C 792 438 690 414 560 418 C 430 422 316 462 226 522 Z')
    spike = 'M 0 0 Z'
    lower = ('M 596 726 C 668 718 728 696 772 662 L 782 676 '
             'C 738 716 676 742 596 744 Z')
    iris_c = (540, 548); rx, ry = 150, 178
    iris = f'M {iris_c[0]-rx} {iris_c[1]} a {rx} {ry} 0 1 0 {2*rx} 0 a {rx} {ry} 0 1 0 {-2*rx} 0 Z'
    dark = 'M 360 360 L 720 360 L 720 488 C 640 462 450 462 360 496 Z'
    light = 'M 400 640 C 470 690 610 690 690 630 L 700 760 L 390 760 Z'
    # play pupil (rounded via stroke join)
    pc = (552, 566); h = 150; w = h * 0.88; x0 = pc[0] - w * 0.42
    pupil = f'M {x0:.1f} {pc[1]-h/2:.1f} L {x0:.1f} {pc[1]+h/2:.1f} L {x0+w:.1f} {pc[1]:.1f} Z'
    hl_big = '<ellipse cx="468" cy="482" rx="44" ry="36" transform="rotate(-28 468 482)"/>'
    hl_small = '<circle cx="626" cy="652" r="15"/>'
    return dict(lash=lash, spike=spike, lower=lower, iris=iris, dark=dark, light=light,
                pupil=pupil, hl_big=hl_big, hl_small=hl_small, iris_c=iris_c, rx=rx, ry=ry)

# raw eye bbox ~ x 236..846, y 296..746 -> centre (541, 521)
RAW_CX, RAW_CY = 549, 517

def mark_group(scale=0.88, p=PAL, mono=None, cx=512, cy=512):
    e = eye_parts(p)
    c = (lambda k: mono) if mono else (lambda k: p[k])
    t = f'translate({cx} {cy}) scale({scale}) translate({-RAW_CX} {-RAW_CY})'
    if mono:
        # single-colour version: lash, lower lid, iris ring with play cut out
        return (f'<g transform="{t}" fill="{mono}">'
                f'<path d="{e["lash"]}"/><path d="{e["spike"]}"/><path d="{e["lower"]}"/>'
                f'<path fill-rule="evenodd" d="{e["iris"]} {e["pupil"]}"/></g>')
    return (f'<g transform="{t}">'
            f'<defs><clipPath id="irisclip"><path d="{e["iris"]}"/></clipPath></defs>'
            f'<path d="{e["iris"]}" fill="{c("iris")}"/>'
            f'<g clip-path="url(#irisclip)"><path d="{e["dark"]}" fill="{c("irisDark")}"/>'
            f'<path d="{e["light"]}" fill="{c("irisLight")}"/></g>'
            f'<path d="{e["pupil"]}" fill="{c("ink")}" stroke="{c("ink")}" stroke-width="22" stroke-linejoin="round"/>'
            f'<g fill="{c("ivory")}">{e["hl_big"]}{e["hl_small"]}</g>'
            f'<path d="{e["lash"]}" fill="{c("ivory")}"/><path d="{e["spike"]}" fill="{c("ivory")}"/>'
            f'<path d="{e["lower"]}" fill="{c("ivory")}"/></g>')

def icon_svg(bg=None, scale=0.88, p=PAL, mono=None, size=1024):
    bgrect = f'<rect width="1024" height="1024" fill="{bg}"/>' if bg else ''
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024" width="{size}" height="{size}">'
            f'{bgrect}{mark_group(scale, p, mono)}</svg>')
