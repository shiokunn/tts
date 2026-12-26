package dev.irodori.tts.core

import dev.irodori.tts.engine.GenerationParams
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/**
 * Phase 5 performance observation model.
 *
 * This format intentionally has no field for prose, captions, reference audio, file names,
 * absolute paths or device identifiers. It is stored in a separate versioned file so the
 * existing settings and history persistence formats are untouched.
 */
object ObservationFormat {
    const val VERSION = 1
    const val HEADER_LINE = "irodori-observation\tversion=$VERSION"
    const val LINE_PREFIX = "v$VERSION\t"
    const val DEFAULT_MAX_RECORDS = 240
    const val DEFAULT_MAX_BYTES = 160 * 1024

    /** Only speech benchmarks with the production-default thread count are comparable. */
    const val PRODUCTION_THREADS = "4"
    const val MIN_VALID_SAMPLES = 5
    const val MIN_IMPROVEMENT = 0.05
    const val MAX_FAILURE_RATE_DELTA = 0.10

    const val WORKLOAD_SPEECH_17 = "speech17"
    const val WORKLOAD_SPEECH_53 = "speech53"
    const val WORKLOAD_GENERATION = "generation"

    const val STANDARD_ENGINE_ID = "irodori-v5-speechcpp"
    const val STANDARD_ENGINE_MODE = "AUTO"
    const val STANDARD_VARIANT = "DEFAULT"
    const val STANDARD_CODEC = "ORIGINAL"
}

enum class ObservationKind(val wire: String) {
    GENERATION("generation"),
    BENCHMARK_RUN("benchmark_run"),
    BENCHMARK_COLD("benchmark_cold"),
    BENCHMARK_WARM("benchmark_warm");

    companion object {
        fun fromWire(value: String): ObservationKind? = entries.firstOrNull { it.wire == value }
    }
}

enum class ObservationResult(val wire: String) {
    /** Persisted only while a job is active. On a later process load it becomes [ABNORMAL]. */
    RUNNING("running"),
    SUCCESS("success"),
    CANCELLED("cancelled"),
    ERROR("error"),
    FALLBACK("fallback"),
    ABNORMAL("abnormal");

    companion object {
        fun fromWire(value: String): ObservationResult? = entries.firstOrNull { it.wire == value }
    }
}

data class ObservationParams(
    val steps: Int,
    val cfgText: Float,
    val cfgVoice: Float,
    val cfgStyle: Float,
    val cfgTag: Float,
    val durationScale: Float,
) {
    /** Seed is deliberately omitted: it does not describe a stable performance condition. */
    fun canonical(): String = listOf(
        "steps=$steps",
        "cfgText=${formatFloat(cfgText)}",
        "cfgVoice=${formatFloat(cfgVoice)}",
        "cfgStyle=${formatFloat(cfgStyle)}",
        "cfgTag=${formatFloat(cfgTag)}",
        "durationScale=${formatFloat(durationScale)}",
    ).joinToString(",")

    companion object {
        fun from(params: GenerationParams): ObservationParams = ObservationParams(
            steps = params.steps,
            cfgText = params.cfgText,
            cfgVoice = params.cfgVoice,
            cfgStyle = params.cfgStyle,
            cfgTag = params.cfgTag,
            durationScale = params.durationScale,
        )

        private fun formatFloat(value: Float): String =
            String.format(Locale.US, "%.3f", value.coerceFinite())
    }
}

private fun Float.coerceFinite(): Float =
    if (isFinite()) this else 0f

data class ObservationEnvironment(
    /** Hardware class only (SoC/hardware/ABI); no serial, Android ID or advertising ID. */
    val deviceClass: String,
    /** Non-reversible model class/size descriptor; never a file name or path. */
    val modelKey: String,
    val engineId: String,
    val engineMode: String,
    val engineVariant: String,
    val codecVariant: String,
    val codecUpQ8: Boolean,
)

