# Super Performance — 2026-12-27

実装 e959251。FCNT M08 / MT6897 / arm64 / SDK 36以上。非対象は標準命令セット・追加処理なし。アプリID共通。モデル管理で公式 Irodori v5 PDD 4step を選択し、設定→音声生成で標準 F32（既定）/ 標準 + Q8 / w768 F32 / w768 + Q8 を選ぶ。次回合成でロードし直す。標準へ戻すときは元のモデルも選択する。試聴設定は履歴とは独立。既存GGUFの書き換えなし。w768非搭載ならロードエラー。モデルのQ8表記とDecoderの追加Q8は別。

## 監査

|判定|対象と根拠|
|---|---|
|移植済み|speech.cpp 2ed21e9 はlayout 4。Superのビルドディレクトリだけに上流 d3eba60 のlayout 6、PDD固定ステップ、複数Decoder対応を移植。研究layout 5のpdd4とは非互換。exp044の公式GGUF 1,759,757,216 bytes、SHAはModelPackManagerに固定。|
|移植済み|exp028/030のoverlapをNEON化。F32の転置畳み込み後の切出し、連結、加算を出力行単位の1処理に集約。中間コピーとグラフ同期点を削減。exp044のQ8_0変換は選択したDecoderの連続F32、入力幅32の倍数だけ。モデル解放時にバッファも解放。|
|条件付き|w768は48k/1920/32、幅768、rates 12,10,8,2を検査。Q8は試聴用。exp044で対w768 F32のSNRはC 34.979、D 34.066 dB。今回のQ8はupにも通常のggml行列積を使い、Dの専用パックとは異なる。|
|移植可能|exp030の追加の融合・タイル分割。完全なcodec28の研究版は複数長でbit一致。本版での再現は未確認。|
|互換性未確認|STRIP/PHASE/UP_Q8専用GEMM、再パック、ページ予熱、A715固定配置。追加RSS、ISA、復元、複合負荷を要検証。通常4tはexp044の条件と既存設定が一致。自動計測と明示指定は維持し、配置はOS任せ。4t最速とは断定しない。|
|不採用|exp031 Snake近似は60dB基準未達。LLM/画像専用の待機・分割設定の流用、サーマル制御変更なし。|

## 比較・安全性

研究の短文4t Codec 2.99→0.60秒は別バイナリの参考値。今回のStandard / Performance / Superは各0回。速度・音質判定保留。実モデルは承認後にenginの監視手順で実施。開始時CPU/SKIN/BATTERY各40℃未満、live HAL status 0、メモリ予算確認。監視欠測・異常時停止。

3版共通の旧GGUF、同一seed・参照・speech17/53で順序ABC/CBAを反転して各3組。Superの4択は同一PDDで別比較。プロセス再起動ごとにロード、初回、温間生成、RTF、sampling（DiT含む）、Codec（Decoder含む）、VmHWM（プロセス累積）、WAV/PCM一致・聴感、途中取消・再ロード・解放後RSSを保存。独立Decoderタイマーは未実装。失敗も含む全件・中央値・範囲、温度・背景負荷・電源・画面・計測区間の配置トレースを突合。順位逆転なら既定変更保留。affinity変更なし。複合適用・連続生成は未検証。

## 検証

修正版 d56db2e [Actions 52040382784](https://github.com/shiokunn/tts/actions/runs/52040382784) 成功。3版の単体テスト・Release、native検査通過。`~/irodori-apks/d56db2e/` に保存。apksigner verify成功、全版が更新前と同一証明書。APK SHA-256:

- Standard `f0a391aecb31a139497228cef803ef5df62bdc1ac3b4138cf0d3adc87d6cfdc0`
- Performance `f032dfbff8f2f38768398317af06a75562f9dcbc54b2afef2443c9086116b8b1`
- Super Performance `14be4c4b499e927f274eb149602525ca7bd2f14d52be86c825f02ef701a47c59`

M08へSuperをadb install -r、端末base.apkも同一SHA。1.2.0 (35)、firstInstallTimeは更新前後とも2026-12-25 21:50:02。MainActivity cold 431ms、プロセス生存確認。モデルと履歴の個別照合・実音評価は未実施。

3版Debug Kotlin成功。実機でoverlap単体のstride 2/8/10/12、6チャネル幅、3フレーム長、1/4/8分割の216件を直接加算参照と比較して全件bit一致。初回CIは単体テスト通過後、SuperのCMakeでmeasure欠落。参照ディレクトリを追加。

変更C++のclang++ -fsyntax-only、patch --dry-run --fuzz=0 成功。patch本体以外のgit diff --check成功（統一diffの空行に文脈スペースあり）。[Actions 52038421320](https://github.com/shiokunn/tts/actions/runs/52038421320)。
