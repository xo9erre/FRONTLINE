#!/usr/bin/env bash
# Construit le pack packwiz (dossier pack/) a partir de l'export CurseForge le
# plus recent de export/ et des fichiers ajoutes de extra/.
#
# Utilise par l'action GitHub "Construire le pack". En local (Linux, macOS ou
# Git Bash sous Windows) : packwiz doit etre installe (go install
# github.com/packwiz/packwiz@latest), ainsi que python3 avec Pillow.
#
# Usage : scripts/build_pack.sh [chemin/vers/export.zip]
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
set -a; source <(sed 's/\r$//' config.env); set +a
# Sur GitHub Actions, le depot est detecte automatiquement.
if [[ "$GITHUB_REPO" == CHANGE_MOI* && -n "${GITHUB_REPOSITORY:-}" ]]; then
  GITHUB_REPO="$GITHUB_REPOSITORY"
fi
[[ "$SERVER_ADDRESS" == CHANGE_MOI* ]] && echo "ATTENTION : SERVER_ADDRESS n'est pas rempli dans config.env."

EXPORT="${1:-}"
if [[ -z "$EXPORT" ]]; then
  shopt -s nullglob
  zips=(export/*.zip)
  shopt -u nullglob
  if (( ${#zips[@]} > 1 )); then
    echo "Plusieurs exports dans export/ : n'en garder qu'un seul (supprimer les anciens)." >&2
    printf '  %s\n' "${zips[@]}" >&2
    exit 1
  fi
  EXPORT="${zips[0]:-}"
fi
if [[ -z "$EXPORT" || ! -f "$EXPORT" ]]; then
  echo "Aucun export CurseForge (.zip) trouve dans export/." >&2
  exit 1
fi
echo "Export utilise : $EXPORT"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
unzip -q "$EXPORT" -d "$WORK/export"
python3 scripts/prune_export.py "$WORK/export"

# Le pack est reconstruit de zero a chaque fois : un mod retire de l'export
# disparait donc aussi chez les joueurs.
rm -rf pack
mkdir -p pack
cp scripts/packwizignore.txt pack/.packwizignore
(
  cd pack
  packwiz -y curseforge import "$WORK/export/manifest.json"
)

# Mods heberges sur GitHub : jars a partage restreint et mods perso
python3 scripts/apply_vendor.py pack vendor/mods

# Ajouts : menus FancyMenu, visuels, liste de serveurs
if [[ "${FANCYMENU_AUTO:-true}" == "true" ]]; then
  python3 scripts/gen_assets.py
  python3 scripts/build_fancymenu.py
fi
cp -r extra/. pack/
python3 scripts/make_servers_dat.py pack/servers.dat
# Reglages du jeu de l'export, sans les touches ni le dernier serveur
[[ -f pack/options.txt ]] && python3 scripts/filter_options.py pack/options.txt

# Metadonnees du pack
VERSION="$(date -u +%Y.%m.%d-%H%M)"
python3 - "$VERSION" <<'PY'
import re, sys, os
p = "pack/pack.toml"
s = open(p, encoding="utf-8").read()
def setkey(s, key, val):
    line = f'{key} = "{val}"'
    if re.search(rf'^{key} = .*$', s, flags=re.M):
        return re.sub(rf'^{key} = .*$', line, s, count=1, flags=re.M)
    return line + "\n" + s
s = setkey(s, "name", os.environ["SERVER_NAME"])
s = setkey(s, "version", sys.argv[1])
open(p, "w", encoding="utf-8").write(s)
PY

# Fins de ligne LF, comme git les stocke : sinon l'empreinte de index.toml ne correspond
# plus au fichier servi par GitHub ("Hash invalid!" chez les joueurs).
python3 scripts/normalize_eol.py pack

(
  cd pack
  packwiz refresh
  # Fichiers fournis une seule fois puis laisses au joueur (jamais ecrases).
  python3 ../scripts/mark_preserve.py index.toml servers.dat options.txt config/fancymenu/options.txt \
    config/tacz_kill_feed_plus-client.toml config/modernhud-hud.toml config/xaerominimap.txt
  packwiz refresh
)

echo
echo "Pack construit : version $VERSION"
grep -E '^(minecraft|forge) = ' pack/pack.toml || true
echo "Mods : $(ls pack/mods/*.pw.toml 2>/dev/null | wc -l) fichiers .pw.toml"
echo "URL du pack : https://raw.githubusercontent.com/${GITHUB_REPO}/${GITHUB_BRANCH}/pack/pack.toml"
