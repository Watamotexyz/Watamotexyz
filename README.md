# Plato Helper

Overlay Android qui analyse l'écran de Plato (mini golf au premier mode supporté)
et dessine la trajectoire optimale par-dessus le jeu.

## Composants
- `OverlayService` : vue transparente plein écran qui dessine balle, trou, trajectoire
- `CaptureService` : foreground service qui capte l'écran via MediaProjection et pilote l'analyse
- `MiniGolfAnalyzer` : détection par couleur (balle blanche, trou sombre, playfield vert)
- `TrajectoryPlanner` : raycast avec rebonds sur le masque du terrain

## Build
```bash
export ANDROID_HOME=/root/android-sdk
./gradlew assembleDebug
# APK : app/build/outputs/apk/debug/app-debug.apk
```

## Installation
1. Télécharger l'APK sur le téléphone
2. Autoriser l'installation depuis des sources inconnues
3. Ouvrir l'appli, accorder la permission d'overlay et de notifications
4. Démarrer, accepter la demande de capture d'écran
5. Ouvrir Plato en partie personnalisée

## Statut
Prototype v0.1 : détection par couleur simple, trajectoire naïve. À affiner avec
des captures réelles de Plato.
