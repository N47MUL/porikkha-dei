# Porikkha Dei (পরীক্ষা দেই)

A sample home page and Android APK for **Porikkha Dei**, an online practice and mock exam platform.

- **Live Website:** https://porikkha-dei.vercel.app
- **Download Latest Android APK:** https://github.com/N47MUL/porikkha-dei/releases/latest/download/porikkha-dei.apk
- **Version Metadata:** https://porikkha-dei.vercel.app/version.json (and `https://raw.githubusercontent.com/N47MUL/porikkha-dei/main/version.json`)

## Features
- Responsive landing page with an interactive 3-question sample MCQ preview
- Direct **Download Android APK** buttons linked to the latest GitHub Release
- Cloud-built signed Android APK via GitHub Actions (`.github/workflows/build-android-apk.yml`) using a persistent signing keystore stored in GitHub Secrets
- Built-in in-app update checker: compares installed `versionCode` against `version.json`, prompts **Update Available** (`Not Now` / `Update Now`), downloads the latest APK from GitHub Releases, and triggers Android's install update prompt

## Publishing a New App Version
1. Increment `versionCode` (integer) and update `versionName` + `releaseNotes` in `version.json`.
2. Commit and push to `main`.
3. GitHub Actions automatically builds the signed APK with the new version and publishes a new GitHub Release (`v<versionName>`).
4. Existing Android app users will automatically see the **Update Available** dialog on next app launch.
