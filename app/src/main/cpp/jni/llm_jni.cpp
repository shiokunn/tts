// JNI over llama.cpp for the on-device text-generation (theme-to-draft) feature.
//
// Built as its own shared library (libirodori_llm.so) via ExternalProject, like
// CrispASR: llama.cpp vendors ggml, whose targets would collide with speech.cpp's
// ggml in a single CMake project. Only the llama + common libraries are built.
//
// Chat formatting goes through llama.cpp's common templates so the model's own
// Jinja template is honored, with thinking/reasoning disabled (enable_thinking
// = false): for narration drafts we want the answer text only.
#include <jni.h>

#include "llama.h"
#include "chat.h"
#include "common.h"
#include "llm_kv_prefix.h"

#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <mutex>
#include <thread>
#include <string>
#include <vector>

namespace {

constexpr jint kOk = 0;
constexpr jint kCancelled = 1;
constexpr jint kInvalidArgument = -1;
constexpr jint kInternal = -8;

std::mutex g_mutex;
llama_model * g_model = nullptr;
llama_context * g_ctx = nullptr;
common_chat_templates_ptr g_templates;
std::string g_path;
std::atomic<bool> g_cancel{false};
bool g_backend_ready = false;

thread_local int g_last_status = 0;
thread_local std::string g_last_error;

std::string from_java(JNIEnv * env, jstring value) {
    if (!value) return {};
    const char * chars = env->GetStringUTFChars(value, nullptr);
    if (!chars) return {};
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

jstring to_java(JNIEnv * env, const std::string & value) {
    return env->NewStringUTF(value.c_str());
}

// Logits of the last prompt token from the most recent prompt decode,
// kept for offline KV-reuse equivalence checks (benchmark only).
std::vector<float> g_last_prompt_logits;

// Experiment (default OFF): KV prefix cache for reuse across chats on the
// same loaded context. Stores the previous call's prompt tokens; a follow-up
// call whose prompt shares a prefix only re-decodes the suffix.
std::vector<llama_token> g_prev_prompt_tokens;
bool g_prev_prompt_valid = false;

void free_loaded_locked() {
    g_prev_prompt_tokens.clear();
    g_prev_prompt_valid = false;
    g_last_prompt_logits.clear();
    g_templates.reset();
    if (g_ctx) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    g_path.clear();
}

int pick_threads() {
    unsigned int hc = std::thread::hardware_concurrency();
    if (hc == 0) return 4;
    return static_cast<int>(hc > 8 ? 8 : hc);
}

}  // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_dev_irodori_tts_engine_LlmNative_nativeLoad(JNIEnv * env, jobject, jstring path_value, jint threads_arg) {
    try {
        g_last_status = kOk;
        g_last_error.clear();
        const std::string path = from_java(env, path_value);
        if (path.empty()) {
            g_last_status = kInvalidArgument;
            g_last_error = "モデルパスが空です";
            return to_java(env, g_last_error);
        }
        std::lock_guard<std::mutex> lock(g_mutex);
        if (g_model && g_path == path) {
            return to_java(env, "");
        }
        free_loaded_locked();

        if (!g_backend_ready) {
            llama_log_set(
                [](enum ggml_log_level level, const char * text, void * /*user_data*/) {
                    if (level >= GGML_LOG_LEVEL_ERROR) {
                        __android_log_write(ANDROID_LOG_ERROR, "irodori-llm", text);
                    }
                },
                nullptr);
            llama_backend_init();
            g_backend_ready = true;
        }

        llama_model_params model_params = llama_model_default_params();
        model_params.n_gpu_layers = 0;
        llama_model * model = llama_model_load_from_file(path.c_str(), model_params);
        if (!model) {
            g_last_status = kInternal;
            g_last_error = "モデルの読み込みに失敗しました";
            return to_java(env, g_last_error);
        }

        llama_context_params ctx_params = llama_context_default_params();
        const int threads = threads_arg > 0 ? threads_arg : pick_threads();
        ctx_params.n_ctx = 8192;
        ctx_params.n_batch = 1024;
        ctx_params.n_threads = threads;
        ctx_params.n_threads_batch = threads;
        ctx_params.embeddings = false;
        llama_context * ctx = llama_init_from_model(model, ctx_params);
        if (!ctx) {
            llama_model_free(model);
            g_last_status = kInternal;
            g_last_error = "推論コンテキストの作成に失敗しました";
            return to_java(env, g_last_error);
        }

        common_chat_templates_ptr templates = common_chat_templates_init(model, "");
        if (!templates) {
            llama_free(ctx);
            llama_model_free(model);
            g_last_status = kInternal;
            g_last_error = "チャットテンプレートを初期化できませんでした";
            return to_java(env, g_last_error);
        }

        g_model = model;
        g_ctx = ctx;
        g_templates = std::move(templates);
        g_path = path;
        return to_java(env, "");
    } catch (const std::exception & error) {
        g_last_status = kInternal;
        g_last_error = std::string("nativeLoad: ") + error.what();
        return to_java(env, g_last_error);
    } catch (...) {
        g_last_status = kInternal;
        g_last_error = "nativeLoad: unknown exception";
        return to_java(env, g_last_error);
    }
}

