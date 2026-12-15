#!/usr/bin/env python3
"""Ajoute preserve = true aux entrees donnees de index.toml (packwiz).

packwiz-installer n'ecrase alors jamais ces fichiers s'ils existent deja chez
le joueur. packwiz refresh conserve ce drapeau (core/indexfiles.go).
Usage : mark_preserve.py index.toml chemin1 [chemin2 ...]
"""
import sys

index, targets = sys.argv[1], set(sys.argv[2:])
blocks = open(index, encoding="utf-8").read().split("[[files]]")
out = [blocks[0]]
for b in blocks[1:]:
    file_line = [l for l in b.splitlines() if l.strip().startswith("file = ")]
    path = file_line[0].split("=", 1)[1].strip().strip('"') if file_line else None
    if path in targets and "preserve" not in b:
        b = b.rstrip("\n") + "\npreserve = true\n\n"
        targets.discard(path)
    out.append(b)
open(index, "w", encoding="utf-8").write("[[files]]".join(out))
for t in sorted(targets):
    print("preserve : entree introuvable ou deja marquee :", t)
