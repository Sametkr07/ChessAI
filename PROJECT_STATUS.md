# Chess AI Assistant — Project Status

## Current stage
Stage 1: Android base project and APK build pipeline.

## Locked product decisions
- Platform: Android.
- Editing environment: Acode on Android phone.
- Main usage: training / analysis assistant, not covert assistance in competitive online matches.
- UI mode: floating overlay.
- Board detection: automatic.
- Chess engine planned: Stockfish.

## Stage 1 acceptance checklist
- [x] Project files extracted and opened in Acode.
- [x] Project uploaded to GitHub repository.
- [ ] GitHub Actions build completed successfully.
- [ ] Debug APK downloaded and installed on Android.
- [ ] App launches and displays the Stage 1 success screen.

Do not start Stage 2 until every Stage 1 checklist item is verified.

## Build configuration
- Android Gradle Plugin: 8.7.3
- Gradle: 8.9 (provided by GitHub Actions; wrapper is intentionally not required for this phone-first workflow)
- Kotlin: 2.0.21
- JDK: 17
- Compile / Target SDK: 35
- Minimum SDK: 26
