"""Icones de rang frontlinemain, style tactique low poly (facettes ombrees).
Dessin en 512 px puis reduction : textures 64x64 (+ .mcmeta blur) et planche d'apercu.
Usage : python gen_rank_icons.py <dossier_textures> [planche.png]"""
import math, os, sys
from PIL import Image, ImageDraw, ImageFont, ImageFilter

S = 512
C = (256, 256)
LIGHT = (-0.55, -0.83)  # lumiere venant du haut-gauche
DARK = (18, 20, 24)
GUN = (52, 58, 66)
GOLD = (238, 190, 60)

def shade(c, f):
    return tuple(max(0, min(255, int(v * f))) for v in c)

def scale(poly, k, c=C):
    return [(c[0] + (x - c[0]) * k, c[1] + (y - c[1]) * k) for x, y in poly]

def centroid(poly):
    return (sum(p[0] for p in poly) / len(poly), sum(p[1] for p in poly) / len(poly))

def light_f(dx, dy, lo=0.62, hi=1.32):
    n = math.hypot(dx, dy) or 1
    dot = (dx / n) * LIGHT[0] + (dy / n) * LIGHT[1]
    return lo + (hi - lo) * (dot + 1) / 2

def facets(d, poly, color, inner=0.72, c=None, outline=True, rings=True):
    """Forme facettee : anneau biseaute + eventail central a facettes alternees."""
    c = c or centroid(poly)
    if outline:
        d.polygon(scale(poly, 1.0, c), fill=DARK)
        poly = scale(poly, 0.955, c)
    inn = scale(poly, inner, c)
    n = len(poly)
    for i in range(n):
        a, b = poly[i], poly[(i + 1) % n]
        ia, ib = inn[i], inn[(i + 1) % n]
        mx, my = (a[0] + b[0]) / 2 - c[0], (a[1] + b[1]) / 2 - c[1]
        d.polygon([a, b, ib, ia], fill=shade(color, light_f(mx, my)))
    if rings:
        for i in range(n):
            a, b = inn[i], inn[(i + 1) % n]
            mx, my = (a[0] + b[0]) / 2 - c[0], (a[1] + b[1]) / 2 - c[1]
            f = light_f(mx, my, 0.82, 1.14) * (1.04 if i % 2 == 0 else 0.95)
            d.polygon([a, b, c], fill=shade(color, f))

def chevron(d, y, color, w=96, h=60, t=34):
    l, r = (C[0] - w, y), (C[0] + w, y)
    pts = [l, (C[0], y + h), r, (r[0], y + t), (C[0], y + h + t), (l[0], y + t)]
    d.polygon(scale(pts, 1.08, (C[0], y + h / 2 + t / 2)), fill=DARK)
    d.polygon([l, (C[0], y + h), (C[0], y + h + t), (l[0], y + t)], fill=shade(color, 1.18))
    d.polygon([(C[0], y + h), r, (r[0], y + t), (C[0], y + h + t)], fill=shade(color, 0.86))

def star(n_points, cx, cy, r1, r2, rot=-90):
    pts = []
    for i in range(n_points * 2):
        r = r1 if i % 2 == 0 else r2
        a = math.radians(rot + i * 180 / n_points)
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    return pts

def faceted_star(d, pts, color, c):
    d.polygon(scale(pts, 1.1, c), fill=DARK)
    n = len(pts)
    for i in range(n):
        a, b = pts[i], pts[(i + 1) % n]
        mx, my = (a[0] + b[0]) / 2 - c[0], (a[1] + b[1]) / 2 - c[1]
        d.polygon([a, b, c], fill=shade(color, light_f(mx, my, 0.7, 1.3)))

def regular(n, r, rot=-90, c=C):
    return [(c[0] + r * math.cos(math.radians(rot + i * 360 / n)), c[1] + r * math.sin(math.radians(rot + i * 360 / n))) for i in range(n)]

SHIELD = [(256, 46), (404, 92), (418, 262), (256, 470), (94, 262), (108, 92)]

