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
- lit les traits, les carrés fermés, les deux scores et à qui est le tour ; les traits servent à
  vérifier le tour, car Plato l'affiche un peu en retard : un seul conseil par tour ;
- calcule la partie jusqu'au bout dès qu'il reste environ 40 traits ;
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

### Dominos
- lit ta main, la ligne, les points, la pioche et le nombre de pièces de l'adversaire ;
- montre la pièce à poser (cadre vert) et où (cadre bleu), avec les chances de gagner la partie, ou
  dit de piocher quand rien ne va ;
- retient ce que l'adversaire n'avait pas quand il a pioché ou passé, puis imagine des milliers de
  mains possibles ; quand la pioche est vide, toutes les pièces sont connues et elle calcule la
  manche jusqu'au bout ;
- joue les trois modes : Pioche, Bloqué et Tous les cinq. L'écran ne dit pas lequel c'est : Bloqué
  se voit à la pioche vide, Tous les cinq aux points marqués en cours de manche ou aux pièces posées
  sur les côtés du premier double. D'ici là elle suppose que c'est comme à la partie d'avant.

Ce qui reste une supposition : dans Tous les cinq, les côtés du premier double ne s'ouvrent qu'une
fois la ligne posée des deux côtés, et la fin de la manche ne rapporte rien ; dans les autres modes,
une manche bloquée donne au plus léger les points de l'autre.

### Boîte à mots (Wordbox)
- lit les lettres (grilles 4×4 et 5×5), la case bonus, la longueur minimale et la langue de la
  partie : mots anglais si l'écran est en anglais, français s'il est en français ;
- montre le chemin à tracer : départ en vert, flèches et numéros, du mot qui rapporte le plus pour
  le temps qu'il prend jusqu'aux plus petits ;
- réglage « Mots à montrer d'abord » : ceux qui rapportent le plus, les rapides (3-4 lettres), les
  moyens (5-6) ou les plus longs ;
- passe au mot suivant dès que le doigt touche la dernière lettre ; un appui long sur le portail saute
  un mot ;
- retient tous les mots faits pendant la manche, même ceux trouvés sans l'aide : ils ne reviennent pas ;
- « Aide aux doigts » (éteinte au départ) : pour les joueurs qui ont du mal à faire glisser leur doigt.

Avec l'aide aux doigts, un appui remplace le glissé. Le joueur touche le gros bouton sous la grille pour
le mot montré, ou les lettres une par une (la plus proche du doigt est prise, et toucher encore la
dernière lance le tracé). L'appli fait alors le glissé à sa place, avec **Plato Geste**. Un appui, un
mot : rien ne part sans le joueur.

Personne ne sait d'avance quelle façon de glisser Plato accepte. L'appli en essaie donc plusieurs,
regarde à l'écran si les lettres s'allument et garde la bonne. Si rien ne marche, elle l'écrit sous le
mot, avec ce qu'Android a répondu, et l'aide normale revient. À garder pour les parties privées.

Android réserve ces gestes à l'autorisation d'accessibilité. Ils sont donc dans une petite appli à part
et facultative, Plato Geste, déclarée comme outil d'accessibilité : elle n'a pas d'autre usage, ne lit pas
l'écran, n'a pas Internet et n'obéit qu'à Plato Helper.

