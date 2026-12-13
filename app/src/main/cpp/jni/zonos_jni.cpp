// JNI over CrispASR's zonos3_tts backend (ZONOS3-Mini).
//
// Built as its own shared library (libirodori_zonos.so) because CrispASR vendors
// its own ggml fork, which cannot share a CMake project with speech.cpp's ggml.
// The backend API is whole-utterance: zonos3_tts_synthesize() blocks until the
// utterance is done, so cancellation is only observed between audio chunks.
#include <jni.h>

#include "zonos3_tts.h"

#include <atomic>
#include <cstdint>
#include <cstring>
#include <exception>
#include <mutex>
#include <string>

namespace {

constexpr jint kOk = 0;
constexpr jint kCancelled = 1;
constexpr jint kInvalidArgument = -1;
constexpr jint kInternal = -8;

struct ZonosHandle {
    zonos3_tts_context * context = nullptr;
    int sample_rate = 44100;
    std::mutex synth_mutex;
    std::atomic<bool> cancel{false};
};

thread_local int g_last_status = 0;
thread_local std::string g_last_error;

void clear_error() {
    g_last_status = 0;
    g_last_error.clear();
}

std::string from_java(JNIEnv * env, jstring value) {
    if (!value) return {};
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

ZonosHandle * handle(jlong value) {
    return reinterpret_cast<ZonosHandle *>(static_cast<intptr_t>(value));
}

struct Sink {
    JNIEnv * env = nullptr;
    jobject callback = nullptr;
    jmethodID on_audio = nullptr;
    std::atomic<bool> * cancel = nullptr;
};

bool emit_chunk(Sink & sink, const float * samples, size_t count) {
    // Returns false when the Kotlin callback failed or cancellation was requested.
    jfloatArray array = sink.env->NewFloatArray(static_cast<jsize>(count));
    if (!array) return false;
    sink.env->SetFloatArrayRegion(array, 0, static_cast<jsize>(count), samples);
    if (sink.env->ExceptionCheck()) {
        sink.env->ExceptionClear();
        sink.env->DeleteLocalRef(array);
        return false;
    }
    sink.env->CallVoidMethod(sink.callback, sink.on_audio, array);
    sink.env->DeleteLocalRef(array);
    if (sink.env->ExceptionCheck()) {
        sink.env->ExceptionClear();
        return false;
    }
    return !(sink.cancel && sink.cancel->load(std::memory_order_relaxed));
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_dev_irodori_tts_engine_ZonosNative_nativeLoadModel(
    JNIEnv * env, jobject, jstring backbone_path, jstring codec_path, jint threads) {
    zonos3_tts_context * pending = nullptr;
    try {
        clear_error();
        if (!backbone_path) {
            g_last_error = "backbone path is null";
            g_last_status = kInvalidArgument;
            return 0;
        }
        const std::string backbone = from_java(env, backbone_path);
        const std::string codec = from_java(env, codec_path);
        if (env->ExceptionCheck()) return 0;

        zonos3_tts_context_params params = zonos3_tts_context_default_params();
        if (threads > 0) params.n_threads = threads;
        if (!codec.empty()) params.codec_path = codec.c_str();
        pending = zonos3_tts_init_from_file(backbone.c_str(), params);
        if (!pending) {
            g_last_error = "zonos3_tts_init_from_file failed (unsupported or corrupt model?)";
            g_last_status = kInternal;
            return 0;
        }
        auto * result = new ZonosHandle();
        result->context = pending;
        const int rate = zonos3_tts_get_sample_rate(pending);
        if (rate > 0) result->sample_rate = rate;
        pending = nullptr;
        return static_cast<jlong>(reinterpret_cast<intptr_t>(result));
    } catch (const std::exception & error) {
        if (pending) zonos3_tts_free(pending);
        g_last_error = std::string("nativeLoadModel: ") + error.what();
        g_last_status = kInternal;
        return 0;
    } catch (...) {
        if (pending) zonos3_tts_free(pending);
        g_last_error = "nativeLoadModel: unknown C++ exception";
        g_last_status = kInternal;
        return 0;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_dev_irodori_tts_engine_ZonosNative_nativeUnloadModel(JNIEnv *, jobject, jlong value) {
    try {
        auto * zonos = handle(value);
        if (!zonos) return;
        {
            std::lock_guard<std::mutex> lock(zonos->synth_mutex);
            if (zonos->context) zonos3_tts_free(zonos->context);
            zonos->context = nullptr;
        }
        delete zonos;
    } catch (...) {
        // Never let an exception cross JNI.
    }
}

extern "C" JNIEXPORT void JNICALL
Java_dev_irodori_tts_engine_ZonosNative_nativeCancel(JNIEnv *, jobject, jlong value) {
    try {
        auto * zonos = handle(value);
        if (zonos) zonos->cancel.store(true, std::memory_order_relaxed);
    } catch (...) {
        // Cancellation is best effort (synthesis itself is a blocking call).
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_irodori_tts_engine_ZonosNative_nativeSynthesize(
    JNIEnv * env, jobject, jlong value, jstring text, jlong seed, jobject callback) {
    ZonosHandle * zonos = nullptr;
    jobject callback_global = nullptr;
    bool synth_locked = false;
    try {
        clear_error();
        zonos = handle(value);
        if (!zonos || !zonos->context) {
            g_last_error = "zonos model is not loaded";
            return kInvalidArgument;
        }
        if (!callback) {
            g_last_error = "callback is null";
            return kInvalidArgument;
        }
        zonos->synth_mutex.lock();
        synth_locked = true;
        zonos->cancel.store(false, std::memory_order_relaxed);

        const std::string native_text = from_java(env, text);
        if (env->ExceptionCheck() || native_text.empty()) {
            if (synth_locked) zonos->synth_mutex.unlock();
            g_last_error = "text is empty or unreadable";
            return kInvalidArgument;
        }
        zonos3_tts_set_seed(zonos->context, static_cast<uint32_t>(seed));

        callback_global = env->NewGlobalRef(callback);
        if (!callback_global) {
            zonos->synth_mutex.unlock();
            g_last_error = "could not retain the Kotlin callback";
            return kInternal;
        }
        Sink sink;
        sink.env = env;
        sink.callback = callback_global;
        sink.cancel = &zonos->cancel;
        jclass callback_class = env->GetObjectClass(callback_global);
        if (!callback_class) {
            env->DeleteGlobalRef(callback_global);
            zonos->synth_mutex.unlock();
            g_last_error = "could not inspect the Kotlin callback";
            return kInvalidArgument;
        }
        sink.on_audio = env->GetMethodID(callback_class, "onAudio", "([F)V");
        env->DeleteLocalRef(callback_class);
        if (!sink.on_audio || env->ExceptionCheck()) {
            env->ExceptionClear();
            env->DeleteGlobalRef(callback_global);
            zonos->synth_mutex.unlock();
            g_last_error = "Kotlin callback has no onAudio method";
            return kInvalidArgument;
        }

        int n_samples = 0;
        float * pcm = zonos3_tts_synthesize(zonos->context, native_text.c_str(), &n_samples);
        bool cancelled = zonos->cancel.load(std::memory_order_relaxed);
        jint result = kOk;
        if (!pcm || n_samples <= 0) {
            g_last_error = "zonos3_tts_synthesize failed";
            g_last_status = kInternal;
            result = kInternal;
        } else {
            constexpr size_t kChunk = 8192;
            size_t offset = 0;
            while (offset < static_cast<size_t>(n_samples)) {
                const size_t count = std::min(kChunk, static_cast<size_t>(n_samples) - offset);
                if (!emit_chunk(sink, pcm + offset, count)) {
                    cancelled = true;
                    break;
                }
                offset += count;
            }
            zonos3_tts_free_audio(pcm);
            if (cancelled) {
                g_last_error = "cancelled";
                g_last_status = kCancelled;
                result = kCancelled;
            }
        }
        env->DeleteGlobalRef(callback_global);
        zonos->synth_mutex.unlock();
        synth_locked = false;
        return result;
    } catch (const std::exception & error) {
        if (callback_global) env->DeleteGlobalRef(callback_global);
        if (synth_locked && zonos) zonos->synth_mutex.unlock();
        g_last_error = std::string("nativeSynthesize: ") + error.what();
        g_last_status = kInternal;
        return kInternal;
    } catch (...) {
        if (callback_global) env->DeleteGlobalRef(callback_global);
        if (synth_locked && zonos) zonos->synth_mutex.unlock();
        g_last_error = "nativeSynthesize: unknown C++ exception";
        g_last_status = kInternal;
        return kInternal;
    }
}

// EXPERIMENT (default OFF from Kotlin): split generate/decode phases via
// zonos3_tts_generate_codes + zonos3_tts_decode_codes. Compared with the
// monolithic synthesize this adds a cancellation point between code
// generation and waveform decoding. It does NOT make generation itself
// cancellable/streaming (generate_codes is still monolithic), and slicing
// the code array for incremental decode is NOT assumed safe (delayed codes
// + codec context) — decode stays whole-array. Unmeasured; bench-only.
extern "C" JNIEXPORT jint JNICALL
Java_dev_irodori_tts_engine_ZonosNative_nativeSynthesizeSplit(
    JNIEnv * env, jobject, jlong value, jstring text, jlong seed, jobject callback) {
    ZonosHandle * zonos = nullptr;
    jobject callback_global = nullptr;
    bool synth_locked = false;
    try {
        clear_error();
        zonos = handle(value);
        if (!zonos || !zonos->context) {
            g_last_error = "zonos model is not loaded";
            return kInvalidArgument;
        }
        if (!callback) {
            g_last_error = "callback is null";
            return kInvalidArgument;
        }
        zonos->synth_mutex.lock();
        synth_locked = true;
        zonos->cancel.store(false, std::memory_order_relaxed);

        const std::string native_text = from_java(env, text);
        if (env->ExceptionCheck() || native_text.empty()) {
            zonos->synth_mutex.unlock();
            g_last_error = "text is empty or unreadable";
            return kInvalidArgument;
        }
        zonos3_tts_set_seed(zonos->context, static_cast<uint32_t>(seed));

        callback_global = env->NewGlobalRef(callback);
        if (!callback_global) {
            zonos->synth_mutex.unlock();
            g_last_error = "could not retain the Kotlin callback";
            return kInternal;
        }
        Sink sink;
        sink.env = env;
        sink.callback = callback_global;
        sink.cancel = &zonos->cancel;
        jclass callback_class = env->GetObjectClass(callback_global);
        if (!callback_class) {
            env->DeleteGlobalRef(callback_global);
            zonos->synth_mutex.unlock();
            g_last_error = "could not inspect the Kotlin callback";
            return kInvalidArgument;
        }
        sink.on_audio = env->GetMethodID(callback_class, "onAudio", "([F)V");
        env->DeleteLocalRef(callback_class);
        if (!sink.on_audio || env->ExceptionCheck()) {
            env->ExceptionClear();
            env->DeleteGlobalRef(callback_global);
            zonos->synth_mutex.unlock();
            g_last_error = "Kotlin callback has no onAudio method";
            return kInvalidArgument;
        }

        int out_frames = 0, out_eos = -1, out_prefill = 0;
        int32_t * codes = zonos3_tts_generate_codes(zonos->context, native_text.c_str(),
                                                    &out_frames, &out_eos, &out_prefill);
        bool cancelled = zonos->cancel.load(std::memory_order_relaxed);
        jint result = kOk;
        float * pcm = nullptr;
        int n_samples = 0;
        if (!codes) {
            g_last_error = "zonos3_tts_generate_codes failed";
            g_last_status = kInternal;
            result = kInternal;
        } else if (!cancelled) {
            pcm = zonos3_tts_decode_codes(zonos->context, codes, out_frames, out_eos,
                                          out_prefill, &n_samples);
            zonos3_tts_free_codes(codes);
            if (!pcm || n_samples <= 0) {
                g_last_error = "zonos3_tts_decode_codes failed";
                g_last_status = kInternal;
                result = kInternal;
            }
        } else {
            zonos3_tts_free_codes(codes);
        }
        if (pcm) {
            constexpr size_t kChunk = 8192;
            size_t offset = 0;
            while (offset < static_cast<size_t>(n_samples)) {
                const size_t count = std::min(kChunk, static_cast<size_t>(n_samples) - offset);
                if (!emit_chunk(sink, pcm + offset, count)) {
                    cancelled = true;
                    break;
                }
                offset += count;
            }
            zonos3_tts_free_audio(pcm);
        }
        if (cancelled) {
            g_last_error = "cancelled";
            g_last_status = kCancelled;
            result = kCancelled;
        }
        env->DeleteGlobalRef(callback_global);
        zonos->synth_mutex.unlock();
        synth_locked = false;
        return result;
    } catch (const std::exception & error) {
        if (callback_global) env->DeleteGlobalRef(callback_global);
        if (synth_locked && zonos) zonos->synth_mutex.unlock();
        g_last_error = std::string("nativeSynthesizeSplit: ") + error.what();
        g_last_status = kInternal;
        return kInternal;
    } catch (...) {
        if (callback_global) env->DeleteGlobalRef(callback_global);
        if (synth_locked && zonos) zonos->synth_mutex.unlock();
        g_last_error = "nativeSynthesizeSplit: unknown C++ exception";
        g_last_status = kInternal;
        return kInternal;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_irodori_tts_engine_ZonosNative_nativeSampleRate(JNIEnv *, jobject, jlong value) {
    try {
        auto * zonos = handle(value);
        return zonos ? zonos->sample_rate : 0;
    } catch (...) {
        return 0;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_irodori_tts_engine_ZonosNative_nativeLastStatus(JNIEnv *, jobject) {
    return g_last_status;
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_irodori_tts_engine_ZonosNative_nativeLastError(JNIEnv * env, jobject) {
    try {
        return env->NewStringUTF(g_last_error.c_str());
    } catch (...) {
        return nullptr;
    }
}
