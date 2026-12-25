# Third-party notices

This app uses the following MIT-licensed components. The model file is downloaded by the
user and is not part of the APK.

## speech.cpp

- Source: https://github.com/nyosegawa/speech.cpp
- Pinned commit: `2ed21e9e53bf9fe734aecc1266b137e68783e7e4` (reports version 0.15.0)
- Copyright (c) 2026 Sakasegawa
- License: MIT

## Irodori-TTS v5-Small GGUF

- Source: https://huggingface.co/sakasegawa/Irodori-TTS-v5-Small-GGUF
- File: `Irodori-TTS-1.3B-v5-Q8_0.gguf`
- SHA-256: `b7e32a22df96c0de6c720b8f1fefcb44e4f4f2660e8e55d1ca310e703ac6cda7`
- License: MIT (as declared by the model publisher)

## Irodori-TTS v5-Small and Semantic-DACVAE

- Base model: https://huggingface.co/Aratako/Irodori-TTS-v5-Small
- Codec: https://huggingface.co/Aratako/Semantic-DACVAE-Japanese-32dim
- License: MIT (as declared by the model publisher)

## MIT License

Permission is hereby granted, free of charge, to any person obtaining a copy of this software
and associated documentation files (the "Software"), to deal in the Software without
restriction, including without limitation the rights to use, copy, modify, merge, publish,
distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the
Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or
substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING
BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM,
DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

## Apache Lucene (kuromoji Japanese tokenizer)

- Components: `lucene-core`, `lucene-analyzers-common`, `lucene-analyzers-kuromoji` 8.11.4
- Source: https://lucene.apache.org/
- Copyright: The Apache Software Foundation
- License: Apache License 2.0 (https://www.apache.org/licenses/LICENSE-2.0)
- Bundled dictionary: IPADIC via Lucene's kuromoji module (see the Lucene/NOTICE files).

## Other dependencies

AndroidX / Jetpack Compose, Haze and Kotlin coroutines are licensed under Apache
License 2.0. See the respective Maven artifacts for full license texts.
