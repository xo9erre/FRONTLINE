#!/usr/bin/env python3
"""Remplace, dans le pack, les mods CurseForge par les jars deposes dans vendor/mods/.

Pour chaque jar de vendor/mods/ :
- si un fichier pack/mods/*.pw.toml reference ce nom de fichier, il est supprime
  et le jar est copie a sa place (le jar sera alors servi depuis GitHub) ;
- sinon le jar est ajoute tel quel (mod perso hors CurseForge).

Usage : apply_vendor.py <dossier_pack> <dossier_vendor_mods>
"""
import os
import re
import shutil
import sys

pack, vendor = sys.argv[1], sys.argv[2]
mods_dir = os.path.join(pack, "mods")
os.makedirs(mods_dir, exist_ok=True)

by_filename = {}
for name in os.listdir(mods_dir):
    if name.endswith(".pw.toml"):
        text = open(os.path.join(mods_dir, name), encoding="utf-8").read()
        m = re.search(r'^filename\s*=\s*"(.*)"', text, flags=re.M)
        if m:
            by_filename[m.group(1)] = name

jars = sorted(f for f in os.listdir(vendor) if f.lower().endswith(".jar")) if os.path.isdir(vendor) else []
for jar in jars:
    meta = by_filename.get(jar)
    if meta:
        os.remove(os.path.join(mods_dir, meta))
        print(f"  heberge sur GitHub (remplace CurseForge) : {jar}")
    else:
        print(f"  heberge sur GitHub (mod hors CurseForge)  : {jar}")
    shutil.copy2(os.path.join(vendor, jar), os.path.join(mods_dir, jar))
print(f"{len(jars)} jar(s) de vendor/mods integres.")
