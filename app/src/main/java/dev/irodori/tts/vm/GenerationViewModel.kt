package dev.irodori.tts.vm

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.irodori.tts.IrodoriApp
import dev.irodori.tts.core.AppSettings
import dev.irodori.tts.core.AudioRecorder
import dev.irodori.tts.core.FileTools
import dev.irodori.tts.core.HistoryEntry
import dev.irodori.tts.core.PackState
import dev.irodori.tts.core.PlaybackItem
import dev.irodori.tts.core.PlaybackState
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
    private val packs = container.packs
    private val recorder = AudioRecorder(app)

    private val _ui = MutableStateFlow(GenerationUiState(engine = engines.status.value))
    val ui: StateFlow<GenerationUiState> = _ui.asStateFlow()

    val playback: StateFlow<PlaybackState> = player.state
    val settingsState: StateFlow<AppSettings> = settings.state
    val packState: StateFlow<PackState> = packs.state

    private var generationJob: Job? = null
    private var recordJob: Job? = null
    private var recordStartedAt = 0L
    private var textFieldFocused = false

    init {
        viewModelScope.launch {
            engines.status.collect { status -> _ui.update { it.copy(engine = status) } }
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
        if (textFieldFocused) {
            appendSnippet(snippet)
        } else {
            appendAtEnd(snippet)
        }
    }

    fun insertScopedTag(openTag: String, closeTag: String) {
        if (textFieldFocused) {
            wrapSelection(openTag, closeTag)
        } else {
            appendAtEnd(openTag + closeTag, cursorFromEnd = closeTag.length)
        }
    }

    private fun appendAtEnd(snippet: String, cursorFromEnd: Int = 0) {
        val current = _ui.value.text
        val prefix = if (current.text.isNotEmpty() && !current.text.last().isWhitespace()) " " else ""
        val next = current.text + prefix + snippet
        val cursor = (next.length - cursorFromEnd).coerceIn(0, next.length)
        _ui.update { it.copy(text = TextFieldValue(next, TextRange(cursor))) }
    }

    fun appendSnippet(snippet: String) {
        val current = _ui.value.text
        val start = min(current.selection.start, current.selection.end)
            .coerceIn(0, current.text.length)
        val end = max(current.selection.start, current.selection.end)
            .coerceIn(0, current.text.length)
        val next = current.text.replaceRange(start, end, snippet)
        _ui.update { it.copy(text = TextFieldValue(next, TextRange(start + snippet.length))) }
    }

    fun wrapSelection(openTag: String, closeTag: String) {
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
        val snapshot = settings.state.value
        val params = snapshot.toGenerationParams().copy(
            seed = if (snapshot.randomSeed) Random.nextInt(0, Int.MAX_VALUE) else snapshot.seed,
        )
        val request = SynthesisRequest(
            text = text,
            voiceCaption = state.voiceCaption.trim(),
            styleCaption = state.styleCaption.trim(),
            referenceAudio = state.reference?.file,
            params = params,
        )
        player.stop()
        generationJob?.cancel()
        generationJob = viewModelScope.launch {
            _ui.update { it.copy(isGenerating = true, progress = 0f, stage = "準備中…", result = null) }
            try {
                val engine = engines.resolve()
                val result = engine.synthesize(request) { progress, stage ->
                    _ui.update { it.copy(progress = progress.coerceIn(0f, 1f), stage = stage) }
                }
                val entry = HistoryEntry(
                    id = history.newId(),
                    createdAt = System.currentTimeMillis(),
                    text = text,
                    voiceCaption = request.voiceCaption,
                    styleCaption = request.styleCaption,
                    referenceName = state.reference?.displayName,
                    engineLabel = result.engineLabel,
                    durationMs = result.durationMs,
                    audioPath = result.file.absolutePath,
                    isStub = result.isStub,
                )
                history.add(entry)
                _ui.update {
                    it.copy(
                        isGenerating = false,
                        progress = 1f,
                        stage = "完了",
                        result = GenerationResultUi(
                            file = result.file,
                            historyId = entry.id,
                            text = text,
                            engineLabel = result.engineLabel,
                            isStub = result.isStub,
                            durationMs = result.durationMs,
                            notes = result.notes,
                        ),
                    )
                }
            } catch (cancelled: CancellationException) {
                _ui.update { it.copy(isGenerating = false, progress = 0f, stage = "") }
                messages.show("生成をキャンセルしました")
            } catch (t: Throwable) {
                _ui.update { it.copy(isGenerating = false, progress = 0f, stage = "") }
                messages.show(t.message ?: "音声の生成に失敗しました")
            }
        }
    }

    fun cancelGeneration() {
        generationJob?.cancel()
        generationJob = null
    }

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
        generationJob?.cancel()
        recordJob?.cancel()
    }

    companion object {
        const val TAG_REFERENCE = "reference"
    }
}
