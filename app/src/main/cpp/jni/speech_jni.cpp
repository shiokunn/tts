#include <jni.h>
#ifdef IRODORI_SUPER
extern "C" void irodori_load_mode(int mode);
extern "C" int irodori_applied_mode();
#endif
#include <android/log.h>

#include <speech.h>
#include <ggml-cpu.h>

#include <algorithm>
#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <exception>
#include <memory>
#include <mutex>
#include <new>
#include <string>
#include <unordered_map>
#include <vector>

namespace {

constexpr const char * kLogTag = "IrodoriSpeechCpp";

struct ModelHandle {
    speech_model * model = nullptr;
    int sample_rate = 0;

    std::mutex run_mutex;
    std::condition_variable run_cv;
    bool running = false;
    bool closed = false;
    // Reference count: 1 owner ref (dropped by nativeUnloadModel) + 1 per
    // Kotlin-side acquire (synthesis/preload sessions). The handle (and its
    // speech_model) is freed only when closed && refs==0, so a concurrent
    // unload can never free memory a retained caller is still using.
    std::atomic<int> refs{1};

    std::mutex request_mutex;
    speech_request * request = nullptr;
    std::atomic<bool> cancel{false};

    std::vector<std::string> voice_names;

    // Model-kind facts queried from speech_model_info at load time, used to
    // gate request options by what this specific model file actually takes
    // (e.g. MeanFlow models take no CFG scales; their steps default is in the
    // file). info_known=false falls back to the pre-gating behavior.
    bool info_known = false;
    std::string architecture;
    int64_t default_steps = -1;
    int applied_mode = 0;
    bool takes_steps = false;
    bool takes_cfg_text = false;
    bool takes_cfg_instructions = false;
    bool takes_cfg_tag = false;
    bool takes_cfg_speaker = false;
    bool takes_cfg_voice_caption = false;
    bool takes_duration_scale = false;
    bool takes_seed = false;

    // Direct stage timings of the most recent synthesis (speech_result_timing),
    // written by the synthesizing thread, read via nativeLastTiming.
    std::mutex timing_mutex;
    speech_timing last_timing{};
    bool last_timing_valid = false;
    bool last_timing_zero = false;

