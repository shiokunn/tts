# AGENTS.md

Irodori TTS for Android（単一モジュール `:app`、Jetpack Compose + Material3、日本語UI）。
オフラインGGUF TTSアプリ。詳細は `README.md`、履歴・環境引き継ぎは `.opencode/DEV_PROGRESS.md`（日付付き。主張は現行コードで検証してから信じる）。

## ビルド・検証（最重要の落とし穴）

- 開発ホストは Termux/aarch64。同梱 aapt2・NDK・CMake は x86_64 のため、**ローカルで APK 組立てと Gradle ユニットテストは失敗する**（`processDebugResources` 等）。これはコードのバグではない。**GitHub Actions が正**（`.github/workflows/build-apk.yml`）。
- ローカルで可能な検証: `./gradlew :app:compileStandardDebugKotlin :app:compilePerformanceDebugKotlin` 系の Kotlin コンパイルのみ。純JVMテストは kotlinc + JUnitCore（jarは `~/.gradle` キャッシュ）で手動実行できる場合がある（`.opencode/DEV_PROGRESS.md` 参照）。
- CI のコマンド（JDK 21、SDK `platforms;android-37.1` / `build-tools;37.0.0`、NDK `27.2.12479018`、CMake `3.22.1` 固定、`submodules: recursive`）:

  ```bash
  git submodule update --init --recursive
  ./gradlew testStandardDebugUnitTest --stacktrace
  ./gradlew assembleStandardDebug --stacktrace
  ./gradlew assembleStandardRelease assemblePerformanceRelease --stacktrace
  ```

- 単一テスト: 上記 `testStandardDebugUnitTest` に `--tests "dev.irodori.tts.core.TagParserTest"` 等を付ける。テストは JVM 単体のみ（`TagParserTest` / `SpeechCppAudioTest` / `TextSegmenterTest`）、instrumented テストはない。lint は CI にも含まれないので、存在を前提にしない。
- CI は全APKに `lib/arm64-v8a/libirodori_speech.so` / `libirodori_zonos.so` / `libirodori_llm.so` があることを検証する。ネイティブ変更時はここが落ちていないか見る。
- AGP 9.3.1 の組み込みKotlinを使うため、`kotlin-android` プラグインは適用しない（ルート `build.gradle.kts` のコメント参照）。Gradle 9.6.0。

## ネイティブ（3ライブラリ分離が肝）

- `app/src/main/cpp/` に単一CMakeプロジェクト。ggml のターゲット競合を避けるため ExternalProject で隔離し、`.so` は `libirodori_speech.so`（speech.cpp）/ `libirodori_zonos.so`（CrispASR）/ `libirodori_llm.so`（llama.cpp）の3つ。JNI は `jni/{speech,zonos,llm}_jni.cpp`。
- **CPUのみ**。`GGML_NATIVE/VULKAN/CUDA/METAL/OPENMP` は全て OFF、`ANDROID_STL=c++_static`、16KBページ対応。安易にアーキテクチャやSTLを変えない。
- サブモジュールは固定ピン（`speech.cpp 2ed21e9` / `CrispASR ce620b0` / `llama.cpp b1b770d`、入れ子 ggml 含む）。気軽に上げない。サブモジュール内コードを編集対象にしない（各々に上流の `AGENTS.md` があるが、本リポジトリの作業では従わない）。
- フレーバー（同一 applicationId、切替は上書きインストールでモデル・履歴保持）:
  - `standard`: ARMv8-A ベースライン（既定、広い互換性）
  - `performance`: `armv9-a+dotprod+i8mm+sve2`（FEAT_DotProd/I8MM/SVE 必須。非対応CPUでは動作しない）

## 生成・アーキテクチャの非自明な点

