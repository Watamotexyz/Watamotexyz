# Plato Helper

Petite appli Android qui se superpose à Plato. À ton tour, elle regarde l'écran, reconnaît le jeu
et affiche quoi jouer. Aucune capture à faire à la main.

## Jeux reconnus

### Puissance 4
- lit la grille, tes pions, ceux de l'adversaire et à qui est le tour ;
- calcule le meilleur coup : gagner, bloquer un alignement de 4, préparer un double piège ;
- flèche verte au-dessus de la colonne à jouer, rond vert là où le pion va tomber ;
- croix rouge sur les colonnes qui feraient gagner l'adversaire au coup suivant.

### Mini golf
- trouve la balle, le trou, les murs, les obstacles, les portails et les tapis fléchés ;
- choisit le coup qui laisse le moins de coups à jouer, en comptant l'imprécision de la main ;
- affiche la trajectoire et la force en % ;
- le rond rose est l'endroit où amener la pointe de la flèche blanche du jeu : il devient vert
  quand la direction et la force sont bonnes ;
- la force conseillée se corrige toute seule d'après les coups joués.

Ce qui reste une supposition : la sortie d'un portail, la vitesse des tapis fléchés et la force
tant que peu de coups ont été joués sur un type de sol.

## Utilisation
1. Installer l'APK (autoriser les sources inconnues).
2. Ouvrir Plato Helper, accorder l'affichage par-dessus les autres applis et les notifications.
3. Appuyer sur Démarrer et accepter la capture d'écran : Plato s'ouvre tout seul.
4. Lancer une partie, l'aide apparaît à ton tour.

Bouton rond : gris = pas ton tour, orange = calcul en cours, vert = à toi de jouer. Le toucher
relance le calcul ; un appui long montre ce qui est détecté.

## Code
- `core/` : Kotlin pur, sans Android, testable sur de vraies captures.
  - `SceneDetector`, `ShotPlanner`, `PowerModel`, `AimReader` : mini golf
  - `FourDetector`, `FourSolver`, `FourBook` : Puissance 4
- `app/` : capture d'écran (`ScreenCapture`), affichage (`Overlay`, `OverlayView`), suivi de la
  partie (`Watcher`), service (`HelperService`).
- `tools/four_book.py` : fabrique la table d'ouvertures `four_book.bin`.

```bash
./gradlew :core:test            # tests
./gradlew :app:assembleRelease  # APK à installer, dans app/build/outputs/apk/release/
# rejouer des captures avec le code exact de l'appli :
./gradlew :core:test -Pplato.replay=golf.png -Pplato.out=/tmp/sortie
./gradlew :core:test -Pplato.grids=puissance4.png
```
