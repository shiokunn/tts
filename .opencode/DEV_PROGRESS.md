# Development Progress

Updated: 2026-12-09

## Todo
- [ ] APK on-device verification: install/launch the CI APK, import the GGUF through the UI, generate, cancel, unload, background, rotation, RAM/heat, and AudioFocus
  - Status: blocked (no connected Android device/emulator; native inference was verified outside the APK)
  - Implementation: Phase 11 native engine and model manager complete
  - Verification: APK + UI path not run
- [ ] On-device verification: TalkBack, Japanese IME composition, Android 16 predictive back, small screens/large text, scroll hysteresis, AudioFocus handoff
  - Status: blocked (no connected Android device/emulator)
  - Implementation: —
  - Verification: impossible in this environment
- [ ] Optional: real amplitude extraction/cache (64 bars) from generated WAV for history and Now Playing
  - Status: not started (seed-based waveforms remain)
  - Implementation: —
  - Verification: not run (optional)
- [ ] Optional: circular seek ring for Now Playing
  - Status: not started (wave seek bar used instead; avoids 0/360° edge handling)
  - Implementation: —
  - Verification: not run (optional)

## Completed
- [x] Phase 1: playback correctness
  - Implementation: removed completion auto-advance, completion keeps item and stops ticker, replay from 0, AudioFocus request/duck/transient-loss handling (including prepare-time focus loss), OnErrorListener preserves item and reports failure, queue removal on history delete, 500 ms position ticker.
  - Verification: `:app:compileDebugKotlin` passed. Runtime/AudioFocus behavior not verified on device.
- [x] Phase 2: Generate screen header/engine/button
  - Implementation: removed large heading, kept settings action, engine name/detail wrap without ellipsis, disabled-button scrim + label + 180 ms color animation.
  - Verification: `:app:compileDebugKotlin` passed.
- [x] Phase 3: tag model
  - Implementation: `TagParser` (bracket + scoped + removal + global-tag serialization), independent global chips, inline linked chips below the editor, IME-composition guard, globalTags persisted in history, generation parameters persisted/restored, tag help updated.
  - Verification: 7 TagParser unit tests passed via kotlinc + JUnitCore; `:app:compileDebugKotlin` passed. Gradle unit-test task is blocked locally by x86_64 aapt2; CI runs it.
- [x] Phase 4: History
  - Implementation: row tap plays, per-row ⋮ opens ModalBottomSheet (play / restore parameters / save WAV / delete), delete confirmation, swipe actions removed, empty-state wording/CTA updated.
  - Verification: `:app:compileDebugKotlin` passed. Modal sheet/gesture runtime not verified.
- [x] Phase 5: Now Playing / Mini player
  - Implementation: bottom bar hidden while Now Playing is shown, touch-blocking scrim, top close/save/more actions, destructive delete in menu with confirmation, single play control, adaptive disc + scrollable lower content, TalkBack progress/seek semantics on WaveSeekBar.
  - Verification: `:app:compileDebugKotlin` passed. TalkBack/small-screen behavior not verified.
- [x] Phase 6: bottom UI scroll + IME
  - Implementation: `BottomBarScrollEffect` with 24 dp threshold/hysteresis on Generate/History/Settings; nav hides on downward scroll, mini player stays operable; nav restored on tab change, keyboard close, Now Playing close; bottom UI hidden while IME/Now Playing.
  - Verification: `:app:compileDebugKotlin` passed. Per-frame/jank not measured.
- [x] Phase 7: animation/performance gating
  - Implementation: MiniWaveBadge/CircularWaveform/WaveSeekBar/DancingBars stop infinite transitions while paused and when system animations are disabled; position ticker 500 ms with second-resolution labels; existing per-row progress collection remains limited to the current item.
  - Verification: `:app:compileDebugKotlin` passed; CI run 48270412956 passed unit tests and both APK builds. Frame timing not measured on device.
- [x] Phase 8: release/branding/tests
  - Implementation: version 0.2.0 (code 2), Settings version pill, README v0.2 updates, CI unit-test step, TagParser tests.
  - Verification: `:app:compileDebugKotlin` passed; 7 tests passed manually; CI run 48270412956 passed unit tests, debug APK, and release APK.
- [x] Phase 9: v0.2.1 bottom UI / insets / Now Playing / tag audit
  - Implementation: replaced the Generate action bar's fixed 156/176 dp reserve with its measured height plus a 20 dp gap; passed IME visibility from AppRoot so consumed insets cannot disable the keyboard branch; kept the system navigation-bar inset as a floor whenever the bottom bar is hidden; added stable occurrence keys and numbered TalkBack descriptions for duplicate inline tags; revalidated inline removals against current text to reject stale duplicate-tag ranges; made the Now Playing gradient sit on an opaque base and removed the obscured tab UI from TalkBack semantics.
  - Verification: `:app:compileDebugKotlin` passed. Expanded TagParserTest to 12 tests; all passed manually via kotlinc + JUnitCore. Local Gradle unit-test/APK tasks remain blocked by x86_64 aapt2 on the aarch64 host; CI run 48279431050 passed all unit tests plus debug/release APK builds.
  - Tag audit: duplicate bracket tags and repeated/nested same-name scoped tags remove only the selected occurrence; scoped removal deletes only `<name>` / `</name>`; bracket and scoped tags coexist; unclosed, stray, crossing, and empty syntax is ignored without rewriting text; IME composition guard still blocks tag insertion/removal.
  - Reference-audio UI audit: file picker, recording, recording complete (selected clip), 120 s limit copy, and selected-clip preview/clear are present; ONNX wiring remains out of scope.
