package dev.irodori.tts.core

import android.content.Context
import dev.irodori.tts.engine.GenerationParams
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class HistoryEntry(
    val id: String,
    val createdAt: Long,
    val text: String,
    val voiceCaption: String,
    val styleCaption: String,
    val referenceName: String?,
    val engineLabel: String,
    val durationMs: Long,
    val audioPath: String,
    val isStub: Boolean,
    val globalTags: List<String> = emptyList(),
    val generationParams: GenerationParams? = null,
    /** Body text with inline/scope tags serialized (no globals); used to restore STEP2 tags. */
    val bodyPrompt: String? = null,
    val selectedEngineLabel: String = "",
    val codecLabel: String = "Original",
)

class HistoryRepository(private val context: Context) {

    private val file = File(context.filesDir, "history.json")
    private val _entries = MutableStateFlow(load())
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    private fun load(): List<HistoryEntry> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val array = JSONArray(file.readText())
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                HistoryEntry(
                    id = item.optString("id"),
                    createdAt = item.optLong("createdAt"),
                    text = item.optString("text"),
                    voiceCaption = item.optString("voiceCaption"),
                    styleCaption = item.optString("styleCaption"),
                    referenceName = item.optString("referenceName").takeIf { it.isNotBlank() },
                    engineLabel = item.optString("engineLabel"),
                    durationMs = item.optLong("durationMs"),
                    audioPath = item.optString("audioPath"),
                    isStub = item.optBoolean("isStub"),
                    globalTags = item.optJSONArray("globalTags").toStringList(),
                    generationParams = item.optJSONObject("generationParams")?.toGenerationParams(),
                    bodyPrompt = item.optString("bodyPrompt").takeIf { item.has("bodyPrompt") && it.isNotEmpty() },
                    selectedEngineLabel = item.optString("selectedEngineLabel"),
                    codecLabel = item.optString("codecLabel", "Original").ifBlank { "Original" },
                )
            }
        }.getOrDefault(emptyList())
    }

    suspend fun add(entry: HistoryEntry) = withContext(Dispatchers.IO) {
        val all = listOf(entry) + _entries.value
        val next = all.take(MAX_ENTRIES)
        all.drop(MAX_ENTRIES).forEach { dropped ->
            runCatching { File(dropped.audioPath).delete() }
        }
        persist(next)
        _entries.value = next
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        val target = _entries.value.firstOrNull { it.id == id }
        if (target != null) runCatching { File(target.audioPath).delete() }
        val next = _entries.value.filterNot { it.id == id }
        persist(next)
        _entries.value = next
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        _entries.value.forEach { runCatching { File(it.audioPath).delete() } }
        persist(emptyList())
        _entries.value = emptyList()
    }

    private fun persist(entries: List<HistoryEntry>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("id", entry.id)
                    put("createdAt", entry.createdAt)
                    put("text", entry.text)
                    put("voiceCaption", entry.voiceCaption)
                    put("styleCaption", entry.styleCaption)
                    put("referenceName", entry.referenceName ?: "")
                    put("engineLabel", entry.engineLabel)
                    put("durationMs", entry.durationMs)
                    put("audioPath", entry.audioPath)
                    put("isStub", entry.isStub)
                    put(
                        "globalTags",
                        JSONArray().apply { entry.globalTags.forEach { put(it) } },
                    )
                    entry.bodyPrompt?.let { put("bodyPrompt", it) }
                    put("selectedEngineLabel", entry.selectedEngineLabel)
                    put("codecLabel", entry.codecLabel)
                    entry.generationParams?.let { params ->
                        put(
                            "generationParams",
                            JSONObject().apply {
                                put("steps", params.steps)
                                put("cfgText", params.cfgText.toDouble())
                                put("cfgVoice", params.cfgVoice.toDouble())
                                put("cfgStyle", params.cfgStyle.toDouble())
                                put("cfgTag", params.cfgTag.toDouble())
                                put("durationScale", params.durationScale.toDouble())
                                put("seed", params.seed)
                            },
                        )
                    }
                },
            )
        }
        runCatching { file.writeText(array.toString()) }
    }

    fun newId(): String = UUID.randomUUID().toString()

    private fun JSONObject.toGenerationParams(): GenerationParams = GenerationParams(
        steps = optInt("steps", 12),
        cfgText = optDouble("cfgText", 3.0).toFloat(),
        cfgVoice = optDouble("cfgVoice", 3.0).toFloat(),
        cfgStyle = optDouble("cfgStyle", 5.0).toFloat(),
        cfgTag = optDouble("cfgTag", 5.0).toFloat(),
        durationScale = optDouble("durationScale", 1.0).toFloat(),
        seed = optInt("seed", 0),
    )

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return (0 until length()).mapNotNull { index ->
            optString(index).takeIf { it.isNotBlank() }
        }
    }

    private companion object {
        const val MAX_ENTRIES = 100
    }
}
