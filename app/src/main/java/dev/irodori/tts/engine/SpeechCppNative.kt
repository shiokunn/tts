package dev.irodori.tts.engine

/**
 * Thin JNI surface for speech.cpp. All blocking calls run on Dispatchers.IO from the
 * engine; this object owns no model state itself.
 */
object SpeechCppNative {

    private val libraryError: Throwable? = runCatching {
        System.loadLibrary("irodori_speech")
    }.exceptionOrNull()

    private val loaded: Boolean = libraryError == null

    val available: Boolean
        get() = loaded

    val loadFailure: String?
        get() = libraryError?.message ?: libraryError?.javaClass?.simpleName

    external fun nativeLoadModel(path: String, threads: Int, mode: Int): Long

    external fun nativeUnloadModel(handle: Long)

    /**
     * Retains the native handle (fails false once closing). Every successful
     * acquire must be balanced by [nativeRelease]. ensureLoaded hands out an
     * already-acquired reference; close() drops the owner reference async.
     */
    external fun nativeAcquire(handle: Long): Boolean

    external fun nativeRelease(handle: Long)

    /** Sets/unsets a process env var read by the native experiments (null unsets). */
    external fun nativeSetEnv(name: String, value: String?)

    external fun nativeCancel(handle: Long)

    external fun nativeSynthesize(
        handle: Long,
        text: String,
        voiceCaption: String,
        instructions: String,
        referenceWav: String?,
        steps: Int,
        cfgText: Float,
        cfgVoice: Float,
        cfgStyle: Float,
        cfgTag: Float,
        durationScale: Float,
        seed: Long,
        callback: Callback,
    ): Int

    external fun nativeSampleRate(handle: Long): Int

    /** Opt-in ggml per-op profiling (default off; one atomic load per node when off). */
    external fun nativeGgmlProfileSetEnabled(enabled: Boolean)

    external fun nativeGgmlProfileReset()

    /**
     * Delta ggml profile since the previous snapshot call: header line with
     * graphs/nodes/graphWallNs/barrierEstNs (derived) plus top ops by wall time
     * (wallNs = thread-0 node wall; threadNs = sum over threads, NOT wall).
     */
    external fun nativeGgmlProfileSnapshot(): String

    /** Model-kind facts from the file's own metadata, e.g. "arch=irodori-tts stepsDefault=4 takesCfgText=0". */
    external fun nativeModelInfo(handle: Long): String

    external fun nativeLastStatus(): Int

    /**
     * Directly measured stage timings of the last synthesis on this handle
     * (speech.cpp internal Stats via the timing patch), or "" when unavailable.
     * Format: "text=.. sampling=.. codec=.. firstAudio=.. tokens=.. frames=.. samples=.."
     */
    external fun nativeLastTiming(handle: Long): String

    external fun nativeLastError(): String

    external fun nativeLogTail(): String

    external fun nativeVersion(): String

    interface Callback {
        fun onAudio(samples: FloatArray)
        fun onProgress(done: Double)
    }

    fun statusName(status: Int): String = when (status) {
        0 -> "ok"
        1 -> "cancelled"
        -1 -> "invalid_argument"
        -2 -> "unsupported"
        -3 -> "out_of_range"
        -4 -> "model_file"
        -5 -> "device"
        -6 -> "out_of_memory"
        -7 -> "io"
        -8 -> "internal"
        else -> "unknown($status)"
    }

    fun errorMessage(prefix: String): String {
        val detail = if (loaded) runCatching { nativeLastError() }.getOrDefault("") else loadFailure.orEmpty()
        return if (detail.isBlank()) prefix else "$prefix: $detail"
    }
}
