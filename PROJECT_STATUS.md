# Chess AI Assistant — Project Status

## Current stage
Stage 3: Continuous user-authorized screen capture; next is Stage 4 board recognition.

## Product scope
- Android app built phone-first with Acode and GitHub Actions.
- Intended for training and analysis of the user's own games, not hidden assistance in competitive online matches.
- User-authorized MediaProjection only; capture is visible through Android's persistent notification.
- No screen frames are saved or transmitted.

## Stage 1
- [x] Project builds, installs, and launches.

## Stage 2
- [x] Overlay permission flow and foreground service.
- [x] Floating control appears over another app, can be moved and closed (user verified).

## Stage 3
- [x] MediaProjection consent flow.
- [x] Dedicated mediaProjection foreground service.
- [x] ImageReader continuously consumes live screen frames and promptly releases buffers.
- [x] Persistent notification reports live capture FPS.
- [ ] User verifies continuous capture notification and stop control on device.

## Stage 4
- [ ] Detect chessboard region.
- [ ] Recognize piece positions and side to move.
- [ ] Validate position stability across consecutive frames.
- [ ] Generate and validate FEN.

## Stage 5
- [ ] Integrate Stockfish and analysis.

## Build configuration
- Android Gradle Plugin: 8.7.3
- Gradle: 8.9 via GitHub Actions
- Kotlin: 2.0.21
- JDK: 17
- compileSdk / targetSdk: 35
- minSdk: 26
