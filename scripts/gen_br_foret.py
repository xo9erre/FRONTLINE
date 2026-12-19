#!/usr/bin/env python3
"""Genere la carte Battle Royale "foret" 448x448 : fonctions embarquees dans le jar (data/foret/functions).

Sur le serveur (jar installe) : /function foret:build construit la carte par secteurs de 64x64
(chargement force secteur par secteur, ~10 min), /function foret:tp pour y aller.
Sorties annexes (scratch) : carte cmm (foret.json), entree maps.json (zone + coffres), apercu PNG.

Plan (coordonnees locales, centre 0,0, sol y=0 = CY) :
  relief doux de collines, une grande colline au nord-ouest (tour en ruine), bordure qui remonte ;
  riviere d'ouest en est qui traverse un lac, ponts sur les chemins ;
  ferme (sud-ouest), hameau en ruine (sud-est), camp de bucherons (nord-est), camp militaire (nord),
  moulin au pont central, 4 miradors ; foret de chenes et bouleaux, buissons, rochers, troncs couches.
"""
import json
import math
import random
import sys
from pathlib import Path

CX, CY, CZ = 6000, 64, 6000
HALF = 224
SECTOR = 64
NS = "foret"
ROOT = Path(__file__).resolve().parent.parent / "src" / "main" / "resources"

rng = random.Random(1944)

# ---------------------------------------------------------------- bruit


class Noise:
    def __init__(self, seed, cell):
        self.r = random.Random(seed)
        self.cell = cell
        self.g = {}
        self.seed = seed

    def _v(self, i, j):
        k = (i, j)
        v = self.g.get(k)
        if v is None:
            v = random.Random(hash((self.seed, i, j)) & 0xffffffff).random()
            self.g[k] = v
        return v

    def __call__(self, x, z):
        fx, fz = x / self.cell, z / self.cell
        i, j = math.floor(fx), math.floor(fz)
        tx, tz = fx - i, fz - j
        sx, sz = tx * tx * (3 - 2 * tx), tz * tz * (3 - 2 * tz)
        a = self._v(i, j) + (self._v(i + 1, j) - self._v(i, j)) * sx
        b = self._v(i, j + 1) + (self._v(i + 1, j + 1) - self._v(i, j + 1)) * sx
        return a + (b - a) * sz


N1, N2, N3, NF, NS2 = Noise(11, 90), Noise(12, 34), Noise(13, 12), Noise(14, 40), Noise(15, 18)

# ---------------------------------------------------------------- plan

POI = {
    "ferme": (-130, 100, 34),
    "hameau": (105, 135, 28),
    "scierie": (140, -125, 22),
    "camp": (5, -165, 20),
    "tour": (-118, -118, 11),
    "moulin": (14, 36, 13),
}
TOWERS = [(-35, 150), (195, 5), (-190, 30), (60, -70)]
HILL = (-118, -118, 46, 24)  # x, z, rayon, hauteur
RIVER = [(-205, -25), (-150, -5), (-95, 20), (-40, 40), (14, 30), (60, 5), (100, -10),
         (128, 10), (165, 50), (190, 105), (200, 160)]
LAKE = (124, 8, 24)
POND = (-205, -25, 9)
ROADS = [[(-130, 100), (-80, 70), (-30, 45), (14, 36)],
         [(14, 36), (40, 80), (80, 115), (105, 135)],
         [(14, 36), (20, -40), (12, -110), (5, -165)],
         [(5, -165), (70, -150), (140, -125)],
         [(-118, -118), (-95, -80), (-50, -30), (-20, 10), (14, 36)],
         [(140, -125), (165, -60), (185, 0), (195, 5)],
         [(-130, 100), (-170, 60), (-190, 30)]]


def seg_dist(px, pz, a, b):
    ax, az = a
    bx, bz = b
    dx, dz = bx - ax, bz - az
    L = dx * dx + dz * dz
    t = 0 if L == 0 else max(0.0, min(1.0, ((px - ax) * dx + (pz - az) * dz) / L))
    qx, qz = ax + t * dx, az + t * dz
    return math.hypot(px - qx, pz - qz)


def smooth_path(pts, step=2.0):
    """Courbe de Catmull-Rom echantillonnee."""
    out = []
    P = [pts[0]] + pts + [pts[-1]]
    for i in range(1, len(P) - 2):
        p0, p1, p2, p3 = P[i - 1], P[i], P[i + 1], P[i + 2]
        n = max(2, int(math.hypot(p2[0] - p1[0], p2[1] - p1[1]) / step))
        for k in range(n):
            t = k / n
            t2, t3 = t * t, t * t * t
            out.append(tuple(0.5 * ((2 * p1[c]) + (-p0[c] + p2[c]) * t + (2 * p0[c] - 5 * p1[c] + 4 * p2[c] - p3[c]) * t2
                                    + (-p0[c] + 3 * p1[c] - 3 * p2[c] + p3[c]) * t3) for c in (0, 1)))
    out.append(pts[-1])
    return out


RIVER_PTS = smooth_path(RIVER)
ROAD_PTS = [smooth_path(r) for r in ROADS]


def poly_dist(px, pz, pts):
    d = 1e9
    for i in range(len(pts) - 1):
        a, b = pts[i], pts[i + 1]
        if abs(px - a[0]) > 40 and abs(px - b[0]) > 40:
            continue
        if abs(pz - a[1]) > 40 and abs(pz - b[1]) > 40:
            continue
        d = min(d, seg_dist(px, pz, a, b))
    return d


# ---------------------------------------------------------------- relief

H = {}       # (x, z) -> hauteur du sol (y local du bloc de surface)
TOP = {}     # (x, z) -> bloc de surface
WATER = {}   # (x, z) -> True si eau (surface y=0)
RIVD = {}
ROADD = {}


