# Irodori TTS for Android（Liquid Glass UI / speech.cpp CPU版）

Irodori-TTS v5-Small を **speech.cpp（CPU / Android ARM64）** で動かすための Android アプリです。
GGUF モデルをファイルからインポートし、端末内で推論します。GPU（Vulkan/CUDA/Metal）は使いません。
UI・参照音声の選択/録音・タグ入力・キャプション・履歴・モデル管理は既存の画面を維持しています。

- minSdk 29 / targetSdk 36 / compileSdk 37.1
- Jetpack Compose + Material3（Material 3 Expressive 風）、日本語 UI
- Liquid Glass（Haze 1.3.0）・ミニプレイヤー・Now Playing・グローバル/本文内タグ
- Material You（Android 12+）/ ライト / ダーク / AMOLED のテーマ切替
- speech.cpp 0.15.0 を git submodule で固定（ggml も固定）
- モデルは APK に同梱せず、設定画面から端末内の GGUF ファイル（約1.1〜2.7 GB）をインポート
- 既存の ONNX Runtime 依存とスタブ／端末TTSはフォールバックとして残置
- `largeHeap=true`
- ライセンス: アプリ本体 MIT、speech.cpp MIT、モデル MIT（詳細は「倫理・ライセンス」）

---

## 今すぐできること

| 機能 | 状態 |
| --- | --- |
| テキスト入力（複数行） | 動作 |
| グローバルタグ（`[calm]` など） | 動作（独立チップで追加・削除、本文先頭へ直列化） |
| スコープタグ（`<whisper>…</whisper>`） | 動作（選択範囲を囲む / 空ならカーソルを内側に） |
| 本文内タグ（角括弧 / スコープ） | 動作（カーソル位置・選択範囲・下の連動チップから削除） |
| 自由タグ入力ダイアログ | 動作 |
| Voice Caption / Style Caption | speech.cpp の `voice_caption` / `instructions` に渡す |
| 参照音声：ファイル選択 | 動作（アプリ内にコピーし、16-bit mono WAV に変換） |
| 参照音声：録音（最大120秒） | 動作（AAC / 48 kHz / mono） |
| 参照音声：プレビュー再生・クリア | 動作 |
| 参照音声を話者条件に使用 | 動作（`speech_voice_add`、最大120秒） |
| 生成（進捗・ステージ表示・キャンセル） | speech.cpp のCPU推論で動作（フォアグラウンドサービスでバックグラウンド継続） |
| 生成結果の再生 / WAV保存 | 動作（`Music/IrodoriTTS/`） |
| ミニプレイヤー / Now Playing | 動作（波形・シーク・前後移動・保存・削除） |
| 履歴（最大100件、再生・保存・削除・復元） | 動作（行タップで再生 / ⋮ メニュー） |
| 設定（ステップ数・CFG・長さ倍率・シード） | 動作（speech.cpp のリクエストへ反映） |
| テーマ（システム / ライト / ダーク / AMOLED） | 動作（Android 12+ は Material You） |
| モデル（GGUF）のインポート | 動作（ファイル選択・コピー進捗・GGUFマジック/SHA-256検証・空き容量確認） |
| 端末TTS / スタブへのフォールバック | 動作 |
| **Irodori モデルによる推論** | **実装済み（CPU / ネイティブ検証済み）** |

> **検証範囲:** aarch64 の Termux 上でネイティブライブラリをビルドし、実際の GGUF で
> 音声生成・参照音声・Voice Caption・キャンセルまで確認しました。APK を実機へインストールしての
> UI 操作、RAM 使用量、発熱、生成時間はまだ検証していません。

---

## 画面

### 生成タブ
- 大きな見出しを廃止したコンパクトな上部バー（設定は右上から）
- ガラスのテキスト入力（フォーカス時に縁が発光）＋文字数表示
- グローバルタグ（独立チップ） / 本文内の角括弧タグ / スコープタグ / 自由入力 / 書き方ヘルプ
- 本文内タグは入力欄の下に連動チップとして表示し、×でタグ構文だけを削除。同じタグが複数ある場合も出現位置ごとに削除
- 「声質 / 話し方 / 参照音声」をタブ + 横スワイプで切り替え
  - Voice Caption（声質）と Style Caption（話し方）— どちらも任意、例をチップで入力
  - 参照音声（ボイスクローン用）
    - ファイルを選択（`audio/*` を SAF で取得し、アプリ内へコピー）
    - 録音（`RECORD_AUDIO`。120秒で自動停止、赤いパルスとタイマー表示）
    - 波形付きプレビュー再生 / クリア
