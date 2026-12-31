# Plato Helper

Petite appli Android qui se superpose à Plato. À ton tour, elle regarde l'écran, reconnaît le jeu
et affiche quoi jouer. Aucune capture à faire à la main.

## Jeux reconnus

### Puissance 4
- lit la grille, tes pions, ceux de l'adversaire et à qui est le tour, aussi avec des skins de
  plateau et de pions ; dans le doute, elle ne conseille rien plutôt que de se tromper ;
- calcule la partie jusqu'au bout : elle ne laisse jamais passer une victoire ni un nul possible ;
- quand l'adversaire a l'avantage, elle choisit le coup le plus piégeux ;
- flèche verte au-dessus de la colonne à jouer, rond vert là où le pion va tomber ;
- croix rouge sur les colonnes qui feraient gagner l'adversaire au coup suivant.

Celui qui commence au milieu et joue parfaitement gagne toujours, c'est démontré : en commençant,
suis les conseils et tu gagnes. Si l'adversaire commence et ne se trompe jamais, aucun programme ne
peut éviter la défaite.

### Petits carrés (points à relier)
- lit les traits, les carrés fermés et à qui est le tour ;
- tient compte du tour supplémentaire quand on ferme un carré ;
- indique le trait à tracer : ne rien donner tant que c'est possible, tout prendre, ou laisser
  exprès deux carrés pour récupérer la suite.

### Mini golf
- trouve la balle, le trou, les murs, les obstacles, les portails et les tapis fléchés ;
- choisit le coup qui laisse le moins de coups à jouer, en comptant l'imprécision de la main ;
- affiche la trajectoire et la force en % ;
- le rond rose est l'endroit où amener la pointe de la flèche blanche du jeu : il devient vert
  quand la direction et la force sont bonnes ;
- lit la force que Plato écrit derrière la balle, et filme chaque coup pour mesurer comment la
  balle ralentit : la force conseillée se corrige dès le premier coup.

Ce qui reste une supposition : la sortie d'un portail, la vitesse des tapis fléchés et la force du
tout premier coup sur un type de sol.

## Jouer tout seul
Au Puissance 4 et aux petits carrés, l'appli peut aussi toucher l'écran à ta place. C'est coupé au
départ ; l'interrupteur est dans l'appli et dans le menu du bouton rond. Android demande pour ça
l'autorisation d'accessibilité, et peut d'abord la refuser à une appli installée à la main
(« Paramètre restreint ») : l'appli explique comment la débloquer. Le service d'accessibilité ne
sert qu'à toucher l'écran, il ne lit rien.

À garder pour les parties entre amis : contre de vrais joueurs c'est de la triche, et Plato
pourrait bloquer le compte.

## Utilisation
1. Installer l'APK (autoriser les sources inconnues).
2. Ouvrir Plato Helper, accorder l'affichage par-dessus les autres applis et les notifications.
3. Appuyer sur Démarrer et accepter la capture d'écran : Plato s'ouvre tout seul.
4. Lancer une partie, l'aide apparaît à ton tour.

Bouton rond : gris = pas ton tour, orange = calcul en cours, vert = à toi de jouer. Le toucher
ouvre un menu (jouer tout seul, recalculer, voir ce qui est détecté) ; on peut aussi le déplacer.

## Code
- `core/` : Kotlin pur, sans Android, testable sur de vraies captures.
  - `SceneDetector`, `ShotPlanner` : mini golf, le parcours et le coup à jouer
  - `AimReader`, `StrengthReader`, `ArrowScale` : la visée du joueur
  - `RollTrack`, `PowerModel` : ce que chaque coup apprend sur la force
  - `FourDetector`, `FourSolver`, `FourProof`, `FourLookAhead`, `FourBook` : Puissance 4
  - `BoxDetector`, `BoxSolver` : petits carrés
- `app/` : capture d'écran (`ScreenCapture`), affichage (`Overlay`, `OverlayView`), suivi de la
  partie (`Watcher`), un fichier par jeu (`FourGame`, `BoxGame`, `GolfGame`), toucher à la place
  du joueur (`TouchService`), service (`HelperService`).
- `tools/four_book.py` : fabrique la table d'ouvertures `four_book.bin`.

```bash
./gradlew :core:test            # tests
./gradlew :app:assembleRelease  # APK à installer, dans app/build/outputs/apk/release/
# rejouer des captures avec le code exact de l'appli :
./gradlew :core:test -Pplato.replay=golf.png -Pplato.out=/tmp/sortie
./gradlew :core:test -Pplato.grids=puissance4.png
```
