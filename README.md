# TikTok LIVE Mobile Studio (Android)

Application Android (Kotlin) inspirée de TikTok LIVE Studio, dédiée à la **capture d'écran du téléphone** et à la diffusion en direct vers TikTok LIVE via RTMP.

## Fonctionnalités incluses

- **Capture d'écran native** (`MediaProjection`) en mode portrait TikTok (720x1280) ou paysage gaming (1280x720)
- **Encodage matériel RTMP** (H.264 / AAC) via [RootEncoder](https://github.com/pedroSG94/RootEncoder)
- **Audio flexible** : Micro seul, Son interne du jeu (Android 10+ `AudioPlaybackCapture`), ou Mixage (Jeu + Micro)
- **Overlay texte en direct** incrusté dans le flux vidéo (`TextObjectFilterRender`)
- **Service en premier plan** (`Foreground Service`) avec notification de contrôle pour continuer à diffuser pendant que tu joues
- **Compilation APK automatique** via GitHub Actions (`.github/workflows/build-apk.yml`)

## Prérequis pour diffuser sur TikTok

TikTok ne propose pas d'API publique pour lancer un live sans clé de stream. Pour diffuser :
1. Ouvre le **TikTok LIVE Center** ou l'option **Diffuser vers PC / Mac** dans l'application TikTok (si ton compte est éligible).
2. Copie l'**URL du serveur RTMP** et ta **Clé de stream**.
3. Colle-les dans l'application, choisis ta résolution, ton mode audio et ton overlay texte, puis appuie sur **Démarrer le Live**.

## Compiler l'application

### Option 1 : Via GitHub Actions (sans PC puissant)
1. Va dans l'onglet **Actions** de ce dépôt.
2. Lance le workflow **Build Android APK** (ou pousse un commit sur `main`).
3. Télécharge l'artefact `app-debug-apk` généré et installe le fichier `.apk` sur ton téléphone Android.

### Option 2 : En local avec Android Studio
1. Clone le dépôt :
   ```bash
   git clone https://github.com/BerNaz-code/tiktok-live-mobile-studio.git
   ```
2. Ouvre le dossier dans **Android Studio** (JDK 17 requis).
3. Laisse Gradle synchroniser les dépendances (JitPack / RootEncoder) puis clique sur **Run**.

## Architecture du projet

- `app/src/main/java/com/bernaz/tiktoklivestudio/MainActivity.kt` : Interface de configuration (RTMP, résolution, bitrate, audio, overlay) et gestion des permissions.
- `app/src/main/java/com/bernaz/tiktoklivestudio/ScreenStreamService.kt` : Service Android en premier plan gérant `MediaProjection`, `RootEncoder` (`GenericStream`), l'audio interne/micro et les overlays.
- `app/src/main/java/com/bernaz/tiktoklivestudio/StreamConfig.kt` : Modèles de configuration et état temps réel du stream.