def icon(name):
    im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    if name == "bronze":
        col = (196, 124, 70)
        facets(d, regular(6, 200, -90), col, 0.74)
        chevron(d, 214, GUN)
    elif name == "argent":
        col = (196, 204, 216)
        facets(d, SHIELD, col, 0.74, c=(256, 230))
        chevron(d, 150, GUN)
        chevron(d, 236, GUN)
    elif name == "or":
        col = GOLD
        facets(d, SHIELD, col, 0.74, c=(256, 230))
        chevron(d, 120, GUN, h=52, t=30)
        chevron(d, 192, GUN, h=52, t=30)
        chevron(d, 264, GUN, h=52, t=30)
    elif name == "platine":
        # plaque octogonale gunmetal + etoile 4 branches platine + lames laterales
        for s in (-1, 1):
            blade = [(256 + s * 150, 190), (256 + s * 246, 150), (256 + s * 214, 250), (256 + s * 246, 330), (256 + s * 150, 300)]
            facets(d, blade, (70, 78, 88), 0.6)
        facets(d, regular(8, 178, -67.5), GUN, 0.8)
        faceted_star(d, star(4, 256, 256, 210, 70, -90), (170, 236, 230), C)
        faceted_star(d, star(4, 256, 256, 64, 26, -45), (240, 255, 252), C)
    elif name == "diamant":
        col = (86, 176, 255)
        gem = [(256, 34), (392, 120), (446, 210), (256, 478), (66, 210), (120, 120)]
        facets(d, gem, col, 0.58, c=(256, 200))
        table = [(200, 120), (312, 120), (360, 196), (256, 236), (152, 196)]
        d.polygon(table, fill=shade(col, 1.42))
        d.polygon([(200, 120), (256, 236), (152, 196)], fill=shade(col, 1.25))
    elif name == "elite":
        red = (214, 40, 62)
        # ailes anguleuses
        for s in (-1, 1):
            for k, (y, ln) in enumerate([(150, 236), (214, 222), (278, 196)]):
                feather = [(256 + s * 110, y), (256 + s * ln, y - 26 + k * 6), (256 + s * (ln - 30), y + 34), (256 + s * 110, y + 52)]
                facets(d, feather, (78, 86, 98) if k % 2 == 0 else (60, 66, 76), 0.55)
        facets(d, SHIELD, (40, 44, 52), 0.82, c=(256, 240))
        gem = [(256, 128), (326, 186), (326, 286), (256, 360), (186, 286), (186, 186)]
        facets(d, gem, red, 0.55, c=(256, 244))
        for i, x in enumerate((176, 256, 336)):
            y = 70 if i == 1 else 92
            faceted_star(d, star(5, x, y, 40 if i == 1 else 32, 16 if i == 1 else 13), GOLD, (x, y))
    return im

TIERS = ["bronze", "argent", "or", "platine", "diamant", "elite"]
ACCENT = {"bronze": (214, 140, 80), "argent": (210, 218, 230), "or": GOLD, "platine": (170, 236, 230),
          "diamant": (100, 190, 255), "elite": (230, 50, 72)}
ROMAN = ["I", "II", "III"]

def glow(size, color, radius):
    g = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    gd = ImageDraw.Draw(g)
    gd.ellipse([C[0] - radius, C[1] - radius, C[0] + radius, C[1] + radius], fill=color + (150,))
    return g.filter(ImageFilter.GaussianBlur(radius / 3))