data class PerformanceObservation(
    val id: String,
    val recordedAtMs: Long,
    val kind: ObservationKind,
    /** "generation", "speech17" or "speech53". */
    val workload: String,
    val result: ObservationResult,
    val deviceClass: String,
    val modelKey: String,
    val engineId: String,
    val engineMode: String,
    val engineVariant: String,
    val codecVariant: String,
    val codecUpQ8: Boolean,
    val threads: String,
    val params: ObservationParams,
    val elapsedMs: Long? = null,
    val audioMs: Long? = null,
    val rtf: Double? = null,
    val cpuCores: Double? = null,
    /** Exception class name only; never an exception message or input text. */
    val errorCategory: String? = null,
) {
    val configKey: String
        get() = listOf(engineId, engineVariant, codecVariant, codecUpQ8.toString()).joinToString("|")

    val targetKey: String
        get() = listOf(deviceClass, modelKey, workload, params.canonical()).joinToString("|")
}

/**
 * Versioned line-oriented observation file.
 *
 * - Every file begins with a version header and every record line starts with `v1`.
 * - Each field is URL-encoded, so arbitrary text cannot break the record layout.
 * - Malformed or truncated lines are ignored while valid records are recovered.
 * - Writes go through a temp file and an atomic replace, so an interrupted save keeps the
 *   previous complete file.
 * - Oldest records are pruned when the record-count or byte cap would be exceeded.
 */
