package dev.irodori.tts.vm

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.irodori.tts.IrodoriApp
import dev.irodori.tts.core.LlmModelState
import dev.irodori.tts.core.AppSettings
import dev.irodori.tts.core.AudioRecorder
import dev.irodori.tts.core.FileTools
import dev.irodori.tts.core.GenerationOutcome
import dev.irodori.tts.core.ModelPackDefaults
import dev.irodori.tts.core.GenerationRequestMeta
import dev.irodori.tts.core.HistoryEntry
import dev.irodori.tts.core.PackState
import dev.irodori.tts.core.PlaybackItem
import dev.irodori.tts.core.InlineTag
import dev.irodori.tts.core.PlaybackState
import dev.irodori.tts.core.TagParser
import dev.irodori.tts.core.toPlaybackQueue
import dev.irodori.tts.engine.EngineStatus
import dev.irodori.tts.engine.SynthesisRequest
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ReferenceAudio(
    val file: File,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
)

data class GenerationResultUi(
    val file: File,
    val historyId: String,
    val text: String,
    val engineLabel: String,
    val isStub: Boolean,
    val durationMs: Long,
    val notes: List<String>,
)

data class GenerationUiState(
    val text: TextFieldValue = TextFieldValue(),
    val globalTags: List<String> = emptyList(),
    val voiceCaption: String = "",
    val styleCaption: String = "",
    val reference: ReferenceAudio? = null,
    val isRecording: Boolean = false,
    val recordSeconds: Int = 0,
    val isGenerating: Boolean = false,
    val progress: Float = 0f,
    val stage: String = "",
    val result: GenerationResultUi? = null,
    val engine: EngineStatus = EngineStatus("", "", false, true),
)

class GenerationViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as IrodoriApp).container
    private val settings = container.settings
    private val history = container.history
    private val messages = container.messages
    private val player = container.player
    private val engines = container.engines
    private val generation = container.generation
    private val packs = container.packs
    private val recorder = AudioRecorder(app)

    private val _ui = MutableStateFlow(GenerationUiState(engine = engines.status.value))
    val ui: StateFlow<GenerationUiState> = _ui.asStateFlow()

    val playback: StateFlow<PlaybackState> = player.state
    val settingsState: StateFlow<AppSettings> = settings.state
    val packState: StateFlow<PackState> = packs.state
    val llmModelState: StateFlow<LlmModelState> = container.llmModels.state

    private var recordJob: Job? = null
    private var recordStartedAt = 0L
    private var textFieldFocused = false

    init {
        viewModelScope.launch {
            engines.status.collect { status -> _ui.update { it.copy(engine = status) } }
        }
        // Warm the model shortly after the generate screen appears so the
        // first tap does not pay the load cost; cancelled if the screen goes
        // away immediately.
        viewModelScope.launch {
            kotlinx.coroutines.delay(600)
            engines.preloadActive()
        }
        // Generation is owned by the process-wide controller (see GenerationController)
        // so it survives this ViewModel; the screen only mirrors its state and reports
        // each terminal event (error/cancel) exactly once.
        viewModelScope.launch {
            var lastSeenJobId = 0L
            var consumedJobId = 0L
            generation.state.collect { state ->
                val startedNewJob = state.jobId != lastSeenJobId
                lastSeenJobId = state.jobId
                _ui.update { current ->
                    current.copy(
                        isGenerating = state.isRunning,
                        progress = when {
                            state.isRunning -> state.progress.coerceIn(0f, 1f)
                            state.result != null -> 1f
                            else -> 0f
                        },
                        stage = when {
                            state.isRunning -> state.stage
                            state.result != null -> "完了"
                            else -> ""
                        },
                        result = when {
                            state.result != null -> state.result.toGenerationResultUi()
                            state.isRunning && startedNewJob -> null
                            else -> current.result
                        },
                    )
                }
                if (state.isTerminal && state.jobId != consumedJobId) {
                    consumedJobId = state.jobId
                    when {
                        state.errorMessage != null -> messages.show(state.errorMessage)
                        state.cancelled -> messages.show("生成をキャンセルしました")
                        else -> Unit
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ text inputs

    fun onTextChange(value: TextFieldValue) {
        _ui.update { it.copy(text = value) }
    }

    fun setVoiceCaption(value: String) {
        _ui.update { it.copy(voiceCaption = value) }
    }

    fun setStyleCaption(value: String) {
        _ui.update { it.copy(styleCaption = value) }
    }

    fun setTextFieldFocused(focused: Boolean) {
        textFieldFocused = focused
    }

    /**
     * Quick-tag buttons: insert at the caret when the editor is focused, otherwise append
     * to the end so that tapping a chip before typing does not put the tag at position 0.
     */
    fun insertTagSnippet(snippet: String) {
        if (!canEditInlineText()) return
        if (textFieldFocused) {
            appendSnippet(snippet)
        } else {
            appendAtEnd(snippet)
        }
    }

    fun insertScopedTag(openTag: String, closeTag: String) {
        if (!canEditInlineText()) return
        if (textFieldFocused) {
            wrapSelection(openTag, closeTag)
        } else {
            appendAtEnd(openTag + closeTag, cursorFromEnd = closeTag.length)
        }
    }

    /**
     * Japanese IME composition must be committed before the editor text is replaced;
     * otherwise the composing region and caret can be lost.
     */
    private fun canEditInlineText(): Boolean {
        if (_ui.value.text.composition != null) {
            messages.show("変換を確定してからタグを挿入してください")
            return false
        }
        return true
    }

    fun toggleGlobalTag(snippet: String) {
        val normalized = TagParser.normalizeGlobalTag(snippet) ?: return
        _ui.update {
            if (normalized in it.globalTags) {
                it.copy(globalTags = it.globalTags - normalized)
            } else {
                it.copy(globalTags = it.globalTags + normalized)
            }
        }
    }

    fun addGlobalTag(snippet: String) {
        val normalized = TagParser.normalizeGlobalTag(snippet) ?: return
        if (normalized in _ui.value.globalTags) return
        _ui.update { it.copy(globalTags = it.globalTags + normalized) }
    }

    fun removeGlobalTag(snippet: String) {
        _ui.update { it.copy(globalTags = it.globalTags - snippet) }
    }

    fun removeInlineTag(tag: InlineTag) {
        if (!canEditInlineText()) return
        val current = _ui.value.text
        // Two identically-labelled chips can be tapped in quick succession before the
        // row recomposes. Resolve the occurrence against the current text so a stale
        // range can never remove a neighbouring tag.
        val currentTag = TagParser.parse(current.text).firstOrNull {
            it.start == tag.start && it.end == tag.end && it.raw == tag.raw && it.scoped == tag.scoped
        } ?: return
        val next = TagParser.remove(current.text, currentTag)
        if (next == current.text) return
        val removed = current.text.length - next.length
        val start = current.selection.start
        val end = current.selection.end
        fun adjusted(position: Int): Int = when {
            currentTag.end <= position -> (position - removed).coerceIn(0, next.length)
            currentTag.start >= position -> position.coerceIn(0, next.length)
            else -> currentTag.start.coerceIn(0, next.length)
        }
        val newStart = adjusted(min(start, end))
        val newEnd = adjusted(max(start, end))
        _ui.update { it.copy(text = TextFieldValue(next, TextRange(newStart, newEnd))) }
    }

    fun restoreFromHistory(entry: HistoryEntry): Boolean {
        if (_ui.value.isGenerating) {
            messages.show("生成中はパラメータを復元できません")
            return false
        }
        _ui.update {
            it.copy(
                text = TextFieldValue(entry.text, TextRange(entry.text.length)),
                globalTags = entry.globalTags,
                voiceCaption = entry.voiceCaption,
                styleCaption = entry.styleCaption,
                result = null,
            )
        }
        entry.generationParams?.let { params ->
            settings.update {
                it.copy(
                    steps = params.steps,
                    cfgText = params.cfgText,
                    cfgVoice = params.cfgVoice,
                    cfgStyle = params.cfgStyle,
                    cfgTag = params.cfgTag,
                    durationScale = params.durationScale,
                    seed = params.seed,
                    randomSeed = false,
                )
            }
        }
        val referenceNote = if (entry.referenceName != null) {
            " 参照音声はファイルから再選択してください。"
        } else {
            ""
        }
        messages.show(
            if (entry.generationParams != null) {
                "履歴のテキスト・キャプション・生成設定を復元しました。$referenceNote"
            } else {
                "履歴のテキストとキャプションを復元しました。$referenceNote"
            },
        )
        return true
    }

    private fun appendAtEnd(snippet: String, cursorFromEnd: Int = 0) {
        val current = _ui.value.text
        val prefix = if (current.text.isNotEmpty() && !current.text.last().isWhitespace()) " " else ""
        val next = current.text + prefix + snippet
        val cursor = (next.length - cursorFromEnd).coerceIn(0, next.length)
        _ui.update { it.copy(text = TextFieldValue(next, TextRange(cursor))) }
    }

    fun appendSnippet(snippet: String) {
        if (!canEditInlineText()) return
        val current = _ui.value.text
        val start = min(current.selection.start, current.selection.end)
            .coerceIn(0, current.text.length)
        val end = max(current.selection.start, current.selection.end)
            .coerceIn(0, current.text.length)
        val next = current.text.replaceRange(start, end, snippet)
        _ui.update { it.copy(text = TextFieldValue(next, TextRange(start + snippet.length))) }
    }

    fun wrapSelection(openTag: String, closeTag: String) {
        if (!canEditInlineText()) return
        val current = _ui.value.text
        val start = min(current.selection.start, current.selection.end)
            .coerceIn(0, current.text.length)
        val end = max(current.selection.start, current.selection.end)
            .coerceIn(0, current.text.length)
        val selected = current.text.substring(start, end)
        val inserted = openTag + selected + closeTag
        val next = current.text.replaceRange(start, end, inserted)
        val cursor = if (start == end) start + openTag.length else start + inserted.length
        _ui.update { it.copy(text = TextFieldValue(next, TextRange(cursor))) }
    }

    // ------------------------------------------------------------------ reference audio

    fun attachReference(uri: Uri) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val name = withContext(Dispatchers.IO) {
                runCatching { FileTools.displayName(app, uri) }.getOrDefault("reference_audio")
            }
            runCatching {
                withContext(Dispatchers.IO) {
                    FileTools.copyUriToFiles(app, uri, File(app.filesDir, "ref"), "ref")
                }
            }.onSuccess { file ->
                setReference(file, name)
            }.onFailure {
                messages.show("参照音声を読み込めませんでした: ${it.message ?: "不明なエラー"}")
            }
        }
    }

    private fun setReference(file: File, displayName: String) {
        val previous = _ui.value.reference?.file
        if (previous != null && previous.absolutePath != file.absolutePath) {
            if (player.state.value.tag == TAG_REFERENCE) player.stop()
            runCatching { previous.delete() }
        }
        viewModelScope.launch {
            val reference = withContext(Dispatchers.IO) {
                ReferenceAudio(
                    file = file,
                    displayName = displayName,
                    durationMs = FileTools.durationMs(file),
                    sizeBytes = file.length(),
                )
            }
            _ui.update { it.copy(reference = reference) }
        }
    }

    fun clearReference() {
        if (player.state.value.tag == TAG_REFERENCE) player.stop()
        _ui.value.reference?.file?.delete()
        _ui.update { it.copy(reference = null) }
    }

    fun playerToggleReference() {
        val reference = _ui.value.reference ?: return
        player.toggle(
            PlaybackItem(
                tag = TAG_REFERENCE,
                file = reference.file,
                title = "参照音声のプレビュー",
                subtitle = reference.displayName,
            ),
        )
    }

    fun startRecording() {
        runCatching { recorder.start() }
            .onSuccess { file ->
                recordStartedAt = SystemClock.elapsedRealtime()
                _ui.update { it.copy(isRecording = true, recordSeconds = 0) }
                messages.show("録音中です。最大120秒で自動停止します（保存先: ${file.name}）")
                recordJob?.cancel()
                recordJob = viewModelScope.launch {
                    while (isActive) {
                        delay(200)
                        val seconds = ((SystemClock.elapsedRealtime() - recordStartedAt) / 1000).toInt()
                        _ui.update { it.copy(recordSeconds = seconds.coerceAtMost(120)) }
                        if (seconds >= 120) {
                            stopRecording()
                            break
                        }
                    }
                }
            }
            .onFailure { messages.show("録音を開始できません: ${it.message ?: "マイクを確認してください"}") }
    }

    fun stopRecording() {
        recordJob?.cancel()
        recordJob = null
        val file = recorder.stop()
        _ui.update { it.copy(isRecording = false) }
        if (file != null && file.exists() && file.length() > 1024) {
            setReference(file, "録音 ${file.name}")
        } else {
            file?.delete()
            messages.show("録音に失敗しました。マイクの許可と他のアプリの使用状況を確認してください。")
        }
    }

    fun onRecordPermissionDenied() {
        messages.show("録音にはマイクの許可が必要です。設定から許可してください。")
    }

    // ------------------------------------------------------------------ generation

    fun generate() {
        if (_ui.value.isGenerating) return
        val state = _ui.value
        val text = state.text.text.trim()
        if (text.isEmpty()) {
            messages.show("テキストを入力してください")
            return
        }
        val promptText = TagParser.composePrompt(text, state.globalTags)
        val snapshot = settings.state.value
        val params = snapshot.toGenerationParams().copy(
            seed = if (snapshot.randomSeed) Random.nextInt(0, Int.MAX_VALUE) else snapshot.seed,
        )
        val request = SynthesisRequest(
            text = promptText,
            voiceCaption = state.voiceCaption.trim(),
            styleCaption = state.styleCaption.trim(),
            referenceAudio = state.reference?.file,
            params = params,
        )
        player.stop()
        generation.start(
            request = request,
            meta = GenerationRequestMeta(
                text = text,
                referenceName = state.reference?.displayName,
                globalTags = state.globalTags,
            ),
        )
    }

    fun cancelGeneration() {
        generation.cancel()
    }

    fun downloadModel(model: ModelPackDefaults.DownloadableModel) =
        packs.downloadModel(model)

    fun deletePack() = packs.delete()

    fun activateModel(model: ModelPackDefaults.DownloadableModel) =
        packs.activateDownloadable(model)

    fun deleteModel(model: ModelPackDefaults.DownloadableModel) =
        packs.deleteDownloadable(model)

    fun downloadLlmModel() = container.llmModels.download()

    fun importLlmModel(uri: Uri) = container.llmModels.import(uri)

    fun deleteLlmModel() {
        container.themeText.unload()
        container.llmModels.delete()
    }

    fun cancelLlmModelDownload() = container.llmModels.cancel()

    suspend fun generateThemeDraft(
        request: dev.irodori.tts.engine.ThemeTextEngine.Request,
        onToken: (String) -> Unit,
    ): dev.irodori.tts.engine.ThemeTextEngine.Result =
        container.themeText.generate(request, onToken)

    fun cancelPackDownload() = packs.cancel()

    /** Persist that the notification-permission prompt was shown (asked once only). */
    fun setNotificationsAsked() = settings.update { it.copy(notificationsAsked = true) }

    private fun GenerationOutcome.toGenerationResultUi(): GenerationResultUi = GenerationResultUi(
        file = file,
        historyId = historyId,
        text = text,
        engineLabel = engineLabel,
        isStub = isStub,
        durationMs = durationMs,
        notes = notes,
    )

    fun toggleResultPlayback() {
        val result = _ui.value.result ?: return
        val item = PlaybackItem(
            tag = result.historyId,
            file = result.file,
            title = result.text,
            subtitle = result.engineLabel,
        )
        player.toggle(item, history.entries.value.toPlaybackQueue())
    }

    fun saveResult() {
        val result = _ui.value.result ?: return
        val app = getApplication<Application>()
        viewModelScope.launch {
            val name = "irodori_${System.currentTimeMillis()}.wav"
            val location = withContext(Dispatchers.IO) {
                FileTools.exportToMusic(app, result.file, name)
            }
            messages.show(
                if (location != null) "保存しました: $location" else "WAVの保存に失敗しました",
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        recorder.release()
        // Generation is process-owned (GenerationController + foreground service):
        // closing this screen must not cancel it. The notification offers cancel.
        recordJob?.cancel()
    }

    companion object {
        const val TAG_REFERENCE = "reference"
    }
}
