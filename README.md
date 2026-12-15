# FRONTLINE

Ce dépôt contient deux choses :

- **Le launcher et le modpack** : installateur Windows et pack de mods mis à jour automatiquement.
  - Joueurs : onglet **Releases** > `launcher` > `FRONTLINE-Setup.exe`.
  - Admin : [LISEZ-MOI.txt](LISEZ-MOI.txt), puis [docs/GUIDE-COMPLET.md](docs/GUIDE-COMPLET.md).
  - Mettre à jour le modpack : export CurseForge > glisser sur `PREPARER-EXPORT.bat` > Commit, Push.
- **Le mod frontlinemain** (dossier `src/`) : voir [MOD-LISEZ-MOI.txt](MOD-LISEZ-MOI.txt).
  - Chaque modification sur main publie le jar dans la release `dev-latest`, puis le pack est reconstruit automatiquement pour l'inclure.
