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
    /** Body with inline/scope tags serialized (without global prefix) for history restore. */
    val bodyPrompt: String? = null,
    val selectedEngineLabel: String = "",
    val selectedCodecLabel: String = "Original",
    val modelInfo: String = "",
    val fallbackReason: String = "",
    /** True when the requested engine/model could not be used and a fallback ran. */
    val isFallback: Boolean = false,
)

/** Terminal success payload shared by the screen and the completion notification. */
data class GenerationOutcome(
    val elapsedMs: Long = 0,
    val executedModel: String = "未計測",
    val file: File,
    val historyId: String,
    val text: String,
    val engineLabel: String,
    val isStub: Boolean,
    val durationMs: Long,
    val notes: List<String>,
    val selectedEngineLabel: String = "",
    val codecLabel: String = "Original",
)

data class GenerationJobState(
    val startedAt: Long = 0,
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
    private val diagnostics: DiagnosticsLogStore,
    private val observation: ObservationRecorder,
) {

    private val appContext: Context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(GenerationJobState())
    val state: StateFlow<GenerationJobState> = _state.asStateFlow()

    private var job: Job? = null
    private var nextJobId = 0L

    @Synchronized
    fun start(request: SynthesisRequest, meta: GenerationRequestMeta) {
        val jobId = ++nextJobId
        // Supersede any running job first; the engine serializes the native calls.
        job?.cancel()
        engines.cancelActive()
        _state.value = GenerationJobState(
            startedAt = android.os.SystemClock.elapsedRealtime(),
            jobId = jobId,
            isRunning = true,
            progress = 0f,
            stage = "準備中…",
        )
        val observationId = observation.beginGeneration(ObservationParams.from(request.params))
        val observationStartNanos = System.nanoTime()
        startForegroundServiceSafely()
        val engine = engines.resolveNow()
        val generation = scope.launch {
            var actualEngineId: String? = null
            try {
                actualEngineId = engine.id
                val result = engine.synthesize(request) { progress, stage ->
                    updateIfCurrent(jobId) {
                        it.copy(progress = progress.coerceIn(it.progress, 1f), stage = stage)
                    }
                }
                val elapsedMs = ((System.nanoTime() - observationStartNanos) / 1_000_000L)
                    .coerceAtLeast(0L)
                val notes = buildList {
                    add("選択: ${meta.modelInfo} / ${meta.selectedCodecLabel}")
                    add("実行: ${result.executedModel} / ${result.codec}")
                    add("フォールバック: ${if (meta.isFallback) meta.fallbackReason else "なし"}")
                    addAll(result.notes)
                    val rss = runCatching { File("/proc/self/status").useLines { lines ->
                        lines.firstOrNull { it.startsWith("VmHWM:") }?.substringAfter(':')?.trim()
                    } }.getOrNull()
                    add("プロセス最大RSS: ${rss ?: "未計測"}")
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
                    bodyPrompt = meta.bodyPrompt,
                    selectedEngineLabel = meta.selectedEngineLabel,
                    codecLabel = result.codec,
                )
                history.add(entry)
                diagnostics.append(
                    DiagnosticsEvent(
                        kind = "generation.success",
                        selectedEngine = meta.selectedEngineLabel,
                        actualEngine = result.engineLabel,
                        codec = result.codec,
                        modelInfo = result.executedModel,
                        params = request.params,
                        timings = notes,
                        rtf = DiagnosticsFormatter.extractRtf(result.notes),
                        memory = ProcessMemory.summary(),
                        fallbackReason = meta.fallbackReason,
                        extra = listOf("duration_ms=${result.durationMs}", "stub=${result.isStub}"),
                    ),
                )
                observation.finish(
                    id = observationId,
                    result = if (meta.isFallback) ObservationResult.FALLBACK else ObservationResult.SUCCESS,
                    elapsedMs = elapsedMs,
                    audioMs = result.durationMs,
                    rtf = DiagnosticsFormatter.extractRtf(result.notes).toDoubleOrNull(),
                    errorCategory = if (meta.isFallback) "fallback" else null,
                    actualEngineId = actualEngineId,
                )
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
                            notes = notes,
                            elapsedMs = elapsedMs,
                            executedModel = result.executedModel,
                            selectedEngineLabel = meta.selectedEngineLabel,
                            codecLabel = result.codec,
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                diagnostics.append(
                    DiagnosticsEvent(
                        kind = "generation.cancelled",
                        selectedEngine = meta.selectedEngineLabel,
                        actualEngine = "cancelled",
                        codec = meta.selectedCodecLabel,
                        modelInfo = meta.modelInfo,
                        params = request.params,
                        memory = ProcessMemory.summary(),
                        fallbackReason = meta.fallbackReason,
                    ),
                )
                observation.finish(
                    id = observationId,
                    result = ObservationResult.CANCELLED,
                    elapsedMs = ((System.nanoTime() - observationStartNanos) / 1_000_000L)
                        .coerceAtLeast(0L),
                    errorCategory = "cancelled",
                    actualEngineId = actualEngineId,
                )
                updateIfCurrent(jobId) {
                    it.copy(isRunning = false, progress = 0f, stage = "", cancelled = true)
                }
                throw cancelled
            } catch (t: Throwable) {
                val message = t.message ?: "音声の生成に失敗しました"
                diagnostics.append(
                    DiagnosticsEvent(
                        kind = "generation.error",
                        selectedEngine = meta.selectedEngineLabel,
                        actualEngine = "error",
                        codec = meta.selectedCodecLabel,
                        modelInfo = meta.modelInfo,
                        params = request.params,
                        memory = ProcessMemory.summary(),
                        fallbackReason = meta.fallbackReason,
                        error = "${t.javaClass.simpleName}: $message",
                    ),
                )
                observation.finish(
                    id = observationId,
                    result = ObservationResult.ERROR,
                    elapsedMs = ((System.nanoTime() - observationStartNanos) / 1_000_000L)
                        .coerceAtLeast(0L),
                    errorCategory = t.javaClass.simpleName.take(64),
                    actualEngineId = actualEngineId,
                )
                updateIfCurrent(jobId) {
                    it.copy(
                        isRunning = false,
                        progress = 0f,
                        stage = "",
                        errorMessage = message,
                    )
                }
            }
        }
        job = generation
        // A cancelled dispatch may never enter the launch body. Do not leave
        // its notification or observation pending. finish consumes an ID once.
        generation.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                updateIfCurrent(jobId) {
                    if (it.isRunning) it.copy(isRunning = false, progress = 0f, stage = "", cancelled = true) else it
                }
                observation.finish(
                    id = observationId,
                    result = ObservationResult.CANCELLED,
                    elapsedMs = ((System.nanoTime() - observationStartNanos) / 1_000_000L).coerceAtLeast(0L),
                    errorCategory = "cancelled",
                )
            }
        }
    }

    @Synchronized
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