Plato ne dit pas quel dictionnaire il utilise : un mot conseillé peut être refusé, surtout ceux
marqués « mot rare », que toutes les listes n'ont pas. Listes utilisées : ENABLE (domaine public) et
Letterpress (CC0) pour l'anglais, Letterpress (CC0) et
[Grammalecte](https://grammalecte.net) 7.5 (MPL 2.0) pour le français.

### Ocho
- lit tes cartes, celle du dessus, le nombre de cartes de chaque adversaire et le sens du jeu ;
- suit la partie : les cartes déjà sorties et ce que les autres n'ont pas quand ils piochent ;
- finit la partie des dizaines de milliers de fois pour chaque carte possible, et montre celle qui gagne
  le plus souvent, avec la couleur à demander après un joker ;
- dit quand il vaut mieux piocher, et combien de cartes un « + » fait prendre.

Les cartes reçues dépendent de la chance : même en jouant au mieux, personne ne gagne toutes les
parties. Dans nos essais à deux joueurs, l'aide gagne environ 63 % des parties contre un adversaire qui
joue bien et 81 % contre un adversaire qui joue au hasard. Ce qui reste une supposition : le nombre de
cartes de chaque sorte, si l'inversion fait rejouer à deux et si une carte piochée peut être jouée tout
de suite (ces deux règles sont apprises en jouant).

### Échecs
- lit les pièces et leur couleur, le dernier coup joué, ta pendule et à qui est le tour ; tu peux jouer
  les blancs ou les noirs, en bas de l'écran ;
- suit la partie coup par coup : droit de roquer, prise en passant, répétitions ;
- [Stockfish](https://stockfishchess.org) 11 choisit le coup, bien plus fort que n'importe quel joueur. Il
  réfléchit un quart de seconde au plus, moins quand la pendule baisse, et commence pendant le tour de
  l'autre ;
- cadre vert sur la pièce à jouer, flèche et cadre bleu sur la case d'arrivée, le coup écrit sous
  l'échiquier : « Cavalier en f3 », « Mat en 3 », « Roque : touche le roi puis g1 » ;
- un seul conseil par tour, qui ne change plus ; aucun quand tu regardes les coups précédents.

Avec d'autres pièces que celles d'origine, l'appli apprend leur dessin au début de la partie : il faut
donc qu'elle la voie commencer. Ce qui reste une supposition : la fenêtre de choix de la promotion, le
roque en touchant le roi puis sa case d'arrivée, et la couleur d'un roi en échec.

### Billard (pool)
- lit la table au dixième de pixel, les 16 billes et leur numéro, la ligne blanche du jeu et la barre
  de puissance ;
- joue chaque coup possible dans sa tête, avec les erreurs d'une main normale, puis les deux coups
  suivants : elle choisit la bille, la poche, la force et la place où la blanche doit s'arrêter ;
- sans coup direct : par la bande, avec une autre bille, ou une défense qui ne laisse rien à l'autre ;
- montre où passer entre deux traits fins, la bille visée, sa poche, et des flèches à côté de la
  barre de puissance ; le texte corrige pendant que tu vises (« un peu plus à gauche ») et passe au
  vert quand c'est bon ;
- après une faute de l'autre, montre où poser la blanche ;
- regarde où les billes s'arrêtent après chaque coup et apprend comment elles roulent ;
- retient qui a les pleines et les rayées ; si elle se trompe, « Choisir mes billes » dans le menu.

Garde la ligne de visée allumée (icône œil). Reconnus : 8-ball et 9-ball. Ce qui reste une
supposition : la vitesse des billes et les rebonds au tout premier coup, et ce que Plato affiche une
fois les billes attribuées. L'effet sur la blanche n'est pas conseillé, et les coups spéciaux et le
jeu à trois ne sont pas reconnus tout seuls.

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
  - `BoxDetector`, `BoxTurns`, `BoxSolver` : petits carrés
  - `BankrollDetector`, `NumberReader`, `BankrollSolver`, `BankrollAdviser` : Bankroll
  - `WordDetector`, `WordDictionary`, `WordSolver`, `WordTrace` : boîte à mots
  - `SpellDetector`, `SpellWords`, `SpellRiddle`, `SpellSolver` : Spelldown
  - `OchoDetector`, `OchoSymbols`, `OchoTracker`, `OchoSolver`, `Ocho` (règles) : Ocho
  - `DominoDetector`, `DominoTracker`, `DominoSolver` : dominos
  - `ChessDetector`, `ChessTracker`, `ChessBrain`, `ChessEngine` (dialogue avec Stockfish), `Chess`
    (règles), `ChessSearch` (joueur de secours) : échecs
  - `PoolDetector`, `PoolNumbers`, `PoolTable`, `PoolRules`, `PoolReferee`, `PoolSolver`,
    `PoolLearner` : billard
  - `Brains`, `Budget` : calcul sur tous les cœurs du téléphone, en temps limité
- `app/` : capture d'écran (`ScreenCapture`), affichage (`Overlay`, `OverlayView`), portail et menu
  (`BubbleView`, `PanelView`), suivi de la partie (`Watcher`), un fichier par jeu (`FourGame`,
  `BoxGame`, `GolfGame`, `BankrollGame`, `WordGame`, `OchoGame`,
  `DominoGame`, `ChessGame`, `PoolGame`, `SpellGame`), service (`HelperService`), aide aux
  doigts (`TouchPad`, qui reçoit les appuis, `Tracer`, qui choisit la façon de glisser, et `Hand`, qui
  parle à Plato Geste).
- `hand/` : Plato Geste, qui touche l'écran (`TouchService`) à la demande de Plato Helper
  (`OrderProvider`).
- `tools/four_book.py` : fabrique la table d'ouvertures `four_book.bin`.
- `tools/word_lists.py` : fabrique les dictionnaires `words_en.bin` et `words_fr.bin`.
- `tools/spell_lists.py` : fabrique les listes de mots de Spelldown, `spell_*.bin`.
- `tools/build_stockfish.sh` : compile Stockfish pour Android, et pour les tests (`host`).
- `tools/portal.py` : dessine le portail, le ciel étoilé et l'icône.

```bash
./gradlew :core:test            # tests
./gradlew :app:assembleRelease  # Plato Helper, dans app/build/outputs/apk/release/
./gradlew :hand:assembleRelease # Plato Geste, dans hand/build/outputs/apk/release/
# rejouer des captures avec le code exact de l'appli :
./gradlew :core:test -Pplato.replay=golf.png -Pplato.out=/tmp/sortie
./gradlew :core:test -Pplato.grids=puissance4.png,bankroll.png
./gradlew :core:test -Pplato.words=mots.png
./gradlew :core:test -Pplato.ocho=ocho.png
./gradlew :core:test -Pplato.dominoes=dominos.png
./gradlew :core:test -Pplato.chess=echecs.png
./gradlew :core:test -Pplato.pool=billard.png
./gradlew :core:test -Pplato.spell=spelldown.png
```

## Licences
Stockfish est un programme à part, sous licence GPL v3, livré sans modification à côté de l'appli : son
code source complet, sa licence et la façon de le compiler sont dans `third_party/stockfish/`.
