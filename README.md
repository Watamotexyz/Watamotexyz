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
- trouve la balle, le trou, les murs, l'eau, les obstacles, les portails et les tapis fléchés ;
- reconnaît les sols (glace, herbe, rose, sable) : chacun freine la balle à sa façon ;
- choisit le coup qui laisse le moins de coups à jouer, en comptant l'imprécision de la main ;
- affiche la trajectoire et la force en % ;
- le rond rose est l'endroit où amener la pointe de la flèche blanche du jeu : il devient vert
  quand la direction et la force sont bonnes ;
- lit la force que Plato écrit derrière la balle, et filme chaque coup pour mesurer comment la
  balle ralentit sur chaque sol, et à quelle vitesse elle passe par-dessus le trou : la force
  conseillée se corrige dès le premier coup ;
- le menu du portail permet aussi de régler la force « un peu plus » ou « un peu moins ».

Ce qui reste une supposition : la sortie d'un portail, la vitesse des tapis fléchés et la force du
tout premier coup sur un type de sol.

### Bankroll
- lit l'argent, le patrimoine, les propriétaires, les pions, les loyers et les tours restants ;
- avant de lancer : montre ce que chaque face du dé peut donner (acheter, loyer à payer...) ;
- sur une ville libre : acheter ou passer, en jouant des milliers de fins de partie possibles. Elle
  cherche à finir ses couleurs, à bloquer celles de l'autre et à garder de quoi payer les loyers ;
- conseille aussi les constructions, les ventes, la prison et les enchères.

Règles tirées des pages officielles de Plato. Ce qui reste une supposition : le loyer doublé quand
on a toute la couleur, les loyers des propriétés publiques, les montants des cartes « ? » et la
victoire au plus riche quand les tours sont finis. Les loyers lus à l'écran remplacent les supposés.

### Boîte à mots (Wordbox)
- lit les lettres (grilles 4×4 et 5×5), la case bonus, la longueur minimale et la langue de la
  partie : mots anglais si l'écran est en anglais, français s'il est en français ;
- montre le chemin à tracer : départ en vert, flèches et numéros, du mot qui rapporte le plus pour
  le temps qu'il prend jusqu'aux plus petits ;
- passe au mot suivant dès que le doigt a fini le mot ; un appui long sur le portail saute un mot.

Plato ne dit pas quel dictionnaire il utilise : un mot conseillé peut être refusé, surtout ceux
marqués « mot rare », que toutes les listes n'ont pas. Listes utilisées : ENABLE (domaine public) et
Letterpress (CC0) pour l'anglais, Letterpress (CC0) et
[Grammalecte](https://grammalecte.net) 7.5 (MPL 2.0) pour le français.

### Spelldown
- lit les quatre grilles, les couleurs, les scores, le clavier et la langue (français, anglais ou
  espagnol) ;
- entoure en vert la grille à toucher et affiche le mot à écrire, puis numérote les touches dans
  l'ordre : la suivante est en vert, et OK à la fin ;
- choisit la grille et le mot ensemble : les points que le mot rapporte, moins ceux qu'il offre à
  l'adversaire, qui voit les mêmes lettres. Le mot le plus probable n'est donc pas toujours le
  meilleur : mieux vaut parfois ne rien dévoiler ;
- pour le dernier mot, calcule ce qui donne le plus de chances de gagner selon l'avance ;
- un mot que Plato refuse n'est plus proposé. Un appui long sur le portail donne un autre mot.

Contre un joueur qui écrit toujours le mot le plus probable, elle gagne environ 7 parties simulées
sur 10 ; la chance compte beaucoup dans ce jeu. Ce qui reste une supposition : les lettres répétées,
colorées comme au Wordle, et la liste de mots, que Plato ne donne pas.

Mots : ceux de la boîte à mots pour l'anglais et le français, Letterpress (CC0) pour l'espagnol ;
[RLA-ES](https://github.com/sbosio/rla-es) (MPL 1.1), Grammalecte (MPL 2.0) et `dictionary-en` (MIT
et BSD) pour reconnaître les formes simples ; `wordle-words` (MIT). Leur fréquence vient de
[wordfreq](https://github.com/rspeer/wordfreq) 3.1.1, données sous licence CC BY-SA 4.0 : les poids
des mots dans `spell_*.bin`, qui en sont tirés, gardent cette licence.

## Utilisation
1. Installer l'APK (autoriser les sources inconnues).
2. Ouvrir Plato Helper, accorder l'affichage par-dessus les autres applis et les notifications.
3. Appuyer sur Démarrer et accepter la capture d'écran : Plato s'ouvre tout seul.
4. Lancer une partie, l'aide apparaît à ton tour.

L'appli elle-même ne sert qu'à ça : tout le reste est dans le portail, le bouton rond posé
par-dessus le jeu. Gris = pas ton tour, orange = calcul en cours, vert = à toi de jouer. Le toucher
ouvre le menu : un interrupteur par jeu pour activer ou couper son aide, la force du golf, la langue
des mots, recalculer, arrêter. On peut aussi le déplacer.

## Code
- `core/` : Kotlin pur, sans Android, testable sur de vraies captures.
  - `SceneDetector`, `ShotPlanner` : mini golf, le parcours et le coup à jouer
  - `AimReader`, `StrengthReader`, `ArrowScale` : la visée du joueur
  - `RollTrack`, `PowerModel` : ce que chaque coup apprend sur la force
  - `FourDetector`, `FourSolver`, `FourProof`, `FourLookAhead`, `FourBook` : Puissance 4
  - `BoxDetector`, `BoxSolver` : petits carrés
  - `BankrollDetector`, `NumberReader`, `BankrollSolver`, `BankrollAdviser` : Bankroll
  - `WordDetector`, `WordDictionary`, `WordSolver` : boîte à mots
  - `SpellDetector`, `SpellWords`, `SpellRiddle`, `SpellSolver` : Spelldown
  - `Brains`, `Budget` : calcul sur tous les cœurs du téléphone, en temps limité
- `app/` : capture d'écran (`ScreenCapture`), affichage (`Overlay`, `OverlayView`), portail et menu
  (`BubbleView`, `PanelView`), suivi de la partie (`Watcher`), un fichier par jeu (`FourGame`,
  `BoxGame`, `GolfGame`, `BankrollGame`, `WordGame`, `SpellGame`), service (`HelperService`).
- `tools/four_book.py` : fabrique la table d'ouvertures `four_book.bin`.
- `tools/word_lists.py` : fabrique les dictionnaires `words_en.bin` et `words_fr.bin`.
- `tools/spell_lists.py` : fabrique les listes de mots de Spelldown, `spell_*.bin`.
- `tools/portal.py` : dessine le portail, le ciel étoilé et l'icône.

```bash
./gradlew :core:test            # tests
./gradlew :app:assembleRelease  # Plato Helper, dans app/build/outputs/apk/release/
# rejouer des captures avec le code exact de l'appli :
./gradlew :core:test -Pplato.replay=golf.png -Pplato.out=/tmp/sortie
./gradlew :core:test -Pplato.grids=puissance4.png,bankroll.png
./gradlew :core:test -Pplato.words=mots.png
./gradlew :core:test -Pplato.spell=spelldown.png
```
