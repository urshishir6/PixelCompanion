# Building & Installing PIXEL on an Older Android Tablet

## Prerequisites (Build Machine)

Because an APK must be compiled with the Android SDK and JDK 17:
1. Install **Android Studio** (Ladybug or newer) or **JDK 17 + Android SDK Command-Line Tools** (`platforms;android-34`, `build-tools;34.0.0`).
2. Open the `Pixel` folder in Android Studio (it will automatically download Gradle 8.7 and project dependencies).

## Building the APK Without Android Studio (GitHub Actions Cloud Build)

This repository includes [build-apk.yml](../.github/workflows/build-apk.yml), which compiles the app and runs unit tests in GitHub's cloud runners:

1. Push the `Pixel` folder to a GitHub repository (make sure `.github/workflows/build-apk.yml` is included — GitHub Desktop or Git CLI uploads hidden `.github` folders automatically).
2. Open your repository on GitHub and click the **Actions** tab.
3. Wait for **Build Pixel Companion APK** to finish (green checkmark), or click **Run workflow**.
4. Under **Artifacts**, download **`PixelCompanion-debug-apk`**, unzip it to get `app-debug.apk` (this APK is pre-signed with a debug key and installs directly on your tablet).
   - Note: `PixelCompanion-release-apk` is unsigned unless you configure signing environment variables (`PIXEL_KEYSTORE_PATH`, `PIXEL_KEYSTORE_PASSWORD`, `PIXEL_KEY_ALIAS`, `PIXEL_KEY_PASSWORD`); unsigned APKs cannot be installed directly on Android without signing.

## Building Locally (Optional — Requires Android Studio / SDK)

### Option A: Android Studio
1. Open `Pixel/` in Android Studio and wait for Gradle Sync to finish.
2. Run **Build → Build Bundle(s) / APK(s) → Build APK(s)** (or **Generate Signed Bundle / APK** for a signed release APK).
3. Locate the APK at:
   - Debug: `app/build/outputs/apk/debug/app-debug.apk`
   - Release: `app/build/outputs/apk/release/app-release.apk`

### Option B: Command Line (after generating/running Gradle wrapper)
```bash
gradle wrapper
./gradlew testDebugUnitTest
./gradlew assembleRelease
```

## Installing on an Older Android Tablet (Android 6.0+)

1. On the tablet, open **Settings → About Tablet** and tap **Build Number** 7 times to enable **Developer Options**.
2. Open **Developer Options** and enable **USB Debugging** (or copy the APK to the tablet and enable **Install unknown apps** for your file manager).
3. Install via ADB from your PC:
   ```bash
   adb install -r app/build/outputs/apk/release/app-release.apk
   ```
4. Launch **Pixel**, grant **Microphone** and **Notification** permissions, and optionally configure:
   - **Unrestricted Battery** in Pixel Settings (prevents aggressive OEM battery savers from stopping the wake-word foreground service).
   - **Modify System Settings** (for system-wide brightness control across apps).
   - **Accessibility Screen Lock Helper** (Android 9+ only, if you want voice `"Lock screen"` support).

## Android Background Microphone & Hardware Limitations

- **Android 9+**: Restricts microphone access from background apps; Pixel uses an explicit `WakeWordForegroundService` with a persistent status notification (`FOREGROUND_SERVICE_TYPE_MICROPHONE`) so wake-word detection remains transparent and compliant.
- **OEM Battery Killers / Doze**: Some older tablets aggressively suspend background services when the screen turns off; keep Pixel open in desk-companion mode (`Keep Screen Awake` enabled) or grant Unrestricted Battery access in Settings.
- **Older Tablets Without Gyroscope/Accelerometer**: Pixel detects missing motion sensors at runtime and automatically provides a touch shake button on the bottom bar.
