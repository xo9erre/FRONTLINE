#!/usr/bin/env python3
"""Filtre options.txt (reglages Minecraft) avant distribution.

Retire les touches (key_*) : chaque joueur garde les touches par defaut ou les
siennes. Retire aussi lastServer (adresse tapee par l'admin).
Le fichier est marque preserve : envoye a la premiere installation seulement,
jamais ecrase ensuite.
Usage : filter_options.py <options.txt>
"""
import sys

p = sys.argv[1]
lines = open(p, encoding="utf-8", errors="replace").read().splitlines()
kept = [l for l in lines if not l.startswith("key_") and not l.startswith("lastServer:")]
open(p, "w", encoding="utf-8", newline="\n").write("\n".join(kept) + "\n")
print(f"options.txt : {len(lines) - len(kept)} lignes retirees (touches), {len(kept)} conservees.")
