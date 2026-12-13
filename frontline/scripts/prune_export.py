#!/usr/bin/env python3
"""Supprime d'un export CurseForge decompresse les fichiers listes dans exclude.txt.

Usage : python3 scripts/prune_export.py <dossier_export_decompresse>
Affiche ce qui est retire, pour que l'admin puisse verifier dans les logs.
"""
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def to_regex(pattern):
    out = ""
    i = 0
    while i < len(pattern):
        c = pattern[i]
        if pattern.startswith("**/", i):
            out += "(?:.*/)?"
            i += 3
            continue
        if pattern.startswith("**", i):
            out += ".*"
            i += 2
            continue
        if c == "*":
            out += "[^/]*"
        elif c == "?":
            out += "[^/]"
        else:
            out += re.escape(c)
        i += 1
    return re.compile("^" + out + "$")


def load_rules():
    inc, exc = [], []
    for line in open(os.path.join(ROOT, "scripts", "exclude.txt"), encoding="utf-8"):
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        if line.startswith("!"):
            exc.append(to_regex(line[1:]))
        else:
            inc.append(to_regex(line))
    return inc, exc


def main():
    export_dir = sys.argv[1]
    overrides = os.path.join(export_dir, "overrides")
    if not os.path.isdir(overrides):
        print("Pas de dossier overrides/, rien a nettoyer.")
        return
    inc, exc = load_rules()
    removed, size = 0, 0
    for dirpath, _dirs, files in os.walk(overrides):
        for name in files:
            full = os.path.join(dirpath, name)
            rel = os.path.relpath(full, overrides).replace(os.sep, "/")
            if any(r.match(rel) for r in inc) and not any(r.match(rel) for r in exc):
                size += os.path.getsize(full)
                os.remove(full)
                removed += 1
                if removed <= 40:
                    print("  retire :", rel)
    # dossiers vides
    for dirpath, dirs, files in os.walk(overrides, topdown=False):
        if dirpath != overrides and not os.listdir(dirpath):
            os.rmdir(dirpath)
    print(f"{removed} fichiers retires ({size / 1048576:.1f} Mo).")
    jars = []
    mods = os.path.join(overrides, "mods")
    if os.path.isdir(mods):
        jars = sorted(os.listdir(mods))
    if jars:
        print("Jars hors CurseForge inclus depuis l export (servis par GitHub) :")
        for j in jars:
            print("  -", j)


if __name__ == "__main__":
    main()
