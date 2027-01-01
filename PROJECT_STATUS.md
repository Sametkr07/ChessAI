# Chess AI Assistant — Project Status

## Current stage

Stage 5 implementation is connected experimentally: board proposal, per-square recognition, user-supplied FEN metadata and Stockfish 19 analysis. The latest confirmed CI run is #113 (2027-01-01): unit tests, debug APK build and artifact upload passed. Real-device recognition and end-to-end accuracy remain unverified.

## Product scope and privacy

- Android app developed with a phone-first Acode + GitHub + GitHub Actions workflow.
- Intended for analysis and learning from the user's own games, not hidden assistance in competitive online matches.
- Screen capture starts only after explicit Android MediaProjection approval.
- Capture is processed locally; screen frames are not intentionally uploaded or persisted.
- A persistent foreground notification indicates active screen capture.

## Completed implementation

- [x] Android project builds and installs.
- [x] Movable floating control overlay (user previously verified).
- [x] User-authorized screen capture and persistent notification (user previously verified).
- [x] First-pass 8×8 alternating-square board-region proposal.
- [x] ONNX Runtime 13-class per-square classifier.
- [x] Board orientation preference.
- [x] Basic piece-placement structure validation.
- [x] FEN builder and structural metadata validator.
- [x] Stockfish 19 Android ARM64 binary downloaded by the build and packaged.
- [x] UCI startup handshake and initial-position self-test.
- [x] Live detected placement can be combined with explicitly entered FEN metadata and sent for analysis.
- [x] Analysis result is checked against the current stable placement and complete current FEN before it is displayed.
- [x] Previous move is cleared while a newly detected board is awaiting stability confirmation.
- [x] Stockfish process is retired after a search timeout to prevent a delayed response from contaminating a later search.

## Stage 4 — Board detection and recognition

- [x] Add a first-pass alternating-square pattern scanner.
- [x] Add offline per-square classification and publish recognized-square count/confidence.
- [x] Normalize orientation using the saved user preference.
- [x] Require repeated stable placement before treating a candidate as stable.
- [ ] Validate board detection on the target physical Android device.
- [ ] Validate different board sizes, windowed boards, screen positions, themes, piece sets, highlights and overlays.
- [ ] Replace or improve the current full-screen checker-pattern scan with robust grid fitting / scene search and confidence scoring.
- [ ] Add representative image fixtures and measurable detector/recognizer tests.
- [ ] Verify image-plane rowStride, pixelStride and color-channel assumptions against real device captures.

The current detector is a heuristic proposal, not a robust general-purpose chessboard detector. A high checker-pattern score is not proof that the region is a chessboard. The ONNX model card describes a 13-class square classifier with input `[batch,64,64,1]`, grayscale `0..1`, softmax output and class order `bb bk bn bp bq br empty wb wk wn wp wq wr`. The app's internal labels map to that order. Model card: https://huggingface.co/tuliovianna/chess-diagram-to-fen

The model card states MIT licensing and describes a synthetic training dataset that is not distributed. Its reported benchmark figures must not be presented as measured app accuracy.

## Stage 5 — FEN and Stockfish

- [x] Package official Stockfish 19 Android ARM64 universal engine.
- [x] UCI handshake and initial-position self-test.
- [x] Build a six-field FEN from recognized placement plus explicit user metadata.
- [x] Validate FEN structure, castling-piece presence and basic en-passant placement.
- [x] Reject stale analysis if board placement, stability or any FEN metadata has changed.
- [x] Retire the engine process on analysis timeout to isolate delayed UCI output.
- [ ] Validate real recognized positions against ground-truth FENs.
- [ ] Add legal-position validation and explicit legal-move verification.
- [ ] Test UCI timeout, process exit, restart and delayed output with deterministic engine tests.
- [ ] Confirm actual-position analysis on the target Samsung device.

A single image cannot reveal side to move, castling history, en-passant history or move counters. These remain user-entered. The current validator checks structure; it does not prove reachability or full chess legality. Do not infer unknown metadata.

## Android lifecycle and UI

- [x] User-authorized MediaProjection flow and foreground notification.
- [ ] Test projection stop/revocation, screen rotation/resolution changes and service restart on device.
- [ ] Verify all threads, sessions, Image objects and engine processes close correctly under repeated start/stop.
- [x] Add scrolling to the main screen (verified in `MainActivity.kt`; one orientation control group is used).
- [ ] Test small screens, accessibility, panel positioning and long-running capture.
- [ ] Perform a 10–30 minute stability, CPU and battery test.

## Automated tests

Existing unit test files:
- `BoardOrientationNormalizerTest.kt`
- `BoardPositionValidatorTest.kt`
- `FenBuilderTest.kt`
- `FenMetadataValidatorTest.kt`

Still needed:
- Detector geometry and confidence fixtures.
- Model metadata, tensor contract and class-order checks.
- 64-square ordering and ambiguous-square rejection.
- Full-FEN snapshot/race tests including metadata-only changes.
- UCI parser, timeout, stop, restart and stale-output tests.
- Legal move and legal position tests.
- Service lifecycle and UI tests where feasible.

No representative real-screen image fixture is currently committed, so detector accuracy has not been proven by CI.

## CI and latest verified repository state

- Repository: https://github.com/Sametkr07/ChessAI
- Branch: `main`
- Latest checked commit: `72e30d920f0507d6eee91894214fdf7442d3578d` (`Improve chessboard boundary search precision`).
- Run #124: https://github.com/Sametkr07/ChessAI/actions/runs/53203822899 — completed successfully on 2027-01-01; unit tests, persistent signing-key preparation, signed Release APK build and artifact upload all succeeded.
- Run #123: https://github.com/Sametkr07/ChessAI/actions/runs/53200635369 — completed successfully on 2027-01-01; unit tests, signed Release APK build and artifact upload all succeeded.
- These are completed successful runs, not pending runs. CI success proves compilation and current automated tests, not real-screen recognition accuracy or device lifecycle reliability.
- The current test source tree contains orientation, board-position structure, FEN builder and FEN metadata tests. There is still no `ChessboardDetectorTest.kt` or committed representative image fixture; detector precision is therefore not demonstrated by automated detector tests.


## Licenses

- Stockfish 19: GPL-3.0, official source https://github.com/official-stockfish/Stockfish/tree/sf_19
- ChessTal ONNX model: MIT, model card https://huggingface.co/tuliovianna/chess-diagram-to-fen
- Confirm that the generated APK includes the Stockfish license notice and that distribution/source obligations are met before release.

## Release acceptance criteria

Do not mark the product complete until all of the following are evidenced:
1. Clean CI checkout passes tests and builds the APK.
2. Actual device recognizes the board bounds and orientation correctly.
3. All 64 squares and piece identities match ground truth on representative boards.
4. Uncertain recognition blocks analysis.
5. Complete FEN metadata is correct for the live game.
6. Stockfish analyzes real recognized positions and returns a legal move.
7. Stale board or metadata results never reach the overlay.
8. Capture, notification, overlay and engine survive lifecycle tests without leaks or crashes.
9. README, status, version and license notices are accurate.

A successful build is not proof of a finished application.
