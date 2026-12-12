# Irodori TTS for Android

Android 端末上で、GGUF モデルによる音声合成（TTS）を完全オフラインで実行するアプリです。
推論はすべて端末内 CPU で行い、GPU（Vulkan/CUDA/Metal）は使いません。モデルは APK に同梱せず、
アプリ内からダウンロードするか、端末内のファイルからインポートします。

- minSdk 29 / targetSdk 36 / compileSdk 37.1、ABI は `arm64-v8a` と `x86_64` のみ
- Jetpack Compose + Material3、日本語 UI、Liquid Glass 風デザイン
- 音声合成エンジン: Irodori-TTS v5 / Qwen3-TTS 0.6B（speech.cpp）、ZONOS3-Mini（CrispASR）、端末TTS（フォールバック）
- 文章作成: テーマから読み上げ原稿の下書きを端末内LLM（llama.cpp + 日本語特化Gemma）で生成

## 主な機能

| 機能 | 状態 |
| --- | --- |
| テキスト入力・グローバルタグ・本文内タグ・スコープタグ | 対応（エンジンにより効き方が異なります。下表参照） |
| Voice Caption / Style Caption | Irodori で対応。Qwen/ZONOS では無効な場合があります |
| 参照音声（ファイル選択 / 録音120秒 / プレビュー） | Irodori で対応。Qwen では失敗します（制限事項参照） |
| 音声生成（進捗・キャンセル・バックグラウンド継続） | 対応（フォアグラウンドサービス。エンジンにより進捗精度は異なります） |
| 長文の自動分割生成（Irodori/Qwen） | 対応。文単位で分割し、同じシードで順に合成して1つのWAVに結合します |
| テーマから文章を作る（端末内LLM） | 対応。トーン・長さ・キーワードを指定し、下書き＋感情タグ候補を生成して編集できます |
| 生成結果の再生 / WAV保存（`Music/IrodoriTTS/`） | 対応 |
| 履歴（最大100件、再生・保存・削除・復元） | 対応 |
| モデルのダウンロード / インポート / 削除 | 対応（サイズ・SHA-256検証、空き容量確認付き） |
| テーマ切替（システム / ライト / ダーク / AMOLED、Material You） | 対応 |

## 対応エンジンとできること

エンジンは設定の「推論エンジン」で切り替えます（自動 / speech.cpp固定 / ZONOS固定 / 端末TTS）。
自動選択時は、ZONOS3-Mini のファイルペアがあれば ZONOS、GGUF があれば speech.cpp、その他は端末TTSになります。

| 項目 | Irodori-TTS v5-Small（speech.cpp） | Qwen3-TTS 0.6B CustomVoice（speech.cpp） | ZONOS3-Mini（CrispASR） |
| --- | --- | --- | --- |
| 話者 | Voice Caption または参照音声で指定 | ファイル内蔵の話者から先頭の1人のみ（UI選択なし） | 無条件の標準音声のみ（話者埋め込み未接続） |
| 参照音声 | 対応（最大120秒、話者条件として使用） | **非対応。指定すると生成が失敗します** | 未使用（指定しても無視されます） |
| Voice Caption | 対応 | 無効 | 未使用 |
| Style Caption（話し方） | `instructions` として対応 | 0.6B では無効（1.7Bのみ対応する仕様ですが、このアプリでは未検証） | 未使用 |
| タグ `[…]` / `<…>` | 対応（感情・間・スコープ等） | 解釈されず読み上げられる可能性があります（未検証） | 同左（未検証） |
| 生成パラメータ | ステップ数・CFG 3種・長さ倍率・シード | シードのみ有効。温度などはファイル内デフォルト固定 | シードのみ有効 |
| 長文 | 自動分割で対応（speech.cpp の1リクエスト上限回避） | 自動分割で対応 | 全文一括生成（分割なし） |
| サンプルレート | 48 kHz | 24 kHz | 44.1 kHz |

> Qwen3-TTS については、ホスト（Termux）上でのネイティブ検証で基本生成・24kHz出力・
> キャンセル動作を確認しています（アプリと同じJNI経路）。詳細は「制限事項」を参照してください。

## モデル一覧

