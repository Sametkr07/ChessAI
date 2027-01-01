# Chess AI Assistant — v0.1.0 / Stage 1

This is the minimal Android foundation. It intentionally contains no overlay, screen capture, chess recognition, or move engine yet. Those will be introduced and tested in later stages.

## Phone-first workflow
1. Extract this ZIP on the Android phone.
2. Open the extracted `ChessAI_Assistant_Phase1` folder in Acode.
3. Upload the folder contents to a new GitHub repository, keeping `.github/workflows/build-apk.yml` in its exact path.
4. In GitHub, open **Actions** and check the workflow named **Build Chess AI Assistant APK**.
5. After a successful run, download the artifact `ChessAI-Assistant-debug-apk` and install the APK.

Acode is used to edit the source. APK compilation is performed by GitHub Actions, so no Android SDK or Gradle installation on the phone is needed.

## Build settings
- AGP 8.7.3 / Gradle 8.9
- Kotlin 2.0.21
- JDK 17
- Android SDK 35
- minSdk 26