- 生成所有者は `GenerationController`（プロセス所有）。ViewModel は状態を観測・ミラーするだけで、`onCleared` でキャンセルしない。生成継続は `GenerationService` のフォアグラウンドサービス経由。
- FGS はフレームワーク `Service.startForeground(id, notification, type)` を直接呼ぶこと。`ServiceCompat` は API 35 の `mediaProcessing` ビットをマスクして落とし `InvalidForegroundServiceTypeException` になった前歴あり（`.opencode/DEV_PROGRESS.md` Phase 17）。
- エンジン能力差（実装時に前提を間違えやすい）:
  - speech.cpp（Irodori/Qwen）: 長文は `TextSegmenter` が文単位分割（speech.cpp の60秒/リクエスト上限回避、同一シード、スコープタグ保護）。Qwen3-TTS 0.6B は **参照音声指定で生成失敗**、話者は先頭1人のみ、seed以外パラメータ無効。
  - ZONOS3-Mini（CrispASR）: テキスト＋シードのみ、全文一括。参照音声・キャプション・タグは未使用/未解釈。
  - 端末TTS はフォールバック。AUTO選択は `EngineProvider`（ZONOSペアあり→CrispASR、GGUFあり→speech.cpp）。
- モデルはAPK同梱しない。音声合成モデルは複数保持でき、アクティブ選択は `ready.json` の `active`（入れ替えは再DLなし）。文章作成LLMは別スロット `files/llm/`。ダウンロード/インポートはサイズ＋SHA-256検証付きなので、`ModelPackDefaults` のモデル定義を変更する際は検証値と整合させる。
- UI変更時は `ICONS.md` を守る（Material Icons Rounded のみに統一、混在させない）。

## 署名・リリース

- CI は GitHub Secrets の固定キーで署名（`ANDROID_KEYSTORE_FILE` 等の環境変数がある場合のみ）。未設定時（ローカル/fork）は debug キーにフォールバックし、更新時アンインストールが必要になる。**鍵・パスワード・Secrets の中身を取得・出力・コミットしない。**
- `v*` タグの push で GitHub Release にAPKが添付される。バージョンは `app/build.gradle.kts` の `versionCode`/`versionName`。リリース前に `fastlane/metadata/` と `fdroid/dev.irodori.tts.yml` の追従要否を確認。

## Codex CLI連携・運用ルール

OpenCode を主開発エージェント、Codex を独立した技術顧問・監査エージェントとして運用する。最終的な実装責任と完了判定は OpenCode が担う。Codex の提案は技術的判断を補助するものであり、絶対的な正解として扱わない。

### Codex の役割

- 技術調査・実現可能性評価、アーキテクチャと設計方針の評価、ソースコードの静的監査
- 不具合の根本原因分析、パフォーマンス最適化の提案、セキュリティおよび品質上の問題の指摘
- OpenCode の仮説・判断・実装に対する反証、代替技術や改善手法の提案、実装後の独立レビュー

### 運用原則

- Codex は**原則として読み取り専用**。ファイル変更、コミット、Push、リリース公開は行わない。参考コードや修正案は回答として提示するに留める。
- 実装および検証は OpenCode が担当する。GitHub への Push は OpenCode が統括し、編集競合を防ぐ（必要に応じて worktree/ブランチ分離）。リリース公開にはユーザー本人の承認を必要とする。
- OpenCode は Codex の回答を無条件に採用せず、根拠と実現可能性を検証する。Codex の完了報告のみを根拠に完了と判断しない。
- 技術的な不確実性が高い場合や重大な設計判断を行う場合は積極的に Codex へ相談する。単純な作業については不必要な相談を行わない。
- 調査・分析・提案の範囲を過度に限定しない。作業範囲は対象リポジトリ内を原則とし、開発・調査・設計・実装の裁量は過度に制限しない。

### 実行制御

- 同時起動数は最大1プロセス、1タスクの連続呼び出しは原則5回まで、1回のタイムアウトは30〜60分。
- 利用上限に達した場合は呼び出しを停止する。利用制限の回避および無限リトライを禁止。
- エージェント間の再帰的な呼び出しを禁止。タイムアウト時は子プロセスの残存も確認する。

### 権限・認証

- 認証情報、APIキー、秘密鍵の取得・転送・公開を禁止。Codex の認証には公式CLIの認証機構を使用。
- 利用制限および安全機構・アクセス制限の迂回を禁止。

### 完了判定

- ビルド、テスト、変更差分の確認を実施し、OpenCode が実装結果を独立して検証する。
- 未検証事項や失敗した検証は明示する。実施していない検証を完了済みとして報告しない。