def base_height(x, z):
    h = 2 + 14 * N1(x + 500, z + 500) + 5 * N2(x, z) + 1.2 * N3(x, z)
    hx, hz, hr, hh = HILL
    d = math.hypot(x - hx, z - hz)
    if d < hr * 1.6:
        t = max(0.0, 1 - d / (hr * 1.6))
        h += hh * (t * t * (3 - 2 * t))
    # bordure : le terrain remonte sur les 26 derniers blocs
    e = HALF - max(abs(x), abs(z))
    if e < 26:
        t = 1 - e / 26
        h += 20 * t * t + 4 * N3(x * 2, z * 2) * t
    return h


def terrain():
    for x in range(-HALF, HALF):
        for z in range(-HALF, HALF):
            h = base_height(x, z)
            rd = poly_dist(x, z, RIVER_PTS)
            for c in (LAKE, POND):
                rd = min(rd, max(0.0, math.hypot(x - c[0], z - c[1]) - c[2] + 4))
            RIVD[(x, z)] = rd
            # vallee de la riviere : on rabat le terrain
            if rd < 22:
                t = rd / 22
                h = h * (t * t * (3 - 2 * t)) + 1.2 * (1 - t * t * (3 - 2 * t))
            # zones aplanies des lieux
            for name, (px, pz, pr) in POI.items():
                d = math.hypot(x - px, z - pz)
                if d < pr + 14:
                    target = POI_H[name]
                    t = 0 if d < pr else (d - pr) / 14
                    t = t * t * (3 - 2 * t)
                    h = target * (1 - t) + h * t
            for (tx, tz) in TOWERS:
                d = math.hypot(x - tx, z - tz)
                if d < 9:
                    t = max(0.0, (d - 4) / 5)
                    h = TOWER_H[(tx, tz)] * (1 - t) + h * t
            rdd = min(poly_dist(x, z, r) for r in ROAD_PTS)
            ROADD[(x, z)] = rdd
            hi = max(1, int(round(h)))
            if rd < 4.2:
                WATER[(x, z)] = True
                hi = -2 if rd < 2.5 else -1
            elif rd < 5.5:
                hi = max(1, min(hi, 1))
            H[(x, z)] = hi
    # surface
    for (x, z), h in H.items():
        if WATER.get((x, z)):
            TOP[(x, z)] = "minecraft:sand" if NS2(x, z) > 0.45 else "minecraft:gravel"
            continue
        slope = max(abs(h - H.get((x + 1, z), h)), abs(h - H.get((x - 1, z), h)),
                    abs(h - H.get((x, z + 1), h)), abs(h - H.get((x, z - 1), h)))
        rd = RIVD[(x, z)]
        f = NF(x, z)
        if ROADD[(x, z)] < 1.6 and not any(math.hypot(x - p[0], z - p[1]) < p[2] - 3 for p in POI.values()):
            b = "minecraft:dirt_path"
        elif slope >= 3:
            b = "minecraft:stone" if NS2(x, z) > 0.5 else "minecraft:andesite"
        elif rd < 6.5:
            b = "minecraft:gravel" if NS2(x * 3, z * 3) > 0.62 else "minecraft:grass_block"
        elif f > 0.7 and NS2(x * 3, z * 3) > 0.55:
            b = "minecraft:podzol"
        elif f < 0.2 and NS2(x * 3 + 77, z * 3) > 0.68:
            b = "minecraft:coarse_dirt"
        elif NS2(x * 2, z * 2) > 0.8:
            b = "minecraft:moss_block"
        else:
            b = "minecraft:grass_block"
        TOP[(x, z)] = b


POI_H = {}
TOWER_H = {}


def plan_heights():
    for name, (px, pz, pr) in POI.items():
        POI_H[name] = max(2, int(round(base_height(px, pz))))
    POI_H["moulin"] = 2
    for t in TOWERS:
        TOWER_H[t] = max(2, int(round(base_height(*t))))


# ---------------------------------------------------------------- decor (blocs)

V = {}
CHESTS = []
FEATURES = []  # (x, y, z, feature)
NO_TREE = set()


def put(x, y, z, b):
    V[(x, y, z)] = b


def fill(x0, y0, z0, x1, y1, z1, b):
    for x in range(min(x0, x1), max(x0, x1) + 1):
        for y in range(min(y0, y1), max(y0, y1) + 1):
            for z in range(min(z0, z1), max(z0, z1) + 1):
                V[(x, y, z)] = b


def chest(x, y, z, facing="north"):
    put(x, y, z, f"minecraft:chest[facing={facing}]")
    CHESTS.append((x, y, z))


def clear_area(x0, z0, x1, z1, r=2):
    for x in range(x0 - r, x1 + r + 1):
        for z in range(z0 - r, z1 + r + 1):
            NO_TREE.add((x, z))


def ground(x, z):
    return H[(x, z)]


