package dev.irodori.tts.engine

import android.content.Context
import dev.irodori.tts.core.EngineMode
import dev.irodori.tts.core.ModelPackManager
import dev.irodori.tts.core.PackState
import dev.irodori.tts.core.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class EngineStatus(
    val label: String,
    val detail: String,
    val packReady: Boolean,
    val isStub: Boolean,
)

/**
 * Chooses the engine for the current settings and model-pack state.
 *
 * `AUTO` uses speech.cpp only when a GGUF is present and the native library loaded.
 * The stub and system engines remain available so the UI never depends on a download.
 */
class EngineProvider(
    context: Context,
    private val settings: SettingsRepository,
    private val packs: ModelPackManager,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val system = SystemTtsEngine(context)
    private val stub = StubIrodoriEngine(context, system)
    private val speech = SpeechCppIrodoriEngine(context, packs)
    private val zonos = ZonosEngine(context, packs)

    init {
        // Deleting or replacing the GGUF must also release the native model (and its
        // ~1.7 GB of weights) instead of leaving an orphaned handle in RAM.
        scope.launch {
            packs.state.collect { pack ->
                val ready = pack as? PackState.Ready
                if (ready == null || ready.modelFile == null) {
                    speech.close()
                }
                if (ready == null || !ZonosEngine.hasModelFiles(ready.root)) {
                    zonos.close()
                }
            }
        }
    }

    val status: StateFlow<EngineStatus> =
        combine(settings.state, packs.state) { current, pack -> describe(current.engineMode, pack) }
            .stateIn(
                scope = scope,
                started = SharingStarted.Eagerly,
                initialValue = describe(settings.state.value.engineMode, packs.state.value),
            )

    fun resolveNow(): TtsEngine = when (settings.state.value.engineMode) {
        EngineMode.SYSTEM -> system
        EngineMode.STUB -> stub
        EngineMode.SPEECH_CPP -> speech
        EngineMode.ZONOS -> zonos
        EngineMode.AUTO -> when {
            zonosReady(packs.state.value) -> zonos
            ggufReady(packs.state.value) -> speech
            packs.state.value is PackState.Ready -> stub
            else -> system
        }
    }

    /** Suspend for future async engine loading; a drop-in point for engine warm-up. */
    suspend fun resolve(): TtsEngine = resolveNow()

    /** Routes cancellation to the engine that may currently be inside a blocking native call. */
    fun cancelActive() {
        speech.cancel()
        zonos.cancel()
    }

    fun release() {
        speech.close()
        zonos.close()
        system.close()
        scope.cancel()
    }

    private fun zonosReady(pack: PackState): Boolean =
        pack is PackState.Ready && ZonosEngine.hasModelFiles(pack.root) && ZonosNative.available

    private fun ggufReady(pack: PackState): Boolean =
        pack is PackState.Ready &&
            pack.modelFile?.let { it.isFile && it.length() > 1024L } == true &&
            SpeechCppNative.available

    private fun describe(mode: EngineMode, pack: PackState): EngineStatus {
        val ready = ggufReady(pack)
        val zonosReadyNow = zonosReady(pack)
        val zonosAvailable = ZonosNative.available
        val zonosLabel = when {
            zonosReadyNow -> "ZONOS3-Mini (CrispASR)"
            !zonosAvailable -> "ZONOS3-Mini（ネイティブ未読込）"
            else -> "ZONOS3-Mini（未準備）"
        }
        val zonosDetail = if (zonosReadyNow) {
            "2つのファイルが準備済みです。\nCrispASR のCPU推論を使用します。"
        } else if (!zonosAvailable) {
            "ネイティブライブラリを読み込めません。APKの arm64-v8a ビルドを確認してください。"
        } else {
            "対応モデル画面からダウンロードしてください。"
        }
        val nativeAvailable = SpeechCppNative.available
        val speechLabel = when {
            ready -> "Irodori v5-Small (speech.cpp / CPU)"
            !nativeAvailable -> "speech.cpp（ネイティブ未読込）"
            else -> "speech.cpp（GGUF未準備）"
        }
        val speechDetail = if (ready) {
            "GGUFをCPUで読み込み、初回生成時にモデルを準備します。"
        } else if (!nativeAvailable) {
            "ネイティブライブラリを読み込めません。APKの arm64-v8a ビルドを確認してください。"
        } else {
            "設定 › モデル（GGUF）からインポートしてください。"
        }
        return when (mode) {
            EngineMode.SYSTEM -> EngineStatus(
                label = "端末TTS（簡易読み上げ）",
                detail = "設定で端末TTS固定になっています。",
                packReady = pack is PackState.Ready,
                isStub = true,
            )
            EngineMode.STUB -> EngineStatus(
                label = "端末TTS（簡易読み上げ）",
                detail = "モデルパックの状態に関係なく端末TTSを使用します。",
                packReady = pack is PackState.Ready,
                isStub = true,
            )
            EngineMode.SPEECH_CPP -> EngineStatus(
                label = speechLabel,
                detail = speechDetail,
                packReady = ready,
                isStub = false,
            )
            EngineMode.ZONOS -> EngineStatus(
                label = zonosLabel,
                detail = zonosDetail,
                packReady = zonosReadyNow,
                isStub = false,
            )
            EngineMode.AUTO -> when {
                zonosReadyNow -> EngineStatus(
                    label = zonosLabel,
                    detail = zonosDetail,
                    packReady = true,
                    isStub = false,
                )
                ready -> EngineStatus(
                    label = speechLabel,
                    detail = "GGUFが準備済みです。\nspeech.cpp のCPU推論を使用します。",
                    packReady = true,
                    isStub = false,
                )
                pack is PackState.Ready && !nativeAvailable -> EngineStatus(
                    label = "端末TTS（簡易読み上げ）",
                    detail = "ネイティブを読み込めないため端末TTSを使用します。",
                    packReady = true,
                    isStub = true,
                )
                pack is PackState.Ready -> EngineStatus(
                    label = "端末TTS（簡易読み上げ）",
                    detail = "GGUFがありません。設定からインポートしてください。",
                    packReady = true,
                    isStub = true,
                )
                else -> EngineStatus(
                    label = "簡易読み上げ（端末TTS・モデル未準備）",
                    detail = "インポートすると speech.cpp に切り替わります。",
                    packReady = false,
                    isStub = true,
                )
            }
        }
    }
}
