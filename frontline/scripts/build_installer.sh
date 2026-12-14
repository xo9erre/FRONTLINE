#!/usr/bin/env bash
# Construit l'installateur Windows dist/<NOM>-Setup.exe.
# Necessite : makensis (NSIS 3), python3 + Pillow + numpy, curl, unzip.
# Fonctionne sous Linux (action GitHub) ; makensis existe aussi sous Windows.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
set -a; source <(sed 's/\r$//' config.env); set +a
# Sur GitHub Actions, le depot est detecte automatiquement.
if [[ "$GITHUB_REPO" == CHANGE_MOI* && -n "${GITHUB_REPOSITORY:-}" ]]; then
  GITHUB_REPO="$GITHUB_REPOSITORY"
fi
[[ "$SERVER_ADDRESS" == CHANGE_MOI* ]] && echo "ATTENTION : SERVER_ADDRESS n'est pas rempli dans config.env."

# Empreintes des binaires telecharges (verifiees, pour ne jamais embarquer
# un fichier altere). A mettre a jour si PRISM_VERSION change.
PRISM_ZIP="PrismLauncher-Windows-MinGW-w64-Portable-${PRISM_VERSION}.zip"
PRISM_URL="https://github.com/PrismLauncher/PrismLauncher/releases/download/${PRISM_VERSION}/${PRISM_ZIP}"
PRISM_SHA256_12_0_0="5bbcca31731ec5e267e8492899f51f983b4ee2ba79e220d1ba467c651073e593"
BOOT_URL="https://github.com/packwiz/packwiz-installer-bootstrap/releases/download/v0.0.3/packwiz-installer-bootstrap.jar"
BOOT_SHA256="a8fbb24dc604278e97f4688e82d3d91a318b98efc08d5dbfcbcbcab6443d116c"
# packwiz-installer pre-embarque : le premier lancement ne depend pas de l'API
# GitHub (limitee a 60 requetes/heure par IP). Le bootstrap le met a jour ensuite.
PWI_URL="https://github.com/packwiz/packwiz-installer/releases/download/v0.5.14/packwiz-installer.jar"
PWI_SHA256="c9f646908d340d84773948a9a7d98bc1dae250d35e1016dc6e2b8459760b5598"

CACHE="build/cache"; STAGE="build/stage"
mkdir -p "$CACHE" dist
rm -rf "$STAGE"; mkdir -p "$STAGE"/{prism,instance,res,themes,catpacks}

fetch() { # url fichier sha256
  if [[ ! -f "$2" ]]; then curl -fsSL --retry 3 -o "$2.part" "$1" && mv "$2.part" "$2"; fi
  if [[ -n "$3" ]]; then
    echo "$3  $2" | sha256sum -c --quiet - || { echo "Empreinte invalide : $2" >&2; rm -f "$2"; exit 1; }
  fi
}

expected=""
[[ "$PRISM_VERSION" == "12.0.0" ]] && expected="$PRISM_SHA256_12_0_0"
[[ -z "$expected" ]] && echo "ATTENTION : pas d'empreinte connue pour Prism $PRISM_VERSION, verification sautee."
fetch "$PRISM_URL" "$CACHE/$PRISM_ZIP" "$expected"
fetch "$BOOT_URL" "$CACHE/packwiz-installer-bootstrap.jar" "$BOOT_SHA256"
fetch "$PWI_URL" "$CACHE/packwiz-installer.jar" "$PWI_SHA256"

