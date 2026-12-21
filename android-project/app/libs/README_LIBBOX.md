# Placement de libbox.aar (Moteur natif sing-box)

Ce dossier doit contenir `libbox.aar` compilé depuis `SagerNet/sing-box` (tag `v1.14.8`) avant de lancer la compilation Gradle dans Android Studio.

Pourquoi `libbox.aar` n'est pas téléchargé automatiquement depuis Maven Central ?
SagerNet ne publie pas `libbox.aar` sur Maven Central : la bibliothèque native Go/JNI est compilée directement via l'outil officiel `cmd/internal/build_libbox` avec Go 1.24+ et Android NDK r28 pour les 4 ABI Android (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`).

Comment l'obtenir en 1 commande :
- Sous Linux / macOS : `./scripts/build-libbox.sh`
- Ou automatiquement dans le cloud via `.github/workflows/build-apk.yml` (GitHub Actions génère `libbox.aar` et l'APK prêt à installer).