    std::mutex voice_mutex;
    std::unordered_map<std::string, std::string> voices;
    int voice_serial = 0;
};

bool handle_retain(ModelHandle * m) {
    if (!m) return false;
    std::lock_guard<std::mutex> lock(m->run_mutex);
    if (m->closed) return false;
    m->refs.fetch_add(1, std::memory_order_relaxed);
    return true;
}

void handle_release(ModelHandle * m) {
    // Only unload drops the owner ref, after closing admission under run_mutex.
    // Exactly one thread observes 1 -> 0. Never lock a member across delete.
    if (!m || m->refs.fetch_sub(1, std::memory_order_acq_rel) != 1) return;
    if (m->model) speech_model_free(m->model);
    delete m;
}

using RetainedHandle = std::unique_ptr<ModelHandle, decltype(&handle_release)>;

thread_local int g_last_status = SPEECH_OK;
thread_local std::string g_last_error;

std::mutex g_log_mutex;
std::string g_log_tail;

void clear_error() {
    g_last_status = SPEECH_OK;
    g_last_error.clear();
}

void capture_error(const char * operation) {
    const char * api = speech_last_error();
    g_last_status = SPEECH_ERROR_INTERNAL;
    g_last_error = operation ? operation : "speech.cpp";
    if (api && *api) {
        g_last_error += ": ";
        g_last_error += api;
    }
}

void capture_status(speech_status status, const char * operation) {
    g_last_status = status;
    const char * api = speech_last_error();
    g_last_error = operation ? operation : "speech.cpp";
    const char * name = speech_status_name(status);
    if (name && *name) {
        g_last_error += " [";
        g_last_error += name;
        g_last_error += "]";
    }
    if (api && *api) {
        g_last_error += ": ";
        g_last_error += api;
    }
}

void append_log(const char * text) {
    if (!text) return;
    try {
        std::lock_guard<std::mutex> lock(g_log_mutex);
        g_log_tail += text;
        if (g_log_tail.size() > 16 * 1024) {
            g_log_tail.erase(0, g_log_tail.size() - 16 * 1024);
        }
    } catch (...) {
        // Logging must never disrupt synthesis or cross back into speech.cpp.
        return;
    }
}

void log_callback(speech_log_level level, const char * text, void *) {
    int priority = ANDROID_LOG_INFO;
    switch (level) {
        case SPEECH_LOG_DEBUG: priority = ANDROID_LOG_DEBUG; break;
        case SPEECH_LOG_INFO: priority = ANDROID_LOG_INFO; break;
        case SPEECH_LOG_WARN: priority = ANDROID_LOG_WARN; break;
        case SPEECH_LOG_ERROR: priority = ANDROID_LOG_ERROR; break;
    }
    if (text) __android_log_write(priority, kLogTag, text);
    append_log(text);
}

std::string from_java(JNIEnv * env, jstring value) {
    if (!value || env->ExceptionCheck()) return {};
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    auto release = [env, value](const char * p) { env->ReleaseStringUTFChars(value, p); };
    const std::unique_ptr<const char, decltype(release)> pinned(chars, release);
    return std::string(chars);
}

ModelHandle * handle(jlong value) {
    return reinterpret_cast<ModelHandle *>(static_cast<intptr_t>(value));
}

bool set_option_string(speech_request * request, const char * name, const std::string & value,
                       const char * operation) {
    if (value.empty()) return true;
    speech_option option;
    if (speech_option_from_name(name, &option) != SPEECH_OK) {
        capture_error(operation);
        return false;
    }
    const speech_status status = speech_request_set_string(request, option, value.c_str());
    if (status != SPEECH_OK) {
        capture_status(status, operation);
        return false;
    }
    return true;
}

bool set_option_int(speech_request * request, const char * name, int64_t value, const char * operation) {
    speech_option option;
    if (speech_option_from_name(name, &option) != SPEECH_OK) {
        capture_error(operation);
        return false;
    }
    const speech_status status = speech_request_set_int(request, option, value);
    if (status != SPEECH_OK) {
        capture_status(status, operation);
        return false;
    }
    return true;
}

bool set_option_float(speech_request * request, const char * name, double value, const char * operation) {
    speech_option option;
    if (speech_option_from_name(name, &option) != SPEECH_OK) {
        capture_error(operation);
        return false;
    }
    const speech_status status = speech_request_set_float(request, option, value);
    if (status != SPEECH_OK) {
        capture_status(status, operation);
        return false;
    }
    return true;
}

std::string voice_for_reference(ModelHandle * model, const std::string & path) {
    if (path.empty()) return {};
    std::lock_guard<std::mutex> lock(model->voice_mutex);
    auto found = model->voices.find(path);
    if (found != model->voices.end()) return found->second;
    std::string name = "ref_" + std::to_string(++model->voice_serial);
    const speech_status status = speech_voice_add(model->model, name.c_str(), path.c_str());
    if (status != SPEECH_OK) {
        capture_status(status, "speech_voice_add");
        return {};
    }
    model->voices.emplace(path, name);
    return name;
}

struct JniSink {
    JNIEnv * env = nullptr;
    jobject callback = nullptr;
    jmethodID on_audio = nullptr;
    jmethodID on_progress = nullptr;
    std::atomic<bool> * cancel = nullptr;
};

int audio_callback(const float * samples, size_t count, void * user_data) {
    auto * sink = static_cast<JniSink *>(user_data);
    if (!sink || !sink->env || !sink->callback) return 1;
    if (sink->cancel && sink->cancel->load(std::memory_order_relaxed)) return 1;
    if (sink->env->ExceptionCheck()) return 1;
    if (count == 0) return 0;
    if (!samples || count > static_cast<size_t>(INT32_MAX)) return 1;
    jfloatArray array = sink->env->NewFloatArray(static_cast<jsize>(count));
    if (!array) return 1;
    sink->env->SetFloatArrayRegion(array, 0, static_cast<jsize>(count), samples);
    if (sink->env->ExceptionCheck()) {
        sink->env->DeleteLocalRef(array);
        return 1;
    }
    sink->env->CallVoidMethod(sink->callback, sink->on_audio, array);
    sink->env->DeleteLocalRef(array);
    // Callbacks are synchronous on the JNI caller thread (speech.h). Preserve
    // the original exception for Kotlin after request cleanup, including OOM.
    return sink->env->ExceptionCheck() ? 1 : 0;
}

int progress_callback(double done, void * user_data) {
    auto * sink = static_cast<JniSink *>(user_data);
    if (!sink || !sink->env || !sink->callback) return 1;
    if (sink->cancel && sink->cancel->load(std::memory_order_relaxed)) return 1;
    if (sink->env->ExceptionCheck()) return 1;
    sink->env->CallVoidMethod(sink->callback, sink->on_progress, static_cast<jdouble>(done));
    return sink->env->ExceptionCheck() ? 1 : 0;
}

void finish_run(ModelHandle * model, speech_request * request) {
    if (request) {
        {
            std::lock_guard<std::mutex> lock(model->request_mutex);
            if (model->request == request) model->request = nullptr;
        }
        speech_request_free(request);
    } else {
        std::lock_guard<std::mutex> lock(model->request_mutex);
        model->request = nullptr;
    }
    {
        std::lock_guard<std::mutex> lock(model->run_mutex);
        model->running = false;
    }
    model->run_cv.notify_all();
}

}  // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *, void *) {
    speech_log_set(log_callback, nullptr);
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT jlong JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeLoadModel(JNIEnv * env, jobject, jstring path, jint threads, jint mode) {
    try {
    clear_error();
    if (!path) {
        g_last_error = "model path is null";
        return 0;
    }
    std::string model_path = from_java(env, path);
    if (env->ExceptionCheck()) return 0;

    speech_load_params * params = nullptr;
    speech_status status = speech_load_params_new(&params);
    if (status != SPEECH_OK) {
        capture_status(status, "speech_load_params_new");
        return 0;
    }
    const std::unique_ptr<speech_load_params, decltype(&speech_load_params_free)>
        params_owner(params, speech_load_params_free);
    status = speech_load_params_set_device(params, "cpu");
    if (status == SPEECH_OK && threads > 0) status = speech_load_params_set_threads(params, threads);
    if (status != SPEECH_OK) {
        capture_status(status, "speech_load_params");
        return 0;
    }

    speech_model * model = nullptr;
#ifdef IRODORI_SUPER
    irodori_load_mode(mode);
#else
    (void) mode;
#endif
    status = speech_model_load(model_path.c_str(), params, &model);
#ifdef IRODORI_SUPER
    const int applied_mode = irodori_applied_mode();
    irodori_load_mode(0);
#endif
    std::unique_ptr<speech_model, decltype(&speech_model_free)> pending(model, speech_model_free);
    if (status != SPEECH_OK || !model) {
        capture_status(status, "speech_model_load");
        return 0;
    }

    int sample_rate = 48000;
    std::vector<std::string> voice_names;
    bool info_known = false;
    std::string architecture;
    int64_t default_steps = -1;
    bool takes_steps = false, takes_cfg_text = false, takes_cfg_instructions = false;
    bool takes_cfg_tag = false, takes_cfg_speaker = false, takes_cfg_voice_caption = false;
    bool takes_duration_scale = false, takes_seed = false;
    speech_model_info * info = nullptr;
    if (speech_model_get_info(model, &info) == SPEECH_OK && info) {
        const std::unique_ptr<speech_model_info, decltype(&speech_model_info_free)>
            info_owner(info, speech_model_info_free);
        const int rate = speech_model_info_sample_rate(info);
        if (rate > 0) sample_rate = rate;
        const size_t voice_count = speech_model_info_voice_count(info);
        for (size_t i = 0; i < voice_count; ++i) {
            const char * name = speech_model_info_voice_name(info, i);
            if (name && *name) voice_names.emplace_back(name);
        }
        const char * arch = speech_model_info_architecture(info);
        if (arch && *arch) architecture = arch;
        auto takes = [&info](const char * option_name) {
            speech_option option;
            if (speech_option_from_name(option_name, &option) != SPEECH_OK) return false;
            return speech_model_info_takes(info, option) == 1;
        };
        takes_steps = takes("steps");
        takes_cfg_text = takes("cfg_scale_text");
        takes_cfg_instructions = takes("cfg_scale_instructions");
        takes_cfg_tag = takes("cfg_scale_tag");
        takes_cfg_speaker = takes("cfg_scale_speaker");
        takes_cfg_voice_caption = takes("cfg_scale_voice_caption");
        takes_duration_scale = takes("duration_scale");
        takes_seed = takes("seed");
        speech_option steps_option;
        if (speech_option_from_name("steps", &steps_option) == SPEECH_OK &&
            speech_model_info_option_has_default(info, steps_option) == 1) {
            int64_t value = -1;
            if (speech_model_info_option_default_int(info, steps_option, &value) == SPEECH_OK) {
                default_steps = value;
            }
        }
        info_known = true;
    }
    {
        std::string joined;
        for (const std::string & voice_name : voice_names) {
            if (!joined.empty()) joined += ",";
            joined += voice_name;
        }
        __android_log_write(
            ANDROID_LOG_INFO, kLogTag, ("model voices: " + joined).c_str());
    }

    auto handle = std::make_unique<ModelHandle>();
    handle->sample_rate = sample_rate;
    handle->voice_names = std::move(voice_names);
    handle->info_known = info_known;
    handle->architecture = std::move(architecture);
    handle->default_steps = default_steps;
#ifdef IRODORI_SUPER
    handle->applied_mode = applied_mode;
#endif
    handle->takes_steps = takes_steps;
    handle->takes_cfg_text = takes_cfg_text;
    handle->takes_cfg_instructions = takes_cfg_instructions;
    handle->takes_cfg_tag = takes_cfg_tag;
    handle->takes_cfg_speaker = takes_cfg_speaker;
    handle->takes_cfg_voice_caption = takes_cfg_voice_caption;
    handle->takes_duration_scale = takes_duration_scale;
    handle->takes_seed = takes_seed;
    handle->model = pending.release();
    return static_cast<jlong>(reinterpret_cast<intptr_t>(handle.release()));
    } catch (const std::bad_alloc &) {
        g_last_status = SPEECH_ERROR_OUT_OF_MEMORY;
        g_last_error.clear();
        return 0;
    } catch (const std::exception & error) {
        g_last_error = std::string("nativeLoadModel: ") + error.what();
        g_last_status = SPEECH_ERROR_INTERNAL;
        return 0;
    } catch (...) {
        g_last_error = "nativeLoadModel: unknown C++ exception";
        g_last_status = SPEECH_ERROR_INTERNAL;
        return 0;
    }
}

