package dev.irodori.tts.engine

import dev.irodori.tts.core.LlmModelManager
import dev.irodori.tts.ui.TagCatalog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Theme-to-draft generation on top of [LlmNative]: writes a plain Japanese draft,
 * optionally picks one global emotion tag by label, and optionally annotates the
 * draft with scoped tags (validated so the underlying text cannot drift).
 */
class ThemeTextEngine(
    private val models: LlmModelManager,
) {

    data class Request(
        val theme: String,
        val tone: String,
        val lengthLabel: String,
        val keywords: String,
        val extra: String,
        val autoTagGlobal: Boolean,
        val autoTagInline: Boolean,
        /** Experiment (default OFF): reuse KV prefix across the multi-stage chats. */
        val reuseKvPrefix: Boolean = false,
    )

    data class Result(
        val text: String,
        val globalTagLabel: String?,
    )

    private val mutex = Mutex()

    @Volatile
    private var loadedPath: String? = null

    suspend fun generate(
        request: Request,
        onToken: (String) -> Unit,
    ): Result = mutex.withLock {
        val file = models.readyFile()
            ?: throw IllegalStateException("文章作成AIのモデルがありません")
        withContext(Dispatchers.Default) {
            val registration = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException && LlmNative.available) {
                    LlmNative.nativeCancel()
                }
            }
            try {
                ensureLoaded(file.absolutePath)

                val draftCallback = object : LlmTokenCallback {
                    override fun onToken(text: String) {
                        onToken(text)
                    }
                }
                val draft = cleanup(
                    chat(SYSTEM, draftPrompt(request), maxTokensFor(request.lengthLabel), 0.7f, draftCallback, request.reuseKvPrefix),
                )
                if (draft.isBlank()) {
                    throw IllegalStateException("文章を作成できませんでした")
                }

                var label: String? = null
                if (request.autoTagGlobal) {
                    currentCoroutineContext().ensureActive()
                    val raw = chat(SYSTEM, tagPrompt(draft), 48, 0.3f, null, request.reuseKvPrefix).trim()
                    label = globalTagLabels().firstOrNull { it == raw }
                }

                var text = draft
                if (request.autoTagInline) {
                    currentCoroutineContext().ensureActive()
                    val annotated = chat(
                        SYSTEM,
                        annotationPrompt(draft),
                        maxTokensFor(request.lengthLabel) + 200,
                        0.3f,
                        null,
                        request.reuseKvPrefix,
                    )
                    validatedAnnotation(draft, annotated)?.let { text = it }
                }

                Result(text = text, globalTagLabel = label)
            } finally {
                registration?.dispose()
            }
        }
    }

    fun unload() {
        if (LlmNative.available) LlmNative.nativeUnload()
        loadedPath = null
    }

    private fun ensureLoaded(path: String) {
        if (!LlmNative.available) {
            throw IllegalStateException("LLMライブラリを読み込めませんでした")
        }
        if (loadedPath == path && LlmNative.nativeIsLoaded()) return
        val error = LlmNative.nativeLoad(path, llmLoadThreads())
        if (error.isNotEmpty()) throw IllegalStateException(error)
        loadedPath = path
    }

    private fun chat(
        system: String,
        user: String,
        maxTokens: Int,
        temperature: Float,
        callback: LlmTokenCallback?,
        reusePrefix: Boolean = false,
    ): String {
        val result = LlmNative.nativeGenerate(system, user, maxTokens, temperature, callback, reusePrefix)
        return when (val status = LlmNative.nativeLastStatus()) {
            0 -> result
            1 -> throw CancellationException("generation cancelled")
            else -> throw IllegalStateException(
                LlmNative.nativeLastError().ifBlank { "生成に失敗しました (status=$status)" },
            )
        }
    }

    private fun globalTagLabels(): List<String> =
        TagCatalog.quickTags.filterNot { it.inlineOnly }.map { it.label }

    private fun maxTokensFor(lengthLabel: String): Int = when {
        lengthLabel.contains("200") -> 400
        lengthLabel.contains("800") -> 1200
        else -> 700
    }

    private fun lengthText(lengthLabel: String): String = when {
        lengthLabel.contains("200") -> "約200字"
        lengthLabel.contains("800") -> "約800字"
        else -> "約400字"
    }

    private fun draftPrompt(request: Request): String = buildString {
        append("以下の条件で文章を作成してください。\n\n")
        append("テーマ：${request.theme.trim()}\n")
        append("トーン：${request.tone}\n")
        append("長さ：${lengthText(request.lengthLabel)}程度")
        if (request.keywords.isNotBlank()) {
            append("\n入れたい言葉：${request.keywords.trim()}")
        }
        if (request.extra.isNotBlank()) {
            append("\n指示：${request.extra.trim()}")
        }
    }

    private fun tagPrompt(draft: String): String = buildString {
        append("次の文章の雰囲気に合うタグを、以下のリストから1つだけ選んでください。")
        append("タグの名前だけを出力し、説明は書かないでください。\n\n")
        append("リスト：${globalTagLabels().joinToString("、")}\n\n")
        append("文章：\n$draft")
    }

    private fun annotationPrompt(draft: String): String {
        val pairs = TagCatalog.scopedTags.joinToString("、") { "${it.snippet} と ${it.closing}" }
        return "次の文章の文字は一切変更せず、意味の切れ目にだけタグを挿入してください。" +
            "使用できるタグは $pairs です。タグは最大6か所まで。" +
            "タグで囲むのは1文節までとし、挿入後の文章だけを出力してください。\n\n" +
            "文章：\n$draft"
    }

    private fun cleanup(text: String): String {
        var out = text.trim()
        out = out.removePrefix("```").removeSuffix("```").trim()
        for (pattern in THOUGHT_PATTERNS) {
            out = pattern.replace(out, "")
        }
        return out.trim()
    }

    /**
     * Returns [annotated] only if removing all tags reproduces [original]
     * (ignoring whitespace) and only known scoped tags are used, at most 8 times.
     */
    private fun validatedAnnotation(original: String, annotated: String): String? {
        val allowed = TagCatalog.scopedTags.map { it.snippet.removePrefix("<").removeSuffix(">") }.toSet()
        val opens = Regex("<([a-z]+)>").findAll(annotated).map { it.groupValues[1] }.toList()
        if (opens.isEmpty() || opens.size > 8 || opens.any { it !in allowed }) return null
        val stripped = annotated.replace(Regex("</?[a-z]+>"), "")
        fun norm(s: String) = s.replace(Regex("\\s+"), "")
        return if (norm(stripped) == norm(original)) annotated.trim() else null
    }

    private companion object {
        const val SYSTEM =
            "あなたは音声読み上げ用の原稿を書く助手です。日本語のみで、本文だけを出力してください。" +
                "中国語と英語は使わないでください。箇条書き、記号、括弧は使わないでください。"

        val THOUGHT_PATTERNS = listOf(
            Regex("<start_of_thought>.*?</end_of_thought>", RegexOption.DOT_MATCHES_ALL),
            Regex("\\[Start thinking\\].*?\\[End thinking\\]", RegexOption.DOT_MATCHES_ALL),
            Regex("<\\|channel>thought.*?<channel\\|>", RegexOption.DOT_MATCHES_ALL),
        )
    }
}
