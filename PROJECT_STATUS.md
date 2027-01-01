# Chess AI Assistant — Project Status

## Current stage
Stage 3: User-authorized live screen capture.

## Locked product decisions
- Platform: Android.
- Editing environment: Acode on Android phone.
- Main usage: chess training and post-game analysis; not concealed assistance in competitive online matches.
- UI mode: floating overlay.
- Board detection: automatic.
- Chess engine planned: Stockfish.

## Stage 1 acceptance checklist
- [x] Project files extracted and opened in Acode.
- [x] Project uploaded to GitHub repository.
- [x] GitHub Actions build completed successfully (run #3).
- [x] Debug APK generated and installed by user.
- [x] App launches and displays the Stage 1 success screen.

## Stage 2 acceptance checklist
- [x] Overlay permission flow implemented.
- [x] Foreground service and persistent notification implemented.
- [x] Floating control appears over another app.
- [x] Floating control can be moved and closed.
- [x] User verified overlay behavior on Android.

## Stage 3 implementation checklist
- [x] Android MediaProjection consent flow added.
- [x] Dedicated mediaProjection foreground service added.
- [x] Captured frames are acquired and released without saving or transmitting them.
- [ ] Build succeeds.
- [ ] User grants screen-capture permission and confirms persistent capture notification.
- [ ] User confirms capture can be stopped.

## Next stages
4. Automatic chessboard and piece recognition.
5. FEN/position generation and validation.
6. Stockfish integration.
7. Analysis UI and history.
8. Full testing and APK delivery.

## Build configuration
- Android Gradle Plugin: 8.7.3
- Gradle: 8.9 (provided by GitHub Actions; wrapper is intentionally not required for this phone-first workflow)
- Kotlin: 2.0.21
- JDK: 17
- Compile / Target SDK: 35
- Minimum SDK: 26