extern "C" JNIEXPORT void JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeUnloadModel(JNIEnv *, jobject, jlong value) {
    try {
    auto * model = handle(value);
    if (!model) return;
    {
        std::lock_guard<std::mutex> lock(model->run_mutex);
        model->closed = true;
    }
    model->cancel.store(true, std::memory_order_relaxed);
    {
        std::lock_guard<std::mutex> lock(model->request_mutex);
        if (model->request) speech_request_cancel(model->request);
    }
    {
        std::unique_lock<std::mutex> lock(model->run_mutex);
        model->run_cv.wait(lock, [model] { return !model->running; });
    }
    // Drop the owner reference; the handle and its speech_model are freed
    // when the last retained caller releases (possibly after this returns).
    handle_release(model);
    } catch (...) {
        // The handle may already be gone; never let an exception cross JNI.
    }
}

extern "C" JNIEXPORT void JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeCancel(JNIEnv *, jobject, jlong value) {
    try {
    auto * model = handle(value);
    if (!handle_retain(model)) return;
    const RetainedHandle retained(model, handle_release);
    model->cancel.store(true, std::memory_order_relaxed);
    {
        std::lock_guard<std::mutex> lock(model->request_mutex);
        if (model->request) speech_request_cancel(model->request);
    }
    } catch (...) {
        // Cancellation is best effort.
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeSynthesize(
    JNIEnv * env, jobject, jlong value, jstring text, jstring voice_caption, jstring instructions,
    jstring reference_wav, jint steps, jfloat cfg_text, jfloat cfg_voice, jfloat cfg_style,
    jfloat cfg_tag, jfloat duration_scale, jlong seed, jobject callback) {
    bool run_started = false;
    speech_request * request = nullptr;
    ModelHandle * model = nullptr;
    try {
    clear_error();
    model = handle(value);
    if (!model || !model->model) {
        g_last_error = "model is not loaded";
        return SPEECH_ERROR_INVALID_ARGUMENT;
    }
    if (!callback) {
        g_last_error = "callback is null";
        return SPEECH_ERROR_INVALID_ARGUMENT;
    }

    {
        std::lock_guard<std::mutex> lock(model->run_mutex);
        if (model->closed) {
            g_last_error = "model has been released";
            return SPEECH_ERROR_INVALID_ARGUMENT;
        }
        if (model->running) {
            g_last_error = "another synthesis is running";
            return SPEECH_ERROR_INVALID_ARGUMENT;
        }
        model->cancel.store(false, std::memory_order_relaxed);
        model->running = true;
        run_started = true;
    }
    {
        // Per-request timings: drop any previous call's values up front so a
        // failed/unsupported call can never surface a stale timing later.
        std::lock_guard<std::mutex> lock(model->timing_mutex);
        model->last_timing_valid = false;
        model->last_timing_zero = false;
    }

    const std::string native_text = from_java(env, text);
    const std::string native_voice_caption = from_java(env, voice_caption);
    const std::string native_instructions = from_java(env, instructions);
    const std::string native_reference = from_java(env, reference_wav);
    if (env->ExceptionCheck()) {
        finish_run(model, nullptr);
        g_last_error = "could not read the request strings";
        return SPEECH_ERROR_INVALID_ARGUMENT;
    }

    speech_status status = speech_request_new(model->model, &request);
    if (status != SPEECH_OK || !request) {
        capture_status(status, "speech_request_new");
        finish_run(model, nullptr);
        return status < 0 ? status : SPEECH_ERROR_INTERNAL;
    }
    {
        std::lock_guard<std::mutex> lock(model->request_mutex);
        model->request = request;
    }

    JniSink sink;
    sink.env = env;
    // Both callbacks run on this JNI thread before speech_synthesize returns.
    sink.callback = callback;
    sink.cancel = &model->cancel;
    jclass callback_class = env->GetObjectClass(callback);
    if (!callback_class) {
        finish_run(model, request);
        request = nullptr;
        run_started = false;
        g_last_error = "could not inspect the Kotlin callback";
        return SPEECH_ERROR_INVALID_ARGUMENT;
    }
    sink.on_audio = env->GetMethodID(callback_class, "onAudio", "([F)V");
    // A failed lookup leaves a pending exception. Only cleanup JNI calls are safe then.
    sink.on_progress = sink.on_audio && !env->ExceptionCheck()
        ? env->GetMethodID(callback_class, "onProgress", "(D)V") : nullptr;
    env->DeleteLocalRef(callback_class);
    if (!sink.on_audio || !sink.on_progress || env->ExceptionCheck()) {
        finish_run(model, request);
        request = nullptr;
        run_started = false;
        g_last_error = "Kotlin callback has no onAudio/onProgress method";
        return SPEECH_ERROR_INVALID_ARGUMENT;
    }

    auto cleanup = [&]() {
        finish_run(model, request);
        request = nullptr;
        run_started = false;
    };

    status = speech_request_set_text(request, native_text.c_str());
    if (status != SPEECH_OK) {
        capture_status(status, "speech_request_set_text");
        cleanup();
        return g_last_status;
    }
    if (!set_option_string(request, "language", "ja", "language")) {
        cleanup();
        return g_last_status;
    }
    if (native_reference.empty()) {
        // Models with named speakers only (e.g. Qwen3-TTS CustomVoice) have no "none"
        // voice and reject it at synthesis time. Fall back to their first speaker in
        // that case; caption-based selection only applies to models that take "none".
        const bool noneIsVoice = model->voice_names.empty() ||
            std::find(model->voice_names.begin(), model->voice_names.end(), "none") !=
                model->voice_names.end();
        const std::string voice_name = noneIsVoice
            ? "none"
            : (model->voice_names.empty() ? std::string("none") : model->voice_names.front());
        if (!set_option_string(request, "voice", voice_name.c_str(), "voice")) {
            cleanup();
            return g_last_status;
        }
        if (noneIsVoice && !native_voice_caption.empty() &&
            !set_option_string(request, "voice_caption", native_voice_caption, "voice_caption")) {
            clear_error();
        }
    } else {
        const std::string voice = voice_for_reference(model, native_reference);
        if (voice.empty()) {
            cleanup();
            if (g_last_status >= 0) g_last_status = SPEECH_ERROR_IO;
            return g_last_status;
        }
        if (!set_option_string(request, "voice", voice, "voice")) {
            cleanup();
            return g_last_status;
        }
    }
    // Optional knobs: some families reject options they do not take (e.g. Irodori MF
    // has no guidance scales). Ignore those and fall back to the family defaults
    // instead of failing the whole synthesis. Only text/language/voice stay fatal.
    if (!native_instructions.empty() &&
        !set_option_string(request, "instructions", native_instructions, "instructions")) {
        clear_error();
    }
    // Model-kind gating: only send options this model file takes. steps <= 0
    // means "the model's own default" and is never sent. When model info was
    // unavailable at load, fall back to sending (steps only when positive).
    const bool known = model->info_known;
    if (steps > 0 && (!known || model->takes_steps)) {
        if (!set_option_int(request, "steps", steps, "steps")) clear_error();
    }
    if (!known || model->takes_cfg_text) {
        if (!set_option_float(request, "cfg_scale_text", cfg_text, "cfg_scale_text")) clear_error();
    }
    if (!known || model->takes_cfg_instructions) {
        if (!set_option_float(request, "cfg_scale_instructions", cfg_style, "cfg_scale_instructions")) clear_error();
    }
    if (!known || model->takes_cfg_tag) {
        if (!set_option_float(request, "cfg_scale_tag", cfg_tag, "cfg_scale_tag")) clear_error();
    }
    if (!known || model->takes_duration_scale) {
        if (!set_option_float(request, "duration_scale", duration_scale, "duration_scale")) clear_error();
    }
    if (!known || model->takes_seed) {
        if (!set_option_int(request, "seed", seed, "seed")) clear_error();
    }
    // speech.cpp rejects cfg_scale_speaker when the request has no reference voice, and
    // cfg_scale_voice_caption only applies to a caption. Send exactly the guidance that
    // the active conditioning path uses.
    if (!native_reference.empty()) {
        if (!known || model->takes_cfg_speaker) {
            if (!set_option_float(request, "cfg_scale_speaker", cfg_voice, "cfg_scale_speaker")) {
                clear_error();
            }
        }
    } else if (!native_voice_caption.empty()) {
        if (!known || model->takes_cfg_voice_caption) {
            if (!set_option_float(request, "cfg_scale_voice_caption", cfg_voice, "cfg_scale_voice_caption")) {
                clear_error();
            }
        }
    }
    status = speech_request_set_progress(request, progress_callback, &sink);
    if (status != SPEECH_OK) {
        capture_status(status, "speech_request_set_progress");
        cleanup();
        return g_last_status;
    }

    if (model->cancel.load(std::memory_order_relaxed)) {
        speech_request_cancel(request);
    }
    const speech_status result = speech_synthesize(request, audio_callback, &sink);
    if (env->ExceptionCheck()) {
        cleanup();
        return SPEECH_ERROR_INTERNAL;
    }
    if (result != SPEECH_OK) {
        capture_status(result, "speech_synthesize");
    }
    {
        speech_timing timing{};
        const speech_result * res = speech_request_result(request);
        if (res && speech_result_timing(res, &timing) == SPEECH_OK) {
            std::lock_guard<std::mutex> lock(model->timing_mutex);
            model->last_timing = timing;
            model->last_timing_valid = true;
            // Reported-but-all-zero (engine without instrumentation) is a
            // distinct state from measured-zero stages; surface it as such.
            model->last_timing_zero = timing.text_seconds == 0.0 &&
                timing.sampling_seconds == 0.0 && timing.codec_seconds == 0.0 &&
                timing.first_audio_seconds == 0.0;
        }
    }
    cleanup();
    return result;
    } catch (const std::bad_alloc &) {
        if (run_started) finish_run(model, request);
        g_last_error.clear();
        g_last_status = SPEECH_ERROR_OUT_OF_MEMORY;
        return SPEECH_ERROR_OUT_OF_MEMORY;
    } catch (const std::exception & error) {
        if (run_started) {
            finish_run(model, request);
        }
        g_last_error = std::string("nativeSynthesize: ") + error.what();
        g_last_status = SPEECH_ERROR_INTERNAL;
        return SPEECH_ERROR_INTERNAL;
    } catch (...) {
        if (run_started) {
            finish_run(model, request);
        }
        g_last_error = "nativeSynthesize: unknown C++ exception";
        g_last_status = SPEECH_ERROR_INTERNAL;
        return SPEECH_ERROR_INTERNAL;
    }
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeSampleRate(JNIEnv *, jobject, jlong value) {
    try {
        auto * model = handle(value);
        if (!handle_retain(model)) return 0;
        const int rate = model->sample_rate;
        handle_release(model);
        return rate;
    } catch (...) {
        return 0;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeModelInfo(JNIEnv * env, jobject, jlong value) {
    try {
        auto * model = handle(value);
        if (!handle_retain(model)) return env->NewStringUTF("");
        const RetainedHandle retained(model, handle_release);
        std::string text = "arch=" + model->architecture;
        text += " decoderMode=" + std::to_string(model->applied_mode);
        text += " stepsDefault=" + std::to_string(model->default_steps);
        text += " takesSteps=" + std::string(model->takes_steps ? "1" : "0");
        text += " takesCfgText=" + std::string(model->takes_cfg_text ? "1" : "0");
        text += " takesCfgInstructions=" + std::string(model->takes_cfg_instructions ? "1" : "0");
        text += " takesCfgTag=" + std::string(model->takes_cfg_tag ? "1" : "0");
        text += " takesCfgSpeaker=" + std::string(model->takes_cfg_speaker ? "1" : "0");
        text += " takesCfgVoiceCaption=" + std::string(model->takes_cfg_voice_caption ? "1" : "0");
        text += " infoKnown=" + std::string(model->info_known ? "1" : "0");
        return env->NewStringUTF(text.c_str());
    } catch (...) {
        return env->NewStringUTF("");
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeLastTiming(JNIEnv * env, jobject, jlong value) {
    try {
        auto * model = handle(value);
        if (!handle_retain(model)) return env->NewStringUTF("");
        const RetainedHandle retained(model, handle_release);
        std::string result;
        {
            std::lock_guard<std::mutex> lock(model->timing_mutex);
            if (!model->last_timing_valid) {
                result = "state=none";
            } else {
                const speech_timing & tt = model->last_timing;
                char buf[320];
                snprintf(buf, sizeof(buf), "state=%s text=%.6f sampling=%.6f codec=%.6f firstAudio=%.6f tokens=%lld frames=%lld samples=%llu",
                         model->last_timing_zero ? "zero" : "ok",
                         tt.text_seconds, tt.sampling_seconds, tt.codec_seconds, tt.first_audio_seconds,
                         (long long) tt.tokens, (long long) tt.frames, (unsigned long long) tt.samples);
                result = buf;
            }
        }
        return env->NewStringUTF(result.c_str());
    } catch (...) {
        return env->NewStringUTF("");
    }
}

extern "C" JNIEXPORT void JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeSetEnv(JNIEnv * env, jobject, jstring name_value, jstring value_value) {
    try {
        const std::string name = from_java(env, name_value);
        if (name.empty()) return;
        if (!value_value) {
            unsetenv(name.c_str());
            return;
        }
        const std::string value = from_java(env, value_value);
        if (env->ExceptionCheck()) return;
        setenv(name.c_str(), value.c_str(), 1);
    } catch (...) {
        // Experiment control is best effort.
    }
}

namespace {
// Previous ggml profile snapshot for delta computation (snapshot-to-snapshot).
ggml_profile_snapshot g_prev_profile{};
bool g_prev_profile_valid = false;
std::mutex g_profile_mutex;
}  // namespace

extern "C" JNIEXPORT void JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeGgmlProfileSetEnabled(JNIEnv *, jobject, jboolean enabled) {
    ggml_profile_set_enabled(enabled != 0 ? 1 : 0);
}

extern "C" JNIEXPORT void JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeGgmlProfileReset(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_profile_mutex);
    ggml_profile_reset();
    g_prev_profile = {};
    g_prev_profile_valid = false;
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeGgmlProfileSnapshot(JNIEnv * env, jobject) {
    try {
        ggml_profile_snapshot cur{};
        std::lock_guard<std::mutex> lock(g_profile_mutex);
        ggml_profile_get(&cur);
        ggml_profile_snapshot prev = g_prev_profile_valid ? g_prev_profile : ggml_profile_snapshot{};
        g_prev_profile = cur;
        g_prev_profile_valid = true;
        // Generation change (a reset happened) or non-monotonic counters make
        // unsigned deltas underflow into garbage: fall back to a zero baseline
        // (whole-current-values delta) instead of wrapping.
        if (prev.generation != cur.generation ||
            cur.graphs < prev.graphs || cur.nodes < prev.nodes ||
            cur.graph_wall_ns < prev.graph_wall_ns) {
            prev = ggml_profile_snapshot{};
        }
        const uint64_t d_graphs = cur.graphs - prev.graphs;
        const uint64_t d_nodes = cur.nodes - prev.nodes;
        const uint64_t d_wall = cur.graph_wall_ns - prev.graph_wall_ns;
        struct OpDelta { const char * name; uint64_t wall, thread, calls, fused; int src0, dst; int64_t ne[4]; int op_index; };
        std::vector<OpDelta> ops;
        uint64_t sum_wall = 0;
        for (int i = 0; i < GGML_OP_COUNT; i++) {
            const uint64_t wall = cur.ops[i].wall_ns - prev.ops[i].wall_ns;
            const uint64_t calls = cur.ops[i].calls - prev.ops[i].calls;
            if (calls == 0 && wall == 0) continue;
            sum_wall += wall;
            OpDelta d{ggml_op_name((ggml_op) i), wall,
                      cur.ops[i].thread_ns - prev.ops[i].thread_ns, calls,
                      cur.ops[i].fused - prev.ops[i].fused,
                      (int) cur.ops[i].src0_type, (int) cur.ops[i].dst_type, {}, i};
            for (int j = 0; j < 4; j++) d.ne[j] = cur.ops[i].ne[j];
            ops.push_back(d);
        }
        std::sort(ops.begin(), ops.end(), [](const OpDelta & a, const OpDelta & b) { return a.wall > b.wall; });
        // Derived (not directly measured): graph wall minus thread-0 node walls
        // approximates barrier/idle/launch overhead within the measured window.
        const uint64_t barrier_est = d_wall > sum_wall ? d_wall - sum_wall : 0;
        const uint64_t d_plan = cur.plan_ns - prev.plan_ns;
        std::string text = "graphs=" + std::to_string(d_graphs) + " nodes=" + std::to_string(d_nodes) +
                           " graphWallNs=" + std::to_string(d_wall) + " planNs=" + std::to_string(d_plan) +
                           " allocCalls=" + std::to_string(cur.alloc_calls - prev.alloc_calls) +
                           " allocBytes=" + std::to_string(cur.alloc_bytes - prev.alloc_bytes) +
                           " steps=" + std::to_string(cur.steps - prev.steps) +
                           " barrierEstNs=" + std::to_string(barrier_est) +
                           " unit=ns res=1us";
        for (int ph = 0; ph < 4; ph++) {
            const uint64_t pw = cur.phases[ph].wall_ns - prev.phases[ph].wall_ns;
            const uint64_t pt = cur.phases[ph].thread_ns - prev.phases[ph].thread_ns;
            if (pw == 0 && pt == 0) continue;
            text += "\nphase[" + std::to_string(ph) + "] t0WallNs=" + std::to_string(pw) +
                    " threadSumNs=" + std::to_string(pt);
        }
        const size_t shown = std::min<size_t>(ops.size(), 16);
        for (size_t i = 0; i < shown; i++) {
            const OpDelta & d = ops[i];
            char buf[256];
            snprintf(buf, sizeof(buf),
                     "\n%s t0WallNs=%llu threadSumNs=%llu calls=%llu fused=%llu src0=%s dst=%s ne=[%lld,%lld,%lld,%lld]",
                     d.name, (unsigned long long) d.wall, (unsigned long long) d.thread,
                     (unsigned long long) d.calls, (unsigned long long) d.fused,
                     d.src0 >= 0 ? ggml_type_name((ggml_type) d.src0) : "-",
                     d.dst >= 0 ? ggml_type_name((ggml_type) d.dst) : "-",
                     (long long) d.ne[0], (long long) d.ne[1], (long long) d.ne[2], (long long) d.ne[3]);
            text += buf;
            for (int k = 0; k < 4; k++) {
                const uint64_t tcalls = cur.ops[d.op_index].type_calls[k] - prev.ops[d.op_index].type_calls[k];
                if (tcalls == 0) continue;
                const uint64_t twall = cur.ops[d.op_index].type_wall_ns[k] - prev.ops[d.op_index].type_wall_ns[k];
                const int32_t key = cur.ops[d.op_index].type_keys[k];
                char tbuf[128];
                snprintf(tbuf, sizeof(tbuf), " [%s c=%llu w=%llu]",
                         key >= 0 ? ggml_type_name((ggml_type) key) : "-",
                         (unsigned long long) tcalls, (unsigned long long) twall);
                text += tbuf;
            }
        }
        return env->NewStringUTF(text.c_str());
    } catch (...) {
        return env->NewStringUTF("");
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeAcquire(JNIEnv *, jobject, jlong value) {
    return handle_retain(handle(value)) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeRelease(JNIEnv *, jobject, jlong value) {
    handle_release(handle(value));
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeLastStatus(JNIEnv *, jobject) {
    return g_last_status;
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeLastError(JNIEnv * env, jobject) {
    try {
        return env->NewStringUTF(g_last_error.c_str());
    } catch (...) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeLogTail(JNIEnv * env, jobject) {
    try {
        std::lock_guard<std::mutex> lock(g_log_mutex);
        return env->NewStringUTF(g_log_tail.c_str());
    } catch (...) {
        return nullptr;
    }
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_irodori_tts_engine_SpeechCppNative_nativeVersion(JNIEnv * env, jobject) {
    try {
        return env->NewStringUTF(speech_version());
    } catch (...) {
        return nullptr;
    }
}