- [x] Phase 10: v0.2.2 generate action bar scroll behavior
  - Implementation: the fixed Generate settings summary + generate button now slides/fades out after a downward scroll using the existing 24 dp hysteresis, stays visible during IME/generation, and reappears on upward scroll or when the form reaches its end. The action bar height remains reserved in the scroll content so showing/hiding it does not resize the form.
  - Verification: `:app:compileDebugKotlin` passed; CI run 48282884024 passed all unit tests plus debug/release APK builds. Runtime scroll/animation behavior remains unverified without a device.

## Completed (speech.cpp)
- [x] Phase 11: v0.3.0 CPU speech.cpp engine
  - Implementation: added the pinned `speech.cpp` / `ggml` submodules; CPU-only CMake target `irodori_speech`; JNI model load/synthesize/progress/audio/cancel/unload with thread-local errors and no C++ exception across JNI; Kotlin `SpeechCppIrodoriEngine`, `SpeechCppNative`, `AudioPcm` (WAV/MediaCodec reference decode + 16-bit WAV); `EngineMode.SPEECH_CPP` and AUTO selection; GGUF model manager (1.66 GB, Range resume, size/SHA-256, free-space check, single-file install); cancellation routed from the ViewModel; NDK/CMake/ABI Gradle config; CI submodules, pinned NDK/CMake, caches, `lib/arm64-v8a/libirodori_speech.so` check, failure logs; README/Settings license and source disclosure.
  - Verification: `:app:compileDebugKotlin` passed. Native library built and linked for aarch64 on the Termux host (Termux Clang); JNI `nativeVersion()` returned 0.15.0 and invalid-path load returned `SPEECH_ERROR_IO` with a useful message. The official GGUF (SHA-256 `b7e32a22…c6cda7`) loaded and synthesized: no-reference/no-caption 3.32 s in 28.6 s (4 steps/4 threads), Voice Caption succeeded (3.08 s audio), reference WAV through `speech_voice_add` succeeded (3.20 s audio), and `nativeCancel` returned `cancelled` after 1.36 s. WAV peak/RMS confirmed non-silent. Manual JVM tests: 14/14 passed (12 TagParser + 2 WAV/GGUF). CI run 48292400580 passed unit tests, debug/release APKs, and APK `.so` verification; CI run 48294534623 passed with the 16 KB page-size alignment (`-Wl,-z,max-page-size=16384`, LOAD segments `0x4000`); CI run 48300725540 passed the GGUF unload-on-pack-change fix. The release APK contains `lib/arm64-v8a/libirodori_speech.so` (5,239,952 bytes) as an AArch64 Android 29 ELF with static STL, only liblog/libm/libdl/libc dependencies, and all 9 JNI entry points. On-device UI is not verified.
  - Fixes found by real inference: `cfg_scale_speaker` must be omitted without a reference; it is now replaced by `cfg_scale_voice_caption` when a caption is present.

- [x] Phase 12: v0.3.1 model import + box spacing
  - Implementation: replaced the in-app URL download with file import (SAF picker -> copy with simultaneous SHA-256, GGUF magic check, published-quantization size/SHA-256 verification for F16/Q8_0/Q6_K/Q5_K/Q4_K, free-space check, `PackState.Importing` progress, cancel keeps an installed model). Harmonized box margins: `GlassCard` default padding 20dp/18dp, removed cramped per-card overrides (engine card, stepper, history cards), action bar 16dp/14dp, mini player 16dp/12dp, caption/reference panes 20dp/18dp, history list gap 14dp to match other screens.
  - Verification: `:app:compileDebugKotlin` passed. Import runtime path (SAF -> copy -> verify -> ready -> generate) is not yet verified on a device.

- [x] Phase 13: v0.3.2 style/voice panel height
  - Implementation: raised the Generate pager max height from 280dp to 520dp so the Style/Voice caption panels (description + 3-line field + all example chips) are fully visible without scrolling inside the box at standard font sizes; the panels' internal scroll remains only as a large-font fallback.
  - Verification: `:app:compileDebugKotlin` passed. On-device layout at normal/large font scales is not yet verified.

- [x] Phase 14: v0.4.0 background generation (foreground service)
  - Implementation: moved generation ownership from `GenerationViewModel` into a process-wide `GenerationController` (VM only mirrors state and reports each terminal event once; `onCleared` no longer cancels). Added `GenerationService` FGS (`mediaProcessing` on API 35+, `dataSync` fallback below) with ongoing progress notification + cancel action, completion/failure notification only when the app is backgrounded, `onTimeout` cancel/stop, and persisted one-time `POST_NOTIFICATIONS` prompt at the first generation tap. Manifest: FGS permissions + service declaration.
  - Verification: `:app:compileDebugKotlin` passed. Background completion, notification behavior, and the API 34 dual-type declaration are not yet verified on a device.

- [x] Phase 15: v0.4.1 caption-panel height + tap-to-reveal bottom tabs
  - Implementation: caption pager panels now wrap their content height (`fillMaxWidth` + internal scroll fallback) instead of filling the 520dp cap, so the tab card no longer shows a large empty area below the example chips. Added a non-consuming tap detector at the AppRoot level: while the bottom tabs are hidden by scrolling, a quick tap in the lower 30% of the screen reveals them and floats a guide snackbar ("下のタブを表示しました。下部をタップすると再表示できます"). Real scrolls exceed touch slop and do not trigger it; buttons underneath still work.
  - Verification: `:app:compileDebugKotlin` passed. On-device panel height and tap reveal are not yet verified.