def house(x0, z0, w, d, y, wall, frame, roof, floors=1, door="south", ruined=0.0, loot=2, slab=None):
    """Maison simple : murs de wall, poteaux de frame, toit en escaliers roof (None = pas de toit)."""
    x1, z1 = x0 + w - 1, z0 + d - 1
    clear_area(x0, z0, x1, z1, 3)
    fh = 4
    top = y + floors * fh
    fill(x0, y - 3, z0, x1, y - 1, z1, "minecraft:cobblestone")
    fill(x0, y, z0, x1, y, z1, "minecraft:spruce_planks")
    for fl in range(floors):
        yb = y + fl * fh
        for yy in range(yb + 1, yb + fh + 1):
            for x in range(x0, x1 + 1):
                for z in (z0, z1):
                    put(x, yy, z, wall)
            for z in range(z0, z1 + 1):
                for x in (x0, x1):
                    put(x, yy, z, wall)
        for (cx, cz) in ((x0, z0), (x1, z0), (x0, z1), (x1, z1)):
            fill(cx, yb + 1, cz, cx, yb + fh, cz, frame)
        # fenetres
        for x in range(x0 + 2, x1 - 1, 3):
            put(x, yb + 2, z0, "minecraft:glass_pane")
            put(x, yb + 2, z1, "minecraft:glass_pane")
        for z in range(z0 + 2, z1 - 1, 3):
            put(x0, yb + 2, z, "minecraft:glass_pane")
            put(x1, yb + 2, z, "minecraft:glass_pane")
        if fl > 0:
            fill(x0 + 1, yb, z0 + 1, x1 - 1, yb, z1 - 1, "minecraft:spruce_planks")
            fill(x1 - 1, yb, z0 + 1, x1 - 1, yb, z0 + 1, "minecraft:air")
        fill(x0 + 1, yb + 1, z0 + 1, x1 - 1, yb + fh, z1 - 1, "minecraft:air")
    if floors > 1:
        for fl in range(floors - 1):
            yb = y + fl * fh
            fill(x1 - 1, yb + 1, z0 + 1, x1 - 1, yb + fh, z0 + 1, "minecraft:ladder[facing=west]")
    # porte (ouverture de 2)
    mx, mz = (x0 + x1) // 2, (z0 + z1) // 2
    if door == "south":
        fill(mx, y + 1, z1, mx, y + 2, z1, "minecraft:air")
    elif door == "north":
        fill(mx, y + 1, z0, mx, y + 2, z0, "minecraft:air")
    elif door == "east":
        fill(x1, y + 1, mz, x1, y + 2, mz, "minecraft:air")
    else:
        fill(x0, y + 1, mz, x0, y + 2, mz, "minecraft:air")
    # toit a deux pans (axe x)
    if roof:
        half = (d + 1) // 2
        for i in range(half + 1):
            yy = top + 1 + i
            za, zb = z0 - 1 + i, z1 + 1 - i
            if za > zb:
                break
            for x in range(x0 - 1, x1 + 2):
                if za == zb:
                    put(x, yy, za, slab or roof.replace("_stairs", "_slab"))
                else:
                    put(x, yy, za, f"{roof}[facing=south]")
                    put(x, yy, zb, f"{roof}[facing=north]")
            for x in (x0, x1):
                for z in range(za + 1, zb):
                    put(x, yy, z, wall)
            if za < zb:
                fill(x0 + 1, yy, za + 1, x1 - 1, yy, zb - 1, "minecraft:air")
    # ruine : on retire des blocs de facon aleatoire, surtout en haut
    if ruined > 0:
        for (bx, by, bz), b in list(V.items()):
            if x0 - 1 <= bx <= x1 + 1 and z0 - 1 <= bz <= z1 + 1 and by > y:
                p = ruined * (0.25 + (by - y) / (floors * fh + half + 1 if roof else floors * fh))
                if rng.random() < p:
                    V[(bx, by, bz)] = "minecraft:air"
                elif "stone_bricks" in b and rng.random() < 0.35:
                    V[(bx, by, bz)] = rng.choice(["minecraft:mossy_stone_bricks", "minecraft:cracked_stone_bricks"])
    # interieur
    spots = [(x0 + 1, z0 + 1), (x1 - 2, z1 - 1), (x0 + 1, z1 - 1), (x1 - 2, z0 + 2)]
    for i in range(loot):
        cx, cz = spots[i % len(spots)]
        fl = (i // 2) % floors
        chest(cx, y + 1 + fl * fh, cz, "east" if cx == x0 + 1 else "west")
    if w >= 6:
        put(x0 + 1, y + 1, z0 + 2 if d > 5 else z0 + 1, "minecraft:crafting_table")
        put(x1 - 1, y + 1, z1 - 1, "minecraft:barrel[facing=up]")


def watchtower(tx, tz):
    y = TOWER_H[(tx, tz)]
    clear_area(tx - 3, tz - 3, tx + 3, tz + 3, 2)
    for (dx, dz) in ((-2, -2), (2, -2), (-2, 2), (2, 2)):
        fill(tx + dx, y + 1, tz + dz, tx + dx, y + 9, tz + dz, "minecraft:spruce_log")
    fill(tx - 2, y + 7, tz - 2, tx + 2, y + 7, tz + 2, "minecraft:spruce_planks")
    for i in range(-2, 3):
        for (x, z) in ((tx + i, tz - 3), (tx + i, tz + 3), (tx - 3, tz + i), (tx + 3, tz + i)):
            put(x, y + 7, z, "minecraft:spruce_slab[type=top]")
            put(x, y + 8, z, "minecraft:spruce_fence")
    fill(tx - 3, y + 10, tz - 3, tx + 3, y + 10, tz + 3, "minecraft:spruce_slab")
    fill(tx, y + 1, tz + 1, tx, y + 7, tz + 1, "minecraft:ladder[facing=south]")
    put(tx, y + 7, tz + 1, "minecraft:ladder[facing=south]")
    put(tx, y + 7, tz + 2, "minecraft:spruce_planks")
    fill(tx, y + 1, tz + 2, tx, y + 6, tz + 2, "minecraft:spruce_planks")
    chest(tx - 1, y + 8, tz - 1, "south")


def ruined_tower(px, pz):
    y = POI_H["tour"]
    clear_area(px - 8, pz - 8, px + 8, pz + 8, 2)
    R = 5
    for yy in range(y - 2, y + 18):
        for x in range(px - R, px + R + 1):
            for z in range(pz - R, pz + R + 1):
                d = math.hypot(x - px, z - pz)
                if yy <= y:
                    if d <= R + 0.5:
                        put(x, yy, z, "minecraft:stone_bricks")
                elif R - 0.5 <= d <= R + 0.5:
                    hmax = 18 - 7 * (0.5 + 0.5 * math.sin(math.atan2(z - pz, x - px) * 2 + 1))
                    if yy - y < hmax and rng.random() > 0.06:
                        put(x, yy, z, rng.choice(["minecraft:stone_bricks", "minecraft:stone_bricks",
                                                  "minecraft:mossy_stone_bricks", "minecraft:cracked_stone_bricks"]))
                elif d < R - 0.5:
                    put(x, yy, z, "minecraft:air")
    # porte, meurtrieres, plancher intermediaire, echelle
    fill(px, y + 1, pz + R, px, y + 3, pz + R, "minecraft:air")
    for a in range(0, 360, 60):
        x = px + round(R * math.cos(math.radians(a)))
        z = pz + round(R * math.sin(math.radians(a)))
        put(x, y + 6, z, "minecraft:air")
        put(x, y + 10, z, "minecraft:air")
    for x in range(px - R + 1, px + R):
        for z in range(pz - R + 1, pz + R):
            if math.hypot(x - px, z - pz) < R - 0.5 and not (x == px + 3 and z == pz):
                put(x, y + 8, z, "minecraft:spruce_planks" if rng.random() > 0.15 else "minecraft:air")
    fill(px + 4, y + 1, pz, px + 4, y + 8, pz, "minecraft:ladder[facing=west]")
    fill(px + 3, y + 8, pz, px + 3, y + 8, pz, "minecraft:air")
    chest(px - 2, y + 1, pz - 2, "east")
    chest(px + 1, y + 9, pz - 3, "south")
    chest(px - 3, y + 9, pz + 1, "east")
    # murets en ruine autour
    for a in range(0, 360, 4):
        if rng.random() < 0.45:
            continue
        x = px + round(9 * math.cos(math.radians(a)))
        z = pz + round(9 * math.sin(math.radians(a)))
        for k in range(rng.randint(1, 2)):
            put(x, y + 1 + k, z, rng.choice(["minecraft:cobblestone", "minecraft:mossy_cobblestone"]))


def farm():
    px, pz, _ = POI["ferme"]
    y = POI_H["ferme"]
    house(px - 14, pz - 10, 10, 8, y, "minecraft:white_terracotta", "minecraft:dark_oak_log",
          "minecraft:dark_oak_stairs", floors=2, door="south", loot=4)
    # grange
    bx0, bz0, bw, bd = px + 2, pz - 12, 13, 10
    house(bx0, bz0, bw, bd, y, "minecraft:red_terracotta", "minecraft:dark_oak_log", "minecraft:dark_oak_stairs",
          floors=1, door="south", loot=2)
    fill(bx0 + 5, y + 1, bz0 + bd - 1, bx0 + 7, y + 3, bz0 + bd - 1, "minecraft:air")
    fill(bx0 + 5, y + 1, bz0, bx0 + 7, y + 3, bz0, "minecraft:air")
    for (x, z) in ((bx0 + 2, bz0 + 2), (bx0 + 2, bz0 + 3), (bx0 + 3, bz0 + 2), (bx0 + 9, bz0 + 6), (bx0 + 10, bz0 + 6)):
        put(x, y + 1, z, "minecraft:hay_block")
    put(bx0 + 2, y + 2, bz0 + 2, "minecraft:hay_block")
    # champs avec clotures
    fx0, fz0 = px - 18, pz + 4
    clear_area(fx0, fz0, fx0 + 34, fz0 + 18, 1)
    for x in range(fx0, fx0 + 35):
        for z in range(fz0, fz0 + 19):
            edge = x in (fx0, fx0 + 34) or z in (fz0, fz0 + 18)
            if edge:
                if not (z == fz0 and fx0 + 16 <= x <= fx0 + 18):
                    put(x, y + 1, z, "minecraft:oak_fence")
            elif (x - fx0) % 9 == 0:
                put(x, y, z, "minecraft:water")
            else:
                put(x, y, z, "minecraft:farmland[moisture=7]")
                crop = "minecraft:wheat[age=7]" if x < fx0 + 18 else ("minecraft:carrots[age=7]" if z < fz0 + 9 else "minecraft:potatoes[age=7]")
                put(x, y + 1, z, crop)
    # meules de foin et charrette
    for (x, z) in ((px + 18, pz + 2), (px + 19, pz + 3), (px + 18, pz + 4), (px - 22, pz - 2)):
        put(x, y + 1, z, "minecraft:hay_block")
        clear_area(x, z, x, z, 1)
    put(px + 18, y + 2, pz + 3, "minecraft:hay_block")
    chest(px + 20, y + 1, pz + 2, "west")
    # puits
    fill(px - 2, y + 1, pz - 1, px, y + 1, pz + 1, "minecraft:cobblestone_wall")
    put(px - 1, y + 1, pz, "minecraft:water")
    put(px - 1, y, pz, "minecraft:water")


def hamlet():
    px, pz, _ = POI["hameau"]
    y = POI_H["hameau"]
    house(px - 15, pz - 12, 8, 7, y, "minecraft:stone_bricks", "minecraft:stripped_spruce_log", None, ruined=0.35, loot=2)
    house(px + 3, pz - 14, 9, 7, y, "minecraft:stone_bricks", "minecraft:stripped_spruce_log",
          "minecraft:spruce_stairs", floors=2, ruined=0.22, loot=3)
    house(px - 10, pz + 4, 7, 6, y, "minecraft:cobblestone", "minecraft:stripped_spruce_log", None,
          door="north", ruined=0.45, loot=2)
    house(px + 6, pz + 3, 8, 8, y, "minecraft:stone_bricks", "minecraft:stripped_spruce_log",
          "minecraft:spruce_stairs", door="west", ruined=0.3, loot=2)
    # petite chapelle en ruine
    cx0, cz0 = px + 16, pz - 4
    house(cx0, cz0, 6, 11, y, "minecraft:stone_bricks", "minecraft:chiseled_stone_bricks", None,
          door="west", ruined=0.4, loot=1)
    fill(cx0 + 2, y + 5, cz0 + 1, cx0 + 3, y + 9, cz0 + 2, "minecraft:stone_bricks")
    fill(cx0 + 2, y + 6, cz0 + 1, cx0 + 3, y + 8, cz0 + 2, "minecraft:air")
    # fontaine seche sur la place
    fill(px - 2, y + 1, pz - 3, px + 2, y + 1, pz + 1, "minecraft:stone_brick_wall")
    fill(px - 1, y + 1, pz - 2, px + 1, y + 1, pz, "minecraft:air")
    put(px, y + 1, pz - 1, "minecraft:mossy_cobblestone")


def lumber_camp():
    px, pz, _ = POI["scierie"]
    y = POI_H["scierie"]
    house(px - 10, pz - 6, 8, 6, y, "minecraft:spruce_planks", "minecraft:spruce_log", "minecraft:spruce_stairs",
          door="east", loot=2)
    # hangar ouvert de la scierie
    sx0, sz0 = px + 2, pz - 7
    clear_area(sx0, sz0, sx0 + 10, sz0 + 7, 2)
    for (x, z) in ((sx0, sz0), (sx0 + 10, sz0), (sx0, sz0 + 7), (sx0 + 10, sz0 + 7), (sx0 + 5, sz0), (sx0 + 5, sz0 + 7)):
        fill(x, y + 1, z, x, y + 4, z, "minecraft:spruce_log")
    fill(sx0 - 1, y + 5, sz0 - 1, sx0 + 11, y + 5, sz0 + 8, "minecraft:spruce_slab")
    fill(sx0 + 2, y + 1, sz0 + 3, sx0 + 8, y + 1, sz0 + 3, "minecraft:stripped_oak_log[axis=x]")
    put(sx0 + 5, y + 2, sz0 + 3, "minecraft:stonecutter")
    chest(sx0 + 1, y + 1, sz0 + 6, "north")
    chest(sx0 + 9, y + 1, sz0 + 1, "south")
    # piles de rondins
    for (lx, lz, n) in ((px - 8, pz + 6, 7), (px + 4, pz + 6, 8), (px - 14, pz - 2, 5)):
        clear_area(lx, lz, lx + n, lz + 3, 1)
        for k in range(3):
            fill(lx + k, y + 1 + k, lz, lx + n - k, y + 1 + k, lz + 2, "minecraft:oak_log[axis=x]" if k != 1 else "minecraft:spruce_log[axis=x]")
    # souches
    for _ in range(14):
        x, z = px + rng.randint(-20, 20), pz + rng.randint(-20, 20)
        if (x, z) in NO_TREE:
            continue
        put(x, H[(x, z)] + 1, z, "minecraft:oak_log")
        NO_TREE.add((x, z))


def military_camp():
    px, pz, _ = POI["camp"]
    y = POI_H["camp"]
    clear_area(px - 18, pz - 14, px + 18, pz + 14, 1)

    def tent(x0, z0, L, color):
        for i in range(L):
            x = x0 + i
            put(x, y + 1, z0, color)
            put(x, y + 1, z0 + 4, color)
            put(x, y + 2, z0 + 1, color)
            put(x, y + 2, z0 + 3, color)
            put(x, y + 3, z0 + 2, color)
        chest(x0 + L - 2, y + 1, z0 + 2, "west")
    tent(px - 12, pz - 10, 6, "minecraft:green_wool")
    tent(px + 4, pz - 10, 6, "minecraft:brown_wool")
    tent(px - 12, pz + 4, 6, "minecraft:green_wool")
    # sacs de sable (murets de boue)
    for a in range(0, 360, 3):
        if 80 < a < 100 or 260 < a < 280:
            continue
        x = px + round(17 * math.cos(math.radians(a)))
        z = pz + round(13 * math.sin(math.radians(a)))
        put(x, y + 1, z, "minecraft:mud_brick_wall")
    # caisses et poste de garde
    for (x, z) in ((px + 6, pz + 5), (px + 7, pz + 5), (px + 6, pz + 6), (px - 2, pz - 1)):
        put(x, y + 1, z, "minecraft:barrel[facing=up]")
    put(px + 6, y + 2, pz + 5, "minecraft:barrel[facing=up]")
    chest(px + 8, y + 1, pz + 6, "west")
    chest(px - 3, y + 1, pz - 1, "east")
    put(px, y + 1, pz + 1, "minecraft:campfire[lit=false]")


def mill():
    px, pz, _ = POI["moulin"]
    y = POI_H["moulin"]
    house(px - 14, pz + 2, 8, 7, y, "minecraft:cobblestone", "minecraft:oak_log", "minecraft:oak_stairs",
          floors=2, door="east", loot=3)


def bridges():
    """Pont la ou un chemin croise l'eau."""
    for (x, z), w in WATER.items():
        if ROADD[(x, z)] < 2.2:
            put(x, 1, z, "minecraft:spruce_planks")
            NO_TREE.add((x, z))
    for (x, z) in list(WATER):
        if ROADD[(x, z)] < 2.2:
            for (nx, nz) in ((x + 1, z), (x - 1, z), (x, z + 1), (x, z - 1)):
                if (nx, nz) in WATER and ROADD[(nx, nz)] >= 2.2 and ROADD[(nx, nz)] < 3.4:
                    put(nx, 1, nz, "minecraft:spruce_planks")
                    put(nx, 2, nz, "minecraft:spruce_fence")


def fallen_logs(n):
    done = 0
    while done < n:
        x, z = rng.randint(-HALF + 30, HALF - 31), rng.randint(-HALF + 30, HALF - 31)
        L = rng.randint(4, 7)
        ax = rng.random() < 0.5
        cells = [(x + i, z) if ax else (x, z + i) for i in range(L)]
        if any(c in NO_TREE or WATER.get(c) or TOP.get(c) == "minecraft:dirt_path" for c in cells):
            continue
        hs = [H[c] for c in cells]
        if max(hs) - min(hs) > 1:
            continue
        wood = rng.choice(["minecraft:oak_log", "minecraft:oak_log", "minecraft:birch_log"])
        for c in cells:
            put(c[0], max(hs) + 1, c[1], f"{wood}[axis={'x' if ax else 'z'}]")
            if rng.random() < 0.4:
                put(c[0], max(hs) + 2, c[1], "minecraft:moss_carpet")
            NO_TREE.add(c)
        done += 1


def boulders(n):
    done = 0
    while done < n:
        x, z = rng.randint(-HALF + 20, HALF - 21), rng.randint(-HALF + 20, HALF - 21)
        if (x, z) in NO_TREE or WATER.get((x, z)) or RIVD[(x, z)] < 6:
            continue
        r = rng.uniform(1.4, 2.8)
        y = H[(x, z)]
        for dx in range(-3, 4):
            for dz in range(-3, 4):
                for dy in range(0, 4):
                    if (dx / r) ** 2 + (dz / r) ** 2 + ((dy - 0.3) / (r * 0.8)) ** 2 < 1:
                        c = (x + dx, z + dz)
                        if c in H:
                            put(c[0], y + dy, c[1], rng.choice(["minecraft:stone", "minecraft:andesite", "minecraft:cobblestone",
                                                                 "minecraft:mossy_cobblestone", "minecraft:stone"]))
                            NO_TREE.add(c)
        done += 1


def loose_chests(n):
    """Coffres isoles : au pied d'un rocher, sous un arbre, dans un buisson."""
    done = 0
    while done < n:
        x, z = rng.randint(-HALF + 32, HALF - 33), rng.randint(-HALF + 32, HALF - 33)
        if (x, z) in NO_TREE or WATER.get((x, z)) or RIVD[(x, z)] < 7:
            continue
        if any(abs(x - c[0]) + abs(z - c[2]) < 45 for c in CHESTS):
            continue
        y = H[(x, z)]
        chest(x, y + 1, z, rng.choice(["north", "south", "east", "west"]))
        for (dx, dz) in ((1, 0), (-1, 0), (0, 1)):
            put(x + dx, y + 1, z + dz, "minecraft:oak_leaves[persistent=true]")
        clear_area(x, z, x, z, 1)
        done += 1


def vegetation():
    """Arbres et buissons par features vanilla, densite selon le bruit de foret."""
    cells = []
    step = 5
    for x in range(-HALF + 3, HALF - 3, step):
        for z in range(-HALF + 3, HALF - 3, step):
            jx, jz = x + rng.randint(0, step - 1), z + rng.randint(0, step - 1)
            c = (jx, jz)
            if c not in H or c in NO_TREE or WATER.get(c) or TOP[c] in ("minecraft:dirt_path", "minecraft:stone", "minecraft:andesite", "minecraft:gravel"):
                continue
            if ROADD[c] < 3 or RIVD[c] < 5.5:
                continue
            f = NF(jx, jz)
            edge = HALF - max(abs(jx), abs(jz))
            dens = 0.22 + 0.7 * max(0.0, (f - 0.25) / 0.75)
            if edge < 22:
                dens = 0.9
            # clairieres autour des spawns et des lieux
            if any(math.hypot(jx - p[0], jz - p[1]) < p[2] + 6 for p in POI.values()):
                dens *= 0.15
            r = rng.random()
            y = H[c] + 1
            if r < dens:
                if f > 0.68 and rng.random() < 0.25:
                    feat = "dark_oak"
                    ok = all((jx + a, jz + b) in H and H[(jx + a, jz + b)] == H[c] for a in (0, 1) for b in (0, 1))
                    if not ok:
                        feat = "oak"
                else:
                    feat = rng.choices(["oak", "fancy_oak", "birch", "birch_tall", "oak_bees_0002"], [5, 2, 4, 1, 1])[0]
                FEATURES.append((jx, y, jz, feat))
            elif r < dens + 0.18:
                FEATURES.append((jx, y, jz, "jungle_bush"))
            elif r < dens + 0.22 and f < 0.5:
                FEATURES.append((jx, y, jz, "forest_rock"))
    # herbe, fleurs, fougeres
    for x in range(-HALF + 4, HALF - 4, 9):
        for z in range(-HALF + 4, HALF - 4, 9):
            jx, jz = x + rng.randint(0, 8), z + rng.randint(0, 8)
            c = (jx, jz)
            if c not in H or WATER.get(c):
                continue
            y = H[c] + 1
            feat = rng.choices(["patch_grass", "patch_tall_grass", "forest_flowers", "patch_large_fern", "flower_default",
                                "patch_berry_bush", "patch_pumpkin"], [10, 4, 2, 3, 2, 1, 0.3])[0]
            FEATURES.append((jx, y, jz, feat))
    for (x, z) in list(WATER)[::40]:
        FEATURES.append((x, 1, z, "patch_waterlily"))
    for (x, z), d in RIVD.items():
        if 4.3 < d < 5 and not WATER.get((x, z)) and rng.random() < 0.02:
            FEATURES.append((x, H[(x, z)] + 1, z, "patch_sugar_cane"))


def build():
    plan_heights()
    terrain()
    farm()
    hamlet()
    lumber_camp()
    military_camp()
    mill()
    ruined_tower(POI["tour"][0], POI["tour"][1])
    for t in TOWERS:
        watchtower(*t)
    bridges()
    boulders(70)
    fallen_logs(90)
    loose_chests(22)
    vegetation()


# ---------------------------------------------------------------- spawns

def spawns(n=24):
    out = []
    near = set()
    for (fx, fy, fz, f) in FEATURES:
        if f not in ("patch_grass", "flower_default"):
            for a in range(-2, 3):
                for b in range(-2, 3):
                    near.add((fx + a, fz + b))
    tries = 0
    while len(out) < n and tries < 200000:
        tries += 1
        x, z = rng.randint(-HALF + 34, HALF - 35), rng.randint(-HALF + 34, HALF - 35)
        c = (x, z)
        if WATER.get(c) or c in NO_TREE or RIVD[c] < 7:
            continue
        if any((x, k, z) in V for k in range(H[c] + 1, H[c] + 4)):
            continue
        if c in near:
            continue
        if any(math.hypot(x - s[0], z - s[2]) < 62 for s in out):
            continue
        out.append((x, H[c] + 1, z))
    return out


# ---------------------------------------------------------------- sortie

def w(x, y, z):
    return f"{CX + x} {CY + y} {CZ + z}"


def runs(cells):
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
            if "chest" in b or x0 == x1:
                for x in range(x0, x1 + 1):
                    out.append(f"setblock {w(x, y, z)} {b}")
            else:
                out.append(f"fill {w(x0, y, z)} {w(x1, y, z)} {b}")
            i = j + 1
    return out


def sector_cells(sx, sz):
    return range(sx, sx + SECTOR), range(sz, sz + SECTOR)


def pass1(sx, sz):
    xs, zs = sector_cells(sx, sz)
    clear, ground_cmds = [], []
    for x in range(sx, sx + SECTOR, 16):
        for z in range(sz, sz + SECTOR, 16):
            clear.append(f"fill {w(x, 1, z)} {w(x + 15, 100, z + 15)} minecraft:air")
            clear.append(f"fill {w(x, -6, z)} {w(x + 15, -1, z + 15)} minecraft:stone")
    for z in zs:
        x = sx
        while x < sx + SECTOR:
            h, b = H[(x, z)], TOP[(x, z)]
            x1 = x
            while x1 + 1 < sx + SECTOR and H[(x1 + 1, z)] == h and TOP[(x1 + 1, z)] == b:
                x1 += 1
            if b == "minecraft:dirt_path":
                ground_cmds.append(f"fill {w(x, -5, z)} {w(x1, h - 1, z)} minecraft:dirt")
                ground_cmds.append(f"fill {w(x, h, z)} {w(x1, h, z)} {b}")
            elif b in ("minecraft:sand", "minecraft:gravel"):
                ground_cmds.append(f"fill {w(x, -5, z)} {w(x1, h - 1, z)} minecraft:stone")
                ground_cmds.append(f"fill {w(x, h, z)} {w(x1, h, z)} {b}")
            else:
                ground_cmds.append(f"fill {w(x, -5, z)} {w(x1, h, z)} {b}")
            x = x1 + 1
    water = []
    for z in zs:
        x = sx
        while x < sx + SECTOR:
            if not WATER.get((x, z)):
                x += 1
                continue
            x1 = x
            while x1 + 1 < sx + SECTOR and WATER.get((x1 + 1, z)) and H[(x1 + 1, z)] == H[(x, z)]:
                x1 += 1
            water.append(f"fill {w(x, H[(x, z)] + 1, z)} {w(x1, 0, z)} minecraft:water")
            x = x1 + 1
    border = []
    for x in range(sx, sx + SECTOR, 16):
        for z in range(sz, sz + SECTOR, 16):
            for (bx0, bz0, bx1, bz1) in ((x, z, x + 15, z + 15),):
                if bx0 == -HALF:
                    border.append(f"fill {w(-HALF, -6, bz0)} {w(-HALF, 60, bz1)} minecraft:barrier")
                if bx1 == HALF - 1:
                    border.append(f"fill {w(HALF - 1, -6, bz0)} {w(HALF - 1, 60, bz1)} minecraft:barrier")
                if bz0 == -HALF:
                    border.append(f"fill {w(bx0, -6, -HALF)} {w(bx1, 60, -HALF)} minecraft:barrier")
                if bz1 == HALF - 1:
                    border.append(f"fill {w(bx0, -6, HALF - 1)} {w(bx1, 60, HALF - 1)} minecraft:barrier")
    biome = [f"fillbiome {w(sx, -6, sz)} {w(sx + SECTOR - 1, 60, sz + SECTOR - 1)} minecraft:forest"]
    return [clear, ground_cmds + water + border + biome]


def pass2(sx, sz):
    cells = {k: v for k, v in V.items() if sx <= k[0] < sx + SECTOR and sz <= k[2] < sz + SECTOR}
    deco = runs(cells)
    feats = [f"place feature minecraft:{f} {w(x, y, z)}" for (x, y, z, f) in FEATURES
             if sx <= x < sx + SECTOR and sz <= z < sz + SECTOR]
    # arbres d'abord, decor (dont les coffres) ensuite pour qu'aucun arbre ne l'ecrase
    stages = []
    for i in range(0, len(feats), 260):
        stages.append(feats[i:i + 260])
    for i in range(0, len(deco), 6000):
        stages.append(deco[i:i + 6000])
    return stages or [["say ."]]


def chunk_checks(sx, sz):
    cmds = [f"scoreboard players set #ok {NS} 1"]
    for x in range(sx - 16, sx + SECTOR + 16, 16):
        for z in range(sz - 16, sz + SECTOR + 16, 16):
            if -HALF - 16 <= x < HALF + 16 and -HALF - 16 <= z < HALF + 16:
                cmds.append(f"execute unless loaded {w(x, 0, z)} run scoreboard players set #ok {NS} 0")
    return cmds


def write(out_dir):
    build()
    sp = spawns()
    fn = ROOT / "data" / NS / "functions"
    if fn.exists():
        for f in fn.glob("*.mcfunction"):
            f.unlink()
    fn.mkdir(parents=True, exist_ok=True)
    sectors = [(sx, sz) for sz in range(-HALF, HALF, SECTOR) for sx in range(-HALF, HALF, SECTOR)]
    jobs = []  # (nom, etapes)
    for i, (sx, sz) in enumerate(sectors):
        jobs.append((f"a{i:02d}", sx, sz, pass1(sx, sz)))
    for i, (sx, sz) in enumerate(sectors):
        jobs.append((f"b{i:02d}", sx, sz, pass2(sx, sz)))
    total = 0
    for k, (name, sx, sz, stages) in enumerate(jobs):
        nxt = jobs[k + 1][0] if k + 1 < len(jobs) else None
        fl = f"forceload add {CX + sx - 16} {CZ + sz - 16} {CX + sx + SECTOR + 15} {CZ + sz + SECTOR + 15}"
        unfl = f"forceload remove {CX + sx - 16} {CZ + sz - 16} {CX + sx + SECTOR + 15} {CZ + sz + SECTOR + 15}"
        (fn / f"{name}.mcfunction").write_text("\n".join([fl, f"schedule function {NS}:{name}_check 20t"]) + "\n")
        (fn / f"{name}_check.mcfunction").write_text("\n".join(chunk_checks(sx, sz) + [
            f"execute if score #ok {NS} matches 1 run function {NS}:{name}_go",
            f"execute if score #ok {NS} matches 0 run schedule function {NS}:{name}_check 20t"]) + "\n")
        go = [f"function {NS}:{name}_s0"]
        for j in range(1, len(stages)):
            go.append(f"schedule function {NS}:{name}_s{j} {j * 30}t")
        end = [unfl]
        if nxt:
            end.append(f"schedule function {NS}:{nxt} 10t")
            if k % 7 == 6:
                end.append(f"tellraw @a [{{\"text\":\"[Foret] construction {k + 1}/{len(jobs)}\",\"color\":\"green\"}}]")
        else:
            end.append("tellraw @a [{\"text\":\"[Foret] carte terminee ! Activez-la avec /br map foret on\",\"color\":\"green\"}]")
        go.append(f"schedule function {NS}:{name}_end {len(stages) * 30 + 10}t")
        (fn / f"{name}_go.mcfunction").write_text("\n".join(go) + "\n")
        (fn / f"{name}_end.mcfunction").write_text("\n".join(end) + "\n")
        for j, s in enumerate(stages):
            (fn / f"{name}_s{j}.mcfunction").write_text("\n".join(s) + "\n")
            total += len(s)
    (fn / "build.mcfunction").write_text("\n".join([
        f"scoreboard objectives add {NS} dummy",
        f"tellraw @a [{{\"text\":\"[Foret] construction de la carte BR ({len(jobs)} etapes, environ 10 min). Ne redemarrez pas le serveur pendant ce temps.\",\"color\":\"gold\"}}]",
        f"function {NS}:{jobs[0][0]}"]) + "\n")
    sx0, sy0, sz0 = sp[0]
    (fn / "tp.mcfunction").write_text(f"tp @s {CX + sx0 + 0.5} {CY + sy0} {CZ + sz0 + 0.5}\n")
    print(f"{len(jobs)} travaux, {total} commandes, {len(V)} blocs de decor, {len(FEATURES)} features, "
          f"{len(CHESTS)} coffres, {len(sp)} spawns")
    # carte cmm + entree maps.json
    out_dir = Path(out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    def spawn_json(s):
        yaw = math.degrees(math.atan2(-(0 - s[0]), (0 - s[2])))
        return {"x": CX + s[0] + 0.5, "y": float(CY + s[1]), "z": CZ + s[2] + 0.5, "yaw": round(yaw, 2), "pitch": 0.0,
                "dimension": "minecraft:overworld"}
    cmm = {"name": NS, "killLimit": 75, "timerSeconds": 3600, "minPlayers": 2, "maxPlayers": 64,
           "redSpawns": [], "blueSpawns": [], "soloSpawns": [spawn_json(s) for s in sp],
           "gameMode": "FFA", "advanceKills": 1, "loadouts": []}
    (out_dir / f"{NS}.json").write_text(json.dumps(cmm, indent=2) + "\n")
    entry = {"enabled": True, "infected": False, "coop": False,
             "zoneCenterX": float(CX), "zoneCenterZ": float(CZ), "zoneSize": float(2 * HALF - 8),
             "chests": [{"dim": "minecraft:overworld", "x": CX + x, "y": CY + y, "z": CZ + z} for (x, y, z) in CHESTS],
             "disabledModes": ["FFA", "GUNGAME_FFA", "INFECTED", "COOP"]}
    (out_dir / "maps-entry.json").write_text(json.dumps(entry, indent=2) + "\n")
    return sp


def preview(png, sp):
    from PIL import Image, ImageDraw
    S = 3
    img = Image.new("RGB", (2 * HALF * S, 2 * HALF * S))
    px = img.load()
    col = {"grass_block": (96, 150, 60), "podzol": (110, 85, 45), "coarse_dirt": (120, 90, 60), "moss_block": (80, 120, 50),
           "dirt_path": (165, 140, 90), "stone": (125, 125, 125), "andesite": (135, 135, 132), "sand": (215, 200, 150),
           "gravel": (140, 135, 130)}
    top = {}
    for (x, y, z), b in V.items():
        if "air" in b:
            continue
        if (x, z) not in top or y > top[(x, z)][0]:
            top[(x, z)] = (y, b)
    for (x, z), h in H.items():
        if WATER.get((x, z)):
            c = (50, 90, 170)
        else:
            c = col.get(TOP[(x, z)].split(":")[1], (100, 140, 60))
            k = 0.75 + 0.25 * min(1, h / 30)
            c = tuple(int(v * k) for v in c)
        if (x, z) in top and top[(x, z)][0] > h:
            b = top[(x, z)][1]
            c = (200, 60, 50) if "terracotta" in b or "wool" in b else (150, 110, 70) if "spruce" in b or "oak" in b or "log" in b \
                else (220, 220, 210) if "white" in b else (150, 150, 150)
        for i in range(S):
            for j in range(S):
                px[(x + HALF) * S + i, (z + HALF) * S + j] = c
    d = ImageDraw.Draw(img)
    for (x, y, z, f) in FEATURES:
        cx, cz = (x + HALF) * S, (z + HALF) * S
        if f in ("oak", "fancy_oak", "birch", "birch_tall", "oak_bees_0002", "dark_oak"):
            r = 3.5 * S if f in ("fancy_oak", "dark_oak") else 2.5 * S
            g = (40, 95, 35) if "birch" not in f else (95, 140, 55)
            d.ellipse([cx - r, cz - r, cx + r, cz + r], fill=g)
        elif f == "jungle_bush":
            d.ellipse([cx - 4, cz - 4, cx + 4, cz + 4], fill=(60, 115, 40))
        elif f == "forest_rock":
            d.ellipse([cx - 4, cz - 4, cx + 4, cz + 4], fill=(110, 115, 105))
    for (x, y, z) in CHESTS:
        cx, cz = (x + HALF) * S, (z + HALF) * S
        d.rectangle([cx - 3, cz - 3, cx + 3, cz + 3], fill=(255, 200, 40), outline=(0, 0, 0))
    for (x, y, z) in sp:
        cx, cz = (x + HALF) * S, (z + HALF) * S
        d.ellipse([cx - 5, cz - 5, cx + 5, cz + 5], outline=(255, 255, 255), width=2)
    img.save(png)


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "build/foret"
    sp = write(out)
    if len(sys.argv) > 2:
        preview(sys.argv[2], sp)
