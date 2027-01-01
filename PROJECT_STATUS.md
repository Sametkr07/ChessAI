# Chess AI Assistant — Project Status

## Current stage
Stage 2: Floating overlay implementation.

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
- [x] GitHub Actions build completed successfully (run #3).
- [x] Debug APK generated and installed by user.
- [x] App launches and displays the Stage 1 success screen (user screenshot verified).

## Stage 2 acceptance checklist
- [ ] Overlay permission flow implemented.
- [ ] Foreground service and persistent notification implemented.
- [ ] Floating control can be shown over another app.
- [ ] Floating control can be moved and closed.
- [ ] Overlay behavior tested on user's Android device.

## Build configuration
- Android Gradle Plugin: 8.7.3
- Gradle: 8.9 (provided by GitHub Actions; wrapper is intentionally not required for this phone-first workflow)
- Kotlin: 2.0.21
- JDK: 17
- Compile / Target SDK: 35
- Minimum SDK: 26