- [x] Phase 16: v0.4.2 remove the tap-to-reveal guide message
  - Implementation: tapping the lower screen while the bottom tabs are hidden now only reveals the tabs. The guide snackbar was removed because it overlapped the fixed generate button and forced a second tap.
  - Verification: `:app:compileDebugKotlin` passed. On-device tap feel is not verified.

- [x] Phase 17: v0.4.3 hotfix for generation crash (InvalidForegroundServiceTypeException)
  - Root cause (device logcat, Android 16 / API 36): `ServiceCompat.startForeground` on API 34+ masks the foreground-service type with `0x40000FFF`, stripping the API 35 `mediaProcessing` bit (8192) to `none`; with targetSdk 36 the system then throws `InvalidForegroundServiceTypeException` inside `GenerationService.onStartCommand`, crashing the process on every generation tap. Fixed by calling framework `Service.startForeground(id, notification, type)` directly (minSdk 29) with a dataSync retry and a catch-all that stops the service instead of crashing; generation continues in the controller regardless.
  - Verification: crash reproduced from device logcat (repeated FATAL EXCEPTION at GenerationService.kt:54). Fix compiled; device re-test after install pending.

- [x] Phase 18: stable CI signing key via GitHub Secrets
  - Implementation: generated a dedicated release keystore (alias `irodori`, RSA-2048, 10000 days; certificate SHA-256 `1A:AD:66:BA:…:28:D7`) and registered GitHub Secrets `RELEASE_KEYSTORE_BASE64` / `KEYSTORE_PASSWORD` / `KEY_ALIAS`. CI decodes the keystore and exports `ANDROID_KEYSTORE_FILE`; `app/build.gradle.kts` signs both variants with it when present and falls back to the default debug key locally/forks. Keystore + password also saved on this device at `~/.config/irodori/` (password file mode 600; back it up somewhere durable -- losing both means future CI updates need an uninstall again).
  - Verification: CI run 48478883360 succeeded (keystore-prepare step ran); `apksigner` shows the release APK certificate SHA-256 `1aad66ba3534a8883ff7ddc6af5d47de7bab289b569876a36794f160a67228d7`, exactly the generated keystore fingerprint (the previous ephemeral-CI-key APK was `662dd41c…a7581cb2b2a65ba8d1ac6c25`). Reinstalled the stable-signed 0.4.3 on the device (one-time uninstall due to the signature change) and confirmed launch with no crashes. Local `signingReport` also confirms both variants fall back to the default debug key when the env vars are absent.

- [x] Phase 19: v0.4.4 expand the tag catalog from upstream examples
  - Implementation: compared `TagCatalog` against Aratako/Irodori-TTS `docs/tag_examples.md` and added the missing, frequently used tags (total tappable tags now 25): quick tags 息継ぎ `[soft inhalation]`, ため息 `[soft breathy sigh]`, 涙声 `[tearful, trembling]`, plus NSFW-weighted [wet kissing sound], [wet mouth sound], [breathy moan], [soft breathy moan], [high-pitched breathy moan] (inline-only sounds) and からかい `[teasing, breathy]`, 懇願 `[breathy, pleading]` (delivery); scoped tag 対比 `<stress>` (the generic parser already supported it). Free-tag suggestions gained four matching entries.
  - Verification: `:app:compileDebugKotlin` passed; device verification limited to install + launch per request (no generation test).

- [x] Phase 20: v0.5.0 generate-screen whitespace + info pages + Soft Liquid Glass polish
  - Implementation: removed the engine info card from the generate screen top (empty whitespace area now leads into the TEXT card); replaced the single settings icon with two independent 44dp glass icon buttons (release notes / supported models); added full-screen `ReleaseNotesScreen` (v0.3.0-v0.5.0 changelog, offline data) and `SupportedModelsScreen` (KNOWN_GGUFS rendered from ModelPackDefaults, import guidance, fallback note); restyled the three voice-setting tabs as segmented pills under a 音声設定 label (pager swipe preserved); softened glass highlights/shadows in Glass.kt and made GlassIconButton size caller-selectable. Existing behaviors kept: action-bar scroll hide, bottom nav, tags, TEXT input, themes.
  - Verification: `:app:compileDebugKotlin` passed. On-device layout check after install.

- [x] Phase 21: v0.5.1 info-screen wording cleanup
  - Implementation: removed the explicit NSFW mention from the in-app release notes (v0.4.4 entry); supported-models list now only presents verified, actually-published Irodori-TTS v5 GGUF quantizations that speech.cpp supports, and Hugging Face account handles were removed from in-app attribution lines (Settings about section + supported-models source line). The planned v5-Small-MF mention was dropped from the Settings about text (not an existing model). Tag chips added in v0.4.4 are unchanged.
  - Verification: `:app:compileDebugKotlin` passed; device screens checked after install.

