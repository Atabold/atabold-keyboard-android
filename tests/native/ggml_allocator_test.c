#include "ggml-alloc.h"
#include "ggml-backend.h"

#include <stdio.h>
#include <stdlib.h>

static bool check_sum(ggml_backend_t cpu, ggml_gallocr_t alloc, ggml_tallocr_t first,
                      ggml_tallocr_t second, size_t graph_size) {
    const size_t metadata = 3 * ggml_tensor_overhead() + ggml_graph_overhead_custom(graph_size, false);
    struct ggml_context * ctx = ggml_init((struct ggml_init_params) { metadata, NULL, true });
    struct ggml_tensor * left  = ggml_new_tensor_1d(ctx, GGML_TYPE_F32, 4);
    struct ggml_tensor * right = ggml_new_tensor_1d(ctx, GGML_TYPE_F32, 4);
    struct ggml_tensor * sum   = ggml_add(ctx, left, right);
    struct ggml_cgraph * graph = ggml_new_graph_custom(ctx, graph_size, false);
    ggml_build_forward_expand(graph, sum);

    ggml_tallocr_reset(first);
    bool ok = true;
    if (second == NULL) {
        size_t used = ggml_gallocr_alloc_graph(alloc, first, graph);
        ok = used > 0 && used == ggml_tallocr_max_size(first);
    } else {
        ggml_tallocr_reset(second);
        struct ggml_hash_set keys = graph->visited_hash_table;
        ggml_tallocr_t * buffers = calloc(keys.size, sizeof(*buffers));
        for (size_t i = 0; i < keys.size; ++i) {
            buffers[i] = keys.keys[i] == right ? second : first;
        }
        ggml_gallocr_alloc_graph_n(alloc, graph, keys, buffers);
        free(buffers);
    }
    ok = ok && left->buffer == ggml_tallocr_get_buffer(first)
            && right->buffer == ggml_tallocr_get_buffer(second == NULL ? first : second)
            && sum->buffer == ggml_tallocr_get_buffer(first);

    for (int i = 0; i < 4; ++i) {
        ggml_set_f32_1d(left, i, (float)i);
        ggml_set_f32_1d(right, i, 10.0f + i);
    }
    ggml_backend_graph_compute(cpu, graph);
    for (int i = 0; i < 4; ++i) {
        ok = ok && ggml_get_f32_1d(sum, i) == 10.0f + 2 * i;
    }
    ggml_free(ctx);
    if (!ok) {
        fprintf(stderr, "Wrong allocation or sum for %s allocation, graph capacity %zu\n",
                second == NULL ? "single" : "multi", graph_size);
    }
    return ok;
}

int main(void) {
    ggml_backend_t cpu = ggml_backend_cpu_init();
    ggml_backend_cpu_set_n_threads(cpu, 1);
    ggml_tallocr_t first = ggml_tallocr_new_from_backend(cpu, 1024);
    ggml_tallocr_t second = ggml_tallocr_new_from_backend(cpu, 1024);
    ggml_gallocr_t alloc = ggml_gallocr_new();
    const struct {
        size_t capacity;
        bool multi;
    } graphs[] = {
        { 8, false }, { 8, false }, { 32, true }, { 32, true },
        { 64, false }, { 8, false }, { 8, true },
    };
    bool ok = true;
    for (size_t i = 0; i < sizeof(graphs) / sizeof(graphs[0]); ++i) {
        if (!check_sum(cpu, alloc, first, graphs[i].multi ? second : NULL, graphs[i].capacity)) {
            ok = false;
        }
    }
    ggml_gallocr_free(alloc);
    ggml_tallocr_free(second);
    ggml_tallocr_free(first);
    ggml_backend_free(cpu);
    return ok ? EXIT_SUCCESS : EXIT_FAILURE;
}
