package dev.irodori.tts.engine

import android.content.Context
import dev.irodori.tts.core.EngineMode
import dev.irodori.tts.core.ModelPackManager
import dev.irodori.tts.core.PackState
import dev.irodori.tts.core.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class EngineStatus(
    val label: String,
    val detail: String,
    val packReady: Boolean,
    val isStub: Boolean,
)

/**
 * Chooses the engine for the current settings and model-pack state.
 *
 * TODO(ONNX): instantiate `OnnxIrodoriEngine(context, pack.root)` here when a pack is
 * ready and `EngineMode.AUTO` is selected. The rest of the app does not change.
 */
class EngineProvider(
    context: Context,
    private val settings: SettingsRepository,
    private val packs: ModelPackManager,
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val system = SystemTtsEngine(context)
    private val stub = StubIrodoriEngine(context, system)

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
        EngineMode.AUTO -> if (packs.state.value is PackState.Ready) stub else system
    }

    /** Suspend for future async engine loading; a drop-in point for the ONNX engine. */
    suspend fun resolve(): TtsEngine = resolveNow()

    fun release() {
        system.close()
    }

    private fun describe(mode: EngineMode, pack: PackState): EngineStatus = when (mode) {
        EngineMode.SYSTEM -> EngineStatus(
            label = "端末TTS（簡易読み上げ）",
            detail = "設定で端末TTS固定になっています。",
            packReady = pack is PackState.Ready,
            isStub = true,
        )
        EngineMode.STUB -> EngineStatus(
            label = "Irodori v5 スタブ",
            detail = "モデルパックの状態に関係なくスタブを使用します。",
            packReady = pack is PackState.Ready,
            isStub = true,
        )
        EngineMode.AUTO -> if (pack is PackState.Ready) {
            EngineStatus(
                label = "Irodori v5 スタブ",
                detail = "モデルパックは準備済みです。ONNX推論エンジンはまだ接続されていません。",
                packReady = true,
                isStub = true,
            )
        } else {
            EngineStatus(
                label = "簡易読み上げ（端末TTS・モデル未準備）",
                detail = "設定 › モデルパック から変換済みパックを取得すると、ここがIrodoriエンジンに切り替わります。",
                packReady = false,
                isStub = true,
            )
        }
    }
}
