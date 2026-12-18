#!/usr/bin/env python3
"""Convertit en fins de ligne Unix (LF) les fichiers texte d'un dossier.

.gitattributes (text=auto eol=lf) fait stocker ces fichiers en LF par git. Si packwiz
calcule l'empreinte sur la version CRLF de l'export CurseForge (Windows), le fichier servi
par GitHub ne correspond plus a index.toml : "Hash invalid!" dans le launcher.
Usage : normalize_eol.py dossier
"""
import os
import sys

BINARY = {".jar", ".zip", ".png", ".jpg", ".jpeg", ".bmp", ".ico", ".ttf", ".dat", ".ogg", ".gif"}
root = sys.argv[1]
n = 0
for d, _, files in os.walk(root):
    for f in files:
        if os.path.splitext(f)[1].lower() in BINARY:
            continue
        p = os.path.join(d, f)
        data = open(p, "rb").read()
        if b"\0" in data or b"\r\n" not in data:
            continue
        open(p, "wb").write(data.replace(b"\r\n", b"\n"))
        n += 1
print(f"Fins de ligne LF : {n} fichier(s) corrige(s)")
