// Pure prompt-prefix reuse planning for llm_jni (header-only for host tests).
//
// Invariants:
//  - The returned start index is ALWAYS < tokens.size() (when tokens non-empty),
//    so the decode suffix is at least 1 token: the final prompt token is always
//    re-evaluated, guaranteeing logits for the first generated token even when
//    the new prompt is identical to the previous one (suffix would be 0).
//  - Reuse below kMinReusePrefix tokens is not worth the seq_rm risk.
//  - Reuse is only ever a prefix of the PREVIOUS prompt, which the caller has
//    already decoded into KV; generated tokens after it are removed by the
//    caller's seq_rm(start, -1), so cancel/failure mid-generation cannot leak
//    stale KV into the next call (the caller invalidates on decode failure).
#pragma once

#include <cstddef>
#include <vector>

namespace llm_kv {

constexpr size_t kMinReusePrefix = 8;

template <typename Token>
size_t reuse_start_index(const std::vector<Token> &tokens,
                         const std::vector<Token> &prev_tokens, bool prev_valid,
                         bool reuse_enabled) {
    if (!reuse_enabled || !prev_valid || tokens.empty()) {
        return 0;
    }
    const size_t common = tokens.size() < prev_tokens.size() ? tokens.size() : prev_tokens.size();
    size_t prefix = 0;
    while (prefix < common && tokens[prefix] == prev_tokens[prefix]) {
        ++prefix;
    }
    if (prefix < kMinReusePrefix) {
        return 0;
    }
    if (prefix >= tokens.size()) {
        // Identical prompt: re-evaluate the last token so logits exist.
        return tokens.size() - 1;
    }
    return prefix;
}

}  // namespace llm_kv