def division(name, div):
    """div 0 = I, 1 = II, 2 = III : emblème + barrettes, II ajoute des lames, III un cadre et un halo."""
    acc = ACCENT[name]
    im = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    if div == 2:
        im.alpha_composite(glow(S, acc, 190))
    d = ImageDraw.Draw(im)
    if div >= 1:
        # lames laterales gunmetal a pointe coloree
        for s in (-1, 1):
            blade = [(256 + s * 120, 150), (256 + s * 238, 112), (256 + s * 210, 210), (256 + s * 238, 300), (256 + s * 120, 270)]
            facets(d, blade, (64, 72, 82), 0.6)
            tip = [(256 + s * 222, 120), (256 + s * 238, 112), (256 + s * 228, 150)]
            d.polygon(tip, fill=acc)
    if div == 2:
        # cadre octogonal + pointe superieure
        facets(d, regular(8, 236, -67.5), (44, 50, 58), 0.9, rings=False)
        d.polygon(regular(8, 212, -67.5), fill=(0, 0, 0, 0))
        spike = [(256, 6), (290, 70), (256, 92), (222, 70)]
        facets(d, spike, acc, 0.5, c=(256, 60))
    emb = icon(name).resize((int(S * 0.78), int(S * 0.78)), Image.LANCZOS)
    im.alpha_composite(emb, ((S - emb.width) // 2, 18))
    d = ImageDraw.Draw(im)
    # barrettes de division
    n = div + 1
    bw, gap = 74, 14
    x0 = 256 - (n * bw + (n - 1) * gap) / 2
    for i in range(n):
        x = x0 + i * (bw + gap)
        bar = [(x + 12, 422), (x + bw, 422), (x + bw - 12, 470), (x, 470)]
        d.polygon(scale(bar, 1.18, centroid(bar)), fill=DARK)
        d.polygon([(x + 12, 422), (x + bw, 422), (x + bw - 6, 446), (x + 6, 446)], fill=shade(acc, 1.2))
        d.polygon([(x + 6, 446), (x + bw - 6, 446), (x + bw - 12, 470), (x, 470)], fill=shade(acc, 0.82))
    return im

def thresholds(n, first, last):
    """Meme algorithme que le mod (BrConfig.rankThresholds) : pas geometriques de first a last."""
    t, total = [0], 0
    for i in range(n - 1):
        k = i / (n - 2) if n > 2 else 0
        step = first * (last / first) ** k
        total += step
        t.append(int(round(total / 5.0)) * 5)
    return t

out = sys.argv[1]
os.makedirs(out, exist_ok=True)
big = []
for ti, n in enumerate(TIERS):
    for dv in range(3):
        im = division(n, dv)
        big.append((n, dv, im))
        name = f"rank_{ti}_{dv}"
        im.resize((64, 64), Image.LANCZOS).save(os.path.join(out, name + ".png"))
        with open(os.path.join(out, name + ".png.mcmeta"), "w") as f:
            f.write('{"texture": {"blur": true, "clamp": true}}\n')

if len(sys.argv) > 2:
    cell = 150
    th = thresholds(len(big), 100, 600)
    cols = 3
    rows = len(TIERS)
    Wd = cols * (cell + 150) + 40
    Hd = rows * (cell + 20) + 40
    sheet = Image.new("RGBA", (Wd, Hd), (22, 24, 28, 255))
    sd = ImageDraw.Draw(sheet)
    here = os.path.dirname(os.path.abspath(__file__))
    try:
        font = ImageFont.truetype(os.path.join(here, "Oswald.ttf"), 26)
        small = ImageFont.truetype(os.path.join(here, "Oswald.ttf"), 16)
    except Exception:
        font = small = ImageFont.load_default()
    for i, (n, dv, im) in enumerate(big):
        r, c = i // 3, i % 3
        x = 20 + c * (cell + 150)
        y = 20 + r * (cell + 20)
        sheet.alpha_composite(im.resize((cell, cell), Image.LANCZOS), (x, y))
        sheet.alpha_composite(im.resize((32, 32), Image.LANCZOS), (x + cell + 10, y + cell - 40))
        sd.text((x + cell + 10, y + 30), f"{n.upper()} {ROMAN[dv]}", fill=ACCENT[n], font=font)
        sd.text((x + cell + 10, y + 66), f"{th[i]} RP", fill=(160, 160, 170), font=small)
    sheet.save(sys.argv[2])