class ObservationStore(
    private val file: File,
    private val maxRecords: Int = ObservationFormat.DEFAULT_MAX_RECORDS,
    private val maxBytes: Int = ObservationFormat.DEFAULT_MAX_BYTES,
) {
    private val lock = Any()
    private var records: MutableList<PerformanceObservation>? = null

    init {
        require(maxRecords > 0) { "maxRecords must be positive" }
        require(maxBytes > 0) { "maxBytes must be positive" }
    }

    /**
     * A RUNNING record found on the first load of a new process cannot belong to a live job;
     * the previous process ended abnormally before writing a terminal result.
     */
    private fun ensureLoadedLocked() {
        if (records != null) return
        val loaded = runCatching {
            if (file.isFile) decode(file.readText(Charsets.UTF_8)) else emptyList()
        }.getOrDefault(emptyList())
        var changed = false
        val converted = loaded.map { observation ->
            if (observation.result == ObservationResult.RUNNING) {
                changed = true
                observation.copy(
                    result = ObservationResult.ABNORMAL,
                    errorCategory = "process_ended",
                )
            } else {
                observation
            }
        }.toMutableList()
        records = converted
        if (trimLocked()) changed = true
        if (changed) runCatching { persistLocked(converted) }
    }

    fun upsert(observation: PerformanceObservation) = synchronized(lock) {
        ensureLoadedLocked()
        val list = records!!
        val index = list.indexOfFirst { it.id == observation.id }
        if (index >= 0) {
            // A late "started" write must never downgrade an already recorded terminal result.
            if (observation.result == ObservationResult.RUNNING &&
                list[index].result != ObservationResult.RUNNING
            ) {
                return@synchronized
            }
            list[index] = observation
        } else {
            list.add(observation)
        }
        trimLocked()
        persistLocked(list)
    }

    fun readAll(): List<PerformanceObservation> = synchronized(lock) {
        ensureLoadedLocked()
        records!!.toList()
    }

    fun clear(): Boolean = synchronized(lock) {
        records = mutableListOf()
        runCatching {
            if (file.exists()) file.delete()
            val temp = tempFile()
            if (temp.exists()) temp.delete()
        }.isSuccess
    }

    /** Returns true if pruning changed the list. */
    private fun trimLocked(): Boolean {
        val list = records ?: return false
        val before = list.size
        while (list.size > maxRecords) list.removeAt(0)
        // Prune oldest until the complete encoded payload fits the byte cap. Always keep
        // the newest record even if a single record alone exceeds a tiny configured cap.
        while (list.size > 1 && encodedBytes(list) > maxBytes) list.removeAt(0)
        return list.size != before
    }

    private fun encodedBytes(list: List<PerformanceObservation>): Int =
        encode(list).toByteArray(Charsets.UTF_8).size

    private fun persistLocked(list: List<PerformanceObservation>) {
        val parent = file.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val temp = tempFile()
        try {
            temp.writeText(encode(list), Charsets.UTF_8)
            try {
                Files.move(
                    temp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: Exception) {
                Files.move(
                    temp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
        } finally {
            if (temp.exists()) runCatching { temp.delete() }
        }
    }

    private fun tempFile(): File = File(file.parentFile, "${file.name}.tmp")

    private fun encode(list: List<PerformanceObservation>): String = buildString {
        append(ObservationFormat.HEADER_LINE).append('\n')
        list.forEach { observation ->
            val p = observation.params
            val fields = buildList {
                add(field("id", observation.id))
                add(field("recordedAtMs", observation.recordedAtMs.toString()))
                add(field("kind", observation.kind.wire))
                add(field("workload", observation.workload))
                add(field("result", observation.result.wire))
                add(field("deviceClass", observation.deviceClass))
                add(field("modelKey", observation.modelKey))
                add(field("engineId", observation.engineId))
                add(field("engineMode", observation.engineMode))
                add(field("engineVariant", observation.engineVariant))
                add(field("codecVariant", observation.codecVariant))
                add(field("codecUpQ8", observation.codecUpQ8.toString()))
                add(field("threads", observation.threads))
                add(field("steps", p.steps.toString()))
                add(field("cfgText", p.cfgText.toString()))
                add(field("cfgVoice", p.cfgVoice.toString()))
                add(field("cfgStyle", p.cfgStyle.toString()))
                add(field("cfgTag", p.cfgTag.toString()))
                add(field("durationScale", p.durationScale.toString()))
                observation.elapsedMs?.let { add(field("elapsedMs", it.toString())) }
                observation.audioMs?.let { add(field("audioMs", it.toString())) }
                observation.rtf?.let { add(field("rtf", it.toString())) }
                observation.cpuCores?.let { add(field("cpuCores", it.toString())) }
                observation.errorCategory?.let { add(field("errorCategory", it)) }
            }
            append(ObservationFormat.LINE_PREFIX)
            append(fields.joinToString("\t"))
            append('\n')
        }
    }

    private fun field(key: String, value: String): String =
        "$key=${URLEncoder.encode(value, "UTF-8")}"

    companion object {
        /**
         * Recovers all valid v1 records. Unknown-version headers/lines, truncated tails,
         * malformed field maps and records with missing required fields are skipped.
         */
        fun decode(text: String): List<PerformanceObservation> {
            val out = mutableListOf<PerformanceObservation>()
            text.lineSequence().forEach { rawLine ->
                val line = rawLine.trimEnd('\r')
                if (!line.startsWith(ObservationFormat.LINE_PREFIX)) return@forEach
                val fields = decodeFields(line.removePrefix(ObservationFormat.LINE_PREFIX))
                    ?: return@forEach
                val observation = parseRecord(fields) ?: return@forEach
                if (out.none { it.id == observation.id }) out += observation
            }
            return out
        }

        private fun decodeFields(body: String): Map<String, String>? {
            if (body.isEmpty()) return null
            val result = HashMap<String, String>()
            for (item in body.split('\t')) {
                val separator = item.indexOf('=')
                if (separator <= 0) return null
                val key = item.substring(0, separator)
                val encoded = item.substring(separator + 1)
                val value = runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrNull()
                    ?: return null
                result[key] = value
            }
            return result
        }

        private fun parseRecord(fields: Map<String, String>): PerformanceObservation? {
            fun required(key: String): String? = fields[key]?.takeIf { it.isNotEmpty() }
            val id = required("id") ?: return null
            val recordedAt = required("recordedAtMs")?.toLongOrNull() ?: return null
            val kind = required("kind")?.let(ObservationKind::fromWire) ?: return null
            val workload = required("workload") ?: return null
            val result = required("result")?.let(ObservationResult::fromWire) ?: return null
            val deviceClass = required("deviceClass") ?: return null
            val modelKey = required("modelKey") ?: return null
            val engineId = required("engineId") ?: return null
            val engineMode = fields["engineMode"] ?: return null
            val engineVariant = fields["engineVariant"] ?: return null
            val codecVariant = fields["codecVariant"] ?: return null
            val codecUpQ8 = fields["codecUpQ8"]?.toBooleanStrictOrNull() ?: return null
            val threads = required("threads") ?: return null
            val steps = fields["steps"]?.toIntOrNull() ?: return null
            val cfgText = fields["cfgText"]?.toFiniteFloatOrNull() ?: return null
            val cfgVoice = fields["cfgVoice"]?.toFiniteFloatOrNull() ?: return null
            val cfgStyle = fields["cfgStyle"]?.toFiniteFloatOrNull() ?: return null
            val cfgTag = fields["cfgTag"]?.toFiniteFloatOrNull() ?: return null
            val durationScale = fields["durationScale"]?.toFiniteFloatOrNull() ?: return null
            return PerformanceObservation(
                id = id,
                recordedAtMs = recordedAt,
                kind = kind,
                workload = workload,
                result = result,
                deviceClass = deviceClass,
                modelKey = modelKey,
                engineId = engineId,
                engineMode = engineMode,
                engineVariant = engineVariant,
                codecVariant = codecVariant,
                codecUpQ8 = codecUpQ8,
                threads = threads,
                params = ObservationParams(
                    steps = steps,
                    cfgText = cfgText,
                    cfgVoice = cfgVoice,
                    cfgStyle = cfgStyle,
                    cfgTag = cfgTag,
                    durationScale = durationScale,
                ),
                elapsedMs = fields["elapsedMs"]?.toLongOrNull(),
                audioMs = fields["audioMs"]?.toLongOrNull(),
                rtf = fields["rtf"]?.toDoubleOrNull()?.takeIf { it.isFinite() },
                cpuCores = fields["cpuCores"]?.toDoubleOrNull()?.takeIf { it.isFinite() },
                errorCategory = fields["errorCategory"]?.takeIf { it.isNotEmpty() },
            )
        }

        private fun String.toFiniteFloatOrNull(): Float? =
            toFloatOrNull()?.takeIf { it.isFinite() }

        fun isStandardConfig(observation: PerformanceObservation): Boolean =
            observation.engineId == ObservationFormat.STANDARD_ENGINE_ID &&
                observation.engineMode in setOf("AUTO", "SPEECH_CPP") &&
                observation.engineVariant == ObservationFormat.STANDARD_VARIANT &&
                observation.codecVariant == ObservationFormat.STANDARD_CODEC &&
                !observation.codecUpQ8
    }
}

/** Robust summary used for comparable warm benchmark groups. */
data class RobustSummary(
    val sampleCount: Int,
    val validCount: Int,
    val outlierCount: Int,
    val medianMs: Double?,
    val iqrMs: Double?,
) {
    companion object {
        fun of(values: List<Long>): RobustSummary {
            if (values.isEmpty()) return RobustSummary(0, 0, 0, null, null)
            val sorted = values.sorted().map { it.toDouble() }
            val median = medianOf(sorted)
            val deviations = sorted.map { abs(it - median) }.sorted()
            val mad = medianOf(deviations)
            val outliers: Set<Int> = if (sorted.size >= 4 && mad > 0.0) {
                val limit = 3.0 * 1.4826 * mad
                sorted.mapIndexedNotNull { index, value ->
                    if (abs(value - median) > limit) index else null
                }.toSet()
            } else {
                emptySet()
            }
            val valid = sorted.filterIndexed { index, _ -> index !in outliers }
            return RobustSummary(
                sampleCount = values.size,
                validCount = valid.size,
                outlierCount = outliers.size,
                medianMs = if (valid.isNotEmpty()) medianOf(valid) else null,
                iqrMs = if (valid.size >= 2) {
                    percentile(valid, 0.75) - percentile(valid, 0.25)
                } else {
                    null
                },
            )
        }

        private fun medianOf(sorted: List<Double>): Double {
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
        }

        private fun percentile(sorted: List<Double>, fraction: Double): Double {
            if (sorted.size == 1) return sorted[0]
            val position = (sorted.size - 1) * fraction
            val lower = position.toInt()
            val upper = lower + 1
            val weight = position - lower
            return sorted[lower] * (1.0 - weight) + sorted[upper.coerceAtMost(sorted.lastIndex)] * weight
        }
    }
}

enum class AdvisoryVerdict {
    INSUFFICIENT_DATA,
    KEEP_CURRENT,
    CANDIDATE,
}

data class ConfigPerformance(
    val configKey: String,
    val label: String,
    val isStandard: Boolean,
    val successCount: Int,
    val validCount: Int,
    val outlierCount: Int,
    val medianMs: Double?,
    val iqrMs: Double?,
    val invocationCount: Int,
    val failureCount: Int,
    val failureRate: Double?,
) {
    val eligible: Boolean
        get() = validCount >= ObservationFormat.MIN_VALID_SAMPLES && medianMs != null
}

data class ObservationAdvisory(
    val verdict: AdvisoryVerdict,
    val headline: String,
    val reason: String,
    val baseline: ConfigPerformance? = null,
    val candidate: ConfigPerformance? = null,
    val eligibleConfigCount: Int = 0,
    val eligibleSampleCount: Int = 0,
    val totalRecords: Int = 0,
    val scopeDescription: String? = null,
)

object ObservationAdvisor {

    fun analyze(
        records: List<PerformanceObservation>,
        environment: ObservationEnvironment,
    ): ObservationAdvisory {
        val currentZone = "${environment.deviceClass}|${environment.modelKey}|"
        val speechWorkloads = setOf(
            ObservationFormat.WORKLOAD_SPEECH_17,
            ObservationFormat.WORKLOAD_SPEECH_53,
        )
        // Comparable warm samples: production thread count, successful benchmark warm runs
        // with usable wall time. Generation, cold runs, simple 1-run checks, error/cancel/
        // fallback records and auto-thread measurements are never used as speed samples.
        val warmSamples = records.filter { observation ->
            observation.kind == ObservationKind.BENCHMARK_WARM &&
                observation.result == ObservationResult.SUCCESS &&
                observation.threads == ObservationFormat.PRODUCTION_THREADS &&
                observation.workload in speechWorkloads &&
                (observation.elapsedMs ?: 0L) > 0L
        }
        val invocations = records.filter { observation ->
            observation.kind == ObservationKind.BENCHMARK_RUN &&
                observation.threads == ObservationFormat.PRODUCTION_THREADS &&
                observation.workload in speechWorkloads &&
                observation.result != ObservationResult.RUNNING
        }

        val imported = records.isNotEmpty() && records.none { it.targetKey.startsWith(currentZone) }
        val zoneWarm = warmSamples.filter { it.targetKey.startsWith(currentZone) }
        val zoneInvocations = invocations.filter { it.targetKey.startsWith(currentZone) }
        val nonProductionThreadWarmCount = records.count { observation ->
            observation.kind == ObservationKind.BENCHMARK_WARM &&
                observation.result == ObservationResult.SUCCESS &&
                observation.targetKey.startsWith(currentZone) &&
                observation.threads != ObservationFormat.PRODUCTION_THREADS &&
                (observation.elapsedMs ?: 0L) > 0L &&
                observation.workload in speechWorkloads
        }
        val coldCount = records.count { observation ->
            observation.kind == ObservationKind.BENCHMARK_COLD &&
                observation.result == ObservationResult.SUCCESS &&
                observation.targetKey.startsWith(currentZone) &&
                observation.workload in speechWorkloads
        }

        if (zoneWarm.isEmpty()) {
            val reason = when {
                imported -> "この端末・モデルで比較可能な計測履歴がありません。"
                coldCount > 0 || nonProductionThreadWarmCount > 0 ->
                    "推薦判定には本番4スレッドの詳細ベンチマーク（warm）が必要です。" +
                        "簡易17字1回・cold・自動スレッドの結果は速度判定に使用しません。"
                records.any { it.kind == ObservationKind.GENERATION } ->
                    "通常生成の履歴は参考情報であり、構成比較の速度判定には使用しません。" +
                        "同一条件の詳細ベンチマーク（warm）を実行してください。"
                else -> "比較可能な計測履歴がまだありません。"
            }
            return ObservationAdvisory(
                verdict = AdvisoryVerdict.INSUFFICIENT_DATA,
                headline = "判断不能（計測不足）",
                reason = reason,
                totalRecords = records.size,
            )
        }

        // Pick the cohort with the most comparable warm samples for this device/model.
        val cohort = zoneWarm.groupBy { it.targetKey }
            .maxByOrNull { (_, values) -> values.size }!!
        val targetKey = cohort.key
        val cohortSamples = cohort.value
        val cohortInvocations = zoneInvocations.filter { it.targetKey == targetKey }

        val groups = cohortSamples.groupBy { it.configKey }
        val performances = groups.map { (configKey, samples) ->
            val summary = RobustSummary.of(samples.mapNotNull { it.elapsedMs })
            val inv = cohortInvocations.filter { it.configKey == configKey }
            val failures = inv.count { it.result != ObservationResult.SUCCESS }
            ConfigPerformance(
                configKey = configKey,
                label = samples.first().let { configLabel(it) },
                isStandard = samples.first().let(ObservationStore::isStandardConfig),
                successCount = summary.sampleCount,
                validCount = summary.validCount,
                outlierCount = summary.outlierCount,
                medianMs = summary.medianMs,
                iqrMs = summary.iqrMs,
                invocationCount = inv.size,
                failureCount = failures,
                failureRate = if (inv.isNotEmpty()) failures.toDouble() / inv.size else null,
            )
        }.sortedWith(
            compareByDescending<ConfigPerformance> { it.isStandard }
                .thenByDescending { it.validCount }
                .thenBy { it.label },
        )

        val eligible = performances.filter { it.eligible }
        val baseline = eligible.firstOrNull { it.isStandard }
        val scope = cohortSamples.first().let { scopeDescription(it) }
        val eligibleSampleCount = eligible.sumOf { it.validCount }
        if (baseline == null) {
            val standardSamples = performances.firstOrNull { it.isStandard }
            val reason = if (standardSamples == null) {
                "同じ条件で標準構成（Default Irodori / Original）の warm 成功サンプルがありません。"
            } else {
                "標準構成の有効サンプルが不足しています（外れ値除外後 ${standardSamples.validCount}/" +
                    "${ObservationFormat.MIN_VALID_SAMPLES}、元 ${standardSamples.successCount} 件、" +
                    "外れ値 ${standardSamples.outlierCount} 件）。"
            }
            return ObservationAdvisory(
                verdict = AdvisoryVerdict.INSUFFICIENT_DATA,
                headline = "判断不能（計測不足）",
                reason = reason,
                baseline = standardSamples,
                eligibleConfigCount = eligible.size,
                eligibleSampleCount = eligibleSampleCount,
                totalRecords = records.size,
                scopeDescription = scope,
            )
        }

        val baselineFailure = baseline.failureRate ?: 0.0
        val candidates = eligible
            .filter { it.configKey != baseline.configKey && !isFallbackEngine(it.configKey) }
            .filter { candidate ->
                val candidateFailure = candidate.failureRate ?: 0.0
                candidateFailure <= baselineFailure + ObservationFormat.MAX_FAILURE_RATE_DELTA
            }
            .filter { it.medianMs != null && baseline.medianMs != null }
            .sortedBy { it.medianMs }

        if (candidates.isEmpty()) {
            val otherEligible = eligible.count { it.configKey != baseline.configKey }
            val reason = if (otherEligible == 0) {
                "標準構成の有効サンプルは ${baseline.validCount} 件ありますが、" +
                    "比較対象となる別構成の有効サンプルが ${ObservationFormat.MIN_VALID_SAMPLES} 件以上ありません。"
            } else {
                "有効サンプルが揃った別構成はありますが、失敗率が基準より大きく悪化しているため推薦しません。"
            }
            return ObservationAdvisory(
                verdict = AdvisoryVerdict.INSUFFICIENT_DATA,
                headline = "判断不能（比較不足）",
                reason = reason,
                baseline = baseline,
                eligibleConfigCount = eligible.size,
                eligibleSampleCount = eligibleSampleCount,
                totalRecords = records.size,
                scopeDescription = scope,
            )
        }

        val best = candidates.first()
        val bestMedian = best.medianMs!!
        val baselineMedian = baseline.medianMs!!
        val improvement = 1.0 - bestMedian / baselineMedian
        if (improvement < ObservationFormat.MIN_IMPROVEMENT) {
            return ObservationAdvisory(
                verdict = AdvisoryVerdict.KEEP_CURRENT,
                headline = "現行構成を維持",
                reason = "比較可能な候補 ${candidates.size} 件を確認しましたが、" +
                    "最短候補 ${best.label}（中央値 ${formatMs(bestMedian)}ms, n=${best.validCount}）でも" +
                    "基準 ${formatMs(baselineMedian)}ms に対する改善が " +
                    "${String.format(Locale.US, "%.1f", improvement * 100)}%（基準 5.0% 未満）です。",
                baseline = baseline,
                candidate = best,
                eligibleConfigCount = eligible.size,
                eligibleSampleCount = eligibleSampleCount,
                totalRecords = records.size,
                scopeDescription = scope,
            )
        }

        val reason = buildString {
            append("同一条件（").append(scope).append("）で")
            append("基準 ").append(baseline.label)
            append(" 中央値 ").append(formatMs(baselineMedian)).append("ms")
            append("（有効 n=").append(baseline.validCount)
            append(" / 元 ").append(baseline.successCount)
            append(" / 外れ値 ").append(baseline.outlierCount)
            append(" / IQR ").append(formatIqr(baseline.iqrMs))
            append(" / 失敗率 ").append(formatRate(baseline.failureRate)).append("）より、")
            append("候補 ").append(best.label)
            append(" 中央値 ").append(formatMs(bestMedian)).append("ms")
            append("（有効 n=").append(best.validCount)
            append(" / 元 ").append(best.successCount)
            append(" / 外れ値 ").append(best.outlierCount)
            append(" / IQR ").append(formatIqr(best.iqrMs))
            append(" / 失敗率 ").append(formatRate(best.failureRate)).append("）が ")
            append(String.format(Locale.US, "%.1f", improvement * 100)).append("% 速い結果です。")
            append("設定は自動変更しません。内容を確認し、必要な場合のみ手動で変更してください。")
        }
        return ObservationAdvisory(
            verdict = AdvisoryVerdict.CANDIDATE,
            headline = "候補: ${best.label}",
            reason = reason,
            baseline = baseline,
            candidate = best,
            eligibleConfigCount = eligible.size,
            eligibleSampleCount = eligibleSampleCount,
            totalRecords = records.size,
            scopeDescription = scope,
        )
    }

    private fun isFallbackEngine(configKey: String): Boolean {
        val engineId = configKey.substringBefore('|')
        return engineId == "irodori-stub" || engineId == "system-tts"
    }

    fun configLabel(observation: PerformanceObservation): String {
        val engine = when (observation.engineId) {
            ObservationFormat.STANDARD_ENGINE_ID -> "speech.cpp Irodori"
            "zonos3-mini-crispasr" -> "ZONOS3-Mini"
            "irodori-stub", "system-tts" -> "端末TTS"
            else -> observation.engineId.ifBlank { "不明なエンジン" }
        }
        val variant = when (observation.engineVariant) {
            "DEFAULT" -> "Default"
            "OPTIMIZED_GENERIC" -> "Optimized Generic"
            "OPTIMIZED_ARROWS_ALPHA" -> "Optimized arrows Alpha"
            else -> observation.engineVariant.ifBlank { "?" }
        }
        val codec = when (observation.codecVariant) {
            "ORIGINAL" -> "Original"
            "OPTIMIZED_ORIGINAL" -> "Optimized Original"
            "W768_48K_Q8" -> "w768-48k Q8"
            else -> observation.codecVariant.ifBlank { "?" }
        }
        val upQ8 = if (observation.codecUpQ8) " + UP_Q8" else ""
        return "$engine / $variant / $codec$upQ8"
    }

    private fun scopeDescription(observation: PerformanceObservation): String {
        val workload = when (observation.workload) {
            ObservationFormat.WORKLOAD_SPEECH_17 -> "固定17字"
            ObservationFormat.WORKLOAD_SPEECH_53 -> "固定53字"
            else -> observation.workload
        }
        val steps = if (observation.params.steps == 0) "Steps 自動" else "Steps ${observation.params.steps}"
        return "$workload / $steps / 長さ倍率 ${String.format(Locale.US, "%.2f", observation.params.durationScale)} / " +
            "${observation.threads}スレッド"
    }

    private fun formatMs(value: Double): String = String.format(Locale.US, "%.0f", max(0.0, value))

    private fun formatIqr(value: Double?): String =
        if (value == null || !value.isFinite()) "—" else String.format(Locale.US, "%.0fms", value)

    private fun formatRate(value: Double?): String =
        if (value == null) "—" else String.format(Locale.US, "%.1f%%", value * 100.0)
}