モデルはアプリには同梱されません。対応モデル画面からダウンロードするか、設定画面から
GGUF ファイルをインポートしてください。ダウンロードとインポートでは、ファイルサイズと
（公開モデルの場合は対応する）SHA-256 を検証します。

| モデル | 配布元 | サイズ | ライセンス |
| --- | --- | --- | --- |
| Irodori-TTS v5-Small（Q8_0） | [sakasegawa/Irodori-TTS-v5-Small-GGUF](https://huggingface.co/sakasegawa/Irodori-TTS-v5-Small-GGUF) | 1,658,369,632 bytes | MIT |
| Qwen3-TTS 0.6B CustomVoice（Q8_0） | [sakasegawa/Qwen3-TTS-12Hz-0.6B-CustomVoice-GGUF](https://huggingface.co/sakasegawa/Qwen3-TTS-12Hz-0.6B-CustomVoice-GGUF) | 1,213,534,464 bytes | Apache-2.0 |
| ZONOS3-Mini（backbone + codec） | [Zyphra/ZONOS3-Mini](https://huggingface.co/Zyphra/ZONOS3-Mini)（`gguf/`） | 663,150,624 + 452,325,440 bytes | Apache-2.0 |
| 文章作成AI Gemma-4-E2B 日本語版（Q8_0） | [JMingo/gemma-4-E2B-it-Japanese-GGUF](https://huggingface.co/JMingo/gemma-4-E2B-it-Japanese-GGUF) | 2,584,629,376 bytes | Apache-2.0（配布ページ表記） |

注意:

- 音声合成モデル（Irodori / Qwen / ZONOS）はアプリ内に複数保持できます。
  対応モデル画面の「入れ替え」で、ダウンロード済みのモデルを再ダウンロードなしで切り替えられます。
  削除はモデルごとに行えます。
- 文章作成AIモデルは音声合成モデルとは別の保管場所（`files/llm/`）にあり、同時に存在できます。
- その他の量子化モデルや任意の GGUF は、設定画面のファイル選択からインポートできます
  （GGUFマジック確認あり。公開ハッシュが分かるファイルは SHA-256 も検証します）。

## 使い方

### 音声を生成する

1. 生成タブでテキストを入力します。
2. 必要に応じてタグを追加します。
   - グローバルタグ: チップで全体に適用（例: `[calm, measured narration]` として本文先頭へ渡されます）
   - 本文内タグ: その位置で話し方や非言語音を制御（例: `[pause]`、`[soft breathy giggle]`）
   - スコープタグ: 囲んだ範囲だけに適用（`<whisper>`、`<emphasis>`、`<soft>`、`<slow>`、`<fast>`、`<stress>`、`<forceful>`）
3. 「声質 / 話し方 / 参照音声」から声の条件を指定します（Voice Caption と参照音声は同時指定できません）。
4. 「音声を生成」を押します。完了後は再生・WAV保存ができます。

長い文章は文単位で自動分割され、同じシードで順に合成されて1つの音声に結合されます。

### テーマから文章を作る

生成タブ上部の「テーマから文章を作る」から開きます。テーマ、トーン、長さ、入れたい言葉、
その他の指示を指定すると、端末内LLMが読み上げ原稿の下書きを作成します。
「感情タグを自動で付ける」を有効にすると雰囲気に合う全体タグ候補が付き、
「本文中のタグも付ける」では間・強調などのスコープタグも本文に挿入されます（本文が書き換わらないよう検証しています）。
下書きは編集でき、「この文を使う」で生成タブへ反映されます（全体タグ候補も設定されます）。

### 履歴・プレイヤー

履歴は最大100件で、再生・保存・削除・パラメータ復元ができます。
ミニプレイヤーと全画面プレイヤー（Now Playing）からも再生・シーク・前後移動ができます。

## 制限事項

- **CPU推論のみ**です。`arm64-v8a` バイナリは ARMv8-A ベースライン
  （dotprod/i8mm なし）で互換性を優先しており、端末によっては生成に非常に時間がかかります。
  数百字の文章では数十分単位になる場合があります。GPU/Vulkan 対応はしていません。
- Qwen3-TTS 0.6B では、参照音声を指定すると生成が失敗します（音声クローン非対応のため）。
  話者はファイル内蔵リストの先頭の話者のみで、UIからの選択はできません。
  Style Caption（instructions）と温度などの生成パラメータはこのアプリからは渡されません。
  Qwen3-TTS 1.7B はこのアプリでは未検証です。
- ZONOS3-Mini はテキストとシードのみを使用します。参照音声・キャプション・タグの解釈・
  生成パラメータ（温度など）には未対応で、進捗表示とキャンセルは生成完了後の分割送出による簡易的なものです。
  参照音声から話者埋め込みを抽出する機能、Steering（感情・話し方の連続制御）は未実装です。
- 音声合成モデルと文章作成AIモデル、端末TTSフォールバックは、メモリ使用量の目安として
  数GB級のモデルを扱います。低メモリ端末ではOSに終了される場合があります。
- 生成はフォアグラウンドサービスで継続しますが、プロセスが強制終了されると中断します。
- 履歴は100件で古いものから消えます。音声ファイルは履歴削除時に消えます。
- ガラスのブラーは API 31 未満ではスクリム表示になります（Haze の仕様）。
- 端末TTSフォールバックには端末側の日本語TTS音声データが必要です。

## 対応環境

- Android 10（API 29）以上、64bit端末（`arm64-v8a` または `x86_64` エミュレータ）
- ストレージ: 音声合成モデル 約1.1〜1.7GB（ZONOS3-Miniは約1.1GB）、文章作成AIモデル 約2.6GB（任意）
- RAM: 検証環境は12GB端末。モデル読込時は数GBの空きが必要です

## ビルド

### GitHub Actions（推奨）

`.github/workflows/build-apk.yml` が以下を行います。

- JDK 21、Android SDK `platforms;android-37.1`、`build-tools;37.0.0`
- NDK `27.2.12479018` と CMake `3.22.1` を固定
- `submodules: recursive` で speech.cpp / CrispASR / llama.cpp（と入れ子の ggml）を取得
- `./gradlew testDebugUnitTest`、debug/release APK のビルド
- APK 内の `lib/arm64-v8a/libirodori_speech.so` / `libirodori_zonos.so` / `libirodori_llm.so` を検証
- `v*` タグを push すると GitHub Release に APK が添付されます

CI の APK は GitHub Secrets の固定キーで署名されるため、CI ビルド同士は上書きインストールできます。

リリースAPKには2種類のフレーバーがあります（同一applicationIdのため、切り替えは上書きインストールで行い、モデルや履歴は保持されます）。

- **Standard**（`app-standard-release.apk`）: ARMv8-Aベースラインのカーネル。幅広いARM64端末向け（既定）
- **Performance**（`app-performance-release.apk`）: ARMv9＋DotProd／i8mm／SVE2カーネル。近年の高性能SoC（FEAT_DotProd・FEAT_I8MM・FEAT_SVEを持つCPU）向けに最適化しています。非対応CPUでは動作しません
シークレット未設定時（fork やローカル）は debug キーにフォールバックします（その場合は更新のたびにアンインストールが必要です）。

### ローカル

必要なもの: JDK 21、Android SDK、NDK `27.2.12479018`、CMake `3.22.1`、`local.properties` の `sdk.dir`。

```bash
git submodule update --init --recursive
./gradlew assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

> aarch64 の Termux では SDK 同梱の CMake/NDK が x86_64 実行ファイルのため、
> そのままでは APK の native ビルドはできません。CI を正としています。

## アーキテクチャ

```
app/src/main/java/dev/irodori/tts/
├── IrodoriApp.kt              Application + AppContainer
├── MainActivity.kt
├── core/
│   ├── AppContainer.kt        プロセス内シングルトン
│   ├── SettingsRepository.kt  SharedPreferences + StateFlow（生成パラメータ、エンジン）
│   ├── ModelPackManager.kt    音声合成モデルのDL/インポート（SHA-256検証、進捗）
│   ├── LlmModelManager.kt     文章作成AIモデルのDL/インポート（別スロット）
│   ├── GenerationController.kt プロセス所有の生成（履歴記録・キャンセル）
│   ├── GenerationService.kt   フォアグラウンドサービス（進捗・完了通知）
│   ├── HistoryRepository.kt   history.json（最大100件）
│   ├── TagParser.kt           グローバル/本文内タグの解析・削除・直列化
│   ├── AudioPlayer.kt         MediaPlayer + AudioFocus ラッパ（アプリ全体で1つ）
│   ├── AudioRecorder.kt       MediaRecorder（AAC 48kHz mono）
│   ├── FileTools.kt           SAFコピー / WAV解析 / MediaStore保存
│   └── UiMessageBus.kt        Snackbar 用のイベント
├── engine/
│   ├── TtsEngine.kt           インターフェース + リクエスト/結果の型
│   ├── EngineProvider.kt      設定とモデル状態からエンジンを選択
│   ├── SpeechCppIrodoriEngine.kt speech.cpp実行（Irodori/Qwen、長文分割）
│   ├── TextSegmenter.kt       長文を文単位で分割（スコープタグ保護）
│   ├── ZonosEngine.kt         CrispASR zonos3 実行（全文一括）
│   ├── SystemTtsEngine.kt / StubIrodoriEngine.kt 端末TTSフォールバック
│   ├── ThemeTextEngine.kt     テーマ→下書き＋タグ推定（llama.cpp）
│   ├── LlmNative.kt / SpeechCppNative.kt / ZonosNative.kt JNI宣言
│   └── AudioPcm.kt            参照音声デコード + 16-bit WAV書き出し
├── vm/                        Generation / History / Settings / Player の ViewModel
└── ui/
    ├── AppRoot.kt             タブ・ミニプレイヤー・Now Playing・Snackbar
    ├── screens/               生成 / 履歴 / 設定 / テーマから文章を作る / 情報画面
    ├── components/            Glass部品・波形・ステッパー・タブバー・プレイヤー
    ├── theme/                 テーマモード・動的カラー・AMOLED・DesignTokens
    └── TagCatalog.kt          タグ定義

app/src/main/cpp/
├── CMakeLists.txt             CPU-only native ビルド定義
├── jni/speech_jni.cpp         speech.cpp JNI（モデル・生成・進捗・キャンセル）
├── jni/zonos_jni.cpp          CrispASR zonos3 JNI（全文一括合成）
├── jni/llm_jni.cpp            llama.cpp JNI（チャット生成・ストリーミング）
├── speech.cpp/                submodule
├── CrispASR/                  submodule
└── llama.cpp/                 submodule
```

3つのネイティブライブラリは、いずれも ggml のターゲット競合を避けるため
ExternalProject による隔離ビルドで別 `.so` に分離しています（`libirodori_speech.so` /
`libirodori_zonos.so` / `libirodori_llm.so`）。すべて CPU のみ、ARMv8-A ベースライン、
16KBページ対応です。

生成は `GenerationController`（プロセス所有）が担い、`GenerationService` の
フォアグラウンドサービスでバックグラウンド継続と通知表示を行います。
画面（ViewModel）は状態を観測するだけなので、画面を離れても生成は続きます。

## ライブラリ・サブモジュール

| 対象 | 固定バージョン | ライセンス |
| --- | --- | --- |
| speech.cpp（ggml `2e03212` 入れ子） | commit `2ed21e9`（v0.15.0 系） | MIT |
| CrispASR（ggml `b2c04a7` 入れ子） | commit `ce620b0`（v0.8.58） | MIT |
| llama.cpp | commit `b1b770d`（v1.0.0） | MIT |
| Jetpack Compose / Material3、Haze 1.3.0 ほか | Gradle カタログ準拠 | Apache-2.0 等 |

## ライセンス・倫理

- アプリコード: MIT（`LICENSE`、第三者表記は `THIRD_PARTY_NOTICES.md`）
- モデルごとのライセンスは上表のとおりです（配布ページの表記を確認してください）

声の複製（ボイスクローン）は、**本人の明確な同意がある音声のみ**に使用してください。
生成した音声を公開する場合は、合成音声であることを明示してください。
なりすまし、詐欺、誹謗中傷、本人の意図に反する利用は禁止です。
