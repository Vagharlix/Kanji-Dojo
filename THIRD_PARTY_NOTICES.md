# Third-party notices

Kanji Dojo is distributed under the GPL-3.0 (see [LICENSE](LICENSE)). Some of its source files
contain code adapted from the projects below, which keep their own licenses. All of it was
rewritten in Kotlin and changed for this app.

Paths are relative to `core/src/commonMain/kotlin/ua/syt0r/kanji/core/srs`.

| Files | Adapted from | License |
| --- | --- | --- |
| `fsrs/Fsrs7.kt`, `fsrs/Fsrs7Optimizer.kt` | FSRS-7 formulas, default parameters and training setup by [Open Spaced Repetition](https://github.com/open-spaced-repetition/fsrs-rs) | [BSD-3-Clause](#bsd-3-clause) |
| `fsrs/Fsrs7.kt`: search of an interval from the forgetting curve | [Jiten](https://github.com/Sirush/Jiten) | [Apache-2.0](licenses/Apache-2.0.txt) |
| `fsrs/FsrsScheduler.kt`, `fsrs/ReviewFuzz.kt`, `SrsDueRules.kt`, `StudyRules.kt`, `SessionRules.kt`, `rwkv/RwkvCurveIntervals.kt` | Review scheduling of [Anki](https://github.com/ankitects/anki), copyright Ankitects Pty Ltd and contributors, and of [its version with RWKV](https://github.com/JSchoreels/anki) | [AGPL-3.0-or-later](licenses/AGPL-3.0-or-later.txt) |
| `rwkv/RwkvModel.kt`, `rwkv/RwkvModelLoader.kt`, `rwkv/RwkvLayers.kt`, `rwkv/RwkvStates.kt`, `rwkv/RwkvOutput.kt`, `rwkv/RwkvWeights.kt`, `rwkv/RwkvFeatures.kt`, `rwkv/RwkvHistory.kt` | Model architecture, inputs and file format documented by [anki-rwkv](https://github.com/JSchoreels/anki-rwkv) | [MIT](#mit) |

Files adapted from AGPL-3.0-or-later code stay under that license. Section 13 of the GPL-3.0
allows combining them with the rest of the app.

The RWKV model files aren't part of this repository nor of the app. Users download and import them
themselves, under the terms of their authors.

The dictionary data shown in the app is credited in the [README](README.md#credits).

## BSD-3-Clause

    BSD 3-Clause License

    Copyright (c) 2023, Open Spaced Repetition

    Redistribution and use in source and binary forms, with or without
    modification, are permitted provided that the following conditions are met:

    1. Redistributions of source code must retain the above copyright notice, this
       list of conditions and the following disclaimer.

    2. Redistributions in binary form must reproduce the above copyright notice,
       this list of conditions and the following disclaimer in the documentation
       and/or other materials provided with the distribution.

    3. Neither the name of the copyright holder nor the names of its
       contributors may be used to endorse or promote products derived from
       this software without specific prior written permission.

    THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
    AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
    IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
    DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE
    FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL
    DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR
    SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER
    CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY,
    OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE
    OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.

## MIT

    MIT License

    Copyright (c) 2026 Jonathan Schoreels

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
