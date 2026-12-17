#!/usr/bin/env python3
"""Genere le spawn de Noel 200x200 en datapack (server/datapacks/fl_noel).

Lancement sur le serveur : /reload puis /function noel:build (construit en plusieurs etapes,
une toutes les 2 s, pour ne pas geler le serveur). /function noel:tp pour y aller.
Aussi : un apercu vu de dessus (--preview chemin.png).

Plan (coordonnees locales, centre 0,0, sol y=0) :
  centre : sapin geant (~42 blocs) avec guirlandes lumineuses et etoile, place ronde, cadeaux
  est    : patinoire (glace compactee) entouree de barrieres et lanternes
  ouest  : parcours en spirale qui monte jusqu'a une plateforme d'arrivee (recompense du jour)
  nord   : marche de Noel (chalets)
  sud    : point de spawn, panneaux d'accueil
  bord   : rangee de sapins, mur invisible
"""
import math
import random
import sys
from pathlib import Path

CX, CY, CZ = 3000, 100, 3000
HALF = 100
ROOT = Path(__file__).resolve().parent.parent / "server" / "datapacks" / "fl_noel"
SPAWN = (0, 1, 84)
PARKOUR_END = None  # rempli par parkour()

rng = random.Random(25)
V = {}  # (x, y, z) local -> bloc


BASE = 0  # hauteur du sol sous l'objet en cours (relief)


def put(x, y, z, b):
    V[(x, y + BASE, z)] = b


# ---------------------------------------------------------------- relief

MOUNT = (-61, 63, 35, 46)  # centre x, z, rayon, hauteur
# zones gardees a plat (sol y=0) : rectangles (x1, z1, x2, z2) et cercles (x, z, r)
FLAT_RECTS = [(-3, 20, 3, 78), (20, -3, 34, 3), (-34, -2, -20, 2), (-3, -56, 3, -20), (-48, -82, 48, -50),
              (28, -22, 90, 22), (42, 49, 75, 71), (53, -86, 66, -76), (-78, -86, -65, -76), (-38, 38, -26, 48)]
FLAT_CIRCLES = [(0, 0, 27), (-58, 0, 32), (0, 84, 11), (66, -66, 6), (48, -66, 5), (-62, -64, 6), (-22, 58, 6), (-20, 74, 5)]
H = {}
TRAIL = set()


def _dist_flat(x, z):
    d = 1e9
    for (x1, z1, x2, z2) in FLAT_RECTS:
        dx = max(x1 - x, 0, x - x2)
        dz = max(z1 - z, 0, z - z2)
        d = min(d, math.hypot(dx, dz))
    for (cx, cz, r) in FLAT_CIRCLES:
        d = min(d, max(0.0, math.hypot(x - cx, z - cz) - r))
    return d


def relief():
    """Plaines douces (0 a 4 blocs) + montagne au sud-ouest ; a plat sous les constructions."""
    waves = [(rng.uniform(0.02, 0.06), rng.uniform(0.02, 0.06), rng.uniform(0, 6.3), rng.uniform(0.6, 1.2)) for _ in range(5)]
    mx, mz, mr, mh = MOUNT
    for x in range(-HALF, HALF):
        for z in range(-HALF, HALF):
            mask = min(1.0, _dist_flat(x, z) / 9.0)
            mask = mask * mask * (3 - 2 * mask)
            edge = min(1.0, (HALF - 2 - max(abs(x + 0.5), abs(z + 0.5))) / 6.0)
            n = sum(a * math.sin(x * fx + z * fz + ph) for (fx, fz, ph, a) in waves)
            plain = max(0.0, 1.6 + n)  # ~0..4
            d = math.hypot(x - mx, z - mz) / mr
            m = 0.0
            if d < 1:
                rough = 1 + 0.12 * math.sin(x * 0.4 + z * 0.3) + 0.08 * math.sin(z * 0.7 - x * 0.2)
                m = mh * (1 - d) ** 1.35 * rough
            H[(x, z)] = int(round(max(plain * mask * max(edge, 0), m * max(mask, 0.0) if d < 1 else 0)))


def height(x, z):
    return H.get((x, z), 0)


def on(x, z):
    global BASE
    BASE = height(x, z)


