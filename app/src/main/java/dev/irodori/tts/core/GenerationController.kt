package dev.irodori.tts.core

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dev.irodori.tts.engine.EngineProvider
import dev.irodori.tts.engine.SynthesisRequest
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Screen-independent inputs needed to record a finished generation in history. */
data class GenerationRequestMeta(
    val text: String,
    val referenceName: String?,
    val globalTags: List<String>,
)

/** Terminal success payload shared by the screen and the completion notification. */
data class GenerationOutcome(
    val file: File,
    val historyId: String,
    val text: String,
    val engineLabel: String,
    val isStub: Boolean,
    val durationMs: Long,
    val notes: List<String>,
)

data class GenerationJobState(
    val jobId: Long = 0,
    val isRunning: Boolean = false,
    val progress: Float = 0f,
    val stage: String = "",
    val result: GenerationOutcome? = null,
    val errorMessage: String? = null,
    val cancelled: Boolean = false,
) {
    val isTerminal: Boolean
        get() = jobId > 0 && !isRunning && (result != null || errorMessage != null || cancelled)
}

/**
 * Owns synthesis for the whole process, independent of any screen/ViewModel lifetime.
 *
 * Starting a generation also starts [GenerationService] so the work (and this process)
 * survives the app going to the background. The screen observes [state]; the service
 * mirrors it into the ongoing notification. Starting a new job cancels the previous one,
 * whose terminal state is ignored via the job-id guard.
 */
class GenerationController(
    context: Context,
    private val engines: EngineProvider,
    private val history: HistoryRepository,
) {

    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(GenerationJobState())
    val state: StateFlow<GenerationJobState> = _state.asStateFlow()

    private var job: Job? = null
    private var nextJobId = 0L

    fun start(request: SynthesisRequest, meta: GenerationRequestMeta) {
        val jobId = synchronized(this) {
            ++nextJobId
        }
        // Supersede any running job first; the engine serializes the native calls.
        job?.cancel()
        engines.cancelActive()
        startForegroundServiceSafely()
        _state.value = GenerationJobState(
            jobId = jobId,
            isRunning = true,
            progress = 0f,
            stage = "準備中…",
        )
        job = scope.launch {
            try {
                val engine = engines.resolve()
                val result = engine.synthesize(request) { progress, stage ->
                    updateIfCurrent(jobId) {
                        it.copy(progress = progress.coerceIn(0f, 1f), stage = stage)
                    }
                }
                val entry = HistoryEntry(
                    id = history.newId(),
                    createdAt = System.currentTimeMillis(),
                    text = meta.text,
                    voiceCaption = request.voiceCaption,
                    styleCaption = request.styleCaption,
                    referenceName = meta.referenceName,
                    engineLabel = result.engineLabel,
                    durationMs = result.durationMs,
                    audioPath = result.file.absolutePath,
                    isStub = result.isStub,
                    globalTags = meta.globalTags,
                    generationParams = request.params,
                )
                history.add(entry)
                updateIfCurrent(jobId) {
                    it.copy(
                        isRunning = false,
                        progress = 1f,
                        stage = "完了",
                        result = GenerationOutcome(
                            file = result.file,
                            historyId = entry.id,
                            text = meta.text,
                            engineLabel = result.engineLabel,
                            isStub = result.isStub,
                            durationMs = result.durationMs,
                            notes = result.notes,
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                updateIfCurrent(jobId) {
                    it.copy(isRunning = false, progress = 0f, stage = "", cancelled = true)
                }
                throw cancelled
            } catch (t: Throwable) {
                updateIfCurrent(jobId) {
                    it.copy(
                        isRunning = false,
                        progress = 0f,
                        stage = "",
                        errorMessage = t.message ?: "音声の生成に失敗しました",
                    )
                }
            }
        }
    }

    fun cancel() {
        job?.cancel()
        engines.cancelActive()
    }

    private fun updateIfCurrent(jobId: Long, transform: (GenerationJobState) -> GenerationJobState) {
        _state.update { current ->
            if (current.jobId == jobId) transform(current) else current
        }
    }

    private fun startForegroundServiceSafely() {
        runCatching {
            ContextCompat.startForegroundService(
                appContext,
                Intent(appContext, GenerationService::class.java),
            )
        }
        // If the system refuses (should not happen from a foreground tap), generation
        // simply continues without background protection instead of failing.
    }
}
