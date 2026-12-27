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
import dev.irodori.tts.core.CodecVariant
import dev.irodori.tts.core.DraftSnapshot
import dev.irodori.tts.core.EngineMode
import dev.irodori.tts.core.FileTools
import dev.irodori.tts.core.GenerationOutcome
import dev.irodori.tts.core.GenerationRequestMeta
import dev.irodori.tts.core.HistoryEntry
import dev.irodori.tts.core.IrodoriEngineVariant
import dev.irodori.tts.core.LlmModelState
import dev.irodori.tts.core.ModelPackDefaults
import dev.irodori.tts.core.PackState
import dev.irodori.tts.core.PlaybackItem
import dev.irodori.tts.core.PlaybackState
import dev.irodori.tts.core.TagDocument
import dev.irodori.tts.core.TagEditState
import dev.irodori.tts.core.TagImport
import dev.irodori.tts.core.TagParser
import dev.irodori.tts.core.TagPlacement
import dev.irodori.tts.engine.TextSegmenter
import dev.irodori.tts.engine.SuperDecoder
import dev.irodori.tts.core.TokenBoundaryHeuristic
import dev.irodori.tts.core.TokenSpan
import dev.irodori.tts.core.toPlaybackQueue
import dev.irodori.tts.engine.EngineStatus
import dev.irodori.tts.engine.JapaneseSegmenter
import dev.irodori.tts.engine.SynthesisRequest
import java.io.File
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
import kotlin.random.Random

data class ReferenceAudio(
    val file: File,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
)

