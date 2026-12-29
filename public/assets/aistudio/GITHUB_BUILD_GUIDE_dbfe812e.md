# Build Offer World APK on GitHub Actions

This repository is pre-configured with a GitHub Actions workflow (`.github/workflows/android-apk.yml`) that builds an installable Android APK automatically on every push to `main` / `master` or when triggered manually.

## Quick Steps
1. Push this project to your GitHub repository.
2. Open your repository on GitHub and click the **Actions** tab.
3. Select **Build Android APK** (click **Run workflow** to trigger manually if needed).
4. When the run finishes with a green checkmark, scroll down to **Artifacts** and download **`OfferWorld-Debug-APK`**.
5. Unzip it and install `app-debug.apk` on your Android phone.

## Optional: Signed Release APK & AAB
To also build signed release files (`app-release.apk` and `app-release.aab`), add these three repository secrets under **Settings → Secrets and variables → Actions**:
- `RELEASE_KEYSTORE_BASE64` — Base64 string of your `.jks` keystore (`alias: upload`)
- `STORE_PASSWORD` — Keystore password
- `KEY_PASSWORD` — Key password

## Notes
- `debug.keystore` is automatically restored from `debug.keystore.base64` (or generated with `keytool` if absent).
- The workflow installs **JDK 21 (Temurin)**, **Android SDK 37 (`platforms;android-37.0`)**, and **Build Tools 37.0.0** automatically.
- `app/google-services.json` is optional for local open-and-use builds (`googleServices.missing.passthrough=true`).
