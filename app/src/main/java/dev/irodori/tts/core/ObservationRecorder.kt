package dev.irodori.tts.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

data class ObservationSnapshot(
    val observations: List<PerformanceObservation>,
    val advisory: ObservationAdvisory,
)

/**
 * Asynchronous, non-blocking writer for the Phase 5 observation log.
 *
 * Recording never runs on the caller's thread: metadata is captured synchronously, then the
 * file operation is serialized on Dispatchers.IO. A failed observation save is swallowed so
 * it can never break generation or playback. Measurement itself is never started from here.
 */
class ObservationRecorder(
    private val store: ObservationStore,
    private val environment: () -> ObservationEnvironment,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val ioMutex = Mutex()
    private val pending = ConcurrentHashMap<String, PerformanceObservation>()
    private val sequence = AtomicLong(0L)

    private fun newId(now: Long): String = "$now-${sequence.incrementAndGet()}"

    private fun launchWrite(block: () -> Unit) {
        scope.launch {
            ioMutex.withLock {
                runCatching(block)
            }
        }
    }

    private fun begin(
        kind: ObservationKind,
        workload: String,
        params: ObservationParams,
        engineIdOverride: String?,
        threads: String,
    ): String {
        val now = clock()
        val id = newId(now)
        val env = environment()
        val observation = PerformanceObservation(
            id = id,
            recordedAtMs = now,
            kind = kind,
            workload = workload,
            result = ObservationResult.RUNNING,
            deviceClass = env.deviceClass,
            modelKey = env.modelKey,
            engineId = engineIdOverride ?: env.engineId,
            engineMode = env.engineMode,
            engineVariant = env.engineVariant,
            codecVariant = env.codecVariant,
            codecUpQ8 = env.codecUpQ8,
            threads = threads,
            params = params,
        )
        pending[id] = observation
        launchWrite { store.upsert(observation) }
        return id
    }

    /** Starts a generation observation record. No prompt/caption/reference is accepted. */
    fun beginGeneration(params: ObservationParams): String = begin(
        kind = ObservationKind.GENERATION,
        workload = ObservationFormat.WORKLOAD_GENERATION,
        params = params,
        engineIdOverride = null,
        threads = ObservationFormat.PRODUCTION_THREADS,
    )

    /** Starts a benchmark invocation record. It becomes ABNORMAL if the process dies. */
    fun beginBenchmarkRun(
        workload: String,
        params: ObservationParams,
        engineId: String,
        threads: String,
    ): String = begin(
        kind = ObservationKind.BENCHMARK_RUN,
        workload = workload,
        params = params,
        engineIdOverride = engineId,
        threads = threads,
    )

    fun finish(
        id: String,
        result: ObservationResult,
        elapsedMs: Long? = null,
        audioMs: Long? = null,
        rtf: Double? = null,
        cpuCores: Double? = null,
        errorCategory: String? = null,
        actualEngineId: String? = null,
    ) {
        val base = pending.remove(id) ?: return
        val finished = base.copy(
            result = result,
            elapsedMs = elapsedMs ?: base.elapsedMs,
            audioMs = audioMs ?: base.audioMs,
            rtf = rtf ?: base.rtf,
            cpuCores = cpuCores ?: base.cpuCores,
            errorCategory = errorCategory?.takeIf { it.isNotBlank() }?.take(64),
            engineId = actualEngineId?.takeIf { it.isNotBlank() } ?: base.engineId,
        )
        launchWrite { store.upsert(finished) }
    }

    /**
     * Records one completed benchmark speech run. Only BENCHMARK_WARM samples on the
     * production thread count can feed the advisor; cold/simple samples stay as evidence.
     */
    fun recordBenchmarkSample(
        kind: ObservationKind,
        workload: String,
        params: ObservationParams,
        engineId: String,
        threads: String,
        elapsedMs: Long,
        audioMs: Long?,
        rtf: Double?,
        cpuCores: Double?,
    ) {
        require(kind == ObservationKind.BENCHMARK_COLD || kind == ObservationKind.BENCHMARK_WARM)
        val now = clock()
        val env = environment()
        val observation = PerformanceObservation(
            id = newId(now),
            recordedAtMs = now,
            kind = kind,
            workload = workload,
            result = ObservationResult.SUCCESS,
            deviceClass = env.deviceClass,
            modelKey = env.modelKey,
            engineId = engineId,
            engineMode = env.engineMode,
            engineVariant = env.engineVariant,
            codecVariant = env.codecVariant,
            codecUpQ8 = env.codecUpQ8,
            threads = threads,
            params = params,
            elapsedMs = elapsedMs.takeIf { it > 0L },
            audioMs = audioMs?.takeIf { it > 0L },
            rtf = rtf?.takeIf { it.isFinite() && it > 0.0 },
            cpuCores = cpuCores?.takeIf { it.isFinite() && it > 0.0 },
        )
        launchWrite { store.upsert(observation) }
    }

    /** Waits for queued writes and returns a consistent snapshot for the observation UI. */
    suspend fun snapshot(): ObservationSnapshot = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            val observations = store.readAll()
            val advisory = ObservationAdvisor.analyze(observations, environment())
            ObservationSnapshot(observations, advisory)
        }
    }

    suspend fun clear(): Boolean = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            runCatching { store.clear() }.getOrDefault(false)
        }
    }
}
