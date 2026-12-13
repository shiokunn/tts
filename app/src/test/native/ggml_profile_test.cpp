// Host correctness test for the ggml per-op profiler (ggml-profile.patch).
// Builds synthetic graphs, computes them, and asserts profile counters.
// Requires the ggml CPU backend built from the patched tree (CI step:
// "ggml profile host test"). This validates counting correctness only —
// it is not a performance benchmark.
#include <cassert>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <vector>

#include "ggml.h"
#include "ggml-alloc.h"
#include "ggml-backend.h"
#include "ggml-cpu.h"

static uint64_t total_calls(const ggml_profile_snapshot & s) {
    uint64_t n = 0;
    for (int i = 0; i < GGML_OP_COUNT; i++) n += s.ops[i].calls;
    return n;
}

int main() {
    // Fresh state: disabled by default.
    assert(ggml_profile_is_enabled() == 0);
    ggml_profile_snapshot snap{};
    ggml_profile_get(&snap);
    const uint64_t gen0 = snap.generation;
    assert(total_calls(snap) == 0);

    struct ggml_init_params params = {
        /*.mem_size   =*/ 16 * 1024 * 1024,
        /*.mem_buffer =*/ nullptr,
        /*.no_alloc   =*/ true,
    };
    ggml_context * ctx = ggml_init(params);
    assert(ctx);

    ggml_tensor * a = ggml_new_tensor_2d(ctx, GGML_TYPE_F32, 8, 8);
    ggml_tensor * b = ggml_new_tensor_2d(ctx, GGML_TYPE_F32, 8, 8);
    ggml_tensor * c = ggml_add(ctx, a, b);
    ggml_tensor * d = ggml_mul(ctx, c, c);
    ggml_tensor * e = ggml_sum(ctx, d);
    ggml_set_output(e);

    ggml_cgraph * graph = ggml_new_graph(ctx);
    ggml_build_forward_expand(graph, e);

    // Deterministic input data.
    ggml_backend_buffer_t buf = ggml_backend_alloc_ctx_tensors_from_buft(
        ctx, ggml_backend_cpu_buffer_type());
    assert(buf);
    for (int i = 0; i < 64; i++) {
        ((float *) a->data)[i] = 1.0f + i * 0.01f;
        ((float *) b->data)[i] = 0.5f;
    }

    ggml_profile_reset();
    ggml_profile_get(&snap);
    assert(snap.generation == gen0 + 1); // reset bumps the generation

    ggml_profile_set_enabled(1);
    ggml_profile_set_phase(2);
    ggml_profile_note_step();
    ggml_profile_note_step();
    const int32_t n_threads = 2;
    ggml_graph_compute_with_ctx(ctx, graph, n_threads);

    ggml_profile_get(&snap);
    assert(ggml_profile_is_enabled() == 1);
    assert(ggml_profile_get_phase() == 2);
    assert(snap.graphs >= 1);
    assert(snap.nodes >= 3);
    assert(snap.graph_wall_ns > 0);
    assert(snap.steps == 2);
    const uint64_t calls = total_calls(snap);
    assert(calls >= 2); // ADD + MUL (+ SUM) recorded on thread 0
    // Type mini-table: at least one op recorded its src0 type (F32 here).
    bool saw_type = false;
    for (int i = 0; i < GGML_OP_COUNT && !saw_type; i++) {
        for (int k = 0; k < 4; k++) {
            if (snap.ops[i].type_calls[k] > 0) {
                assert(snap.ops[i].type_keys[k] == GGML_TYPE_F32);
                saw_type = true;
            }
        }
    }
    assert(saw_type);
    // Phase 2 (sampling) accumulated wall time on thread 0.
    assert(snap.phases[2].wall_ns > 0);
    assert(snap.phases[2].thread_ns >= snap.phases[2].wall_ns);

    // Result sanity: sum of (1.5 + i*0.01)^2 for i in 0..63, computed independently.
    double expected = 0.0;
    for (int i = 0; i < 64; i++) {
        const double v = (1.0 + i * 0.01) + 0.5;
        expected += v * v;
    }
    const float got = ((const float *) e->data)[0];
    assert(std::fabs(got - expected) < 1e-3);

    ggml_profile_set_enabled(0);
    ggml_free(ctx);
    ggml_backend_buffer_free(buf);
    std::printf("ggml_profile_test: OK (calls=%llu graphs=%llu)\n",
                (unsigned long long) calls, (unsigned long long) snap.graphs);
    return 0;
}
