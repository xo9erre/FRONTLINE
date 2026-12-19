# Fallen Legion · Devlog d'hiver

Cette mise à jour donne surtout de quoi jouer quand le serveur est calme : des bots pour lancer une partie à deux, une Survie qui a enfin son propre menu, et un parcours chronométré pour s'entraîner et battre des records. Les clans gagnent aussi des objectifs chaque semaine.

**Important :** mettez à jour le launcher avant de vous connecter. L'ancienne version du pack ne peut plus rejoindre le serveur.

---

## Clans : objectifs de la semaine

Chaque lundi, 3 objectifs communs sont tirés pour tous les clans : kills, victoires, parties terminées, vagues en Survie, kills en ranked, survies en Infecté ou kills au couteau.

- Le compteur est partagé : tout ce que fait un membre fait avancer le clan.
- L'objectif grandit avec la taille du clan (un clan de 8 a plus à faire qu'un clan de 2).
- Chaque objectif atteint rapporte **400 XP** à chaque membre. Les 3 réunis donnent en plus une **caisse Arsenal**.
- Membre hors ligne au moment de la réussite ? Il reçoit sa récompense à sa prochaine connexion.
- Le menu du clan montre la progression, le temps restant et la contribution de chacun.

## Bots soldats

Il manque du monde pour une partie ? Les bots complètent les équipes en Match à mort par équipe et en Chacun pour soi.

- **Vous décidez.** Une fois téléportés sur la carte, un vote s'affiche dans le chat : **[OUI]** ou **[NON]**, 15 secondes. Sans vote, les bots n'arrivent que s'il manque vraiment des adversaires.
- En équipe, chaque camp est complété jusqu'à 4 combattants (ou la taille de la plus grosse équipe humaine). En Chacun pour soi, la partie est remplie jusqu'à 6.
- Les bots reconnaissent leur camp grâce à leur plastron rouge ou bleu. Leurs kills comptent pour le score de leur équipe.
- **Ni trop forts ni trop nuls.** Ils ont un temps de réaction, tirent par rafales avec des pauses, visent moins bien une cible qui bouge ou qui est loin, et font des dégâts réduits. Ils ripostent quand on les touche et se déplacent de côté au lieu de rester plantés.
- **Armes à votre niveau.** Ils prennent des armes principales débloquées au niveau moyen des joueurs présents. Pas de fusil de niveau 50 face à des joueurs de niveau 20.
- Tuer un bot rapporte **la moitié de l'XP** d'un kill normal et compte pour les défis de kills. Les bots ne sont **jamais** en ranked, en Battle Royale, en Infecté ni en Survie.

## Survie : son propre menu

La Survie quitte le vote de fin de partie et devient un onglet **SURVIE** dans le menu des statistiques, à côté du ranked et des défis.

### Jouer
- Créez une partie (vous êtes l'hôte) ou rejoignez une partie de la liste.
- L'hôte choisit la difficulté. La partie démarre seule après 20 secondes.

### 4 difficultés, un seul classement
| Difficulté | Vie des monstres | Dégâts | Nombre | Récompenses |
|---|---|---|---|---|
| Facile | -25 % | -30 % | -20 % | x0,75 |
| Normal | normale | normaux | normal | x1 |
| Difficile | +35 % | +30 % | +20 % | x1,5 |
| Cauchemar | +80 % | +60 % | +40 % | x2 |

Le score du classement = vague atteinte × multiplicateur de la difficulté. Une vague 10 en Cauchemar vaut plus qu'une vague 15 en Facile. Chaque équipe ne garde que son meilleur score.

### Argent et boutique
- Chaque vague nettoyée et chaque monstre tué rapportent des **$**, multipliés par la difficulté. Cet argent ne se gagne qu'en Survie.
- Dans la **BOUTIQUE**, achetez des avantages pour votre prochaine partie :
  - une arme de départ : pistolet (120 $), SMG (350 $) ou fusil (700 $) ;
  - une armure en fer (250 $) ;
  - une vie d'équipe en plus (200 $, 2 maximum) ;
  - un bonus de départ : vie, dégâts, vitesse, blindage, vampirisme (300 $ chacun) ou régénération (400 $).
- Les achats sont consommés au lancement de votre partie suivante.

### Contrats
Toutes les 2 vagues, un contrat est proposé **pendant la pause** qui précède la vague :

- **Élite marquée** : un monstre renforcé, visible à travers les murs, à tuer en 60 secondes ;
- **Défendre un point** : tenir la zone rouge 30 secondes au total ;
- **Sans dégâts** : finir la vague sans que l'équipe perde de vie.

Chacun décide pour soi en cliquant sur **[ACCEPTER]** dans le chat (jusqu'à 10 secondes après le début de la vague). Seuls ceux qui ont accepté touchent la prime : **25 $ et 150 XP**, multipliés par la difficulté. Mais attention : un contrat raté coûte **une vie à toute l'équipe**. Si personne n'accepte, il n'y a pas de contrat.

## Parcours chronométré

Un parcours d'entraînement façon stand de tir : courez du départ à l'arrivée en abattant toutes les cibles, le plus vite possible. Lancez-le depuis le nouvel onglet **PARCOURS** du menu des statistiques (ou `/parcours jouer`).

- Tout le monde court avec la **même arme**, imposée par le parcours.
- Chaque cible ratée ajoute **2 secondes** au chrono.
- Le **fantôme du record** court avec vous : une silhouette lumineuse qui refait le meilleur passage.
- Votre inventaire est mis de côté pendant la course et rendu à la fin. Vous ne pouvez pas mourir pendant la course.
- Une personne à la fois sur le parcours. `/parcours quitter` pour abandonner.

**Récompenses :**
- **200 XP** pour le premier passage terminé de la journée ;
- **100 XP** en plus quand vous battez le record absolu ;
- un **classement hebdomadaire** : chaque lundi, les 3 meilleurs temps de la semaine gagnent une **caisse Arsenal**.

---

Un bug, un bot trop fort, une difficulté mal dosée ? Dites-le-nous, les réglages sont faciles à ajuster.
