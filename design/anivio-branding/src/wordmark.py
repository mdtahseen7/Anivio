"""ANIVIO wordmark as plain polygons. Cap height 120, stroke 26, tracking 34."""
CAP = 120
def _A(x): return [[(x+41,0),(x+69,0),(x+110,120),(x+84,120),(x+55,36),(x+26,120),(x,120)]], 110
def _V(x): return [[(x,0),(x+26,0),(x+55,84),(x+84,0),(x+110,0),(x+69,120),(x+41,120)]], 110
def _N(x): return [[(x,0),(x+24,0),(x+24,120),(x,120)],[(x+68,0),(x+92,0),(x+92,120),(x+68,120)],[(x,0),(x+28,0),(x+92,120),(x+64,120)]], 92
def _I(x): return [[(x,0),(x+24,0),(x+24,120),(x,120)]], 24
def _O(x): return [("ring", x+60, 60, 60, 34)], 120
TRACK = 34
def letters():
    out=[]; x=0
    for f in (_A,_N,_I,_V,_I,_O):
        shapes,w=f(x); out.append(shapes); x+=w+TRACK
    return out, x-TRACK   # list per letter, total width

def shape_path(sh):
    if sh[0]=="ring":
        _,cx,cy,r,ri=sh
        return (f"M {cx-r} {cy} A {r} {r} 0 1 0 {cx+r} {cy} A {r} {r} 0 1 0 {cx-r} {cy} Z "
                f"M {cx-ri} {cy} A {ri} {ri} 0 1 1 {cx+ri} {cy} A {ri} {ri} 0 1 1 {cx-ri} {cy} Z")
    return "M "+" L ".join(f"{a} {b}" for a,b in sh)+" Z"

def letter_paths():
    ls,w=letters(); return [" ".join(shape_path(s) for s in L) for L in ls], w