- [x] Phase 22: v0.6.0 direct model download from the supported-models screen
  - Implementation: curated smartphone-sized, speech.cpp-supported GGUFs (verified to synthesize with this app's engine options on the host: Irodori v5-Small quants, Irodori 866M MF v4.1 Q8_0/Q4_K, Qwen3-TTS 0.6B CustomVoice Q8_0/Q4_K; Drama-3/Haru excluded as far too large) into `ModelPackDefaults.DOWNLOADABLE_MODELS` with published size/SHA-256. Each card on the supported-models screen now downloads directly (Range resume, size/SHA verification, free-space check, progress + cancel, installed state + delete); file import in Settings remains available. JNI robustness for cross-family use: sampling/CFG options a family does not take are now ignored (family defaults apply), and models with named speakers only (no "none" voice, e.g. Qwen3-TTS) fall back to their first speaker.
  - Verification: host (Termux) synthesis succeeded for MF Q8_0 (48kHz) and Qwen3-TTS 0.6B Q8_0 (24kHz) through the same JNI options the app sends; `:app:compileDebugKotlin` passed. On-device download + generation check after install.

- [x] Phase 23: v0.6.1 supported-models screen per-model cards with quantization choice
  - Implementation: removed the intro box from the supported-models screen. Each speech.cpp model family is now one independent card with quantization chips (Q8_0/Q6_K/Q5_K/Q4_K etc., size shown per chip); the selected quantization drives size/note/download, the installed quantization is preselected, and a different choice offers replace-download. ModelPackDefaults data and download/verify/cancel/delete plumbing are unchanged.
  - Verification: `:app:compileDebugKotlin` passed; device layout checked after install. (The in-app direct download itself was already confirmed working by the user on v0.6.0.)

- [x] Phase 20: v0.7.0 settings redesign (accordion sections, dropdowns, about screen)
  - Implementation: rebuilt the settings screen around single-open accordion sections (icon + title + live summary + chevron in one card; initial section = モデル, order モデル→生成パラメータ→推論エンジン→外観 by usage frequency). 外観/推論エンジン became a shared `GlassDropdown` (full width, stable layout); engine options are gated on actual availability (`SpeechCppNative.available`) with unavailable speech.cpp shown disabled instead of silently rewritten. Model section keeps import/replace/delete in-settings (delete now requires confirmation naming the file); SHA-256/internal verification details no longer surface in the settings UI (plain-language progress/errors). Parameters section: Steps is now basic (synced slider + numeric input, existing 4-40 range/default preserved) while CFG/Duration/Seed moved under an initially-collapsed 詳細設定 sub-section with plain-language subtitles; reset moved inside the section. The about card became a separate full-screen アプリについて page (BuildConfig-sourced version, actual imported model state, engine label + real speech.cpp version, codec/license notes) reached from a bottom row. Top bar is now compact with whitespace (BuildConfig version pill). DesignTokens radii reduced slightly (card 24->20, button 16->14, dock 28->24), section gap 14->18, glass fill raised slightly for readability. Icon rules documented in ICONS.md (Material Rounded set retained; draw-icons custom-set generation evaluated and deferred app-wide).
  - Verification: `:app:compileDebugKotlin` passed. Device layout/interaction checks after install.

- [x] Phase 24: v0.7.1 proper Back behavior, shorter labels/text, about hides bottom bar
  - Implementation: Back now navigates instead of exiting everywhere (info pages close to their host screen, About closes to Settings, non-home tabs return to Generate; Generate itself exits as usual). Settings reports About open/closed to AppRoot (DisposableEffect, reset on dispose) so the bottom bar hides while About is shown. Shortened UI text across settings/info screens (model/engine explanations, fallback + license notes, ready path now shows the file name only) and shortened replace buttons to 「入れ替え」.
  - Verification: `:app:compileDebugKotlin` passed; device checks after install (About back, tab back, bottom-bar hiding).

- [x] Phase 25: v0.7.2 supported-models trim (no quant choice), stub removed from engine selection; Zonos investigated
  - Implementation: supported-models screen now lists only Irodori-TTS v5-Small (Q8_0) and Qwen3-TTS 0.6B CustomVoice (Q8_0), one fixed quantization per model with no selector (MF entries removed). Engine dropdown no longer offers スタブ (enum/internal fallback kept; a persisted STUB selection is displayed as-is and never silently rewritten). Zonos investigation: neither the pinned speech.cpp (2ed21e9) nor upstream main has a zonos family (SPEECH_ALL_FAMILIES is identical), and the published ZONOS3-Mini GGUFs (ggml-org) target other engines and split backbone/mmproj files, so it cannot be loaded by this app's engine today; it was therefore not listed. Making Zonos usable would require implementing a new speech.cpp family (separate large task).
  - Verification: `:app:compileDebugKotlin` passed; device checks after install.

- [x] Phase 26: v0.8.0 ZONOS3-Mini via CrispASR as a second native engine
  - Implementation: speech.cpp has no Zonos family (pinned and upstream main identical), so CrispASR (pinned v0.8.58, ce620b0) is vendored as a submodule and built via ExternalProject (its ggml fork would collide with speech.cpp's ggml targets in one CMake project); only the `zonos3_tts` backend is compiled into `libirodori_zonos.so`. New `ZonosNative`/`ZonosEngine` (backbone+codec pair from Zyphra's official GGUFs, whole-utterance synth, seed only; reference/captions unused for now, cancel observed between chunks). Engine routing: AUTO prefers the installed engine matching the pack contents (zonos pair -> CrispASR, speech GGUF -> speech.cpp), plus explicit ZONOS3-Mini mode in the dropdown (unavailable when the native lib fails to load). Supported-models download now handles the two-file Zonos model (staged download + per-file SHA-256/size verification + atomic install) through the same manager path as single-file models. Tradeoff: the direct backend API returns raw PCM (CrispASR session-level watermarking is not applied on this path).
  - Verification: host (Termux) zonos3_tts build + Japanese synth succeeded (44.1kHz, 3.6s, non-silent); `:app:compileDebugKotlin` passed. Device install/download/generate check after CI.

- [x] Phase 27: v0.8.1 specialty-only model cards; remove leftover fallback wording
  - Implementation: supported-models cards now show only the model's specialty (DownloadableModel.note renamed to specialty) plus a compact GGUF/size subtitle; file/license/engine detail rows removed. All remaining user-visible wording for the internal fallback engine was replaced with 端末TTS phrasing (result/history pills now derive from the engine label, provider status labels/details, progress stage lines and result notes); the engine enum and internal fallback behavior are unchanged.
  - Verification: `:app:compileDebugKotlin` passed; grep confirms no leftover wording in UI/engine sources. Device check after install.

- [x] Phase 28: v0.8.2 remove the fallback/source card from supported-models screen
  - Implementation: deleted the モデル未取り込み時 card (including the source line) from SupportedModelsScreen per request; model cards, download/install/delete behavior unchanged.
  - Verification: `:app:compileDebugKotlin` passed; device verification limited to install + launch per request.

- [x] Phase 29: v0.8.3 action-bar behavior while typing (IME)
  - Implementation: the fixed generate bar no longer jumps when the keyboard opens/closes (bottom padding now animates via animateDpAsState instead of switching instantly at IME start, staying in sync with the IME inset animation), and opening the keyboard no longer force-shows a scroll-hidden bar (visibility remains scroll-driven; generation still forces it visible). Includes Phase 28 (fallback/source card removal; its CI was superseded by this push).
  - Verification: `:app:compileDebugKotlin` passed; device check with IME open after install.

- [x] Phase 30: v0.8.4 pin the generate bar to the bottom
  - Implementation: the fixed generate action bar is now always visible at the bottom (scroll-driven hide/show and its BottomBarScrollEffect removed; the IME padding animation from Phase 29 is retained so it rides the keyboard smoothly). Bottom navigation keep its existing scroll behavior. Supersedes the visibility half of Phase 29.
  - Verification: `:app:compileDebugKotlin` passed; device check with IME open and after scrolling.

- [x] Phase 31: v0.8.5 text line-breaks and touch-target polish (while device was locked)
  - Implementation: multi-sentence UI texts now break per sentence (settings hints/errors, about codec/model lines, voice/reference panel guidance, engine status details, history delete dialog, tag dialog note, model specialty line); accordion/details/about header rows padded to ~48dp touch height; segmented voice tabs raised to 48dp; chips get a 40dp minimum height; About InfoRow values wrap to at most 2 lines, right-aligned with ellipsis instead of squeezing the label. No functional changes.
  - Verification: `:app:compileDebugKotlin` passed. Device was locked (user asleep), so visual verification is deferred to the next unlock; install only.

- [x] Phase 32: v0.8.6 tag strip above the keyboard while typing
  - Implementation: while the IME is visible, a horizontal tag strip (all global/inline/scoped tags with the same handlers and selected states as the in-form chips) appears directly above the fixed generate bar, so tags stay tappable without scrolling the form under the bar/keyboard. List bottom padding reserves strip height while the IME is open. Keyboard-closed layout is unchanged.
  - Verification: `:app:compileDebugKotlin` passed; device check with IME open after install.

- [x] Phase 33: v0.8.7 hide generate bar while the keyboard is open
  - Implementation: the fixed generate bar is no longer composed while the IME is visible (the tag strip above the keyboard remains); list bottom padding reserves strip height instead of bar height during IME. Supersedes the always-visible part of Phase 30; IME padding animation from Phase 29 retained.
  - Verification: `:app:compileDebugKotlin` passed; device check with IME open after install.

- [x] Phase 34: v1.0.0 first stable release + F-Droid submission preparation
  - Implementation: versionName 1.0.0 (versionCode 28); removed the unused ONNX Runtime dependency (no code references; ~36MB/ABI smaller APKs, cleaner F-Droid audit). Added fastlane upstream metadata (en-US short/full descriptions, 28.txt changelog, icon, screenshots) and a prepared fdroiddata metadata file at `fdroid/dev.irodori.tts.yml` (subdir app, gradle yes, recursive submodule init, tag-based autoupdate). GitHub Release is produced by the existing tag workflow.
  - Verification: `:app:compileDebugKotlin` passed. Official F-Droid inclusion still requires a GitLab merge request to fdroid/fdroiddata (their CI/review builds the app and signs it); local verification limited to the GitHub release build.

- [x] Phase 35: v1.0.1 theme-to-text screen (UI only)
  - Implementation: new `ThemeWriteScreen` overlay opened from a "テーマから文章を作る" button above the TEXT card: theme input, tone/length chip selectors, keywords and free-instruction fields, auto-tag toggles (global + inline scoped), mock generation with progress/cancel that fills a sample draft (host-validated JMingo Gemma-4-E2B outputs), estimated-tag chip with removal, regenerate, and "この文を使う" applying the draft text + chosen global tag into the generate screen (text field + global tags) and closing the overlay. On-device LLM (llama.cpp via a separate library, JMingo Japanese E2B Q8_0 chosen after host validation) is a later phase; UI is labeled as a prototype.
  - Host validation (pre-phase): JMingo/gemma-4-E2B-it-Japanese-GGUF Q8_0 (2.58GB) drafted clean Japanese at ~8 tok/s on device CPU, chose the correct global tag label, and inserted English scoped tags without altering the text; official unsloth Q4_K_M also clean at ~6.3 tok/s. Both GGUFs moved to /sdcard/Download. RAM judged from device: 12GB total.
  - Verification: `:app:compileDebugKotlin` passed; device screencap check of the new screen after install.

- [x] Phase 36: v1.0.2 connect on-device LLM to theme-to-draft (llama.cpp)
  - Implementation: llama.cpp pinned as submodule (b1b770d) and built via ExternalProject (llama + llama-common only, CPU-only ARMv8-A baseline) into `libirodori_llm.so`; JNI (`llm_jni.cpp`) loads the model, applies its chat template via common with thinking disabled, streams tokens to Kotlin, supports cancel. `ThemeTextEngine` runs draft -> global-tag label choice -> optional scoped-tag annotation with strip-and-compare validation. `LlmModelManager` owns a separate `files/llm/` slot for the fixed JMingo Gemma-4-E2B Japanese Q8_0 GGUF (2,584,629,376 bytes, SHA-256 verified) with resumable download and SAF import. ThemeWriteScreen wired to the engine (streaming draft, progress/cancel, model download/import/delete row); removed mock samples and fine-print helper texts per user request.
  - Verification: `:app:compileDebugKotlin` passed; CI native build + device E2E (model pushed to debug build, real draft/tag generation) after install.

- [x] Phase 37: v1.0.2 long-text auto-split for speech.cpp (60 s/request limit)
  - Implementation: new pure-Kotlin `TextSegmenter` splits the composed prompt at sentence boundaries (comma fallback, bracket tags never cut, scoped tags closed/reopened across segments, global prefix re-applied per segment; 140-char body budget). `SpeechCppIrodoriEngine` synthesizes segment-by-segment into one WAV with the same seed for every segment, buffering audio per segment so an out_of_range (-3) rejection halves the segment and retries without duplicating audio; 80 ms silence between segments. Fixes the user-reported failure: predicted 79.2 s (118.9 s at duration scale) exceeded speech.cpp's 60 s per-request cap. LLM JNI CI compile errors (missing <thread>, const token for llama_batch_get_one) fixed in the same commit.
  - Verification: `:app:compileDebugKotlin` + `TextSegmenterTest` unit tests; device check with a long text after install.

- [x] Phase 38: comprehensive audit (ZONOS scope, Qwen verification, README rewrite)
  - Findings: (1) ZONOS3-Mini via CrispASR is whole-utterance only (text+seed); public API exposes speaker embeddings (.npy load), condition buckets (loudness/fmax/speaking_rate), temperature/max_frames/CFG, and code-level generate/decode split, but the app wires none of them. Internal steering (steer.gguf loader, spans, release) is implemented in CrispASR but has no public API. Reference-WAV embedding extraction is NOT available: spk-encoder.gguf would be needed and zac-encoder.cpp is not vendored; only precomputed .embedding.npy loading exists. (2) Qwen3-TTS 0.6B verified on host through the app's own JNI path (Termux aarch64, speech.cpp host build): load OK, 24 kHz, non-silent Japanese synth (2.48 s, RMS 0.14), cancel OK. Reference voice fails fatally (unsupported) as audited. Speaker is fixed to the first sorted voice; instructions/temperature/top-k/top-p/code-predictor are never passed by the app; tags likely read aloud (unverified). Qwen 1.7B: static only, untested (no file downloaded). (3) Long-text speech E2E (616 chars, debug build, Irodori): segmented generation proceeded without out_of_range but did not finish within ~25 min (armv8-a baseline kernels; pre-existing CPU-speed constraint, unrelated to splitting). (4) README rewritten to match reality (engine capability matrix, model table with verified licenses/sizes, limits, architecture); removed stale claims (device-unverified, ONNX dependency, import-only models).
  - Verification: host Qwen synth/cancel/reference runs via existing jnitest driver; TextSegmenter unit tests; compileDebugKotlin; prior CI builds. Device: LLM generation + tag choice + tab hiding verified on debug build; long-text split completion NOT verified (timeout).

- [x] Phase 39: v1.0.3 Standard/Performance build flavors (ARM optimization)
  - Audit: all three vendored ggml trees (llama.cpp b1b770d, speech.cpp fork 2ed21e9, CrispASR b2c04a7) carry identical ARM kernel coverage incl. NEON dotprod, i8mm (MATMUL_INT8) and SVE (gated by __ARM_FEATURE_SVE) quant kernels; GGML_CPU_ARM_ARCH is passed verbatim to -march and features are auto-probed. Device (arrows Alpha / MT6897, 4xA510 cap221 + 4xA715 cap996-1024) exposes asimddp, i8mm, sve, sve2, bf16. Decision: Performance = single-arch compile-time armv9-a+dotprod+i8mm+sve2 for all engines (documented minimum FEAT_DotProd+FEAT_I8MM+FEAT_SVE); ALL_VARIANTS+BACKEND_DL deferred to Phase 2 (packaging/size cost). Same applicationId for both flavors (reinstall-switching preserves models/history).
  - Implementation: Gradle productFlavors standard/performance; CMake IRODORI_ARM_ARCH plumbing (default armv8-a) into speech.cpp GGML_CPU_ARM_ARCH and both ExternalProjects (CrispASR, llama.cpp); CI builds standardDebug + standardRelease + performanceRelease, verifies all three .so in every APK, uploads both release APKs in one artifact. Threads/OpenMP unchanged (auto threads, OpenMP OFF) pending on-device A/B data.
  - Verification: Kotlin compile both flavors; CI native build; on-device benchmark Standard vs Performance (same conditions): LLM short draft, Irodori short greeting, ZONOS short text.

- [x] Phase 40: v1.0.4 in-app benchmark debug screen (removable)
  - Implementation: `engine/BenchmarkRunner.kt` + `ui/screens/BenchmarkScreen.kt` measure in-process (no UI polling): LLM cold load + draft token rate/first-token, speech cold/warm synthesis wall time split at the loaded-progress point for the currently resolved engine, fixed seed/texts. Entry is one button in About ("計測（デバッグ）") hosted from SettingsScreen; deleting those files plus the entry/route restores prior behavior. Replaces flaky adb UI-timing benches for Standard/Performance comparison.
  - Verification: Kotlin compile both flavors; on-device Standard vs Performance release comparison on arrows Alpha (MT6897) with the in-app timer: Irodori 17 chars steps18 cold synth 71.6s/std vs 65.6s/perf, warm 66.8s vs 67.7s; LLM short draft genRate 2.0 tok/s both (std total 106.5s/204tok, perf 80.5s/154tok incl. tag stage); ZONOS 17 chars warm 6.6s/std vs 7.7s/perf, 53 chars warm 19.7s vs 22.2s. Objump confirms performance libs contain i8mm/dotprod/SVE instructions (standard: none). No clear benefit observed under sustained-load conditions; see audit report. Slot restored to Irodori and Standard APK left installed.

- [x] Phase 41: v1.1.0 retain multiple TTS models, switch active without re-download
  - Implementation: ModelPackManager keeps downloaded/imported GGUFs side by side in packs/content and persists the active selection in ready.json (`active` = file name or `__zonos__`); legacy markers infer active (pair-only => ZONOS, else latest speech file). PackState.Ready gains activeIsZonos/displayName. Download/import no longer wipe other models. Settings delete removes only the active model; supported-models cards delete per model and 入れ替え activates locally. EngineProvider AUTO follows the active selection and unloads speech.cpp/ZONOS when the active file (or ZONOS fingerprint) changes. Engine label now shows the actual file name.
  - Verification: Kotlin compile both flavors + CI success. On device (1.1.0/1.1.1): ZONOS downloaded under the new code retained the existing Irodori file (2.77 GB total in slot); card badge bug found and fixed in v1.1.1 (speech card showed 使用中 while ZONOS was active). Switch via 入れ替え is instant (no download/progress), badges follow the active selection, and a benchmark generation after switching ran on zonos3-mini-crispasr as expected. Note: that smoke run took far longer than earlier same-day ZONOS timings (cold synth 51.7s, warm 178.2s vs 7.2s/6.6s earlier) under sustained thermal load; correctness/routing confirmed, timing not comparable.

- [x] Phase 42: on-device measurement campaign for Codex handoff (thread sweep 4/6/8 + Standard vs Performance, release 1.1.1 @ d8592e4 with enhanced debug benchmark: repeats/stats, CPU time, draft-only rate, battery temp)
  - Setup: arrows Alpha (MT6897). Standard re-measured from scratch after cooldown (battery 30.9C) because of earlier Performance heat; Performance then measured from 29.9C. Order within each flavor: LLM auto->t4->t6, then TTS auto->t4->t6. Bench screen in About > 計測（デバッグ） (deletable feature; thread override hooks `benchLoadThreads` / llm `nativeLoad(path, threads)` were added for measurement, threads<=0/null = auto).
  - LLM draft (JMingo Gemma Q8_0, draftRate excludes tag-choice stage; single sample each, token counts vary per run due to sampling):
    - Standard: auto 2.1 tok/s (162 tok, cpuCores 6.6), t=4 8.5 tok/s (144 tok, 4.6), t=6 6.1 tok/s (149 tok, 5.9).
    - Performance: auto 3.0 tok/s (147 tok, 6.6), t=4 9.6 tok/s (143 tok, 4.5), t=6 8.4 tok/s (168 tok, 5.7).
  - Irodori-TTS v5 (speech.cpp), 17 chars, steps18, seed1, warm median of 3:
    - Standard (audio 5.00s): auto 78,065ms RTF 15.61 cpuCores 6.7; t=4 61,872ms RTF 12.37 cpuCores ~4.5; t=6 64,325ms RTF 12.86 cpuCores ~5.9.
    - Performance (audio 5.04s): auto 65,094ms RTF 12.92 cpuCores ~6.9; t=4 44,342ms RTF 8.80 cpuCores 3.9; t=6 NOT measured.
  - ZONOS3-Mini (CrispASR), warm median (17 chars: n=3; 53 chars: single warm):
    - Standard 17 (audio 3.07s): auto 7,628ms RTF 2.49 cpuCores 6.4; t=4 2,534ms RTF 0.83 cpuCores ~3.6; t=6 3,085ms RTF 1.01 cpuCores ~5.3.
    - Performance 17 (audio 3.47s): auto 5,235ms RTF 1.51 cpuCores ~6.8 (warm3 outlier 8,124ms); t=4 4,208ms RTF 1.21 cpuCores ~3.7; t=6 4,426ms RTF 1.28 cpuCores 5.4.
    - Standard 53 (audio 9.73s): auto cold 19,741ms / warm 19,684ms RTF ~2.0; t=4 cold 8,743ms / warm 7,384ms RTF 0.76 cpuCores 3.5; t=6 cold 10,761ms / warm 8,520ms RTF 0.88 cpuCores 5.3.
    - Performance 53 (audio 8.67s): auto cold 16,660ms / warm 11,215ms RTF 1.29 cpuCores 7.0; t=4 cold 12,230ms / warm 10,915ms RTF 1.26 cpuCores 3.7; t=6 cold 13,273ms / warm 11,111ms RTF 1.28 cpuCores 5.4.
  - Conclusions for the implementing agent (Codex): (1) 4 threads is fastest for ALL engines in BOTH flavors; auto (=8, availableProcessors/hardware_concurrency cap 8) is consistently worst, t=6 second. This is the dominant effect (LLM ~4x, ZONOS ~3x, Irodori ~1.25x vs auto) and likely reflects big.LITTLE scheduling/contention (cpuCores at t=4 stays ~4). (2) Performance (armv9+dotprod+i8mm+sve2) vs Standard at t=4: LLM +13% tok/s, Irodori RTF -29%, but ZONOS slower per audio-second (RTF 1.21 vs 0.83 on 17 chars; 53 chars warm RTF 1.26 vs 0.76); treat the ZONOS arch effect as unproven (single session per flavor, flavor order effects possible) rather than a regression claim. (3) Suggested implementation scope: default thread count 4 in all three engines (speech/zonos currently `availableProcessors().coerceIn(1,8)` at load; LLM JNI `pick_threads()` cap 8), keep the bench override hooks. Re-measurement after the change is optional.
  - Caveats: LLM rates are single samples with varying token counts; battery temperature readings from the sticky ACTION_BATTERY_CHANGED intent sometimes repeat start/end values (dumpsys spot checks: <=31C during ZONOS, rising to ~36C during Irodori sweeps in the earlier session); uiautomator dumps only contain visible nodes, so result collection needs a scroll sweep (driver left at /data/data/com.termux/files/usr/tmp/opencode/bench_auto.py, not in repo). Perf Irodori t=6 and repeated LLM samples remain unmeasured.

## Build/environment notes
- Local `:app:testDebugUnitTest` fails during `processDebugResources` because bundled aapt2 is x86_64 on an aarch64 host.
- Local `assembleDebug`/`assembleRelease` are unavailable for the same reason; GitHub Actions is authoritative.
- Local Android NDK/CMake executables are also x86_64. Native validation used Termux Clang/CMake with the same aarch64 source tree; Android packaging still needs CI.
- Added NDK `27.2.12479018`, CMake `3.22.1`; CI installs both.
- Previous CI run 48167003101 (v0.1.x) succeeded. v0.2.0 CI run 48270412956 succeeded (unit tests + debug/release APKs). v0.2.1 CI run 48279431050 succeeded (12 unit tests + debug/release APKs). v0.2.2 CI run 48282884024 succeeded. v0.3.0 CI runs 48292400580, 48294534623 (16 KB pages), and 48300725540 (GGUF unload fix) all succeeded.

## Environment handoff (2026-12-12, for next agent / Codex)

- Repo: `~/tts`, branch `main`, clean tree, VIEW: HEAD == origin/main (see git log). Submodules at pins: speech.cpp `2ed21e9` (ggml `2e03212`), CrispASR `ce620b0` (ggml `b2c04a7`, c2pa `e40329b`), llama.cpp `b1b770d90`. `local.properties` (gitignored) points sdk.dir to `/data/data/com.termux/files/home/android-sdk` (platforms android-37.1, build-tools 37.0.0, ndk 27.2.12479018 + stray 29.0.13113456, cmake 3.22.1). JDK 21 (OpenJDK 21.0.11), gh logged in as shiokunn, git user configured.
- Host platform: Termux aarch64 on arrows Alpha (MT6897 Dimensity 8350-Extreme, 4xA510 cap221 + 4xA715 cap996/1024, features incl. asimddp/i8mm/sve/sve2/bf16, 12GB RAM). Bundled aapt2/NDK/CMake binaries are x86_64 and cannot run here: `:app:compile*Kotlin` works, APK assembly and Gradle unit tests do not (use kotlinc+JUnitCore manually for pure-JVM tests, jars in ~/.gradle caches). GitHub Actions is authoritative for APK builds.
- Host validation assets (NOT in repo, same device): `~/llama.cpp` (+build/bin, GGML_NATIVE=ON), `/data/data/com.termux/files/usr/tmp/opencode/irodori-host-build/` (speech host lib), `.../opencode/jnitest/` (Java driver for SpeechCppNative; greeting synth), `.../opencode/models/` (Irodori v5 Q8_0, Irodori MF v4.1 Q8_0, Qwen3-TTS 0.6B CustomVoice Q8_0, ZONOS backbone+codec), `/sdcard/Download/` (Irodori v5 Q8_0, gemma-4-E2B-it-Japanese-Q8_0). Termux pkg also provides llama-cli/llama-bench (Vulkan-capable build; use ngl=0 for CPU).
- Device state: release Standard 1.1.1 installed (data retained: Irodori+ZONOS models in pack slot, LLM model in files/llm), debug app (dev.irodori.tts.debug, Standard 1.0.2) also present with its own models. ADBKeyboard IME installed (used for adb text injection broadcasts `ADB_INPUT_TEXT`/`ADB_INPUT_B64`); default IME currently LatinIME. Release signing: CI secrets (stable key); local copies at ~/.config/irodori/ (600).
- Benchmark status: Standard vs Performance measured in-app (Phase 39/40 entries). Thread-count sweep (4/6/8) via host llama-cli was interrupted before producing data; freq sampler log at `opencode/freq-samples.log` has only 2 samples. Benchmark screen threads are fixed at runtime-detected (8); a thread sweep needs a runner/engine change (see audit report in chat, 2026-12-12).