def terrain():
    """Pose le sol en relief (avant le decor, qui l'ecrase)."""
    global BASE
    BASE = 0
    for (x, z), h in H.items():
        if h <= 0:
            continue
        steep = max(abs(h - height(x + dx, z + dz)) for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
        for y in range(1, h + 1):
            if (x, y, z) in V:
                continue
            if y == h:
                b = "minecraft:stone" if steep >= 3 and h < 26 else "minecraft:snow_block"
            elif y >= h - 2:
                b = "minecraft:andesite" if steep >= 2 else "minecraft:dirt"
            else:
                b = "minecraft:stone"
            V[(x, y, z)] = b


def mountain_trail():
    """Sentier en spirale jusqu'au belvedere du sommet."""
    global BASE
    BASE = 0
    mx, mz, mr, mh = MOUNT
    ang0 = math.atan2(40 - MOUNT[1], -30 - MOUNT[0])  # pied cote est-nord-est (vers le spawn)
    steps = 520
    last = None
    for i in range(steps):
        p = i / steps
        r = (mr - 4) * (1 - p) + 3.5 * p
        a = ang0 - p * 2 * math.pi * 1.6
        x = round(mx + math.cos(a) * r)
        z = round(mz + math.sin(a) * r)
        if (x, z) == last:
            continue
        last = (x, z)
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                h = height(x + dx, z + dz)
                TRAIL.add((x + dx, z + dz))
                if h > 0:
                    V[(x + dx, h, z + dz)] = rng.choice(["minecraft:cobblestone", "minecraft:gravel", "minecraft:stone_bricks"])
                    for y in range(h + 1, h + 3):
                        V.pop((x + dx, y, z + dz), None)
        if i % 30 == 15:
            on(x + 2, z + 2)
            lamp(x + 2, z + 2, 2)
    # belvedere : sommet aplani
    top = height(mx, mz)
    for x in range(mx - 5, mx + 6):
        for z in range(mz - 5, mz + 6):
            if math.hypot(x - mx, z - mz) <= 5:
                for y in range(top + 1, top + 8):
                    V.pop((x, y, z), None)
                V[(x, top, z)] = "minecraft:stone_bricks" if math.hypot(x - mx, z - mz) < 4 else "minecraft:polished_andesite"
                if 4.4 < math.hypot(x - mx, z - mz) <= 5:
                    V[(x, top + 1, z)] = "minecraft:spruce_fence"
    BASE = top
    tree(mx, mz - 1, 9, 3, lights=0.15)
    star(mx, BASE + 9, mz - 1) if False else None
    lamp(mx + 3, mz + 3, 2)
    lamp(mx - 3, mz + 3, 2)
    sign(mx, 1, mz + 3, ["BELVEDERE", "Vue sur tout", "le spawn"], rot=8)
    BASE = 0


def leaves():
    return "minecraft:spruce_leaves[persistent=true]"


# ---------------------------------------------------------------- sol et chemins

PAVE = ["minecraft:stone_bricks", "minecraft:stone_bricks", "minecraft:polished_andesite", "minecraft:cracked_stone_bricks"]


def disc(cx, cz, r, b, y=0):
    for x in range(int(cx - r) - 1, int(cx + r) + 2):
        for z in range(int(cz - r) - 1, int(cz + r) + 2):
            if (x - cx) ** 2 + (z - cz) ** 2 <= r * r:
                put(x, y, z, b() if callable(b) else b)


def path(x1, z1, x2, z2, w=2):
    n = max(abs(x2 - x1), abs(z2 - z1))
    for i in range(n + 1):
        x = round(x1 + (x2 - x1) * i / n)
        z = round(z1 + (z2 - z1) * i / n)
        for dx in range(-w, w + 1):
            for dz in range(-w, w + 1):
                put(x + dx, 0, z + dz, rng.choice(PAVE))


def lamp(x, z, h=3):
    for y in range(1, h + 1):
        put(x, y, z, "minecraft:spruce_fence")
    put(x, h + 1, z, "minecraft:lantern")


def lamps_along(x1, z1, x2, z2, off=3, step=8):
    n = max(abs(x2 - x1), abs(z2 - z1))
    px, pz = (0, off) if abs(x2 - x1) > abs(z2 - z1) else (off, 0)
    for i in range(4, n, step):
        x = round(x1 + (x2 - x1) * i / n)
        z = round(z1 + (z2 - z1) * i / n)
        lamp(x + px, z + pz)
        lamp(x - px, z - pz)


# ---------------------------------------------------------------- sapins

LIGHTS = ["minecraft:ochre_froglight", "minecraft:pearlescent_froglight", "minecraft:verdant_froglight",
          "minecraft:shroomlight", "minecraft:glowstone", "minecraft:sea_lantern"]


def tree(cx, cz, height, base_r, trunk=1, lights=0.0, garland=False):
    """Sapin en etages : chaque etage s'evase puis se resserre (dents de scie)."""
    t0 = -(trunk // 2)
    for y in range(1, height - 1):
        for dx in range(t0, t0 + trunk):
            for dz in range(t0, t0 + trunk):
                put(cx + dx, y, cz + dz, "minecraft:spruce_log")
    start = max(2, height // 8)
    tiers = max(3, height // 7)
    span = height - start
    for y in range(start, height + 1):
        k = (y - start) / span  # 0 en bas, 1 en haut
        tier_pos = (k * tiers) % 1.0
        r = base_r * (1 - k) * (0.62 + 0.38 * (1 - tier_pos)) + 0.6
        ri = int(r) + 1
        for dx in range(-ri, ri + 1):
            for dz in range(-ri, ri + 1):
                d = math.hypot(dx, dz)
                if d > r:
                    continue
                inner = d < r - 1.6 and y < height - 2
                if inner and abs(dx) > trunk and abs(dz) > trunk:
                    continue  # creux : moins de blocs
                b = leaves()
                if lights and not inner and rng.random() < lights:
                    b = rng.choice(LIGHTS)
                if garland:
                    ang = math.atan2(dz, dx)
                    spiral = (ang / (2 * math.pi) + y / 9.0) % 1.0
                    if not inner and d > r - 1.2 and spiral < 0.06:
                        b = "minecraft:red_wool" if (y // 2) % 2 else "minecraft:gold_block"
                put(cx + dx, y, cz + dz, b)
    return height


def star(cx, top, cz):
    """Etoile a la pointe : branches dans les deux plans verticaux."""
    c = top + 3
    put(cx, c, cz, "minecraft:glowstone")
    for d in range(1, 4):
        for (ax, ay, az) in [(1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)]:
            if d == 3 and ay != 0:
                continue
            put(cx + ax * d, c + ay * d, cz + az * d, "minecraft:gold_block" if d > 1 else "minecraft:glowstone")
    for (ax, ay) in [(1, 1), (-1, 1), (1, -1), (-1, -1)]:
        put(cx + ax, c + ay, cz, "minecraft:gold_block")
        put(cx, c + ay, cz + ax, "minecraft:gold_block")
    put(cx, c + 4, cz, "minecraft:end_rod")


# ---------------------------------------------------------------- decor

GIFT_COLORS = ["red", "blue", "green", "purple", "orange", "light_blue", "magenta", "yellow"]


def gift(x, z, size=2):
    c = rng.choice(GIFT_COLORS)
    rib = "white" if c != "yellow" else "red"
    for dx in range(size):
        for dz in range(size):
            for y in range(1, size + 1):
                put(x + dx, y, z + dz, f"minecraft:{c}_wool")
            put(x + dx, size + 1, z + dz, f"minecraft:{rib}_carpet")


def snowman(x, z):
    put(x, 1, z, "minecraft:snow_block")
    put(x, 2, z, "minecraft:snow_block")
    put(x, 3, z, "minecraft:carved_pumpkin[facing=south]")


def sign(x, y, z, lines, rot=8, wood="spruce", wall=None):
    msgs = ",".join("'{\"text\":\"%s\",\"bold\":%s}'" % (l.replace('"', ''), "true" if i == 0 else "false")
                    for i, l in enumerate((lines + ["", "", "", ""])[:4]))
    state = f"[facing={wall}]" if wall else f"[rotation={rot}]"
    kind = f"{wood}_wall_sign" if wall else f"{wood}_sign"
    put(x, y, z, f"minecraft:{kind}{state}{{front_text:{{color:\"white\",has_glowing_text:1b,messages:[{msgs}]}}}}")


def chalet(x0, z0, w=11, d=8, roof="red", label=None, h=4):
    """Chalet de marche ouvert vers le sud (z croissant), comptoir devant, toit a deux pans raye."""
    half = (w - 1) // 2
    for x in range(x0, x0 + w):
        for z in range(z0, z0 + d):
            put(x, 0, z, "minecraft:spruce_planks")
            edge_x = x in (x0, x0 + w - 1)
            back = z == z0
            corner = edge_x and z in (z0, z0 + d - 1)
            if edge_x or back:
                for y in range(1, h + 1):
                    if corner:
                        b = "minecraft:stripped_spruce_log"
                    elif back and y in (2, 3) and (x - x0) % 3 == 1:
                        b = "minecraft:glass_pane"
                    else:
                        b = "minecraft:spruce_planks"
                    put(x, y, z, b)
        rx = min(x - x0, x0 + w - 1 - x)
        col = roof if (x - x0) % 2 == 0 else "white"
        for z in range(z0 - 1, z0 + d + 1):
            put(x, h + 1 + rx, z, f"minecraft:{col}_wool")
            if rx == half:
                put(x, h + 2 + rx, z, "minecraft:snow_block")
        # pignons
        for y in range(h + 1, h + 1 + rx):
            put(x, y, z0, "minecraft:spruce_planks")
            put(x, y, z0 + d - 1, "minecraft:spruce_planks" if y > h + 1 else "minecraft:spruce_planks")
        if x in (x0, x0 + w - 1) or (x - x0) % 4 == 2:
            put(x, h, z0 + d, "minecraft:lantern[hanging=true]")
    # ouverture devant, comptoir, deco interieure
    for x in range(x0 + 1, x0 + w - 1):
        for y in range(1, h + 1 + half):
            if y <= h:
                V.pop((x, y, z0 + d - 1), None)
        put(x, 1, z0 + d - 2, "minecraft:spruce_slab[type=top]")
        put(x, h + 1, z0 + d - 1, "minecraft:spruce_planks")
    for x in range(x0 + 1, x0 + w - 1, 2):
        put(x, 1, z0 + 1, "minecraft:barrel[facing=up]")
        put(x + 1, 1, z0 + 1, rng.choice(["minecraft:red_wool", "minecraft:green_wool", "minecraft:white_wool"]))
        put(x, 2, z0 + 1, "minecraft:lantern")
    if label:
        sign(x0 + w // 2, h + 1, z0 + d, label, wall="south")


def cabin(x0, z0, w=9, d=7):
    """Cabane en rondins avec cheminee qui fume (feu de camp sur le conduit)."""
    for x in range(x0, x0 + w):
        for z in range(z0, z0 + d):
            put(x, 0, z, "minecraft:spruce_planks")
            if x in (x0, x0 + w - 1) or z in (z0, z0 + d - 1):
                for y in range(1, 5):
                    b = "minecraft:spruce_log" if (x in (x0, x0 + w - 1) and z in (z0, z0 + d - 1)) else "minecraft:stripped_spruce_log"
                    if y in (2, 3) and ((z in (z0, z0 + d - 1) and (x - x0) in (2, w - 3)) or (x in (x0, x0 + w - 1) and z == z0 + d // 2)):
                        b = "minecraft:glass_pane"
                    put(x, y, z, b)
    for y in (1, 2):
        V.pop((x0 + w // 2, y, z0 + d - 1), None)
    put(x0 + w // 2, 3, z0 + d, "minecraft:lantern[hanging=true]") if False else None
    put(x0 + w // 2 + 1, 3, z0 + d, "minecraft:lantern")
    half = d // 2
    for z in range(z0 - 1, z0 + d + 1):
        rz = min(z - z0 + 1, z0 + d - z)
        for x in range(x0 - 1, x0 + w + 1):
            put(x, 4 + rz, z, "minecraft:spruce_planks" if rz < half + 1 else "minecraft:dark_oak_planks")
            put(x, 5 + rz, z, "minecraft:snow[layers=2]")
    for z in range(z0 + 1, z0 + d - 1):
        for y in range(5, 5 + min(z - z0, z0 + d - 1 - z)):
            put(x0, y, z, "minecraft:spruce_planks")
            put(x0 + w - 1, y, z, "minecraft:spruce_planks")
    cx = x0 + w - 2
    for y in range(1, 10):
        put(cx, y, z0 + 1, "minecraft:cobblestone" if y < 9 else "minecraft:campfire[lit=true]")
    put(x0 + 2, 1, z0 + 1, "minecraft:crafting_table")
    put(x0 + 3, 1, z0 + 1, "minecraft:barrel[facing=up]")
    put(x0 + 1, 1, z0 + d - 2, "minecraft:red_bed[facing=north,part=foot]") if False else None


def campfire(cx, cz):
    disc(cx, cz, 4, lambda: rng.choice(["minecraft:coarse_dirt", "minecraft:gravel", "minecraft:snow_block"]))
    put(cx, 1, cz, "minecraft:campfire[lit=true]")
    for (dx, dz, ax) in [(-3, 0, "z"), (3, 0, "z"), (0, -3, "x"), (0, 3, "x")]:
        for k in (-1, 0, 1):
            put(cx + dx + (k if ax == "x" else 0), 1, cz + dz + (k if ax == "z" else 0), f"minecraft:stripped_spruce_log[axis={ax}]")


def mound(cx, cz, r, h):
    for x in range(cx - r, cx + r + 1):
        for z in range(cz - r, cz + r + 1):
            d = math.hypot(x - cx, z - cz) / r
            if d <= 1:
                top = round(h * math.cos(d * math.pi / 2))
                for y in range(1, top + 1):
                    put(x, y, z, "minecraft:snow_block")


def pond(cx, cz, a, b):
    for x in range(cx - a - 2, cx + a + 3):
        for z in range(cz - b - 2, cz + b + 3):
            e = ((x - cx) / a) ** 2 + ((z - cz) / b) ** 2
            if e <= 1:
                put(x, 0, z, "minecraft:packed_ice")
            elif e <= 1.5 and rng.random() < 0.35:
                put(x, 1, z, rng.choice(["minecraft:snow_block", "minecraft:cobblestone", "minecraft:mossy_cobblestone"]))


def free(x, z, r):
    return not any((x + dx, y, z + dz) in V for dx in range(-r, r + 1, 2) for dz in range(-r, r + 1, 2)
                   for y in range(height(x + dx, z + dz) + 1, height(x + dx, z + dz) + 3)) and not (-3 <= x <= 3 and z > 20) and not any((x + dx, z + dz) in TRAIL for dx in range(-r - 1, r + 2) for dz in range(-r - 1, r + 2))


def grove(cx, cz, n, spread):
    for _ in range(n * 3):
        if n <= 0:
            break
        x, z = cx + rng.randint(-spread, spread), cz + rng.randint(-spread, spread)
        if abs(x) > 88 or abs(z) > 88 or not free(x, z, 3):
            continue
        on(x, z)
        tree(x, z, rng.randint(8, 16), rng.randint(3, 5), lights=0.04 if rng.random() < 0.3 else 0)
        n -= 1
    on(10 ** 6, 0)


def gift_pile(cx, cz):
    for _ in range(7):
        gift(cx + rng.randint(-3, 2), cz + rng.randint(-3, 2), rng.choice([1, 1, 2, 2, 3]))


# ---------------------------------------------------------------- zones

def plaza():
    disc(0, 0, 24, lambda: rng.choice(PAVE))
    disc(0, 0, 18, "minecraft:snow_block")  # pied du sapin enneige
    for r, b in [(24, "minecraft:polished_deepslate"), (18.5, "minecraft:polished_deepslate")]:
        for a in range(0, 360, 2):
            x = round(math.cos(math.radians(a)) * r)
            z = round(math.sin(math.radians(a)) * r)
            put(x, 0, z, b)
    top = tree(0, 0, 44, 15, trunk=3, lights=0.07, garland=True)
    star(0, top, 0)
    # cadeaux autour du tronc
    for i in range(14):
        a = i * 2 * math.pi / 14 + rng.random() * 0.2
        r = 13 + rng.random() * 3
        gift(round(math.cos(a) * r), round(math.sin(a) * r), size=rng.choice([1, 2, 2, 3]))
    # lampadaires autour de la place
    for a in range(0, 360, 30):
        x = round(math.cos(math.radians(a + 15)) * 22)
        z = round(math.sin(math.radians(a + 15)) * 22)
        lamp(x, z, 4)
    sign(0, 1, 25, ["JOYEUX NOEL", "Calendrier : /noel", "Defis de Noel : /defis", "Menus : touche Echap"], rot=8)


def rink():
    cx, cz, a, b = 58, 0, 26, 16
    for x in range(cx - a - 3, cx + a + 4):
        for z in range(cz - b - 3, cz + b + 4):
            e = ((x - cx) / a) ** 2 + ((z - cz) / b) ** 2
            if e <= 1:
                put(x, 0, z, "minecraft:packed_ice" if (x + z) % 7 else "minecraft:blue_ice")
                for y in range(1, 6):
                    V.pop((x, y, z), None)
            elif e <= 1.32:
                put(x, 0, z, rng.choice(PAVE))
    # barriere : contour de l'ellipse, entree a l'ouest
    for t in range(0, 720):
        ang = math.radians(t / 2)
        x = round(cx + math.cos(ang) * (a + 1))
        z = round(cz + math.sin(ang) * (b + 1))
        if x < cx - a + 2 and abs(z - cz) <= 2:
            continue
        put(x, 1, z, "minecraft:spruce_fence")
    for t in range(0, 360, 20):
        ang = math.radians(t)
        x = round(cx + math.cos(ang) * (a + 3))
        z = round(cz + math.sin(ang) * (b + 3))
        if not (x < cx - a + 2 and abs(z - cz) <= 4):
            lamp(x, z, 3)
    # petit sapin au milieu de la patinoire
    disc(cx, cz, 3, "minecraft:snow_block")
    tree(cx, cz, 12, 4, lights=0.12)
    sign(cx - a - 3, 1, cz + 5, ["PATINOIRE", "Glace glissante", "Bonne glisse !"], rot=4)


def parkour():
    """Spirale qui monte autour d'un sapin, de y=1 a ~22, puis plateforme d'arrivee."""
    global PARKOUR_END
    cx, cz = -58, 0
    disc(cx, cz, 30, lambda: "minecraft:snow_block" if rng.random() < 0.8 else "minecraft:powder_snow" if False else "minecraft:snow_block")
    tree(cx, cz, 30, 8, lights=0.1)
    mats = ["minecraft:spruce_planks", "minecraft:snow_block", "minecraft:packed_ice", "minecraft:red_concrete",
            "minecraft:white_concrete", "minecraft:spruce_planks"]
    ang = 0.0
    r = 24.0
    y = 1
    pts = []
    for i in range(46):
        x = round(cx + math.cos(ang) * r)
        z = round(cz + math.sin(ang) * r)
        pts.append((x, y, z))
        # saut de ~3 blocs entre les centres, monte d'un bloc un saut sur deux
        ang += 3.1 / r
        r -= 0.28
        if i % 2 == 1:
            y += 1
    for i, (x, y, z) in enumerate(pts):
        m = mats[i % len(mats)]
        size = 2 if i % 5 else 1
        for dx in range(size):
            for dz in range(size):
                put(x + dx, y, z + dz, m)
                # pilier en sucre d'orge sous la plateforme
                if dx == 0 and dz == 0:
                    for py in range(1, y):
                        put(x, py, z, "minecraft:red_concrete" if (py // 2) % 2 else "minecraft:white_concrete")
        if i % 6 == 3:
            put(x, y + 1, z, "minecraft:lantern")
    ex, ey, ez = pts[-1]
    # arrivee 5x5 doree
    for dx in range(-2, 3):
        for dz in range(-2, 3):
            put(ex + dx, ey, ez + dz, "minecraft:gold_block" if (dx + dz) % 2 == 0 else "minecraft:red_concrete")
    for (dx, dz) in [(-2, -2), (2, -2), (-2, 2), (2, 2)]:
        lamp(ex + dx, ez + dz, 0)
        put(ex + dx, ey + 1, ez + dz, "minecraft:lantern")
    gift(ex - 1, ez - 1, 1)
    PARKOUR_END = (ex, ey + 1, ez)
    sx, sy, sz = pts[0]
    sign(sx + 2, 1, sz + 3, ["PARCOURS DE NOEL", "Atteins le sommet", "Recompense 1 fois", "par jour"], rot=4)


def market():
    labels = [["CAISSES", "Echap > CAISSES", "Caisse de Noel", "en jeu"],
              ["LOADOUT", "Echap > LOADOUT"],
              ["DEFIS", "/defis", "2 defis de Noel", "par jour"],
              ["CALENDRIER", "/noel", "1 cadeau par jour"],
              ["PARRAINAGE", "/parrainage", "Invite un ami"],
              ["SERIES", "Echap > SERIES"]]
    roofs = ["red", "green", "red", "green", "red", "green"]
    for i, lab in enumerate(labels):
        x0 = -41 + i * 14
        chalet(x0, -67, 11, 9, roofs[i], label=lab)
    path(-46, -54, 46, -54, 2)
    lamps_along(-46, -54, 46, -54, 4, 9)
    # sapins derriere le marche
    for x in range(-44, 45, 7):
        tree(x + rng.randint(-1, 1), -76 + rng.randint(-1, 1), rng.randint(10, 15), 4, lights=0.05)


def spawn_area():
    disc(0, 84, 8, lambda: rng.choice(PAVE))
    for a in range(0, 360, 4):
        put(round(math.cos(math.radians(a)) * 8), 0, 84 + round(math.sin(math.radians(a)) * 8), "minecraft:polished_deepslate")
    # arche
    for y in range(1, 8):
        for x in (-5, 5):
            put(x, y, 76, "minecraft:red_concrete" if (y // 2) % 2 else "minecraft:white_concrete")
    for x in range(-5, 6):
        put(x, 8, 76, "minecraft:spruce_planks")
        put(x, 9, 76, "minecraft:snow_block")
        if x % 2 == 0:
            put(x, 7, 76, "minecraft:lantern[hanging=true]") if abs(x) < 5 else None
    sign(0, 1, 79, ["FALLEN LEGION", "Joyeux Noel !", "Event jusqu'au 6/01"], rot=8)
    snowman(-7, 78)
    snowman(7, 78)


def border():
    # double rangee de sapins le long du bord
    for row, (off, step) in enumerate([(93, 8), (86, 11)]):
        for t in range(-off + 1, off, step):
            for (x, z) in [(t, -off), (t, off - 1), (-off, t), (off - 1, t)]:
                x += rng.randint(-2, 2)
                z += rng.randint(-2, 2)
                if row == 1 and not free(x, z, 3):
                    continue
                on(x, z)
                tree(x, z, rng.randint(10, 17) - row * 2, rng.randint(3, 5), lights=0.04 if rng.random() < 0.4 else 0)
    on(10 ** 6, 0)
    # coins et espaces exterieurs (zones aplanies, voir FLAT_*)
    cabin(55, -84)
    campfire(66, -66)
    gift_pile(48, -66)
    cabin(-76, -84)
    campfire(-62, -64)
    cabin(-36, 40)
    campfire(-22, 58)
    gift_pile(-20, 74)
    pond(58, 60, 14, 9)
    lamp(58 - 16, 60, 3)
    lamp(58 + 16, 60, 3)
    sign(58, 1, 71, ["ETANG GELE"], rot=8)
    for (x, z, r, h) in [(40, 30, 5, 3), (78, 40, 5, 3), (30, -36, 4, 2), (-30, -40, 4, 2), (78, -40, 4, 2), (20, 88, 5, 2)]:
        on(x, z)
        mound(x, z, r, h)
    on(10 ** 6, 0)
    for (x, z, n, sp) in [(22, 45, 6, 8), (28, -32, 4, 6), (-28, -34, 4, 6), (80, 8, 5, 10), (40, 80, 5, 8),
                          (75, -20, 4, 8), (-45, -45, 3, 5), (45, -42, 3, 5), (20, 66, 3, 5),
                          # flancs de la montagne
                          (-40, 70, 5, 6), (-50, 88, 5, 6), (-86, 50, 5, 6), (-80, 80, 4, 5), (-46, 48, 3, 4)]:
        grove(x, z, n, sp)
    for (x, z) in [(14, 40), (-14, 52), (36, 24), (70, -50), (34, 64), (-12, -40), (-14, 88)]:
        if free(x, z, 1):
            on(x, z)
            snowman(x, z)
    on(10 ** 6, 0)


def build():
    relief()
    plaza()
    path(0, 24, 0, 76, 2)
    lamps_along(0, 24, 0, 76, 4)
    path(24, 0, 30, 0, 2)
    lamps_along(24, 0, 30, 0, 4)
    path(-24, 0, -30, 0, 1)
    path(0, -24, 0, -53, 2)
    lamps_along(0, -24, 0, -53, 4)
    rink()
    parkour()
    market()
    spawn_area()
    mountain_trail()
    border()
    terrain()


# ---------------------------------------------------------------- sortie

def w(x, y, z):
    return f"{CX + x} {CY + y} {CZ + z}"


def runs(cells):
    """Cellules -> commandes fill/setblock (fusion par lignes en x)."""
    out = []
    by_row = {}
    for (x, y, z), b in cells.items():
        by_row.setdefault((y, z), []).append((x, b))
    for (y, z), row in sorted(by_row.items()):
        row.sort()
        i = 0
        while i < len(row):
            x0, b = row[i]
            j = i
            while j + 1 < len(row) and row[j + 1][0] == row[j][0] + 1 and row[j + 1][1] == b:
                j += 1
            x1 = row[j][0]
            if "{" in b or x0 == x1:
                for x in range(x0, x1 + 1):
                    out.append(f"setblock {w(x, y, z)} {b}")
            else:
                out.append(f"fill {w(x0, y, z)} {w(x1, y, z)} {b}")
            i = j + 1
    return out


def chunked_fill(y0, y1, block):
    cmds = []
    for x in range(-HALF, HALF, 16):
        for z in range(-HALF, HALF, 16):
            cmds.append(f"fill {w(x, y0, z)} {w(min(x + 15, HALF - 1), y1, min(z + 15, HALF - 1))} {block}")
    return cmds


def write():
    build()
    fn = ROOT / "data" / "noel" / "functions"
    if fn.exists():
        for f in fn.glob("*.mcfunction"):
            f.unlink()
    fn.mkdir(parents=True, exist_ok=True)
    (ROOT / "pack.mcmeta").write_text('{"pack":{"pack_format":15,"description":"Fallen Legion : spawn de Noel"}}\n')
    stages = []
    # 1. on degage le volume et on pose le socle
    stages.append(["forceload add %d %d %d %d" % (CX - HALF, CZ - HALF, CX + HALF - 1, CZ + HALF - 1)])
    stages.append(chunked_fill(1, 63, "minecraft:air"))
    stages.append(chunked_fill(-6, -1, "minecraft:stone") + chunked_fill(0, 0, "minecraft:snow_block")
                  + [c.replace("fill ", "fillbiome ", 1).replace("minecraft:biome", "minecraft:snowy_plains")
                     for c in chunked_fill(-8, 64, "minecraft:biome")])
    # mur invisible
    wall = []
    for a, b in [((-HALF, -HALF), (HALF - 1, -HALF)), ((-HALF, HALF - 1), (HALF - 1, HALF - 1)),
                 ((-HALF, -HALF), (-HALF, HALF - 1)), ((HALF - 1, -HALF), (HALF - 1, HALF - 1))]:
        wall.append(f"fill {w(a[0], 1, a[1])} {w(b[0], 24, b[1])} minecraft:barrier")
    stages.append(wall)
    # 2. decor, par tranches de hauteur (signes et lanternes en dernier)
    late = {k: v for k, v in V.items() if "sign" in v or "lantern" in v or "carpet" in v or "end_rod" in v}
    early = {k: v for k, v in V.items() if k not in late}
    # pas de neige au sol sous les chemins : le sol y=0 vient de V
    cmds = runs(early)
    part = 2500
    for i in range(0, len(cmds), part):
        stages.append(cmds[i:i + part])
    stages.append(runs(late))
    ex, ey, ez = PARKOUR_END
    stages.append(["setworldspawn %s" % w(*SPAWN) if False else "say [Noel] Spawn de Noel construit.",
                   "forceload remove %d %d %d %d" % (CX - HALF, CZ - HALF, CX + HALF - 1, CZ + HALF - 1)])
    names = []
    for i, s in enumerate(stages):
        name = f"stage{i:02d}"
        names.append(name)
        (fn / f"{name}.mcfunction").write_text("\n".join(s) + "\n")
    build_fn = ["say [Noel] Construction du spawn de Noel (%d etapes, ~%d s)..." % (len(names), len(names) * 2)]
    for i, n in enumerate(names):
        build_fn.append(f"schedule function noel:{n} {1 + i * 40}t append")
    (fn / "build.mcfunction").write_text("\n".join(build_fn) + "\n")
    sx, sy, sz = SPAWN
    (fn / "tp.mcfunction").write_text(f"tp @s {w(sx, sy, sz)} 180 0\n")
    total = sum(len(s) for s in stages)
    print(f"{len(stages)} etapes, {total} commandes, {len(V)} blocs de decor")
    print(f"spawn {w(*SPAWN)}  arrivee parcours {w(ex, ey, ez)}")
    for f in sorted(fn.glob("*.mcfunction")):
        print(f.name, f.stat().st_size)


def preview(png):
    from PIL import Image
    colors = {
        "snow_block": (240, 244, 250), "spruce_leaves": (46, 84, 52), "stone_bricks": (128, 128, 128),
        "cracked_stone_bricks": (115, 115, 115), "polished_andesite": (140, 142, 140), "polished_deepslate": (60, 60, 66),
        "packed_ice": (140, 180, 235), "blue_ice": (110, 160, 230), "spruce_planks": (115, 85, 50), "spruce_log": (70, 50, 30),
        "red_concrete": (150, 30, 30), "white_concrete": (225, 225, 225), "gold_block": (245, 205, 60), "glowstone": (250, 215, 120),
        "red_wool": (170, 40, 40), "white_wool": (230, 230, 230), "green_wool": (80, 110, 30), "lantern": (255, 190, 90),
        "spruce_fence": (105, 78, 45), "stripped_spruce_log": (130, 100, 60), "barrel": (120, 90, 50),
    }
    top = {}
    for (x, y, z), b in V.items():
        if b.endswith(":air"):
            continue
        if (x, z) not in top or y > top[(x, z)][0]:
            top[(x, z)] = (y, b)
    S = 4
    img = Image.new("RGB", (HALF * 2 * S, HALF * 2 * S), (240, 244, 250))
    px = img.load()
    for (x, z), (y, b) in top.items():
        if not (-HALF <= x < HALF and -HALF <= z < HALF):
            continue
        name = b.split(":")[1].split("[")[0].split("{")[0]
        c = colors.get(name)
        if c is None:
            c = (240, 200, 90) if "light" in name or "lantern" in name else (200, 60, 60) if "wool" in name else (150, 150, 150)
        shade = 1.0 if y <= 0 else 0.8 + 0.2 * min(1, y / 40)
        c = tuple(min(255, int(v * shade)) for v in c)
        for i in range(S):
            for j in range(S):
                px[(x + HALF) * S + i, (z + HALF) * S + j] = c
    img.save(png)


def iso_view(png, colors):
    from PIL import Image, ImageDraw
    S = 3
    W, H = 1400, 1000
    img = Image.new("RGB", (W, H), (14, 22, 38))
    d = ImageDraw.Draw(img)
    ox, oy = W // 2, 330

    def pt(x, y, z):
        return (ox + (x - z) * S * 1.0, oy + (x + z) * S * 0.5 - y * S * 1.15)

    # sol
    d.polygon([pt(-HALF, 0, -HALF), pt(HALF, 0, -HALF), pt(HALF, 0, HALF), pt(-HALF, 0, HALF)], fill=(236, 240, 248))
    d.polygon([pt(-HALF, 0, HALF), pt(HALF, 0, HALF), pt(HALF, -6, HALF), pt(-HALF, -6, HALF)], fill=(110, 110, 118))
    d.polygon([pt(HALF, 0, -HALF), pt(HALF, 0, HALF), pt(HALF, -6, HALF), pt(HALF, -6, -HALF)], fill=(85, 85, 92))
    cells = sorted(((x, y, z, b) for (x, y, z), b in V.items() if not b.endswith(":air")), key=lambda c: (c[0] + c[2], c[1]))
    for x, y, z, b in cells:
        name = b.split(":")[1].split("[")[0].split("{")[0]
        c = colors.get(name) or ((240, 200, 90) if "light" in name or "lantern" in name else (200, 60, 60) if "wool" in name else (150, 150, 150))
        if y == 0 and name in ("snow_block",):
            continue
        top = [pt(x, y + 1, z), pt(x + 1, y + 1, z), pt(x + 1, y + 1, z + 1), pt(x, y + 1, z + 1)]
        left = [pt(x, y + 1, z + 1), pt(x + 1, y + 1, z + 1), pt(x + 1, y, z + 1), pt(x, y, z + 1)]
        right = [pt(x + 1, y + 1, z), pt(x + 1, y + 1, z + 1), pt(x + 1, y, z + 1), pt(x + 1, y, z)]
        d.polygon(left, fill=tuple(int(v * 0.72) for v in c))
        d.polygon(right, fill=tuple(int(v * 0.85) for v in c))
        d.polygon(top, fill=c)
    img.save(png)


COLORS = {
    "snow_block": (240, 244, 250), "spruce_leaves": (46, 84, 52), "stone_bricks": (128, 128, 128),
    "cracked_stone_bricks": (115, 115, 115), "polished_andesite": (140, 142, 140), "polished_deepslate": (60, 60, 66),
    "packed_ice": (140, 180, 235), "blue_ice": (110, 160, 230), "spruce_planks": (115, 85, 50), "spruce_log": (70, 50, 30),
    "red_concrete": (150, 30, 30), "white_concrete": (225, 225, 225), "gold_block": (245, 205, 60), "glowstone": (250, 215, 120),
    "red_wool": (170, 40, 40), "white_wool": (230, 230, 230), "green_wool": (80, 110, 30), "lantern": (255, 190, 90),
    "spruce_fence": (105, 78, 45), "stripped_spruce_log": (130, 100, 60), "barrel": (120, 90, 50),
    "ochre_froglight": (250, 220, 140), "pearlescent_froglight": (245, 220, 240), "verdant_froglight": (220, 245, 200),
    "shroomlight": (240, 150, 70), "sea_lantern": (200, 230, 230), "carved_pumpkin": (200, 120, 30),
    "coarse_dirt": (110, 80, 55), "gravel": (130, 125, 120), "cobblestone": (120, 120, 120), "mossy_cobblestone": (105, 120, 100),
    "campfire": (230, 120, 40), "snow": (245, 248, 252), "glass_pane": (180, 210, 220), "dark_oak_planks": (65, 45, 25),
    "crafting_table": (130, 90, 55),
}

if __name__ == "__main__":
    write()
    if len(sys.argv) > 2 and sys.argv[1] == "--preview":
        preview(sys.argv[2])
        iso_view(sys.argv[2].replace(".png", "_iso.png"), COLORS)
