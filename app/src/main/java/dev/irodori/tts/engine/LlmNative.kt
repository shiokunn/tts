package dev.irodori.tts.engine

/** Streaming sink for [LlmNative.nativeGenerate]; called once per generated token. */
interface LlmTokenCallback {
    fun onToken(text: String)
}

/**
 * JNI binding for libirodori_llm.so (llama.cpp). All functions block; call from a
 * background dispatcher. Generation is serialized natively (single context).
 */
object LlmNative {

    val available: Boolean = try {
        System.loadLibrary("irodori_llm")
        true
    } catch (t: Throwable) {
        false
    }

    /** Loads the model at [path] (threads <= 0 = auto). Returns "" on success, otherwise an error message. */
    external fun nativeLoad(path: String, threads: Int): String

    external fun nativeUnload()

    external fun nativeIsLoaded(): Boolean

    /**
     * Runs one chat completion (system + user) with thinking disabled.
     * Returns the full generated text; check [nativeLastStatus] afterwards
     * (0 = ok, 1 = cancelled, <0 = error with [nativeLastError]).
     */
    external fun nativeGenerate(
        system: String,
        user: String,
        maxTokens: Int,
        temperature: Float,
        callback: LlmTokenCallback?,
        /** Experiment (default false): reuse the previous prompt's KV prefix. */
        reusePrefix: Boolean = false,
    ): String

    external fun nativeCancel()

    /** Logits of the last prompt token of the most recent generate (empty if none). */
    external fun nativeLastPromptLogits(): FloatArray

    external fun nativeLastStatus(): Int

    external fun nativeLastError(): String
}