- 生成ボタンは画面下部に固定。下方向スクロールで設定サマリーごと隠れ、上方向スクロールまたはフォーム末尾で再表示。入力の有無で無効状態を明示し、「待機 → 生成中（3本バー + 円形進捗）→ 完了」にモーフィング
- 固定バーの実測高さ + セーフエリアをスクロール余白に反映し、大きい文字サイズや小型端末でも最後の項目まで操作可能
- 工程ドット＆ラインのステッパー、生成中のキャンセル
- 生成結果（波形・再生 / WAV保存 / 注意書き）

### 履歴タブ
- 直近100件。本文・Voice/Style・参照音声名・グローバルタグ・エンジン・長さ・再生位置を表示
- **行タップで即再生**。各行の ⋮ から「再生 / パラメータ復元 / WAV保存 / 削除」を選ぶ
- 復元はテキスト・キャプション・グローバルタグ・生成パラメータ（steps/CFG/長さ/シード）を戻す
- 削除はメニューから確認ダイアログを経て実行
- 再生中の行は波形が動き、細いプログレスバーを表示
- 空のときはガラスの空状態 + 生成タブへのFAB

### Now Playing（全画面プレイヤー）
- 履歴IDから決まるグラデーション背景（波形からの色抽出は今後）
- 大きな円形波形ビジュアライザー（再生中だけ回転・呼吸、一時停止中は静止）
- テキスト全文（スクロール可）、波打つシークバー（TalkBack の進行度・シーク操作対応）
- 上部アクション: 閉じる / WAV保存 / ⋮（削除は確認付き）
- 前へ / 再生・一時停止 / 次へ。再生完了後は自動で次へ進まず、現在の項目で停止
- 小型端末・大きい文字サイズでは下部をスクロール可能
- 上から下へのスワイプ、または戻る操作で閉じる。表示中はミニプレイヤーと下部ナビを隠し、背景のタップとTalkBack操作を遮断
- 不透明なベース背景の上にアクセントグラデーションを重ね、背後の履歴画面が透けて見えない

### ミニプレイヤー
- 3タブの上に常駐。ガラス背景 + ブラー（Haze）
- 先頭15文字 + 再生時間 + キュー位置
- 再生/一時停止のアイコンがモーフィング
- タップでNow Playingへ、右スワイプで次へ、左スワイプで前へ、下スワイプで閉じる
- 下方向スクロールで下部ナビが隠れ、上方向スクロールで再表示（24dpのしきい値でちらつきを抑制）
- 生成画面の固定生成バーも下方向スクロールで隠れ、フォーム末尾で再表示（設定サマリーと生成ボタンを含む）
- 下部ナビが隠れてもミニプレイヤーは操作可能。IME表示中と Now Playing 表示中は下部UIを隠す

### 設定タブ
- 外観: システム / ライト / ダーク / AMOLED（保存される）
- 推論エンジン: 自動 / speech.cpp固定 / スタブ固定 / 端末TTS固定
- モデル（GGUF）: ファイル選択によるインポート、検証進捗、キャンセル、削除、再確認
- 生成パラメータ: ステップ数、CFG text/voice/style/tag、長さ倍率、シード
- このアプリについて（モデル・ライセンス・倫理上の注意）

---

## UI / テーマ

- **Liquid Glass**: `GlassCard` / `GlassChip` / `GlassButton` / `GlassIconButton` /
  カスタムスイッチ・スライダー。Haze 1.3.0 はミニプレイヤーとタブバーにだけ実ブラーを適用し、
  通常のカードは半透明グラデーション + ハイライトで軽量化しています。