unzip -q "$CACHE/$PRISM_ZIP" -d "$STAGE/prism"
# Certaines archives ont un dossier racine : on le remonte.
if [[ ! -f "$STAGE/prism/prismlauncher.exe" ]]; then
  sub="$(dirname "$(find "$STAGE/prism" -name prismlauncher.exe | head -1)")"
  mv "$sub"/* "$STAGE/prism/" && rmdir "$sub" 2>/dev/null || true
fi
test -f "$STAGE/prism/portable.txt" || echo "portable" > "$STAGE/prism/portable.txt"

# Versions Minecraft / Forge : celles du pack construit, sinon de l'export.
MC_VERSION="1.20.1"; FORGE_VERSION=""
if [[ -f pack/pack.toml ]]; then
  MC_VERSION="$(sed -n 's/^minecraft = "\(.*\)"/\1/p' pack/pack.toml)"
  FORGE_VERSION="$(sed -n 's/^forge = "\(.*\)"/\1/p' pack/pack.toml)"
fi
if [[ -z "$FORGE_VERSION" ]]; then
  EXPORT="$(ls -t export/*.zip 2>/dev/null | head -1 || true)"
  if [[ -n "$EXPORT" ]]; then
    FORGE_VERSION="$(unzip -p "$EXPORT" manifest.json | python3 -c 'import json,sys; m=json.load(sys.stdin)["minecraft"]; print([l["id"] for l in m["modLoaders"] if l.get("primary")][0].split("-",1)[1])')"
    MC_VERSION="$(unzip -p "$EXPORT" manifest.json | python3 -c 'import json,sys; print(json.load(sys.stdin)["minecraft"]["version"])')"
  fi
fi
[[ -z "$FORGE_VERSION" ]] && { echo "Version de Forge introuvable (ni pack/ ni export/)." >&2; exit 1; }
echo "Minecraft $MC_VERSION / Forge $FORGE_VERSION"

PACK_URL="https://raw.githubusercontent.com/${GITHUB_REPO}/${GITHUB_BRANCH}/pack/pack.toml"
render() { # modele sortie
  sed -e "s|@SERVER_NAME@|${SERVER_NAME}|g" -e "s|@SERVER_ADDRESS@|${SERVER_ADDRESS}|g" \
      -e "s|@INSTANCE_ID@|${INSTANCE_ID}|g" -e "s|@PACK_URL@|${PACK_URL}|g" \
      -e "s|@MEM_MIN@|${MEM_MIN}|g" -e "s|@MEM_MAX@|${MEM_MAX}|g" \
      -e "s|@AUTO_JOIN@|${AUTO_JOIN:-false}|g" -e "s|@MC_VERSION@|${MC_VERSION}|g" \
      -e "s|@FORGE_VERSION@|${FORGE_VERSION}|g" -e "s|@PRISM_VERSION@|${PRISM_VERSION}|g" \
      -e "s|@GITHUB_REPO@|${GITHUB_REPO}|g" "$1" | sed 's/$/\r/' > "$2"
}
render installer/templates/instance.cfg.in "$STAGE/instance/instance.cfg"
PREVIEW=""
if [[ "$GITHUB_REPO" == CHANGE_MOI* ]]; then
  # Depot pas encore cree : pas de mise a jour des mods (sinon le lancement
  # echouerait). Sert seulement a voir l'installateur et le launcher.
  PREVIEW="-APERCU"
  sed -i '/^OverrideCommands=/d; /^PreLaunchCommand=/d' "$STAGE/instance/instance.cfg"
  echo "APERCU : GITHUB_REPO non rempli, installateur sans mise a jour des mods."
fi
render installer/templates/mmc-pack.json.in "$STAGE/instance/mmc-pack.json"
render installer/templates/prismlauncher.cfg.in "$STAGE/prismlauncher.cfg"
render installer/templates/NOTICE.txt.in "$STAGE/NOTICE.txt"
cp "$CACHE/packwiz-installer-bootstrap.jar" "$CACHE/packwiz-installer.jar" "$STAGE/instance/"

python3 scripts/gen_assets.py >/dev/null
cp installer/res/* "$STAGE/res/"
cp -r installer/files/themes/frontline "$STAGE/themes/"
cp installer/files/catpacks/frontline.jpg "$STAGE/catpacks/"

SAFE_NAME="$(echo "$SERVER_NAME" | tr -cd '[:alnum:]_-')"
OUT="dist/${SAFE_NAME}-Setup${PREVIEW}.exe"
APPVERSION="$(date -u +%Y.%m.%d)"
makensis -V2 -INPUTCHARSET UTF8 \
  -DAPPNAME="$SERVER_NAME" -DINSTANCE_ID="$INSTANCE_ID" -DAPPVERSION="$APPVERSION" \
  -DSTAGE="$ROOT/$STAGE" -DOUTFILE="$ROOT/$OUT" installer/installer.nsi
sha256sum "$OUT" | tee "$OUT.sha256"
ls -la "$OUT"
