#!/usr/bin/env bash
# Verifie le pack construit dans pack/ EXACTEMENT comme un joueur : sert le pack
# en local et lance packwiz-installer (sans interface) dans un dossier vide.
# Tous les mods sont reellement telecharges. Les mods dont l'auteur interdit le
# telechargement par des outils tiers sont listes dans pack-report.md : il faut
# deposer leur jar dans vendor/mods/ (copie depuis l'instance CurseForge).
#
# Necessite : java 17+, python3, curl. Code de sortie 1 si un mod manque.
set -uo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
REPORT="pack-report.md"
BOOT_URL="https://github.com/packwiz/packwiz-installer-bootstrap/releases/download/v0.0.3/packwiz-installer-bootstrap.jar"
BOOT_SHA256="a8fbb24dc604278e97f4688e82d3d91a318b98efc08d5dbfcbcbcab6443d116c"

WORK="$(mktemp -d)"
cleanup() { [[ -n "${SERVER_PID:-}" ]] && kill "$SERVER_PID" 2>/dev/null; rm -rf "$WORK"; }
trap cleanup EXIT

mkdir -p build/cache
if [[ ! -f build/cache/packwiz-installer-bootstrap.jar ]]; then
  curl -fsSL --retry 3 -o build/cache/packwiz-installer-bootstrap.jar "$BOOT_URL"
fi
PWI_URL="https://github.com/packwiz/packwiz-installer/releases/download/v0.5.14/packwiz-installer.jar"
PWI_SHA256="c9f646908d340d84773948a9a7d98bc1dae250d35e1016dc6e2b8459760b5598"
if [[ ! -f build/cache/packwiz-installer.jar ]]; then
  curl -fsSL --retry 3 -o build/cache/packwiz-installer.jar "$PWI_URL"
fi
echo "$BOOT_SHA256  build/cache/packwiz-installer-bootstrap.jar" | sha256sum -c --quiet - || exit 1
echo "$PWI_SHA256  build/cache/packwiz-installer.jar" | sha256sum -c --quiet - || exit 1
cp build/cache/packwiz-installer-bootstrap.jar build/cache/packwiz-installer.jar "$WORK/"

PORT=8765
python3 -m http.server "$PORT" --bind 127.0.0.1 --directory pack >/dev/null 2>&1 &
SERVER_PID=$!
sleep 2

echo "Installation de test (comme un joueur)..."
( cd "$WORK" && java -jar packwiz-installer-bootstrap.jar --bootstrap-no-update -g -s client \
    "http://127.0.0.1:${PORT}/pack.toml" ) > "$WORK/install.log" 2>&1
STATUS=$?
tail -5 "$WORK/install.log"

python3 - "$WORK/install.log" "$WORK" "$REPORT" "$STATUS" <<'PY'
import os, re, sys
log, work, report, status = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4])
text = open(log, encoding="utf-8", errors="replace").read()
lines = text.splitlines()
# Noms des mods du pack (certains contiennent ":", ex. "TaCZ: Presence")
names = []
for f in os.listdir("pack/mods") if os.path.isdir("pack/mods") else []:
    if f.endswith(".pw.toml"):
        nm = re.search(r'^name\s*=\s*"(.*)"', open(os.path.join("pack/mods", f), encoding="utf-8").read(), re.M)
        if nm:
            names.append(nm.group(1))
names.sort(key=len, reverse=True)
excluded = []
for i, l in enumerate(lines):
    if "excluded from the CurseForge API" in l:
        # la ligne precedente (ou celle-ci) commence par "<nom>: "
        found = None
        for cand in (l, lines[i - 1] if i else ""):
            found = next((n for n in names if cand.startswith(n + ":")), None)
            if found:
                break
            m = re.match(r"^(.+?):\s", cand)
            if m and "Exception" not in m.group(1):
                found = m.group(1).strip()
                break
        found = found or "(nom illisible, voir le log)"
        if found not in excluded:
            excluded.append(found)
# Resolution nom -> fichier attendu et projet CurseForge
details = []
for name in excluded:
    fn, pid = name, "?"
    for f in os.listdir("pack/mods") if os.path.isdir("pack/mods") else []:
        if not f.endswith(".pw.toml"):
            continue
        t = open(os.path.join("pack/mods", f), encoding="utf-8").read()
        nm = re.search(r'^name\s*=\s*"(.*)"', t, re.M)
        if f == name or os.path.basename(name) == f or (nm and nm.group(1) == name):
            fnm = re.search(r'^filename\s*=\s*"(.*)"', t, re.M)
            pm = re.search(r'project-id\s*=\s*(\d+)', t)
            fn = fnm.group(1) if fnm else name
            pid = pm.group(1) if pm else "?"
            break
    details.append((name, fn, pid))
failed_other = (status != 0) and not excluded
mods_ok = len([f for f in os.listdir(os.path.join(work, "mods"))]) if os.path.isdir(os.path.join(work, "mods")) else 0
with open(report, "w", encoding="utf-8") as r:
    r.write("# Rapport de verification du pack\n\n")
    r.write(f"Jars installes lors du test : {mods_ok}\n\n")
    if details:
        r.write("## Mods a deposer dans vendor/mods/\n\n")
        r.write("Leur auteur interdit le telechargement par des outils tiers. Copie le jar\n")
        r.write("depuis le dossier mods de ton instance CurseForge, avec ce nom exact :\n\n")
        r.write("| Mod | Fichier attendu | Projet CurseForge |\n|---|---|---|\n")
        for name, fn, pid in details:
            r.write(f"| {name} | `{fn}` | https://www.curseforge.com/projects/{pid} |\n")
    elif failed_other:
        r.write("## ECHEC\n\nL'installation de test a echoue pour une autre raison. Extrait du log :\n\n```\n")
        r.write("\n".join(lines[-40:]) + "\n```\n")
    else:
        r.write("Tout est telechargeable automatiquement. Rien a faire.\n")
print(open(report, encoding="utf-8").read())
sys.exit(1 if (details or failed_other) else 0)
PY
