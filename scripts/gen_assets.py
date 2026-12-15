#!/usr/bin/env python3
"""Genere tous les visuels du projet (100 % originaux, procéduraux).

Usage : python3 scripts/gen_assets.py
Lit le nom du serveur dans config.env (SERVER_NAME, SERVER_TAGLINE).
Ecrit :
  extra/config/fancymenu/assets/*.png   (menus en jeu)
  installer/files/catpacks/frontline.jpg (fond du launcher Prism)
  installer/files/themes/frontline/...   (ressources du theme Prism)
  installer/res/*.ico, *.bmp             (installateur Windows)
Polices : Oswald et Rajdhani (SIL Open Font License), dans scripts/fonts.
"""
import math
import os
import random

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONTS = os.path.join(ROOT, "scripts", "fonts")
FM_ASSETS = os.path.join(ROOT, "extra", "config", "fancymenu", "assets")
CATPACKS = os.path.join(ROOT, "installer", "files", "catpacks")
RES = os.path.join(ROOT, "installer", "res")

# Palette
BG0 = (8, 10, 12)
BG1 = (20, 25, 29)
ACCENT = (190, 242, 50)      # vert "acide" tactique
ACCENT_DIM = (120, 160, 30)
WHITE = (236, 240, 232)
GREY = (140, 150, 145)


def load_config():
    cfg = {"SERVER_NAME": "FRONTLINE", "SERVER_TAGLINE": "SERVEUR TACTIQUE"}
    path = os.path.join(ROOT, "config.env")
    if os.path.exists(path):
        for line in open(path, encoding="utf-8"):
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                cfg[k.strip()] = v.strip().strip('"')
    return cfg


def font(name, size):
    return ImageFont.truetype(os.path.join(FONTS, name), size)


def smooth_noise(w, h, scale, seed):
    """Bruit de valeur lisse (somme d'octaves), retourne un tableau 0..1."""
    rng = np.random.default_rng(seed)
    out = np.zeros((h, w), dtype=np.float64)
    amp, total = 1.0, 0.0
    for octave in range(4):
        cells = max(2, int(scale * (2 ** octave)))
        grid = rng.random((cells + 1, cells + 1))
        small = Image.fromarray((grid * 255).astype(np.uint8))
        big = small.resize((w, h), Image.BICUBIC)
        out += amp * (np.asarray(big, dtype=np.float64) / 255.0)
        total += amp
        amp *= 0.5
    out /= total
    out = (out - out.min()) / (out.max() - out.min())
    return out


def contour_layer(w, h, seed, levels=22, alpha=60, phase=0.0):
    """Lignes de niveau type carte topographique militaire.
    phase (0..1) decale les niveaux : les lignes glissent, et 1 revient a 0."""
    n = smooth_noise(w, h, 3, seed)
    bands = (n * levels) + phase
    frac = bands - np.floor(bands)
    # distance (en pixels) a la ligne de niveau la plus proche : trait d'epaisseur constante
    gy, gx = np.gradient(bands)
    slope = np.maximum(np.hypot(gx, gy), 1e-6)
    dist = np.minimum(frac, 1 - frac) / slope
    width = max(0.8, w / 1600)
    line = (np.clip(1.0 - dist / width, 0, 1) * 255).astype(np.uint8)
    img = Image.fromarray(line)
    layer = Image.new("RGBA", (w, h), ACCENT + (0,))
    layer.putalpha(img.point(lambda v: int(v * alpha / 255)))
    return layer


def draw_grid(d, w, h, step, color):
    for x in range(0, w, step):
        d.line([(x, 0), (x, h)], fill=color, width=1)
    for y in range(0, h, step):
        d.line([(0, y), (w, y)], fill=color, width=1)


