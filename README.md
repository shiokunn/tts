# Irodori TTS for Android（Liquid Glass UI / スタブ版）

Irodori-TTS v5（最終的には v5-Small-MF）を Android 上で動かすためのアプリの**骨格**です。
推論エンジンはまだ接続しておらず、**生成音声は端末内蔵の TTS** で作られます。
UI・参照音声の選択/録音・タグ入力・キャプション・履歴・モデルパックのダウンロード管理は
本実装にそのまま使える形で入っています。

- minSdk 29 / targetSdk 36 / compileSdk 37.1
- Jetpack Compose + Material3（Material 3 Expressive 風）、日本語 UI
- Liquid Glass（Haze 1.3.0）・ミニプレイヤー・Now Playing・グローバル/本文内タグ
- Material You（Android 12+）/ ライト / ダーク / AMOLED のテーマ切替
- ONNX Runtime Android は依存だけ追加済み（まだ未使用）
- `largeHeap=true`
- ライセンス: MIT（アプリ本体）。モデルは `Aratako/Irodori-TTS-v5-Small`（MIT）

---

## 今すぐできること

| 機能 | 状態 |
| --- | --- |
| テキスト入力（複数行） | 動作 |
| グローバルタグ（`[calm]` など） | 動作（独立チップで追加・削除、本文先頭へ直列化） |
| スコープタグ（`<whisper>…</whisper>`） | 動作（選択範囲を囲む / 空ならカーソルを内側に） |
| 本文内タグ（角括弧 / スコープ） | 動作（カーソル位置・選択範囲・下の連動チップから削除） |
| 自由タグ入力ダイアログ | 動作 |
| Voice Caption / Style Caption | 入力・保存は動作（音声には未反映） |
| 参照音声：ファイル選択 | 動作（アプリ内にコピー） |
| 参照音声：録音（最大120秒） | 動作（AAC / 48 kHz / mono） |
| 参照音声：プレビュー再生・クリア | 動作 |
| 生成（進捗・ステージ表示・キャンセル） | スタブとして動作 |
| 生成結果の再生 / WAV保存 | 動作（`Music/IrodoriTTS/`） |
| ミニプレイヤー / Now Playing | 動作（波形・シーク・前後移動・保存・削除） |
| 履歴（最大100件、再生・保存・削除・復元） | 動作（行タップで再生 / ⋮ メニュー） |
| 設定（ステップ数・CFG・長さ倍率・シード） | 動作（保存される。まだ推論には未使用） |
| テーマ（システム / ライト / ダーク / AMOLED） | 動作（Android 12+ は Material You） |
| モデルパックのダウンロード | 動作（URL未設定。再開・SHA-256・ZIP展開対応） |
| 端末TTSフォールバック | 動作 |
| **Irodori モデルによる推論** | **未実装（スタブ）** |

> **重要:** このビルドの音声は Irodori モデルの声ではありません。
> 端末の「テキスト読み上げ」の声を WAV に書き出しています。生成結果と履歴には「スタブ」と表示されます。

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
- 推論エンジン: 自動 / スタブ固定 / 端末TTS固定
- モデルパック: 配布元URL、SHA-256（任意）、進捗、キャンセル、削除、再確認
- 生成パラメータ（仮）: ステップ数、CFG text/voice/style/tag、長さ倍率、シード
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
- `./gradlew testDebugUnitTest`（タグパーサ）
- `./gradlew assembleDebug` と `assembleRelease`
- APK を Artifacts にアップロード

### ローカル
必要なもの: JDK 21、Android SDK（`platforms;android-37.1` / `build-tools;37.0.0`）、`local.properties` の `sdk.dir`。

```bash
./gradlew assembleDebug
# app/build/outputs/apk/debug/app-debug.apk
```

release ビルドは debug キーで署名されます。配布用に差し替える場合は
`app/build.gradle.kts` の `signingConfig` を自分の keystore に変更してください。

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

> 現状はスタブなので、タグ・キャプション・参照音声は音声に反映されません。
> 端末TTSはタグを除去して読み上げます。

### 保存先
WAV は `Music/IrodoriTTS/` に保存されます（MediaStore 経由）。
履歴の音声はアプリ内部（`files/out/`）、参照音声は `files/ref/` にあります。

---

## アーキテクチャ

```
app/src/main/java/dev/irodori/tts/
├── IrodoriApp.kt              Application + AppContainer
├── MainActivity.kt
├── core/
│   ├── AppContainer.kt        プロセス内シングルトン
│   ├── SettingsRepository.kt  SharedPreferences + StateFlow（生成パラメータ、エンジン、パックURL）
│   ├── ModelPackManager.kt    DL（Range再開 / SHA-256 / ZIP展開 / 進捗）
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
│   └── EngineProvider.kt      設定とパック状態からエンジンを選択
├── vm/                        Generation / History / Settings / Player の ViewModel
└── ui/
    ├── AppRoot.kt             タブ・ミニプレイヤー・Now Playing・Snackbar
    ├── screens/               生成 / 履歴 / 設定
    ├── components/            Glass部品・波形・ステッパー・タブバー・プレイヤー・スクロール連動
    ├── theme/                 ThemeMode・動的カラー・AMOLED・DesignTokens
    └── TagCatalog.kt          タグ定義
```

