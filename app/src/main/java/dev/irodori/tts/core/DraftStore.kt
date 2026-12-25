package dev.irodori.tts.core

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class DraftSnapshot(
    val step: Int = 1,
    val body: String = "",
    val globalTags: List<String> = emptyList(),
    val placements: List<TagPlacement> = emptyList(),
    val voiceCaption: String = "",
    val styleCaption: String = "",
    val legacyUnsupportedTags: Boolean = false,
    val tagsSkipped: Boolean = false,
)

/**
 * Persists the STEP1-3 draft separately from history and settings so process death or
 * navigation never loses prose, placed tags or captions. Versioned JSON; unknown/failed
 * reads fall back to a fresh draft without touching existing history/settings/model data.
 */
class DraftStore(context: Context) {

    private val prefs = context.getSharedPreferences("irodori_draft", Context.MODE_PRIVATE)

    fun load(): DraftSnapshot {
        val raw = prefs.getString(KEY_DRAFT, null) ?: return DraftSnapshot()
        return runCatching {
            val obj = JSONObject(raw)
            val placements = mutableListOf<TagPlacement>()
            val arr = obj.optJSONArray("placements") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val kind = runCatching { PlacementKind.valueOf(p.optString("kind")) }
                    .getOrDefault(PlacementKind.INLINE)
                val status = runCatching { PlacementStatus.valueOf(p.optString("status")) }
                    .getOrDefault(PlacementStatus.ACTIVE)
                placements += TagPlacement(
                    id = p.optLong("id", i + 1L),
                    kind = kind,
                    payload = p.optString("payload"),
                    start = p.optInt("start", 0),
                    end = p.optInt("end", 0),
                    parentId = if (p.has("parentId") && !p.isNull("parentId")) p.optLong("parentId") else null,
                    status = status,
                )
            }
            DraftSnapshot(
                step = obj.optInt("step", 1).coerceIn(1, 3),
                body = obj.optString("body", ""),
                globalTags = (obj.optJSONArray("globalTags") ?: JSONArray()).let { tags ->
                    (0 until tags.length()).mapNotNull { tags.optString(it).takeIf(String::isNotBlank) }
                },
                placements = placements,
                voiceCaption = obj.optString("voiceCaption", ""),
                styleCaption = obj.optString("styleCaption", ""),
                legacyUnsupportedTags = obj.optBoolean("legacyUnsupportedTags", false),
                tagsSkipped = obj.optBoolean("tagsSkipped", false),
            )
        }.getOrDefault(DraftSnapshot())
    }

    fun save(snapshot: DraftSnapshot) {
        runCatching {
            val obj = JSONObject().apply {
                put("version", 1)
                put("step", snapshot.step.coerceIn(1, 3))
                put("body", snapshot.body)
                put("globalTags", JSONArray().apply { snapshot.globalTags.forEach { put(it) } })
                put(
                    "placements",
                    JSONArray().apply {
                        snapshot.placements.forEach { p ->
                            put(
                                JSONObject().apply {
                                    put("id", p.id)
                                    put("kind", p.kind.name)
                                    put("payload", p.payload)
                                    put("start", p.start)
                                    put("end", p.end)
                                    p.parentId?.let { put("parentId", it) }
                                    put("status", p.status.name)
                                },
                            )
                        }
                    },
                )
                put("voiceCaption", snapshot.voiceCaption)
                put("styleCaption", snapshot.styleCaption)
                put("legacyUnsupportedTags", snapshot.legacyUnsupportedTags)
                put("tagsSkipped", snapshot.tagsSkipped)
            }
            prefs.edit().putString(KEY_DRAFT, obj.toString()).apply()
        }
    }

    private companion object {
        const val KEY_DRAFT = "draft_v1"
    }
}
