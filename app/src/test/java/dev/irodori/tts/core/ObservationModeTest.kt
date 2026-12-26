package dev.irodori.tts.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ObservationModeTest {

    private val env = ObservationEnvironment(
        deviceClass = "MT6897/fuji/arm64-v8a",
        modelKey = "irodori-gguf:123456",
        engineId = ObservationFormat.STANDARD_ENGINE_ID,
        engineMode = ObservationFormat.STANDARD_ENGINE_MODE,
        engineVariant = ObservationFormat.STANDARD_VARIANT,
        codecVariant = ObservationFormat.STANDARD_CODEC,
        codecUpQ8 = false,
    )
    private val defaultParams = ObservationParams(
        steps = 0,
        cfgText = 3.0f,
        cfgVoice = 3.0f,
        cfgStyle = 5.0f,
        cfgTag = 5.0f,
        durationScale = 1.0f,
    )
    private var sequence = 0

    private fun nextId(): String = "test-${sequence++}"

    private fun observation(
        kind: ObservationKind,
        result: ObservationResult,
        elapsedMs: Long? = null,
        engineId: String = ObservationFormat.STANDARD_ENGINE_ID,
        engineMode: String = ObservationFormat.STANDARD_ENGINE_MODE,
        variant: String = ObservationFormat.STANDARD_VARIANT,
        codec: String = ObservationFormat.STANDARD_CODEC,
        upQ8: Boolean = false,
        threads: String = ObservationFormat.PRODUCTION_THREADS,
        workload: String = ObservationFormat.WORKLOAD_SPEECH_17,
        params: ObservationParams = defaultParams,
        id: String = nextId(),
        recordedAtMs: Long = 1_700_000_000_000L + sequence,
        errorCategory: String? = null,
    ) = PerformanceObservation(
        id = id,
        recordedAtMs = recordedAtMs,
        kind = kind,
        workload = workload,
        result = result,
        deviceClass = env.deviceClass,
        modelKey = env.modelKey,
        engineId = engineId,
        engineMode = engineMode,
        engineVariant = variant,
        codecVariant = codec,
        codecUpQ8 = upQ8,
        threads = threads,
        params = params,
        elapsedMs = elapsedMs,
        audioMs = elapsedMs?.let { 4000L },
        rtf = elapsedMs?.let { it / 4000.0 },
        cpuCores = elapsedMs?.let { 1.5 },
        errorCategory = errorCategory,
    )

    private fun warm(
        ms: Long,
        variant: String = ObservationFormat.STANDARD_VARIANT,
        codec: String = ObservationFormat.STANDARD_CODEC,
        threads: String = ObservationFormat.PRODUCTION_THREADS,
        workload: String = ObservationFormat.WORKLOAD_SPEECH_17,
        params: ObservationParams = defaultParams,
    ): PerformanceObservation = observation(
        kind = ObservationKind.BENCHMARK_WARM,
        result = ObservationResult.SUCCESS,
        elapsedMs = ms,
        variant = variant,
        codec = codec,
        threads = threads,
        workload = workload,
        params = params,
    )

    private fun benchmarkRun(
        result: ObservationResult,
        variant: String = ObservationFormat.STANDARD_VARIANT,
    ): PerformanceObservation = observation(
        kind = ObservationKind.BENCHMARK_RUN,
        result = result,
        variant = variant,
    )

    private fun tempDir(): File {
        val base = System.getProperty("java.io.tmpdir") ?: "/tmp"
        return File(base, "irodori-observation-test-${System.nanoTime()}").apply { mkdirs() }
    }

    @Test
    fun storeRoundTripsVersionedFormatAndDistinguishesResults() {
        val dir = tempDir()
        try {
            val file = File(dir, "performance.log")
            val store = ObservationStore(file)
            val results = listOf(
                ObservationResult.SUCCESS,
                ObservationResult.CANCELLED,
                ObservationResult.ERROR,
                ObservationResult.FALLBACK,
            )
            results.forEachIndexed { index, result ->
                store.upsert(
                    observation(
                        kind = ObservationKind.GENERATION,
                        result = result,
                        elapsedMs = if (result == ObservationResult.SUCCESS) 1234L else null,
                        errorCategory = if (result == ObservationResult.ERROR) "IllegalStateException" else null,
                        id = "id-$index",
                    ),
                )
            }
            val text = file.readText()
            assertTrue(text.startsWith(ObservationFormat.HEADER_LINE + "\n"))
            assertTrue(text.contains(ObservationFormat.LINE_PREFIX + "id=id-0"))
            assertFalse(text.contains("prose"))
            assertFalse(text.contains("caption"))
            assertEquals(4, ObservationStore(file).readAll().size)
            val loaded = ObservationStore(file).readAll()
            assertEquals(
                results,
                loaded.map { it.result },
            )
            assertEquals("IllegalStateException", loaded.first { it.result == ObservationResult.ERROR }.errorCategory)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun runningRecordFromPreviousProcessBecomesAbnormal() {
        val dir = tempDir()
        try {
            val file = File(dir, "performance.log")
            val store = ObservationStore(file)
            val obs = observation(ObservationKind.GENERATION, ObservationResult.RUNNING, id = "running-1")
            store.upsert(obs)
            assertEquals(
                "the active recorder's own store keeps RUNNING visible",
                ObservationResult.RUNNING,
                store.readAll().single().result,
            )
            // Constructing another store simulates a later process reading the file.
            val recovered = ObservationStore(file).readAll().single()
            assertEquals(ObservationResult.ABNORMAL, recovered.result)
            assertEquals("process_ended", recovered.errorCategory)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun corruptedAndTruncatedLinesAreSkippedWithoutLosingValidRecords() {
        val dir = tempDir()
        try {
            val file = File(dir, "performance.log")
            val valid = observation(ObservationKind.BENCHMARK_WARM, ObservationResult.SUCCESS, 1000L)
            val encoded = ObservationStore(file).apply { upsert(valid) }.let { file.readText() }
            val validLine = encoded.lineSequence().first { it.startsWith(ObservationFormat.LINE_PREFIX) }
            file.writeText(
                ObservationFormat.HEADER_LINE + "\n" +
                    validLine + "\n" +
                    "not-a-record\n" +
                    ObservationFormat.LINE_PREFIX + "id=broken\tkind=benchmark_warm\n" +
                    ObservationFormat.LINE_PREFIX + "id=truncated\tkind=benchmark_w",
            )
            assertEquals(listOf(valid.id), ObservationStore(file).readAll().map { it.id })
            assertEquals(listOf(valid.id), ObservationStore.decode(file.readText()).map { it.id })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun storePrunesOldestBeyondRecordCountAndByteLimits() {
        val dir = tempDir()
        try {
            val countFile = File(dir, "count.log")
            val countStore = ObservationStore(countFile, maxRecords = 3, maxBytes = 100_000)
            repeat(5) { index ->
                countStore.upsert(
                    observation(
                        ObservationKind.GENERATION,
                        ObservationResult.SUCCESS,
                        elapsedMs = 100L + index,
                        id = "count-$index",
                    ),
                )
            }
            assertEquals(listOf("count-2", "count-3", "count-4"), countStore.readAll().map { it.id })

            val byteFile = File(dir, "bytes.log")
            val byteStore = ObservationStore(byteFile, maxRecords = 100, maxBytes = 700)
            repeat(8) { index ->
                byteStore.upsert(
                    observation(
                        ObservationKind.GENERATION,
                        ObservationResult.ERROR,
                        id = "byte-$index-${"x".repeat(120)}",
                        errorCategory = "SomeException",
                    ),
                )
            }
            val retained = byteStore.readAll()
            assertTrue("oldest records are pruned", retained.size < 8)
            assertTrue(retained.isNotEmpty())
            assertTrue("newest record is retained", retained.last().id.startsWith("byte-7-"))
            assertTrue(
                "encoded replacement file fits within the cap",
                byteFile.readText().toByteArray(Charsets.UTF_8).size <= 700,
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun simpleColdAndAutoThreadMeasurementsNeverFeedRecommendation() {
        val dir = tempDir()
        try {
            val file = File(dir, "performance.log")
            val store = ObservationStore(file)
            repeat(5) {
                store.upsert(
                    observation(ObservationKind.BENCHMARK_COLD, ObservationResult.SUCCESS, 900L),
                )
                store.upsert(warm(800L, threads = "auto"))
            }
            val advisory = ObservationAdvisor.analyze(store.readAll(), env)
            assertEquals(AdvisoryVerdict.INSUFFICIENT_DATA, advisory.verdict)
            assertEquals(0, advisory.eligibleConfigCount)
            assertTrue(advisory.reason.contains("使用しません"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun insufficientWarmSamplesAreNotEnoughToJudge() {
        val obs = listOf(warm(1000L), warm(1010L), warm(990L), warm(1005L))
        val advisory = ObservationAdvisor.analyze(obs, env)
        assertEquals(AdvisoryVerdict.INSUFFICIENT_DATA, advisory.verdict)
        assertNotNull(advisory.baseline)
        assertEquals(4, advisory.baseline!!.validCount)
        assertTrue(advisory.reason.contains("4/5"))
    }

    @Test
    fun outlierIsCountedAndCanLeaveTooFewValidSamples() {
        val summary = RobustSummary.of(listOf(900L, 950L, 1000L, 1050L, 50_000L))
        assertEquals(5, summary.sampleCount)
        assertEquals(1, summary.outlierCount)
        assertEquals(4, summary.validCount)
        val advisory = ObservationAdvisor.analyze(
            listOf(
                warm(900L), warm(950L), warm(1000L), warm(1050L), warm(50_000L),
            ),
            env,
        )
        assertEquals(AdvisoryVerdict.INSUFFICIENT_DATA, advisory.verdict)
        assertEquals(1, advisory.baseline?.outlierCount)
        assertEquals(4, advisory.baseline?.validCount)
        assertTrue(advisory.reason.contains("外れ値 1 件"))
    }

    @Test
    fun comparableFasterConfigWithFiveValidSamplesBecomesCandidateWithReasonAndCounts() {
        val obs = buildList {
            listOf(1000L, 1020L, 980L, 1010L, 990L).forEach { add(warm(it)) }
            listOf(800L, 810L, 790L, 805L, 795L).forEach {
                add(warm(it, variant = "OPTIMIZED_GENERIC"))
            }
            repeat(5) { add(benchmarkRun(ObservationResult.SUCCESS)) }
            repeat(5) { add(benchmarkRun(ObservationResult.SUCCESS, variant = "OPTIMIZED_GENERIC")) }
        }
        val advisory = ObservationAdvisor.analyze(obs, env)
        assertEquals(AdvisoryVerdict.CANDIDATE, advisory.verdict)
        assertNotNull(advisory.baseline)
        assertNotNull(advisory.candidate)
        assertEquals(5, advisory.baseline!!.validCount)
        assertEquals(5, advisory.candidate!!.validCount)
        assertTrue(advisory.candidate!!.label.contains("Optimized Generic"))
        assertTrue(advisory.headline.contains("Optimized Generic"))
        assertTrue(advisory.reason.contains("n=5"))
        assertTrue(advisory.reason.contains("自動変更しません"))
        assertEquals(2, advisory.eligibleConfigCount)
        assertEquals(10, advisory.eligibleSampleCount)
    }

    @Test
    fun improvementBelowFivePercentKeepsCurrent() {
        val obs = buildList {
            listOf(1000L, 1020L, 980L, 1010L, 990L).forEach { add(warm(it)) }
            listOf(980L, 985L, 970L, 990L, 975L).forEach {
                add(warm(it, variant = "OPTIMIZED_GENERIC"))
            }
        }
        val advisory = ObservationAdvisor.analyze(obs, env)
        assertEquals(AdvisoryVerdict.KEEP_CURRENT, advisory.verdict)
        assertTrue(advisory.reason.contains("2."))
        assertTrue(advisory.reason.contains("5.0% 未満"))
    }

    @Test
    fun candidateWithWorseFailureRateIsNotRecommended() {
        val obs = buildList {
            listOf(1000L, 1020L, 980L, 1010L, 990L).forEach { add(warm(it)) }
            listOf(800L, 810L, 790L, 805L, 795L).forEach {
                add(warm(it, variant = "OPTIMIZED_GENERIC"))
            }
            // Baseline has no failure records; candidate has 2 successes and 2 failures.
            repeat(2) { add(benchmarkRun(ObservationResult.SUCCESS, variant = "OPTIMIZED_GENERIC")) }
            add(benchmarkRun(ObservationResult.ERROR, variant = "OPTIMIZED_GENERIC"))
            add(benchmarkRun(ObservationResult.CANCELLED, variant = "OPTIMIZED_GENERIC"))
        }
        val advisory = ObservationAdvisor.analyze(obs, env)
        assertEquals(AdvisoryVerdict.INSUFFICIENT_DATA, advisory.verdict)
        assertTrue(advisory.reason.contains("失敗率"))
    }

    @Test
    fun differentParamsOrThreadsAreNotMixedIntoTheSameComparison() {
        val differentSteps = defaultParams.copy(steps = 12)
        val obs = buildList {
            listOf(1000L, 1020L, 980L, 1010L, 990L).forEach { add(warm(it)) }
            listOf(500L, 510L, 490L, 505L, 495L).forEach {
                add(warm(it, variant = "OPTIMIZED_GENERIC", params = differentSteps))
            }
            // Same params as baseline but non-production threads: excluded as a candidate.
            listOf(500L, 510L, 490L, 505L, 495L).forEach {
                add(warm(it, variant = "OPTIMIZED_GENERIC", threads = "auto"))
            }
        }
        val advisory = ObservationAdvisor.analyze(obs, env)
        assertEquals(AdvisoryVerdict.INSUFFICIENT_DATA, advisory.verdict)
        assertEquals(1, advisory.eligibleConfigCount)
        assertTrue(advisory.reason.contains("別構成の有効サンプル"))
    }

    @Test
    fun fallbackAndNonSpeechGenerationsAreNeverSpeedSamples() {
        val obs = buildList {
            repeat(6) {
                add(
                    observation(
                        ObservationKind.GENERATION,
                        ObservationResult.FALLBACK,
                        elapsedMs = 500L,
                    ),
                )
            }
            listOf(1000L, 1020L, 980L, 1010L, 990L).forEach { add(warm(it)) }
        }
        val advisory = ObservationAdvisor.analyze(obs, env)
        assertEquals(AdvisoryVerdict.INSUFFICIENT_DATA, advisory.verdict)
        assertEquals(5, advisory.baseline?.validCount)
    }
}
