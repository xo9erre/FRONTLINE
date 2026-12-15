# FRONTLINE : launcher du serveur (Prism Launcher préconfiguré)

Kit complet pour distribuer le modpack du serveur (Minecraft 1.20.1, Forge, TaCZ,
LR Tactical...) :

- **côté joueur** : un installateur Windows `.exe`, installé pour l'utilisateur
  seul et **sans droits administrateur**. Il installe Prism Launcher avec un thème
  tactique et une instance prête à jouer. Les mods se mettent à jour tout seuls
  à chaque lancement, en ne téléchargeant que ce qui a changé ;
- **côté admin** : tu déposes ton export CurseForge sur GitHub, une action
  automatique construit le pack, le teste comme un vrai joueur, puis publie
  l'installateur.

Connexion par compte Microsoft (page officielle de Microsoft). Minecraft, Forge et
Java sont téléchargés depuis leurs sources officielles par Prism Launcher.

---

## 1. Mise en place (une seule fois)

### a) Créer le dépôt GitHub
1. Crée un compte sur https://github.com si besoin.
2. Installe **GitHub Desktop** (https://desktop.github.com), connecte ton compte.
3. Décompresse le kit dans un dossier, par exemple `Documents\frontline`.
4. GitHub Desktop : *File > Add local repository*, choisis le dossier, accepte
   *create a repository*, puis **Publish repository** en **décochant
   "Keep this code private"**.
   Le dépôt doit être **public** : les joueurs téléchargent le pack directement
   depuis GitHub, sans compte.
5. Sur github.com, ouvre le dépôt, onglet **Settings > Actions > General** :
   vérifie que les actions sont autorisées et que *Workflow permissions* est sur
   **Read and write permissions**.

### b) Remplir `config.env`
Ouvre `config.env` avec le Bloc-notes :
- `SERVER_ADDRESS` : l'IP ou le domaine du serveur (**obligatoire**) ;
- `SERVER_NAME` et `SERVER_TAGLINE` : nom et sous-titre affichés partout.
  Le mot "Minecraft" est interdit dans le nom (règles de Mojang) ;
- `GITHUB_REPO` : peut rester tel quel, il est détecté automatiquement sur GitHub.

Puis dans GitHub Desktop : un résumé en bas à gauche, **Commit to main**, puis
**Push origin**.

### c) Lancer la première construction
Onglet **Actions** du dépôt : l'action *Construire le pack et le launcher* démarre
toute seule à chaque push. Elle dure quelques minutes, car elle télécharge
réellement tous les mods pour tester le pack.

- **Si elle est verte** : le lien de l'installateur apparaît dans le résumé de
  l'action, et dans l'onglet *Releases*.
- **Si elle est rouge avec "mods à fournir"** : ouvre `pack-report.md` sur le
  dépôt. Il liste les mods dont l'auteur interdit le téléchargement par des
  outils tiers. Copie ces jars, **sans les renommer**, depuis le dossier `mods`
  de ton instance CurseForge (clic droit sur le profil > *Open folder*) vers
  `vendor/mods/`, puis commit et push. Ils seront servis depuis GitHub.

### d) Ajouter FancyMenu (menus en jeu)
Les menus "style militaire" (écran titre, menu pause) ont besoin de 3 mods.
Ajoute-les à ton profil dans l'application CurseForge (version Forge 1.20.1),
puis refais un export (étape 2) :
- **FancyMenu**
- **Konkrete** (obligatoire pour FancyMenu)
- **Melody** (obligatoire pour FancyMenu)

Sans eux, tout fonctionne, mais avec le menu Minecraft d'origine.

---

## 2. Mettre à jour le modpack

1. Application CurseForge : sur le profil, menu **⋮ > Export profile**.
   Coche `config`, `mods` et `options.txt`. Le poids du zip obtenu n'a pas
   d'importance.
2. **Glisse ce zip sur `PREPARER-EXPORT.bat`** (à la racine du dossier). Il
   retire tout ce qui est inutile (caches, packs d'armes régénérés, données
   d'administration) et écrit `export\modpack.zip`, en général moins de 1 Mo.
   L'ancien export est remplacé. S'il reste au-dessus de 25 Mo, il affiche les
   plus gros fichiers.
3. GitHub Desktop : **Commit**, puis **Push**.

Les joueurs reçoivent la mise à jour à leur prochain lancement. Un mod retiré de
l'export est aussi retiré chez eux.

Ce que le script retire toujours de l'export (`scripts/exclude.txt`) :
- les données de l'Arcadia Admin Panel (UUID, empreintes d'IP, sel, sauvegardes
  d'inventaire) ;
- ta liste de serveurs (`servers.dat`, remplacée par celle du serveur) ;
- les touches de `options.txt` (le reste de tes réglages est distribué, une
  seule fois : un joueur qui change ses réglages ne les voit jamais écrasés) ;
- les caches et les packs d'armes TaCZ (régénérés au démarrage) ;
- **Litematica en version Fabric**, qui ne fonctionne pas sous Forge.

Ton mod perso `codlrfix` (dans l'export) est distribué tel quel. Tu peux aussi
déposer un mod perso directement dans `vendor/mods/`.

---

## 3. Côté joueur

1. Télécharger `FRONTLINE-Setup.exe` (lien de la release *launcher*).
2. Si Windows affiche **"Windows a protégé votre ordinateur"** : cliquer sur
   *Informations complémentaires* puis *Exécuter quand même*. Cet avertissement
   apparaît parce que le fichier n'est pas signé numériquement, pas parce qu'il
   est dangereux.
3. Installer. Aucun mot de passe administrateur n'est demandé.
4. Au premier lancement : **Ajouter un compte Microsoft**, puis **Lancer**.
   Minecraft, Forge, Java et les mods se téléchargent la première fois ; les
   fois suivantes, seules les nouveautés sont téléchargées.
5. Au menu : **REJOINDRE LE SERVEUR**.

Mémoire du jeu : 6 Go par défaut (`MEM_MAX` dans `config.env`). Un joueur peut
la changer dans Prism : clic droit sur l'instance > *Modifier* > *Paramètres*.

Désinstaller : *Paramètres Windows > Applications > FRONTLINE*.

---

## 4. Retoucher les menus en jeu (FancyMenu)

En jeu, **Ctrl + Alt + C** affiche la barre FancyMenu, qui est masquée par défaut
pour les joueurs. Ensuite *Customization > Edit current layout*. Après tes
modifications :
1. copie `config/fancymenu/customization/*.txt` et `config/fancymenu/assets/`
   depuis ton instance vers `extra/config/fancymenu/` dans le dépôt ;
2. mets `FANCYMENU_AUTO=false` dans `config.env`, sinon ils seront régénérés ;
3. commit, puis push.

---

## 5. Organisation du dépôt

| Dossier / fichier | Rôle | Qui le modifie |
|---|---|---|
| `PREPARER-EXPORT.bat` | allège l'export CurseForge (glisser-déposer) | toi |
| `config.env` | nom, IP, mémoire, options | toi |
| `export/` | `modpack.zip`, écrit par PREPARER-EXPORT.bat | toi |
| `vendor/mods/` | jars servis par GitHub (mods restreints, mods perso) | toi |
| `extra/` | fichiers ajoutés au pack (menus FancyMenu, visuels) | généré / toi |
| `pack/` | pack packwiz lu par les joueurs | **l'action GitHub uniquement** |
| `pack-report.md` | résultat du dernier test | l'action GitHub |
| `installer/` | installateur Windows (NSIS), thème Prism | rarement |
| `scripts/` | scripts de construction | rarement |

---

## 6. Ce qui a été vérifié, et ce qui ne l'a pas été

Vérifié pendant la construction du kit :
- l'installateur se compile (NSIS 3.09) et contient Prism Launcher 12.0.0
  version MinGW, qui ne demande pas le runtime Visual C++, donc pas de droits
  admin ;
- Prism, avec cette configuration, charge le thème, l'icône et l'instance, et
  ne demande que la connexion Microsoft (testé avec la version Linux) ;
- la chaîne de construction du pack (nettoyage, jars de `vendor/`, menus,
  `servers.dat`, fichiers jamais écrasés) et une installation complète par le
  vrai packwiz-installer.

**Non vérifié** :
- l'installateur sous Windows ;
- l'import depuis CurseForge (l'API n'était pas accessible depuis mon
  environnement ; il tourne sur GitHub Actions) ;
- le rendu des menus FancyMenu en jeu. Le format a été écrit d'après le code
  source de FancyMenu 3.11.3 ; vérifie à la première connexion.

## Licences et mentions
- Prism Launcher : GPL-3.0, binaire officiel non modifié. Source :
  https://github.com/PrismLauncher/PrismLauncher
- packwiz, packwiz-installer et packwiz-installer-bootstrap : licence MIT.
- Polices Oswald et Rajdhani (visuels) : SIL Open Font License 1.1.
- Visuels : originaux, générés par `scripts/gen_assets.py`.
- Projet non affilié à Mojang, Microsoft ni à l'équipe Prism Launcher.
