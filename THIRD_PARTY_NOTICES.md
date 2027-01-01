# Third-party notices

## ChessTal board detection and square pre-processing

The two-stage chessboard-localization approach and parts of its image-processing
implementation are adapted in Kotlin for Android from:

- Project: https://github.com/tuliovianna-lab/chesstal
- Author: Túlio Vianna
- License: MIT
- Original board-slicing and board-finding modules:
  `src/chesstal/slicer.py`, `src/chesstal/board_finder.py`
- Original model input preparation:
  `src/chesstal/recognizer.py`

The Android implementation is a port/rework, not a binary dependency. It uses
the same concepts: a border-gradient grid fit, a scene-search fallback based
on dominant square colours and checkerboard correlation, and full-square
grayscale resizing before ONNX inference.

Copyright (c) 2026 Túlio Vianna

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

## ChessTal ONNX square-classification model

- Model repository: https://huggingface.co/tuliovianna/chess-diagram-to-fen
- License: MIT (as stated by the model card)
- Input: float32 `[batch,64,64,1]`, grayscale scaled to `0..1`.
- Output class order: `bb bk bn bp bq br empty wb wk wn wp wq wr`.

The training dataset is not distributed with the model. Published model metrics
are not claims about the accuracy of this Android application.

## Stockfish 19

- Upstream: https://github.com/official-stockfish/Stockfish/tree/sf_19
- License: GPL-3.0.
- The app packages the official Android ARM64 universal engine. Preserve the
  corresponding source and license obligations when distributing the APK.
