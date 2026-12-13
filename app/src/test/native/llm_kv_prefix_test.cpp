// Host-side correctness tests for the KV prefix planner (llm_kv_prefix.h).
// No model or llama linkage needed: the planner is pure. Built in CI with a
// plain host compiler (see .github/workflows/build-apk.yml "KV prefix tests").
//
// Logits-equality protocol (device, later): run the same prompt twice with
// reuse OFF then ON (temperature 0/greedy) and require byte-identical outputs;
// then a shared-system/different-user pair likewise. The planner invariants
// tested here (suffix >= 1, exact-prefix only) are the precondition for that
// equality; they do not by themselves prove llama KV equivalence.
#include <cassert>
#include <cstdio>
#include <vector>

#include "llm_kv_prefix.h"

using llm_kv::reuse_start_index;

static std::vector<int> seq(int n, int base = 0) {
    std::vector<int> v;
    for (int i = 0; i < n; ++i) v.push_back(base + i);
    return v;
}

int main() {
    const auto prompt = seq(100);

    // Identical prompt: suffix would be 0 -> last token re-evaluated.
    assert(reuse_start_index(prompt, prompt, true, true) == 99);

    // Shared 50-token prefix, then divergence.
    auto diverged = prompt;
    diverged[50] = 9999;
    assert(reuse_start_index(diverged, prompt, true, true) == 50);

    // Short prompts are never reused.
    assert(reuse_start_index(seq(5), seq(5), true, true) == 0);

    // Prefix shorter than the minimum (7 shared) -> 0.
    auto short_shared = prompt;
    short_shared[7] = 9999;
    assert(reuse_start_index(short_shared, prompt, true, true) == 0);

    // Disabled / invalid previous state -> 0.
    assert(reuse_start_index(prompt, prompt, true, false) == 0);
    assert(reuse_start_index(prompt, prompt, false, true) == 0);

    // Previous prompt is a strict prefix of the new one: reuse all of it,
    // decode the remaining suffix (which includes at least the new tokens).
    assert(reuse_start_index(seq(120), seq(100), true, true) == 100);

    // New prompt is a strict prefix of the previous one: re-evaluate last token.
    assert(reuse_start_index(seq(60), seq(100), true, true) == 59);

    // Empty current prompt: 0 (caller rejects empty prompts before this).
    assert(reuse_start_index(std::vector<int>{}, prompt, true, true) == 0);

    std::printf("llm_kv_prefix_test: OK\n");
    return 0;
}