def background(w=1920, h=1080, seed=7, left_shade=True, phase=0.0, grid_alpha=10):
    # Degrade de base
    y = np.linspace(0, 1, h)[:, None]
    x = np.linspace(0, 1, w)[None, :]
    base = np.zeros((h, w, 3))
    for i in range(3):
        base[..., i] = BG0[i] + (BG1[i] - BG0[i]) * (0.6 * x + 0.4 * (1 - y))
    img = Image.fromarray(base.astype(np.uint8)).convert("RGBA")

    # Terrain diffus
    n = smooth_noise(w // 4, h // 4, 2, seed + 1)
    fog = Image.fromarray((n * 40).astype(np.uint8)).resize((w, h), Image.BICUBIC)
    fog_layer = Image.new("RGBA", (w, h), (60, 80, 60, 0))
    fog_layer.putalpha(fog)
    img = Image.alpha_composite(img, fog_layer)

    img = Image.alpha_composite(img, contour_layer(w, h, seed, alpha=38, phase=phase))

    # Grille fine
    grid = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    gd = ImageDraw.Draw(grid)
    draw_grid(gd, w, h, max(16, 64 * w // 1920), (255, 255, 255, grid_alpha))
    img = Image.alpha_composite(img, grid)

    # Elements HUD (reticule, marqueurs, coordonnees)
    hud = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    hd = ImageDraw.Draw(hud)
    rng = random.Random(seed)
    cx, cy, r = int(w * 0.70), int(h * 0.46), int(h * 0.22)
    hd.ellipse([cx - r, cy - r, cx + r, cy + r], outline=ACCENT + (70,), width=2)
    hd.ellipse([cx - r // 3, cy - r // 3, cx + r // 3, cy + r // 3], outline=ACCENT + (50,), width=1)
    for a in range(0, 360, 10):
        rad = math.radians(a)
        l = 18 if a % 30 == 0 else 8
        x0, y0 = cx + (r - l) * math.cos(rad), cy + (r - l) * math.sin(rad)
        x1, y1 = cx + r * math.cos(rad), cy + r * math.sin(rad)
        hd.line([(x0, y0), (x1, y1)], fill=ACCENT + (90,), width=2)
    hd.line([(cx - r - 60, cy), (cx - 30, cy)], fill=ACCENT + (80,), width=2)
    hd.line([(cx + 30, cy), (cx + r + 60, cy)], fill=ACCENT + (80,), width=2)
    hd.line([(cx, cy - r - 60), (cx, cy - 30)], fill=ACCENT + (80,), width=2)
    hd.line([(cx, cy + 30), (cx, cy + r + 60)], fill=ACCENT + (80,), width=2)
    small = font("Rajdhani_wght_700.ttf", 20)
    for i in range(7):
        px, py = rng.randint(int(w * 0.45), w - 120), rng.randint(80, h - 120)
        s = 9
        hd.polygon([(px, py - s), (px + s, py), (px, py + s), (px - s, py)], outline=ACCENT + (110,))
        hd.text((px + 14, py - 10), f"OBJ-{chr(65 + i)}  {rng.randint(100, 999)}m", font=small, fill=ACCENT + (110,))
    hd.text((w - 330, h - 60), f"GRID {rng.randint(10, 99)}S {rng.randint(1000, 9999)} {rng.randint(1000, 9999)}",
            font=small, fill=GREY + (120,))
    img = Image.alpha_composite(img, hud)

    # Bandeau sombre a gauche (zone des boutons)
    if left_shade:
        a = np.clip(1.0 - (np.linspace(0, 1, w) / 0.42), 0, 1) ** 1.4
        alpha = np.tile((a * 225).astype(np.uint8), (h, 1))
        shade = Image.new("RGBA", (w, h), BG0 + (0,))
        shade.putalpha(Image.fromarray(alpha))
        img = Image.alpha_composite(img, shade)

    # Vignette
    yy, xx = np.mgrid[0:h, 0:w]
    d = np.sqrt(((xx - w / 2) / (w / 2)) ** 2 + ((yy - h / 2) / (h / 2)) ** 2)
    vig = (np.clip(d - 0.55, 0, 1) * 200).astype(np.uint8)
    vl = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    vl.putalpha(Image.fromarray(vig))
    img = Image.alpha_composite(img, vl)

    # Grain
    g = np.random.default_rng(seed).integers(0, 18, (h, w), dtype=np.uint8)
    gl = Image.new("RGBA", (w, h), (255, 255, 255, 0))
    gl.putalpha(Image.fromarray(g))
    img = Image.alpha_composite(img, gl)
    return img


def animated_background(path, w=960, h=540, frames=32, ms=140, seed=7):
    """Fond anime en boucle (GIF) : les lignes de relief glissent d'un niveau
    complet sur la boucle et la grille scintille legerement."""
    imgs = []
    for i in range(frames):
        t = i / frames
        ga = int(10 + 6 * (0.5 + 0.5 * math.sin(2 * math.pi * t * 2)))
        imgs.append(background(w, h, seed=seed, phase=t, grid_alpha=ga).convert("RGB"))
    pal = imgs[0].quantize(colors=128, method=Image.MEDIANCUT)
    q = [im.quantize(palette=pal, dither=Image.Dither.NONE) for im in imgs]
    q[0].save(path, save_all=True, append_images=q[1:], duration=ms, loop=0, optimize=True, disposal=1)


def logo(cfg, w=1200, h=300):
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    name = cfg["SERVER_NAME"].upper()
    size = 170
    f = font("Oswald_wght_700.ttf", size)
    while d.textlength(name, font=f) > w - 60 and size > 40:
        size -= 6
        f = font("Oswald_wght_700.ttf", size)
    # barre d'accent
    d.rectangle([0, 30, 14, 30 + size + 10], fill=ACCENT + (255,))
    # ombre
    shadow = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).text((40, 8), name, font=f, fill=(0, 0, 0, 200))
    shadow = shadow.filter(ImageFilter.GaussianBlur(6))
    img = Image.alpha_composite(img, shadow)
    d = ImageDraw.Draw(img)
    d.text((34, 0), name, font=f, fill=WHITE + (255,))
    tag = cfg["SERVER_TAGLINE"].upper()
    ft = font("Rajdhani_wght_700.ttf", 46)
    y = 30 + size + 22
    d.text((38, y), tag, font=ft, fill=ACCENT + (255,))
    tw = d.textlength(tag, font=ft)
    d.line([(38 + tw + 20, y + 27), (w - 20, y + 27)], fill=ACCENT + (140,), width=3)
    return img.crop(img.getbbox())


def button(state, w=800, h=88):
    """Texture de bouton facon menu de jeu tactique. state: normal|hover|inactive"""
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    if state == "normal":
        # degrade noir transparent vers la droite
        a = (np.clip(1 - np.linspace(0, 1, w) * 1.1, 0, 1) * 190).astype(np.uint8)
        fill = Image.new("RGBA", (w, h), (12, 15, 18, 0))
        fill.putalpha(Image.fromarray(np.tile(a, (h, 1))))
        img = Image.alpha_composite(img, fill)
        d = ImageDraw.Draw(img)
        d.rectangle([0, 0, 5, h - 1], fill=(255, 255, 255, 70))
    elif state == "hover":
        a = (np.clip(1 - np.linspace(0, 1, w) * 0.9, 0.08, 1) * 235).astype(np.uint8)
        fill = Image.new("RGBA", (w, h), ACCENT + (0,))
        fill.putalpha(Image.fromarray(np.tile(a, (h, 1))))
        img = Image.alpha_composite(img, fill)
        d = ImageDraw.Draw(img)
        d.rectangle([0, 0, 13, h - 1], fill=WHITE + (255,))
        d.line([(0, 0), (w - 1, 0)], fill=WHITE + (120,), width=3)
        d.line([(0, h - 1), (w - 1, h - 1)], fill=WHITE + (120,), width=3)
        # chevrons a droite
        for i in range(3):
            x = w - 90 + i * 22
            d.polygon([(x, 26), (x + 12, h // 2), (x, h - 26), (x + 7, h // 2)], fill=BG0 + (200,))
    else:  # inactive
        fill = Image.new("RGBA", (w, h), (30, 30, 30, 110))
        img = Image.alpha_composite(img, fill)
        d = ImageDraw.Draw(img)
        d.rectangle([0, 0, 5, h - 1], fill=(120, 120, 120, 120))
    return img


def side_panel(w=520, h=1080):
    a = np.clip(1 - np.linspace(0, 1, w) ** 1.6, 0, 1)
    alpha = (np.tile(a, (h, 1)) * 210).astype(np.uint8)
    img = Image.new("RGBA", (w, h), BG0 + (0,))
    img.putalpha(Image.fromarray(alpha))
    d = ImageDraw.Draw(img)
    d.rectangle([0, 0, 6, h], fill=ACCENT + (255,))
    return img


def ico(path, base):
    base.save(path, sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (128, 128), (256, 256)])


def emblem(cfg, size=512):
    """Lettres pochoir (EMBLEM_LETTERS, defaut FL) dans un cadre, souligne par une
    ligne de front a dents (symbole de carte militaire)."""
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    u = size / 512
    x0, y0, x1, y1 = 40 * u, 100 * u, 472 * u, 380 * u
    d.rectangle([x0, y0, x1, y1], fill=BG1 + (255,), outline=ACCENT + (255,), width=int(10 * u))
    letters = (cfg.get("EMBLEM_LETTERS") or "FL").upper()[:3]
    f = font("Oswald_wght_700.ttf", int(200 * u))
    gap = 22 * u
    masks = []
    for ch in letters:
        bb = d.textbbox((0, 0), ch, font=f)
        w, h = bb[2] - bb[0], bb[3] - bb[1]
        m = Image.new("L", (int(w) + 2, int(h) + 2), 0)
        ImageDraw.Draw(m).text((-bb[0], -bb[1]), ch, font=f, fill=255)
        a = np.asarray(m) > 127
        # pont de pochoir : on coupe juste a droite de la barre verticale (colonnes pleines)
        full = np.where(a.mean(axis=0) > 0.9)[0]
        if len(full):
            c = int(full.max()) + 1
            arr = np.asarray(m).copy()
            arr[:, c:c + max(2, int(7 * u))] = 0
            m = Image.fromarray(arr)
        # lettres elargies : pochoir plus massif, moins "affiche de film"
        m = m.resize((int(m.width * 1.45), m.height), Image.LANCZOS)
        masks.append(m)
    total = sum(m.width for m in masks) + gap * (len(masks) - 1)
    x = (size - total) / 2
    hmax = max(m.height for m in masks)
    yt = (y0 + y1) / 2 - hmax / 2
    for m in masks:
        layer = Image.new("RGBA", m.size, WHITE + (255,))
        img.paste(layer, (int(x), int(yt + hmax - m.height)), m)
        x += m.width + gap
    # bande "glitch" : barre d'accent coupee en tranches decalees + eclat de flash
    d = ImageDraw.Draw(img)
    by = y1 + 16 * u
    slices = [  # (decalage x, debut, fin en fraction de largeur, hauteur)
        (0, 0.00, 0.46, 10), (14, 0.46, 0.71, 10), (-10, 0.71, 1.00, 10),
        (26, 0.10, 0.38, 5), (-22, 0.58, 0.92, 5),
    ]
    yy = by
    for k, (dx, f0, f1, hh) in enumerate(slices):
        if k == 3:
            yy = by + 16 * u
        if k == 4:
            yy = by + 25 * u
        xa, xb = x0 + (x1 - x0) * f0 + dx * u, x0 + (x1 - x0) * f1 + dx * u
        d.rectangle([xa, yy, xb, yy + hh * u], fill=ACCENT + (255,))
    # eclat blanc fin qui deborde du cadre
    d.rectangle([x0 - 24 * u, by + 4 * u, x0 + (x1 - x0) * 0.30, by + 6 * u], fill=WHITE + (235,))
    d.rectangle([x0 + (x1 - x0) * 0.78, by + 20 * u, x1 + 30 * u, by + 22 * u], fill=WHITE + (200,))
    # decalage glitch sur une tranche des lettres
    gy0, gy1 = int(yt + hmax * 0.60), int(yt + hmax * 0.70)
    bx0, bx1 = int(x0 + 20 * u), int(x1 - 40 * u)
    band = img.crop((bx0, gy0, bx1, gy1))
    img.paste(Image.new("RGBA", band.size, BG1 + (255,)), (bx0, gy0))
    img.alpha_composite(band, (bx0 + int(12 * u), gy0))
    return img


def nsis_bitmaps(cfg, bg):
    # Panneau de bienvenue 164x314 et en-tete 150x57 (BMP 24 bits)
    welcome = bg.resize((558, 314)).crop((0, 0, 164, 314)).convert("RGB")
    d = ImageDraw.Draw(welcome)
    em = emblem(cfg, 110)
    welcome.paste(em, (27, 40), em)
    f = font("Oswald_wght_700.ttf", 26)
    name = cfg["SERVER_NAME"].upper()
    while d.textlength(name, font=f) > 150:
        f = font("Oswald_wght_700.ttf", f.size - 2)
    d.text(((164 - d.textlength(name, font=f)) / 2, 165), name, font=f, fill=WHITE)
    d.rectangle([20, 205, 144, 208], fill=ACCENT)
    welcome.save(os.path.join(RES, "welcome.bmp"))
    header = Image.new("RGB", (150, 57), BG0)
    em = emblem(cfg, 49)
    header.paste(em, (97, 4), em)
    header.save(os.path.join(RES, "header.bmp"))


def main():
    cfg = load_config()
    for p in (FM_ASSETS, CATPACKS, RES):
        os.makedirs(p, exist_ok=True)

    bg = background()
    bg.convert("RGB").save(os.path.join(FM_ASSETS, "title_background.jpg"), quality=90, optimize=True)
    background(left_shade=False, seed=11).convert("RGB").resize((1600, 900), Image.LANCZOS).save(
        os.path.join(CATPACKS, "frontline.jpg"), quality=88, optimize=True)
    animated_background(os.path.join(FM_ASSETS, "title_background_anim.gif"))
    logo(cfg).save(os.path.join(FM_ASSETS, "logo.png"), optimize=True)
    for st in ("normal", "hover", "inactive"):
        button(st).save(os.path.join(FM_ASSETS, f"button_{st}.png"), optimize=True)
    side_panel().save(os.path.join(FM_ASSETS, "pause_panel.png"), optimize=True)
    em = emblem(cfg)
    em.save(os.path.join(FM_ASSETS, "emblem.png"), optimize=True)
    ico(os.path.join(RES, "icon.ico"), em)
    em.resize((256, 256), Image.LANCZOS).save(os.path.join(RES, "icon.png"))
    nsis_bitmaps(cfg, bg)
    print("Visuels generes.")


if __name__ == "__main__":
    main()
