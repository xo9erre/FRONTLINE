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


def main():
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
