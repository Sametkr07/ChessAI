# Chess AI Assistant — v0.8.0

Android application for locally recognizing a chessboard from a user-authorized screen capture and requesting a move from the bundled Stockfish 19 engine.

> **Development status:** experimental. A successful GitHub Actions build does not prove board-recognition accuracy or reliability on a physical device. Real-device validation is still required.

## Current capabilities

- Movable floating control overlay.
- User-initiated Android MediaProjection screen capture with an ongoing foreground-service notification.
- On-device ONNX Runtime inference for 64 board squares.
- White-at-bottom / black-at-bottom board-orientation preference.
- Basic structural validation of the piece-placement field.
- User-entered FEN metadata: side to move, castling rights, en-passant square, halfmove clock and fullmove number.
- Stockfish 19 UCI startup check and analysis of a constructed six-field FEN.
- Stale-result protection: a result is accepted only if the current stable placement and complete FEN still match the analyzed position. An unconfirmed board does not keep showing the previous move.
- A timed-out Stockfish process is retired so a late UCI response cannot be consumed as the next search result.

## Important limitations

- Board-region detection is an experimental checker-pattern scan. It has not been validated across different screen layouts, board sizes, themes, perspective distortions or arbitrary applications.
- The piece model classifies square crops. Its published model card reports a 13-class softmax model and an MIT license, but those benchmark results are not a guarantee for this app's current cropping/detection pipeline.
- The model does not infer whose turn it is, castling rights, en-passant history or move counters. Enter these fields from the actual game; do not guess them.
- The position validator performs structural checks. It does not prove that a position is reachable or fully legal under chess rules.
- The app has not yet been demonstrated to recognize arbitrary live boards reliably on the target Android device.
- The debug APK is for testing, not a signed production release.

## Phone-first build and install

1. Open the repository in GitHub on your Android phone.
2. Open **Actions** and select **Build Chess AI Assistant APK**.
3. Open the latest successful run and download the `ChessAI-Assistant-debug-apk` artifact.
4. Extract the artifact and install `app-debug.apk`. Allow installation from the browser or file manager if Android asks.
5. Grant overlay permission when starting the floating panel.
6. Start live scanning and explicitly approve Android's screen-capture prompt. The persistent notification indicates that capture is active.
7. Select the board orientation and enter the five FEN metadata values for the current game.

GitHub Actions installs Java 17, Android SDK 35 and Gradle 8.9, runs `testDebugUnitTest`, builds `assembleDebug`, and uploads the debug APK.

## FEN metadata

Enter five values, for example:

```
w KQkq - 0 1
```

- `w` / `b`: side to move
- `KQkq` or a valid subset / `-`: castling rights
- En-passant target square or `-`
- Halfmove clock (zero or greater)
- Fullmove number (at least 1)

A screenshot alone cannot reliably reveal all historical FEN fields. If any value is unknown, do not invent it; an incorrect FEN can produce a misleading recommendation.

## Privacy

Screen capture requires the user's explicit Android MediaProjection approval. Frames are processed on-device; the app does not intentionally upload or persist captured screen images. The foreground notification remains visible while capture is active. Review the implementation before relying on these statements in a production privacy notice.

## Model and engine licenses

- **ChessTal square-classification model:** [tuliovianna/chess-diagram-to-fen](https://huggingface.co/tuliovianna/chess-diagram-to-fen), MIT license as stated by its model card. The model card documents input `[batch, 64, 64, 1]`, grayscale values scaled to `0..1`, 13 softmax outputs and the class order `bb bk bn bp bq br empty wb wk wn wp wq wr`. The current app maps these classes to its internal FEN symbols.
- **Stockfish 19:** GPL-3.0. The build downloads the official Android ARM64 universal binary and copies its `Copying.txt` license into generated app assets when available. Upstream source: [Stockfish sf_19](https://github.com/official-stockfish/Stockfish/tree/sf_19).

The model's training dataset is not distributed with the model card. Do not claim independent verification of its training data or reproduce its reported accuracy as an app-level result.

## Build configuration

- Android Gradle Plugin: 8.7.3
- Gradle: 8.9
- Kotlin: 2.0.21
- JDK: 17
- compileSdk / targetSdk: 35
- minSdk: 26
- Application version: 0.8.0 (versionCode 12)
