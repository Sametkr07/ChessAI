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

## Stage 5 — Stockfish integration
- [x] Package official Stockfish 19 Android ARM64 universal engine in the APK build.
- [x] Add a UCI process controller and perform a startup handshake.
- [x] Run a known initial-position search as an engine self-test.
- [ ] Verify the packaged engine starts successfully on the user's Samsung device.
- [ ] Build complete FEN metadata (side to move, castling rights, en-passant square, move counters).
- [ ] Validate legal position state before requesting a move from Stockfish.
- [ ] Display best move in coordinate form and a visual from/to indicator in the floating overlay.

Stockfish is not yet analyzing the detected screen position. The current image classifier supplies only piece placement; it does not reliably determine side to move, castling rights, en-passant state, or move counters. The app deliberately does not invent these fields or show a potentially incorrect move. The engine self-test uses the standard initial position only.

Stockfish source and GPL-3.0 license: https://github.com/official-stockfish/Stockfish/tree/sf_19

## Build configuration
- Android Gradle Plugin: 8.7.3
- Gradle: 8.9 via GitHub Actions
- Kotlin: 2.0.21
- JDK: 17
- compileSdk / targetSdk: 35
- minSdk: 26