- **ぼかしのフォールバック**: Haze は API 31 未満で自動的にスクリム表示になります
  （minSdk 29 でもレイアウトは崩れません）。
- **Material You**: API 31+ は壁紙由来の `dynamicLight/DarkColorScheme`。
  それ未満は同梱のバイオレット + ミントの固定パレット。AMOLED は背景と主要サーフェスを `#000000` に固定。
- **モーション**: タブスライド、チップの選択スケール + タッチ位置からの放射グロー、
  生成ボタンの有効/無効の色・スクリム遷移、工程のパルス、Now Playing の円形波形と波シークバー。
  波形の無限アニメーションは再生中だけ動かし、一時停止・停止中はフレーム更新を止めます。
- **Edge-to-edge**: ステータス / ナビゲーションバーは透明。各画面はトップバーで上部を、
  ミニプレイヤー / タブバーとシステムナビゲーションインセットで下部を処理します。
  コンテンツはタブバーの下まで描画して Haze がすくえるようにし、IME表示中は二重余白を避けます。
- アイコンは Material Icons Extended（Rounded / Outlined）。絵文字はアイコンに使いません。
- 依存の都合: `androidx.compose.animation:animation` は BOM 管理（1.13.1）です
  （指定の 1.7.0 は Compose 1.13.1 と不整合になるため、同じ API の新しい版を使用）。

---

## APK の入手（GitHub Actions）

1. このリポジトリを GitHub に push する（`main` / `release` への push、PR、または手動実行でビルド）
2. Actions の `build-apk` を開く
3. Artifacts から次のどちらかをダウンロード
   - `irodori-tts-debug-apk` → `app-debug.apk`
   - `irodori-tts-release-apk` → `app-release.apk`（debug キーで署名済み）
4. zip を展開して APK を端末へ転送
5. 端末側で「提供元不明のアプリ」を許可してインストール
   - Android 8 以降: ファイルアプリ等で APK を開き、初回に「この提供元を許可」を選ぶ
   - Play Protect の警告が出た場合は「インストールする」を選択（自己ビルドのため）
6. 初回起動時にマイク許可を求められた場合、録音を使うときだけ許可すれば OK

- debug APK はパッケージ名が `dev.irodori.tts.debug` です（release と共存可能）
- ABI は `arm64-v8a` と `x86_64` のみ。32bit 端末ではインストールできません。
- リリース（`v*` タグ）を push すると GitHub Release にも APK が添付されます。

---

## ビルド

### GitHub Actions（推奨）
`.github/workflows/build-apk.yml` が以下を行います。

- JDK 21
- Android SDK: `platforms;android-37.1`, `build-tools;37.0.0`
- NDK `27.2.12479018` と CMake `3.22.1` を固定インストール
- `submodules: recursive` で speech.cpp / ggml を取得
- Gradle / `app/.cxx` のキャッシュ
- `./gradlew testDebugUnitTest`（タグパーサ + WAVヘッダ + GGUFメタデータ）
- `./gradlew assembleDebug` と `assembleRelease`
- APK 内の `lib/arm64-v8a/libirodori_speech.so` を検証
- 失敗時は native / Gradle ログを Artifacts に保存
- APK を Artifacts にアップロード

### ローカル
必要なもの: JDK 21、Android SDK、NDK `27.2.12479018`、CMake `3.22.1`、`local.properties` の `sdk.dir`。
submodule を取得してからビルドします。

