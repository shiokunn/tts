package dev.irodori.tts.engine

/**
 * JNI surface for CrispASR's zonos3 backend (ZONOS3-Mini), in its own shared library
 * (`libirodori_zonos.so`) because CrispASR vendors a separate ggml fork.
 * Blocking calls run on Dispatchers.IO from the engine.
 */
object ZonosNative {

    private val libraryError: Throwable? = runCatching {
        System.loadLibrary("irodori_zonos")
    }.exceptionOrNull()

    private val loaded: Boolean = libraryError == null

    val available: Boolean
        get() = loaded

    val loadFailure: String?
        get() = libraryError?.message ?: libraryError?.javaClass?.simpleName

    external fun nativeLoadModel(backbonePath: String, codecPath: String, threads: Int): Long

    external fun nativeUnloadModel(handle: Long)

    external fun nativeCancel(handle: Long)

    external fun nativeSynthesize(
        handle: Long,
        text: String,
        seed: Long,
        callback: Callback,
    ): Int

    /** EXPERIMENT (default OFF): split generate/decode phases; cancel point between them. */
    external fun nativeSynthesizeSplit(
        handle: Long,
        text: String,
        seed: Long,
        callback: Callback,
    ): Int

    external fun nativeSampleRate(handle: Long): Int

    external fun nativeLastStatus(): Int

    external fun nativeLastError(): String

    interface Callback {
        fun onAudio(samples: FloatArray)
    }

    fun errorMessage(prefix: String): String {
        val detail = if (loaded) runCatching { nativeLastError() }.getOrDefault("") else loadFailure.orEmpty()
        return if (detail.isBlank()) prefix else "$prefix: $detail"
    }
}