`AudioPlayer` はキューと再生位置を持つ `StateFlow<PlaybackState>` を公開し、
`PlayerViewModel` がミニプレイヤー / Now Playing の再生・シーク・前後移動・保存・削除を担当します。
履歴由来の再生は履歴IDをタグにしているため、Now Playing から削除すると該当履歴も消えます。
再生完了時は自動次送りをせず、同じ項目の再生ボタンで先頭から再生し直します。
履歴の削除時は再生キューからも該当項目を除去し、再生中の項目を消した場合は停止します。

### エンジンの差し替えポイント（ONNX 実装時）

1. `TtsEngine` を実装した `OnnxIrodoriEngine` を作る

```kotlin
class OnnxIrodoriEngine(context: Context, packRoot: File) : TtsEngine {
    override val id = "irodori-v5-onnx"
    override val label = "Irodori v5 (ONNX)"
    override val isStub = false

    override suspend fun isReady(): Boolean = /* manifest / セッション確認 */

    override suspend fun synthesize(
        request: SynthesisRequest,
        onProgress: (Float, String) -> Unit,
    ): SynthesisResult {
        // request.text / voiceCaption / styleCaption / referenceAudio / params
        // → 48 kHz mono WAV を files/out/ に書き出して返す
    }
}
```

2. `EngineProvider.resolveNow()` でパックが `Ready` のときに返す

```kotlin
EngineMode.AUTO -> if (packs.state.value is PackState.Ready) {
    OnnxIrodoriEngine(context, (packs.state.value as PackState.Ready).root)
} else system
```

3. 設定値は `AppSettings.toGenerationParams()` で `GenerationParams` に渡っています。
   ステップ数・CFG・長さ倍率・シードの追加は `TtsEngine.kt` と `SettingsRepository.kt` に集約。

`GenerationViewModel` は `Engines.resolve()` を呼ぶだけなので、画面側の変更は不要です。

### モデルパック（提案フォーマット）

設定タブで zip の URL を指定すると、`files/packs/content/` に展開され、
`ready.json` が書かれた時点で「準備完了」になります（SHA-256 は任意）。

```
manifest.json                 # version, sample_rate, files + sha256
tokenizer.bin / tokenizer.json # Unigram（BOS "<s>" を手動付与）
text_encoder.onnx             # int8 想定
caption_backbone.onnx         # int8 + voice_head.onnx / style_head.onnx (fp32)
duration_body.onnx            # fp32 + duration_heads.onnx
dit.onnx                      # int8 想定
decoder.onnx                  # fp32（conv は量子化しない）
speaker_encoder.onnx          # 任意（参照音声の話者埋め込み）
dacvae_encode.onnx            # 任意（参照音声の latent 化）
```

v5 の仕様メモ: latent 25 fps、出力 48 kHz、hop 1920、最大 1500 フレーム（60秒）、
テキスト語彙 102400 + 14 スコープタグ、CFG 既定 text/voice 3.0・style/speaker/tag 5.0。
v5 フルは 40 ステップ + CFG が現実的でないため、端末では **v5-Small-MF（4ステップ / CFGなし）** を
第一目標にしています（UI の既定ステップは 12。MF パックに合わせて 4 に変更可能）。

`ModelPackManager` は単一ファイルのパック（`.onnx` 1個など）も扱えます。
URL の既定値は空です。`core/ModelPackManager.kt` の `ModelPackDefaults.DEFAULT_URL` を
書き換えるか、設定画面で入力してください。

---

## 既知の制限

- **推論は未実装**。音声は端末TTS。Irodori の声・スタイル・参照音声は反映されません。
- 参照音声はまだエンジンに渡していません（`SynthesisRequest.referenceAudio` に載せてあります）。
- Voice Caption と参照音声の同時指定は v5 の仕様上できません（UI は両方入力を許しますが、
  実装時にどちらを優先するか決める必要があります）。
- 生成中にアプリを離れると停止することがあります（フォアグラウンドサービス未実装）。
- モデルパックのダウンロードも画面を離れると止まる場合があります。
- HTTP（非HTTPS）のURLは Android の既定で拒否されます。HTTPS を使ってください。
- 履歴は100件で古いものから消えます。音声ファイルは履歴削除時に消えます。
- release APK は debug キー署名です。ストア配布には使わないでください。
- 32bit ABI は同梱していません。
- 端末に日本語のTTS音声データが無い場合、生成はエラーになります（端末設定 › テキスト読み上げ）。
- ガラスのブラーは API 31 未満ではスクリム表示になります（Haze の仕様）。
- Now Playing の背景色は履歴IDから決まる疑似カラーで、実際の波形解析ではありません。
- ミニプレイヤー / Now Playing はフォアグラウンドサービスではないため、プロセス終了で止まります。
- Material Icons Extended を同梱するため APK サイズが大きめです。

---

## 倫理・ライセンス

- アプリコード: MIT（`LICENSE`）
- モデル: [Aratako/Irodori-TTS-v5-Small](https://huggingface.co/Aratako/Irodori-TTS-v5-Small)（MIT）
- コーデック: `Aratako/Semantic-DACVAE-Japanese-32dim`

声の複製（ボイスクローン）は、**本人の明確な同意がある音声のみ**に使用してください。
生成した音声を公開する場合は、合成音声であることを明示してください。
なりすまし、詐欺、誹謗中傷、本人の意図に反する利用は禁止です。
