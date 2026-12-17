"""Genere la planche d'images du fond anime "Relief" du menu Echap (memes lignes de niveau
vertes que le menu principal). Sortie : textures/gui/pause_topo.png, FRAMES images empilees
verticalement, lignes blanches sur fond transparent (la couleur et l'opacite sont donnees en jeu)."""
import os
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gen_assets as ga  # noqa: E402

W, H, FRAMES = 400, 225, 16
OUT = os.path.join(ga.ROOT, "src", "main", "resources", "assets", "fallenlegion", "textures", "gui", "pause_topo.png")


GUI = os.path.dirname(OUT)


def base():
    """Fond du menu principal sans les lignes de niveau (elles sont animees par-dessus en jeu)."""
    orig = ga.contour_layer
    ga.contour_layer = lambda w, h, seed, levels=22, alpha=60, phase=0.0: Image.new("RGBA", (w, h), (0, 0, 0, 0))
    try:
        b = ga.background(960, 540, seed=7)
    finally:
        ga.contour_layer = orig
    b.convert("RGB").save(os.path.join(GUI, "pause_base.png"), optimize=True)


def menu_assets():
    """Logo et boutons identiques au menu principal (FancyMenu)."""
    ga.logo(ga.load_config()).save(os.path.join(GUI, "logo.png"), optimize=True)
    for st in ("normal", "hover"):
        ga.button(st).save(os.path.join(GUI, f"button_{st}.png"), optimize=True)


def main():
    base()
    menu_assets()
    sheet = Image.new("LA", (W, H * FRAMES), (255, 0))
    for i in range(FRAMES):
        layer = ga.contour_layer(W, H, 7, levels=22, alpha=255, phase=i / FRAMES)
        a = np.asarray(layer.split()[3])
        frame = Image.new("LA", (W, H), (255, 0))
        frame.putalpha(Image.fromarray(a))
        sheet.paste(frame, (0, i * H))
    sheet.save(OUT, optimize=True)
    print(OUT, os.path.getsize(OUT))


if __name__ == "__main__":
    main()
