package dev.irodori.tts.core

import dev.irodori.tts.engine.GenerationParams
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One generation event in the shareable diagnostics log. It intentionally has no field for
 * prose, voice/style captions or reference audio: only engine/codec/model metadata,
 * inference parameters, timings, RTF, memory, fallback reasons and errors.
 */
data class DiagnosticsEvent(
    val timestampMs: Long = System.currentTimeMillis(),
    val kind: String,
    val selectedEngine: String,
    val actualEngine: String,
    val codec: String,
    val modelInfo: String,
    val params: GenerationParams? = null,
    val timings: List<String> = emptyList(),
    val rtf: String = "?",
    val memory: String = "",
    val fallbackReason: String = "",
    val error: String? = null,
    val extra: List<String> = emptyList(),
)

object DiagnosticsFormatter {
    private val timeFormat = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US) }

    fun format(event: DiagnosticsEvent): String = buildString {
        append('[').append(timeFormat.get()?.format(Date(event.timestampMs)) ?: event.timestampMs).append("] ")
        append(event.kind).append('\n')
        if (event.kind.startsWith("playback.")) {
            // Playback diagnostics are lifecycle/timing events, not inference runs.
            event.extra.forEach { append("  ").append(it).append('\n') }
            event.error?.let {
                append("  error=").append(it.replace('\n', ' ')).append('\n')
            }
            return@buildString
        }
        append("  selected_engine=").append(event.selectedEngine.ifBlank { "?" }).append('\n')
        append("  actual_engine=").append(event.actualEngine.ifBlank { "?" }).append('\n')
        append("  codec=").append(event.codec.ifBlank { "?" }).append('\n')
        append("  model_info=").append(event.modelInfo.ifBlank { "?" }).append('\n')
        event.params?.let { p ->
            append("  params=steps:").append(p.steps)
                .append(",cfgText:").append(p.cfgText)
                .append(",cfgVoice:").append(p.cfgVoice)
                .append(",cfgStyle:").append(p.cfgStyle)
                .append(",cfgTag:").append(p.cfgTag)
                .append(",durationScale:").append(p.durationScale)
                .append(",seed:").append(p.seed)
                .append('\n')
        }
        if (event.timings.isNotEmpty()) {
            append("  timings:\n")
            event.timings.forEach { append("    - ").append(it).append('\n') }
        }
        append("  rtf=").append(event.rtf).append('\n')
        if (event.memory.isNotBlank()) append("  memory=").append(event.memory).append('\n')
        if (event.fallbackReason.isNotBlank()) {
            append("  fallback_reason=").append(event.fallbackReason).append('\n')
        }
        event.error?.let { append("  error=").append(it.replace('\n', ' ')).append('\n') }
        event.extra.forEach { append("  ").append(it).append('\n') }
    }

    fun extractRtf(notes: List<String>): String =
        notes.firstNotNullOfOrNull { Regex("rtf\\(synth\\)=([0-9.?]+)").find(it)?.groupValues?.get(1) }
            ?: "?"
}

/** Lightweight process memory snapshot for diagnostics (no Android API needed). */
object ProcessMemory {
    fun summary(): String {
        val status = runCatching { File("/proc/self/status").readText() }.getOrDefault("")
        val rss = Regex("(?m)^VmRSS:\\s*(.+)$").find(status)?.groupValues?.get(1)?.trim()
        val hwm = Regex("(?m)^VmHWM:\\s*(.+)$").find(status)?.groupValues?.get(1)?.trim()
        return buildString {
            if (rss != null) append("rss=").append(rss)
            if (hwm != null) {
                if (isNotEmpty()) append(", ")
                append("peak=").append(hwm)
            }
        }.ifBlank { "memory=unknown" }
    }
}