```bash
git submodule update --init --recursive
./gradlew assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

CI の release/debug APK は GitHub Secrets の固定キー（`RELEASE_KEYSTORE_BASE64` 等）で署名されるため、CI ビルド同士は上書きインストールできます。
シークレット未設定時（fork PR やローカル）は debug キーにフォールバックします（その場合は更新のたびにアンインストールが必要です）。

> x86_64 ホスト（通常の PC）では Android 用 NDK のビルドが可能です。
> aarch64 の Termux では SDK 同梱の CMake/NDK が x86_64 実行ファイルのため、
> そのままでは APK の native ビルドはできません。CI を正としています。

---

## 使い方の目安

1. テキストを入力（例: `こんにちは。[pause] 今日はいい天気ですね。`）
2. 必要ならタグを追加
   - グローバルタグ: チップで全体に適用（`calm, measured narration` など。本文先頭へ `[calm, ...]` として渡されます）
   - 本文内の角括弧タグ: その位置で話し方や非言語音を制御（`[calm, matter-of-fact]`、`[soft breathy giggle]`、`[pause]`）
   - スコープタグ: 囲んだ範囲だけに適用（`<whisper>`, `<emphasis>`, `<soft>`, `<slow>`, `<fast>`, `<stress>`, `<forceful>`）
3. Voice Caption（例: `落ち着いた低めの声の男性`）か参照音声の**どちらか**を指定
4. Style Caption（例: `穏やかに、ゆっくりと話す`）を必要なら入力
5. 「音声を生成」→ 完了後に再生 / WAV保存

> GGUF が未取得のときは端末TTS／スタブにフォールバックします。設定 › モデル（GGUF）から
> GGUF ファイルをインポートすると、自動で speech.cpp（CPU）に切り替わります。

### 保存先
WAV は `Music/IrodoriTTS/` に保存されます（MediaStore 経由）。
履歴の音声はアプリ内部（`files/generated/`）、参照音声は `files/ref/`、
GGUF は `files/packs/content/` にあります。

---

## アーキテクチャ

```
app/src/main/java/dev/irodori/tts/
├── IrodoriApp.kt              Application + AppContainer
├── MainActivity.kt
├── core/
│   ├── AppContainer.kt        プロセス内シングルトン
│   ├── SettingsRepository.kt  SharedPreferences + StateFlow（生成パラメータ、エンジン、パックURL）
│   ├── ModelPackManager.kt    GGUFインポート（コピー / SHA-256 / サイズ・空き容量 / 進捗）
│   ├── GenerationController.kt プロセス所有の生成（履歴記録・キャンセル）
│   ├── GenerationService.kt   フォアグラウンドサービス（進捗・完了通知）
│   ├── HistoryRepository.kt   history.json（最大100件、グローバルタグ/生成パラメータ）
│   ├── TagParser.kt           グローバル/本文内タグの解析・削除・直列化
│   ├── AudioPlayer.kt         MediaPlayer + AudioFocus ラッパ（アプリ全体で1つ）
│   ├── AudioRecorder.kt       MediaRecorder（AAC 48kHz mono）
│   ├── FileTools.kt           SAFコピー / 長さ・WAVヘッダ解析 / MediaStore保存
│   └── UiMessageBus.kt        Snackbar 用のイベント
├── engine/
│   ├── TtsEngine.kt           インターフェース + リクエスト/結果の型
│   ├── SystemTtsEngine.kt     端末TTS → WAV（フォールバック）
│   ├── StubIrodoriEngine.kt   工程を模擬 → 端末TTSで音声
│   ├── SpeechCppIrodoriEngine.kt  speech.cpp の実行・参照音声・WAV書き出し
│   ├── SpeechCppNative.kt     JNI宣言・状態名・エラーメッセージ
│   ├── AudioPcm.kt            参照音声のWAV/MediaCodecデコード + 16-bit WAV
│   └── EngineProvider.kt      設定とGGUF状態からエンジンを選択
├── vm/                        Generation / History / Settings / Player の ViewModel
└── ui/
    ├── AppRoot.kt             タブ・ミニプレイヤー・Now Playing・Snackbar
    ├── screens/               生成 / 履歴 / 設定
    ├── components/            Glass部品・波形・ステッパー・タブバー・プレイヤー・スクロール連動
    ├── theme/                 ThemeMode・動的カラー・AMOLED・DesignTokens
    └── TagCatalog.kt          タグ定義

