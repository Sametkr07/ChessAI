# Chess AI Assistant — Project Status

## Current stage
Stage 4: Board-region detection plus offline neural per-square piece classification; requires device validation.

## Product scope
- Android app built phone-first with Acode and GitHub Actions.
- Intended for training and analysis of the user's own games, not hidden assistance in competitive online matches.
- User-authorized MediaProjection only; capture is visible through Android's persistent notification.
- Screen frames are processed locally and are not saved or transmitted.

## Completed stages
- [x] Stage 1: project builds, installs, and launches.
- [x] Stage 2: user-verified movable floating control overlay.
- [x] Stage 3: user-authorized continuous screen capture and persistent notification verified on device.

## Stage 4 — Board detection
- [x] Add a first-pass alternating-square pattern scanner.
- [x] Run candidate scan periodically on captured frames using a background handler thread.
- [ ] Validate candidate detection on a real chessboard screen.
- [ ] Improve board bounds and orientation detection.
- [x] Add offline per-square classifier and publish its 8x8 placement, recognized-square count, and confidence to the overlay.
- [ ] Validate piece type and color against varied real-game boards; the current neural model is experimental.
- [x] Require two consecutive identical valid placements before marking a board stable.
- [ ] Validate full FEN legality, board orientation, and side-to-move before engine analysis.

The capture service now writes each classifier result to shared analysis state and broadcasts an update so the floating panel can display it. This fixes the previous disconnect where the notification showed a candidate FEN but the overlay remained on “Tahta ve taşlar bekleniyor”.

The current detector proposes a board rectangle and the offline classifier produces an experimental placement. A placement is now marked stable only after two consecutive identical valid classifications. This is a safety gate, not proof that every piece is classified correctly; board orientation and side-to-move still need reliable handling.

## Stage 5
- [ ] Integrate Stockfish after board and FEN validation.

## Build configuration
- Android Gradle Plugin: 8.7.3
- Gradle: 8.9 via GitHub Actions
- Kotlin: 2.0.21
- JDK: 17
- compileSdk / targetSdk: 35
- minSdk: 26