extern "C" JNIEXPORT void JNICALL
Java_dev_irodori_tts_engine_LlmNative_nativeUnload(JNIEnv *, jobject) {
    try {
        std::lock_guard<std::mutex> lock(g_mutex);
        free_loaded_locked();
    } catch (...) {
        // Never let an exception cross JNI.
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_dev_irodori_tts_engine_LlmNative_nativeIsLoaded(JNIEnv *, jobject) {
    return g_model != nullptr ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_dev_irodori_tts_engine_LlmNative_nativeLastPromptLogits(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    jfloatArray out = env->NewFloatArray(static_cast<jsize>(g_last_prompt_logits.size()));
    if (out && !g_last_prompt_logits.empty()) {
        env->SetFloatArrayRegion(out, 0, static_cast<jsize>(g_last_prompt_logits.size()),
                                 g_last_prompt_logits.data());
    }
    return out;
}

extern "C" JNIEXPORT void JNICALL
Java_dev_irodori_tts_engine_LlmNative_nativeCancel(JNIEnv *, jobject) {
    g_cancel.store(true, std::memory_order_relaxed);
}

extern "C" JNIEXPORT jint JNICALL
Java_dev_irodori_tts_engine_LlmNative_nativeLastStatus(JNIEnv *, jobject) {
    return g_last_status;
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_irodori_tts_engine_LlmNative_nativeLastError(JNIEnv * env, jobject) {
    return to_java(env, g_last_error);
}

extern "C" JNIEXPORT jstring JNICALL
Java_dev_irodori_tts_engine_LlmNative_nativeGenerate(
    JNIEnv * env, jobject, jstring system_value, jstring user_value,
    jint max_tokens, jfloat temperature, jobject callback, jboolean reuse_prefix) {
    std::string result;
    jobject callback_global = nullptr;
    jmethodID on_token = nullptr;
    llama_sampler * sampler = nullptr;
    std::lock_guard<std::mutex> lock(g_mutex);
    try {
        g_last_status = kOk;
        g_last_error.clear();
        if (!g_model || !g_ctx || !g_templates) {
            g_last_status = kInvalidArgument;
            g_last_error = "モデルが読み込まれていません";
            return to_java(env, result);
        }
        const std::string system = from_java(env, system_value);
        const std::string user = from_java(env, user_value);
        if (user.empty()) {
            g_last_status = kInvalidArgument;
            g_last_error = "プロンプトが空です";
            return to_java(env, result);
        }
        g_cancel.store(false, std::memory_order_relaxed);

        common_chat_templates_inputs inputs;
        if (!system.empty()) {
            inputs.messages.push_back(common_chat_msg{"system", system});
        }
        inputs.messages.push_back(common_chat_msg{"user", user});
        inputs.add_generation_prompt = true;
        inputs.use_jinja = true;
        inputs.enable_thinking = false;
        inputs.reasoning_format = COMMON_REASONING_FORMAT_NONE;
        const common_chat_params params = common_chat_templates_apply(g_templates.get(), inputs);
        const std::string prompt = params.prompt.str();

        const llama_vocab * vocab = llama_model_get_vocab(g_model);
        const std::vector<llama_token> tokens = common_tokenize(vocab, prompt, true, true);
        const int n_ctx = static_cast<int>(llama_n_ctx(g_ctx));
        if (tokens.empty() || static_cast<int>(tokens.size()) + max_tokens > n_ctx) {
            g_last_status = kInvalidArgument;
            g_last_error = "コンテキスト長を超えました";
            return to_java(env, result);
        }

        if (callback) {
            callback_global = env->NewGlobalRef(callback);
            if (callback_global) {
                jclass callback_class = env->GetObjectClass(callback_global);
                if (callback_class) {
                    on_token = env->GetMethodID(callback_class, "onToken", "(Ljava/lang/String;)V");
                    env->DeleteLocalRef(callback_class);
                }
                if (env->ExceptionCheck()) env->ExceptionClear();
            }
        }

        // Optional KV prefix reuse (experiment, default OFF from Kotlin):
        // keep the longest common prefix with the previous prompt in KV
        // (seq_rm everything from the prefix end), decode only the suffix.
        // The planner guarantees a non-empty suffix (last token always
        // re-evaluated), so logits for generation always exist.
        size_t prefix_reuse = llm_kv::reuse_start_index(
            tokens, g_prev_prompt_tokens, g_prev_prompt_valid, reuse_prefix == JNI_TRUE);
        if (prefix_reuse > 0) {
            if (!llama_memory_seq_rm(llama_get_memory(g_ctx), 0,
                                     static_cast<llama_pos>(prefix_reuse), -1)) {
                prefix_reuse = 0; // partial removal refused: fall back to a full clear
                llama_memory_clear(llama_get_memory(g_ctx), true);
            }
        } else {
            llama_memory_clear(llama_get_memory(g_ctx), true);
        }

        // Prompt decode (single batch, logits only for the last token).
        {
            const size_t suffix = tokens.size() - prefix_reuse;
            llama_batch batch = llama_batch_init(static_cast<uint32_t>(suffix), 0, 1);
            batch.n_tokens = static_cast<int32_t>(suffix);
            for (size_t i = 0; i < suffix; ++i) {
                batch.token[i] = tokens[prefix_reuse + i];
                batch.pos[i] = static_cast<llama_pos>(prefix_reuse + i);
                batch.n_seq_id[i] = 1;
                batch.seq_id[i][0] = 0;
                batch.logits[i] = (i + 1 == suffix);
            }
            const int ret = llama_decode(g_ctx, batch);
            llama_batch_free(batch);
            if (ret != 0) {
                g_prev_prompt_valid = false;
                g_last_status = kInternal;
                g_last_error = "プロンプトの推論に失敗しました";
                if (callback_global) env->DeleteGlobalRef(callback_global);
                return to_java(env, result);
            }
            g_prev_prompt_tokens = tokens;
            g_prev_prompt_valid = true;
            if (const float * logits = llama_get_logits_ith(g_ctx, -1)) {
                const int32_t n_vocab = llama_vocab_n_tokens(vocab);
                g_last_prompt_logits.assign(logits, logits + n_vocab);
            } else {
                g_last_prompt_logits.clear();
            }
        }

        sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
        if (temperature < 0.01f) {
            llama_sampler_chain_add(sampler, llama_sampler_init_greedy());
        } else {
            llama_sampler_chain_add(sampler, llama_sampler_init_min_p(0.05f, 1));
            llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));
            const uint32_t seed = static_cast<uint32_t>(
                std::chrono::steady_clock::now().time_since_epoch().count());
            llama_sampler_chain_add(sampler, llama_sampler_init_dist(seed));
        }

        bool cancelled = false;
        for (int step = 0; step < max_tokens; ++step) {
            if (g_cancel.load(std::memory_order_relaxed)) {
                cancelled = true;
                break;
            }
            const llama_token token = llama_sampler_sample(sampler, g_ctx, -1);
            if (llama_vocab_is_eog(vocab, token)) {
                break;
            }
            const std::string piece = common_token_to_piece(vocab, token, false);
            result += piece;
            if (callback_global && on_token) {
                jstring piece_java = env->NewStringUTF(piece.c_str());
                if (piece_java) {
                    env->CallVoidMethod(callback_global, on_token, piece_java);
                    env->DeleteLocalRef(piece_java);
                    if (env->ExceptionCheck()) env->ExceptionClear();
                }
            }
            llama_token next_token = token;
            llama_batch batch = llama_batch_get_one(&next_token, 1);
            const int ret = llama_decode(g_ctx, batch);
            // NOTE: do not llama_batch_free() a get_one batch: it references the
            // caller's stack token array, so freeing it aborts (MTE tag check).
            if (ret != 0) {
                g_last_status = kInternal;
                g_last_error = "生成中に推論エラーが発生しました";
                break;
            }
        }
        if (cancelled) {
            g_last_status = kCancelled;
        }
    } catch (const std::exception & error) {
        g_last_status = kInternal;
        g_last_error = std::string("nativeGenerate: ") + error.what();
    } catch (...) {
        g_last_status = kInternal;
        g_last_error = "nativeGenerate: unknown exception";
    }
    if (sampler) llama_sampler_free(sampler);
    if (callback_global) env->DeleteGlobalRef(callback_global);
    return to_java(env, result);
}