data class GenerationResultUi(
    val elapsedMs: Long,
    val executedModel: String,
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

data class GenerationUiState(
    val startedAt: Long = 0L,
    /** STEP1 prose; in STEP2/3 this is the immutable base body without editor tag markers. */
    val text: TextFieldValue = TextFieldValue(),
    val globalTags: List<String> = emptyList(),
    val placements: List<TagPlacement> = emptyList(),
    val step: Int = 1,
    val tokens: List<TokenSpan> = emptyList(),
    val tokenSource: String = "",
    val tokenizing: Boolean = false,
    val tokenError: String? = null,
    val legacyUnsupportedTags: Boolean = false,
    val tagsSkipped: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val voiceCaption: String = "",
    val styleCaption: String = "",
    val reference: ReferenceAudio? = null,
    val isRecording: Boolean = false,
    val recordSeconds: Int = 0,
    val isGenerating: Boolean = false,
    val progress: Float = 0f,
    val stage: String = "",
    val result: GenerationResultUi? = null,
    val error: String? = null,
    val engine: EngineStatus = EngineStatus("", "", false, true),
)

class GenerationViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as IrodoriApp).container
    private val settings = container.settings
    private val history = container.history
    private val draftStore = container.draft
    private val messages = container.messages
    private val player = container.player
    private val engines = container.engines
    private val generation = container.generation
    private val packs = container.packs
    private val recorder = AudioRecorder(app)

    private val initialDraft: DraftSnapshot = draftStore.load()
    private var tagState: TagEditState = TagEditState.fromDocument(
        TagDocument(
            body = initialDraft.body,
            globalTags = initialDraft.globalTags,
            placements = initialDraft.placements,
        ),
    )

    private val _ui = MutableStateFlow(
        GenerationUiState(
            text = TextFieldValue(initialDraft.body, TextRange(initialDraft.body.length)),
            globalTags = initialDraft.globalTags,
            placements = initialDraft.placements,
            step = initialDraft.step,
            voiceCaption = initialDraft.voiceCaption,
            styleCaption = initialDraft.styleCaption,
            legacyUnsupportedTags = initialDraft.legacyUnsupportedTags,
            tagsSkipped = initialDraft.tagsSkipped,
            engine = engines.status.value,
        ),
    )
    val ui: StateFlow<GenerationUiState> = _ui.asStateFlow()

    val playback: StateFlow<PlaybackState> = player.state
    val settingsState: StateFlow<AppSettings> = settings.state
    val packState: StateFlow<PackState> = packs.state
    val llmModelState: StateFlow<LlmModelState> = container.llmModels.state

    private var recordJob: Job? = null
    private var tokenJob: Job? = null
    private var recordStartedAt = 0L

    init {
        viewModelScope.launch {
            engines.status.collect { status -> _ui.update { it.copy(engine = status) } }
        }
        // Warm the model shortly after the generate screen appears so the
        // first tap does not pay the load cost; cancelled if the screen goes
        // away immediately.
        viewModelScope.launch {
            delay(600)
            engines.preloadActive()
        }
        if (initialDraft.step == 2) {
            startTokenization(initialDraft.body)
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
                        startedAt = state.startedAt,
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
                        error = when {
                            startedNewJob && state.isRunning -> null
                            state.isTerminal && state.errorMessage != null -> state.errorMessage
                            state.isTerminal && state.cancelled -> null
                            else -> current.error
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

    // ------------------------------------------------------------------ draft persistence

    private fun persistDraft() {
        val state = _ui.value
        draftStore.save(
            DraftSnapshot(
                step = state.step,
                body = tagState.body,
                globalTags = tagState.globalTags,
                placements = tagState.placements,
                voiceCaption = state.voiceCaption,
                styleCaption = state.styleCaption,
                legacyUnsupportedTags = state.legacyUnsupportedTags,
                tagsSkipped = state.tagsSkipped,
            ),
        )
    }

    // ------------------------------------------------------------------ STEP1 prose input

    fun onTextChange(value: TextFieldValue) = editBody(value, false)

    fun replaceBody(text: String) = editBody(TextFieldValue(text, TextRange(text.length)), true)

    private fun editBody(value: TextFieldValue, replace: Boolean) {
        val oldBody = tagState.body
        val newBody = value.text
        val selection = _ui.value.text.selection
        if (replace || newBody != oldBody) {
            tagState = tagState.editBody(newBody, replace || (selection.min == 0 && selection.max == oldBody.length))
        }
        _ui.update {
            it.copy(
                text = value,
                placements = tagState.placements,
                canUndo = tagState.canUndo,
                canRedo = tagState.canRedo,
                tagsSkipped = false,
                legacyUnsupportedTags = it.legacyUnsupportedTags &&
                    (newBody.contains('[') || newBody.contains('<')),
            )
        }
        persistDraft()
        if (_ui.value.step == 2 && newBody != oldBody) {
            startTokenization(newBody)
        }
    }

    fun setVoiceCaption(value: String) {
        _ui.update { it.copy(voiceCaption = value) }
        persistDraft()
    }

    fun setStyleCaption(value: String) {
        _ui.update { it.copy(styleCaption = value) }
        persistDraft()
    }

    // ------------------------------------------------------------------ navigation

    /**
     * STEP1 -> STEP2 first entry extracts pasted/typed tag syntax into placements while
     * keeping all other prose characters untouched. Tags placed by the editor are never
     * re-extracted. STEP3 can be reached directly via "タグを使わず進む".
     */
    private fun prepareTagEditor() {
        if (tagState.body.any { it == '[' || it == '<' }) {
            val result = TagImport.extract(tagState.body)
            val changed = result.placements.isNotEmpty() || result.body != tagState.body
            if (changed) tagState = tagState.importBody(result, mergeExisting = true)
            if (changed || _ui.value.legacyUnsupportedTags != result.hasLegacyUnsupportedTags) {
                _ui.update { current ->
                    current.copy(
                        text = TextFieldValue(tagState.body, TextRange(tagState.body.length)),
                        globalTags = tagState.globalTags,
                        placements = tagState.placements,
                        legacyUnsupportedTags = result.hasLegacyUnsupportedTags,
                        canUndo = tagState.canUndo,
                        canRedo = tagState.canRedo,
                        tagsSkipped = false,
                    )
                }
            }
        }
    }

    fun goToStep(step: Int) {
        val target = step.coerceIn(1, 3)
        if (target == 2) prepareTagEditor()
        _ui.update {
            it.copy(
                step = target,
                tagsSkipped = if (target == 2) false else it.tagsSkipped,
            )
        }
        if (target == 2) startTokenization(tagState.body)
        persistDraft()
    }

    fun goBackStep(): Boolean {
        val current = _ui.value.step
        if (current <= 1) return false
        goToStep(current - 1)
        return true
    }

    fun skipTagsAndContinue() {
        _ui.update { it.copy(step = 3, tagsSkipped = true) }
        persistDraft()
    }

    fun ensureTokens() {
        if (_ui.value.step == 2 && _ui.value.tokens.isEmpty() && tagState.body.isNotEmpty()) {
            startTokenization(tagState.body)
        }
    }

    private fun startTokenization(body: String) {
        tokenJob?.cancel()
        if (body.isEmpty()) {
            _ui.update {
                it.copy(
                    tokens = emptyList(),
                    tokenSource = "lucene",
                    tokenizing = false,
                    tokenError = null,
                )
            }
            return
        }
        // Immediate fallback so the editor renders on the same frame; the dictionary
        // tokenizer replaces it asynchronously.
        _ui.update {
            it.copy(
                tokens = TokenBoundaryHeuristic.split(body),
                tokenSource = "heuristic",
                tokenizing = true,
                tokenError = null,
            )
        }
        tokenJob = viewModelScope.launch {
            val outcome = withContext(Dispatchers.Default) { JapaneseSegmenter.tokenize(body) }
            if (tagState.body != body) return@launch
            _ui.update {
                it.copy(
                    tokens = outcome.tokens,
                    tokenSource = outcome.source,
                    tokenizing = false,
                    tokenError = outcome.error,
                )
            }
        }
    }

    // ------------------------------------------------------------------ STEP2 tag editing

    private fun applyTagState(next: TagEditState) {
        if (next === tagState) return
        val changed = next.body != tagState.body
        tagState = next
        _ui.update {
            it.copy(
                text = if (changed) TextFieldValue(next.body, TextRange(next.body.length)) else it.text,
                tokens = if (changed) emptyList() else it.tokens,
                globalTags = tagState.globalTags,
                placements = tagState.placements,
                canUndo = tagState.canUndo,
                canRedo = tagState.canRedo,
                tagsSkipped = false,
            )
        }
        if (changed && _ui.value.step == 2) startTokenization(next.body)
        persistDraft()
    }

    fun addInlineTag(payload: String, offset: Int) {
        val next = tagState.addInline(payload, offset)
        if (next !== tagState) applyTagState(next)
    }

    /** Returns false (and shows a message) when the range is invalid or overlaps another scope. */
    fun addScopeTag(name: String, start: Int, end: Int): Boolean {
        if (start >= end) {
            messages.show("開始と終了の範囲を選択してください")
            return false
        }
        val conflict = tagState.findScopeConflict(start, end)
        if (conflict != null) {
            messages.show("スコープタグは重ねて配置できません（v1）。範囲を選び直してください。")
            return false
        }
        val next = tagState.addScope(name, start, end)
        if (next == null) {
            messages.show("このスコープタグは配置できません")
            return false
        }
        applyTagState(next)
        return true
    }

    fun removePlacement(id: Long) {
        applyTagState(tagState.remove(id))
    }

    fun moveInlinePlacement(id: Long, offset: Int) {
        applyTagState(tagState.moveInline(id, offset))
    }

    fun updateScopeRange(id: Long, start: Int, end: Int): Boolean {
        val conflict = tagState.findScopeConflict(start, end, ignoreId = id)
        if (conflict != null || start >= end) {
            messages.show("スコープ範囲が既存タグと重なるか無効です")
            return false
        }
        val next = tagState.updateScope(id, start, end) ?: return false
        applyTagState(next)
        return true
    }

    fun toggleGlobalTag(snippet: String) {
        val next = tagState.toggleGlobal(snippet)
        if (next !== tagState) applyTagState(next)
    }

    fun addGlobalTag(snippet: String) {
        val next = tagState.addGlobal(snippet)
        if (next !== tagState) applyTagState(next)
    }

    fun removeGlobalTag(snippet: String) {
        val normalized = TagParser.normalizeGlobalTag(snippet) ?: snippet
        applyTagState(tagState.removeGlobal(normalized))
    }

    fun undoTagEdit() {
        applyTagState(tagState.undo())
    }

    fun redoTagEdit() {
        applyTagState(tagState.redo())
    }

    /** Final prompt according to the current skip-tags choice. */
    fun composedPrompt(): String = if (_ui.value.tagsSkipped) {
        tagState.body
    } else {
        tagState.document.composePrompt()
    }

    /** Body with inline/scope tags but without global prefix (stored in history for restore). */
    fun composedBodyForHistory(): String = if (_ui.value.tagsSkipped) {
        tagState.body
    } else {
        tagState.document.composeBody()
    }

    fun previewSegments(prompt: String): List<String> = when (engines.resolveNow()) {
        is dev.irodori.tts.engine.SpeechCppIrodoriEngine -> TextSegmenter.split(prompt)
        is dev.irodori.tts.engine.ZonosEngine -> listOf(prompt)
        else -> listOf(dev.irodori.tts.engine.TagText.stripForReading(prompt).ifBlank { prompt.trim() })
    }

    fun previewTaggedPosition(placement: TagPlacement): String {
        val body = tagState.body
        val offset = placement.start.coerceIn(0, body.length)
        val before = body.take(offset).count { it == '\n' || it == '。' || it == '！' || it == '？' }
        return "${before + 2}文目付近"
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

    // ------------------------------------------------------------------ history restore

    fun restoreFromHistory(entry: HistoryEntry): Boolean {
        if (_ui.value.isGenerating) {
            messages.show("生成中はパラメータを復元できません")
            return false
        }
        // New entries carry bodyPrompt (prose without globals, with inline/scope markers).
        // Legacy entries stored the raw text in `text`; import handles both losslessly.
        val source = entry.bodyPrompt ?: entry.text
        val imported = TagImport.extract(source)
        tagState = TagEditState.fromDocument(
            TagDocument(
                body = imported.body,
                globalTags = entry.globalTags,
                placements = imported.placements,
            ),
        )
        _ui.update {
            it.copy(
                step = 2,
                text = TextFieldValue(imported.body, TextRange(imported.body.length)),
                tokens = TokenBoundaryHeuristic.split(imported.body),
                globalTags = entry.globalTags,
                placements = imported.placements,
                legacyUnsupportedTags = imported.hasLegacyUnsupportedTags,
                tagsSkipped = false,
                canUndo = false,
                canRedo = false,
                voiceCaption = entry.voiceCaption,
                styleCaption = entry.styleCaption,
                result = null,
                error = null,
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
        startTokenization(imported.body)
        persistDraft()
        val referenceNote = if (entry.referenceName != null) {
            " 参照音声はファイルから再選択してください。"
        } else {
            ""
        }
        messages.show(
            if (entry.generationParams != null) {
                "履歴のテキスト・キャプション・タグ・生成設定を復元しました。$referenceNote"
            } else {
                "履歴のテキスト・キャプション・タグを復元しました。$referenceNote"
            },
        )
        return true
    }

    // ------------------------------------------------------------------ STEP3 settings helpers

    private fun updateSettings(transform: (AppSettings) -> AppSettings) = settings.update(transform)

    fun setEngineVariant(variant: IrodoriEngineVariant) = updateSettings { it.copy(engineVariant = variant) }

    fun setCodecVariant(variant: CodecVariant) = updateSettings { it.copy(codecVariant = variant) }

    fun setCodecUpQ8(enabled: Boolean) = updateSettings { it.copy(codecUpQ8 = enabled) }

    fun setSteps(value: Int) = updateSettings { it.copy(steps = value.coerceIn(0, 40)) }

    fun setCfgText(value: Float) = updateSettings { it.copy(cfgText = value.coerceIn(0f, 8f)) }

    fun setCfgVoice(value: Float) = updateSettings { it.copy(cfgVoice = value.coerceIn(0f, 8f)) }

    fun setCfgStyle(value: Float) = updateSettings { it.copy(cfgStyle = value.coerceIn(0f, 8f)) }

    fun setCfgTag(value: Float) = updateSettings { it.copy(cfgTag = value.coerceIn(0f, 8f)) }

    fun setDurationScale(value: Float) = updateSettings { it.copy(durationScale = value.coerceIn(0.5f, 2f)) }

    fun setRandomSeed(enabled: Boolean) = updateSettings { it.copy(randomSeed = enabled) }

    fun setSeed(value: Int) = updateSettings { it.copy(seed = value) }

    fun resetParameters() = updateSettings {
        it.copy(
            steps = 0,
            cfgText = 3.0f,
            cfgVoice = 3.0f,
            cfgStyle = 5.0f,
            cfgTag = 5.0f,
            durationScale = 1.0f,
            randomSeed = true,
        )
    }

    fun setEngineMode(mode: dev.irodori.tts.core.EngineMode) = updateSettings { it.copy(engineMode = mode) }

    // ------------------------------------------------------------------ generation

    fun generate() {
        if (_ui.value.isGenerating) return
        val state = _ui.value
        val body = tagState.body
        if (body.isBlank()) {
            messages.show("テキストを入力してください")
            return
        }
        val promptText = composedPrompt()
        val bodyPrompt = composedBodyForHistory()
        val snapshot = settings.state.value
        val params = snapshot.toGenerationParams().copy(
            seed = if (snapshot.randomSeed) Random.nextInt(0, Int.MAX_VALUE) else snapshot.seed,
        )
        val ready = packs.state.value as? PackState.Ready
        val mode = SuperDecoder.mode(getApplication<Application>())
        val request = SynthesisRequest(
            decoderMode = mode,
            selectedFile = ready?.modelFile,
            text = promptText,
            voiceCaption = state.voiceCaption.trim(),
            styleCaption = state.styleCaption.trim(),
            referenceAudio = state.reference?.file,
            params = params,
        )
        val fallbackReason = when {
            state.engine.isStub && snapshot.engineVariant == IrodoriEngineVariant.DEFAULT ->
                "Irodoriモデル未準備またはネイティブ未読込のため端末TTSへフォールバック"
            state.engine.label.startsWith("ZONOS") ->
                "EngineMode=${snapshot.engineMode.name} により ZONOS3-Mini を使用"
            snapshot.engineVariant != IrodoriEngineVariant.DEFAULT ->
                "高速化バリアント未搭載のため Default Irodori を使用"
            snapshot.codecVariant != CodecVariant.ORIGINAL ->
                "Codecバリアント未搭載のため Original を使用"
            else -> ""
        }
        val isFallback = snapshot.engineMode != EngineMode.STUB &&
            snapshot.engineMode != EngineMode.SYSTEM && (
            state.engine.isStub ||
                snapshot.engineVariant != IrodoriEngineVariant.DEFAULT ||
                snapshot.codecVariant != CodecVariant.ORIGINAL
            )
        player.stop()
        _ui.update { it.copy(error = null) }
        generation.start(
            request = request,
            meta = GenerationRequestMeta(
                text = body,
                referenceName = state.reference?.displayName,
                globalTags = if (state.tagsSkipped) emptyList() else tagState.globalTags,
                bodyPrompt = bodyPrompt,
                selectedEngineLabel = snapshot.engineVariant.label,
                selectedCodecLabel = SuperDecoder.modes[mode] ?: snapshot.codecVariant.label,
                modelInfo = ready?.displayName ?: state.engine.label,
                fallbackReason = fallbackReason,
                isFallback = isFallback,
            ),
        )
    }

    fun cancelGeneration() {
        generation.cancel()
    }

    fun dismissError() {
        _ui.update { it.copy(error = null) }
    }

    fun retryWithoutReference() {
        clearReference()
        generate()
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
        elapsedMs = elapsedMs,
        executedModel = executedModel,
        file = file,
        historyId = historyId,
        text = text,
        engineLabel = engineLabel,
        isStub = isStub,
        durationMs = durationMs,
        notes = notes,
        selectedEngineLabel = selectedEngineLabel,
        codecLabel = codecLabel,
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
        tokenJob?.cancel()
        // Generation is process-owned (GenerationController + foreground service):
        // closing this screen must not cancel it. The notification offers cancel.
        recordJob?.cancel()
    }

    companion object {
        const val TAG_REFERENCE = "reference"
    }
}