app/src/main/cpp/
├── CMakeLists.txt             CPU-only speech.cpp / JNI のビルド
├── jni/speech_jni.cpp         モデル・生成・進捗・音声・キャンセルのJNI
└── speech.cpp/                upstream submodule（ggml も nested submodule）
```

`AudioPlayer` はキューと再生位置を持つ `StateFlow<PlaybackState>` を公開し、
`PlayerViewModel` がミニプレイヤー / Now Playing の再生・シーク・前後移動・保存・削除を担当します。
履歴由来の再生は履歴IDをタグにしているため、Now Playing から削除すると該当履歴も消えます。
再生完了時は自動次送りをせず、同じ項目の再生ボタンで先頭から再生し直します。
履歴の削除時は再生キューからも該当項目を除去し、再生中の項目を消した場合は停止します。

### speech.cpp エンジン

`SpeechCppIrodoriEngine` は `TtsEngine` を実装し、`EngineProvider` から選択されます。
UI 側はエンジンの違いを知りません。

1. 設定 › モデル（GGUF）で端末内の `Irodori-TTS-1.3B-v5-Q8_0.gguf` などを選択してインポート
2. `ModelPackManager` がコピーしながら SHA-256 を計算し、GGUF マジックと公開ハッシュを検証して `files/packs/content/` に配置
3. `GenerationController` → `SpeechCppIrodoriEngine.synthesize()`（フォアグラウンドサービスで背景継続、画面は状態を観測のみ）
4. 初回だけ `speech_model_load()`。以降はハンドルを再利用
5. 参照音声があれば `AudioPcm` で 16-bit mono WAV に変換し、`speech_voice_add()`
6. `speech_synthesize()` の音声コールバックが float チャンクを返す
7. Kotlin 側で 48 kHz mono WAV として `files/generated/` に書き出す
8. 履歴・ミニプレイヤー・Now Playing・MediaStore 保存は既存経路をそのまま使用

JNI は `speech_model_load` / `speech_request_new` / `speech_request_set_*` /
`speech_request_set_progress` / `speech_synthesize` / `speech_request_cancel` /
`speech_model_free` をラップしています。C++ 例外は JNI 境界を越えません。
モデル読み込みと生成は IO スレッドで実行し、`cancel()` は実行中の
`speech_request_cancel()` を呼びます。アンロードは生成終了を待ってから
`speech_model_free()` します。

| UI の値 | speech.cpp オプション |
| --- | --- |
| テキスト + タグ | `text` |
| Voice Caption | `voice=none` + `voice_caption` |
| 参照音声 | `voice=<登録名>`（`cfg_scale_speaker` を使用） |
| Style Caption | `instructions` |
| ステップ数 | `steps` |
| CFG text / voice / style / tag | `cfg_scale_text` / `cfg_scale_voice_caption` または `cfg_scale_speaker` / `cfg_scale_instructions` / `cfg_scale_tag` |
| 長さ倍率 | `duration_scale` |
| シード | `seed` |

参照音声と Voice Caption が同時にある場合は、v5 の制約に合わせて参照音声を優先し、
`voice_caption` は送りません。参照音声なしで Voice Caption がある場合だけ
`cfg_scale_voice_caption` を使います。

### native ビルド

- `app/src/main/cpp/CMakeLists.txt` が `speech.cpp` を `EXCLUDE_FROM_ALL` で追加
- ビルド対象は `irodori_speech` のみ（CLI・テスト・他ツールはビルドしない）
- `GGML_NATIVE=OFF` / `GGML_OPENMP=OFF` / Vulkan・CUDA・Metal・SYCL・OpenCL・RPC・BLAS OFF
- `arm64-v8a` は `GGML_CPU_ARM_ARCH=armv8-a` の単一バイナリ
- `ANDROID_STL=c++_static`、`BUILD_SHARED_LIBS=OFF`
- `libirodori_speech.so` は 16 KB ページ対応（`-Wl,-z,max-page-size=16384`）
- speech.cpp の upstream CMake は全モデルファミリを static library に含めるため、
  APK の `.so` には Irodori 以外のエンジンコードもリンクされます（Phase 1 の既知事項）。

### モデル（GGUF）

- 配布元: [sakasegawa/Irodori-TTS-v5-Small-GGUF](https://huggingface.co/sakasegawa/Irodori-TTS-v5-Small-GGUF)
- ファイル: `Irodori-TTS-1.3B-v5-Q8_0.gguf`
- サイズ: `1,658,369,632` bytes
- SHA-256: `b7e32a22df96c0de6c720b8f1fefcb44e4f4f2660e8e55d1ca310e703ac6cda7`
- ライセンス: MIT（モデルカードに従う）
- APK には同梱しません。アプリから直接ダウンロードせず、端末内のファイルをインポートします。

`ModelPackManager` はインポートされた `.gguf` を `files/packs/content/` に配置し、`ready.json` を書きます。
コピー中に SHA-256 を同時計算し、GGUF マジック（先頭4バイト）と、公開量子化（F16 / Q8_0 / Q6_K / Q5_K / Q4_K）についてはサイズ・SHA-256 を検証します。
空き容量が不足する場合は開始前にエラーにします。未知の `.gguf` でもマジックが一致すれば取り込みます（モデルとして読み込めない場合は生成時にエラーになります）。
ZIP パックの展開経路は旧 ONNX 資産との互換のために残しています。

## 既知の制限

- **APK 実機での UI 操作は未検証**。ネイティブ層は aarch64 Termux 上で実 GGUF を使って
  生成・参照音声・Voice Caption・キャンセルまで確認しましたが、APK のインストール、
  RAM 使用量、発熱、連続生成、画面回転などは未確認です。
- 初回生成時に 1.66 GB のモデルを読み込むため、数秒〜十数秒の待ちと大きなメモリを必要とします。
  `largeHeap=true` を設定していますが、低メモリ端末では OS に終了される可能性があります。
- CPU のみ（Vulkan/CUDA/Metal なし）。`arm64-v8a` は ARMv8-A の単一バイナリで、
  dotprod/i8mm を必須にしていません。端末によっては生成が遅くなります。
- UI の既定ステップは 12 です。この端末（Termux・4 threads・4 steps）では
  3.32 秒の音声に約 28.6 秒かかりました。これは APK の実機性能ではありません。
- 参照音声は最大120秒に切り詰め、16-bit mono WAV に変換してから使います。
  参照音声と Voice Caption を同時に入力した場合は参照音声を優先します。
- 生成はフォアグラウンドサービス（`mediaProcessing` / `dataSync`）で継続します。通知からキャンセルできます。プロセスが強制終了された場合は中断します。
- モデルのインポート（コピー）も、プロセスが終了すると中断します。再度選択し直してください。
- 履歴は100件で古いものから消えます。音声ファイルは履歴削除時に消えます。
- release APK は debug キー署名です。ストア配布には使わないでください。
- 32bit ABI は同梱していません。`arm64-v8a` と `x86_64` のみです。
- 端末TTSフォールバックは端末に日本語のTTS音声データが必要です。
- ガラスのブラーは API 31 未満ではスクリム表示になります（Haze の仕様）。
- Now Playing の背景色は履歴IDから決まる疑似カラーで、実際の波形解析ではありません。
- ミニプレイヤー / Now Playing はフォアグラウンドサービスではないため、プロセス終了で止まります。
- ONNX Runtime 依存は残していますが、現行の Irodori 推論には使っていません。
- speech.cpp の upstream CMake の都合で、APK には Irodori 以外のモデルファミリの
  コードも静的リンクされます。CLI は含まれません。

## 倫理・ライセンス

- アプリコード: MIT（`LICENSE`、第三者表記は `THIRD_PARTY_NOTICES.md`）
- 推論: [speech.cpp](https://github.com/nyosegawa/speech.cpp)（MIT、固定版 0.15.0 / commit `2ed21e9`）
- GGUF: [sakasegawa/Irodori-TTS-v5-Small-GGUF](https://huggingface.co/sakasegawa/Irodori-TTS-v5-Small-GGUF)（MIT）
- 元モデル: [Aratako/Irodori-TTS-v5-Small](https://huggingface.co/Aratako/Irodori-TTS-v5-Small)（MIT）
- コーデック: `Aratako/Semantic-DACVAE-Japanese-32dim`

声の複製（ボイスクローン）は、**本人の明確な同意がある音声のみ**に使用してください。
生成した音声を公開する場合は、合成音声であることを明示してください。
なりすまし、詐欺、誹謗中傷、本人の意図に反する利用は禁止です。
