#include <algorithm>
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <limits>
#include <type_traits>
#include <vector>

#include "suggest/core/layout/proximity_info.h"
#include "suggest/core/layout/proximity_info_state.h"

using latinime::ProximityInfo;
using latinime::ProximityInfoState;
using latinime::ProximityInfoStateUtils;

static void check(bool condition, const char *message) {
    if (!condition) {
        std::fprintf(stderr, "%s\n", message);
        std::exit(1);
    }
}

// Only the two JNI array operations used to construct an uncalibrated layout.
struct IntArray : _jintArray {
    std::vector<jint> values;
    IntArray(std::initializer_list<jint> init) : values(init) {}
};

static jsize JNICALL arrayLength(JNIEnv *, jarray array) {
    return static_cast<jsize>(static_cast<IntArray *>(array)->values.size());
}

static void JNICALL readInts(JNIEnv *, jintArray array, jsize start, jsize length, jint *out) {
    const auto &values = static_cast<IntArray *>(array)->values;
    check(start >= 0 && length >= 0 && start + length <= static_cast<jsize>(values.size()),
            "fixture JNI array bounds");
    std::copy_n(values.begin() + start, length, out);
}

// Independent double reference: integrate horizontal strips using y = cy + r sin(theta).
static double fraction(int left, int right, int bottom, int cx, int cy, double r) {
    const double first = std::asin(std::clamp(-cy / r, -1.0, 1.0));
    const double last = std::asin(std::clamp((bottom - cy) / r, -1.0, 1.0));
    constexpr int strips = 8192;
    const double step = (last - first) / strips;
    double area = 0.0;
    for (int i = 0; i < strips; ++i) {
        const double halfWidth = r * std::cos(first + (i + 0.5) * step);
        const double width = std::min<double>(right, cx + halfWidth)
                - std::max<double>(left, cx - halfWidth);
        area += std::max(0.0, width) * halfWidth;
    }
    return area * step / (std::acos(-1.0) * r * r);
}

static double checkGeometry(const ProximityInfo &layout, int w, int h) {
    double maxError = 0.0;
    for (int x : {0, w / 2, w - int(0.292 * w), w - 1, w, w + 1, 2 * w}) {
        for (int y : {0, 7, h / 2, h - 1, h}) {
            const auto scores = layout.decomposeTapPosition(x, y);
            check(scores.size() == 2, "two tap scores");
            for (int k = 0; k < 2; ++k) {
                const double reference = fraction(k * w, (k + 1) * w, h, x, y, 0.292 * w);
                const double error = std::abs(scores[k] - reference);
                check(std::isfinite(scores[k]) && error < 0.000002, "tap score vs double reference");
                maxError = std::max(maxError, error);
            }
            if (x == w) {
                check(scores[0] == scores[1], "shared edge tie");
            } else {
                check(x < w ? scores[0] > scores[1] : scores[1] > scores[0], "tap ranking");
            }
        }
    }
    check(layout.decomposeTapPosition(-w, 0) == std::vector<float>({1, 0}), "nearest fallback");
    return maxError;
}

static void checkCache(const ProximityInfo &layout, int w, int h) {
    const int x[] = {w / 2, w, 3 * w / 2, w};
    const int y[] = {h / 2, h / 2 - 1, h / 2, h / 4};
    const int codes[] = {'a', 'a', 'b', 'a'};
    const int times[] = {0, 30, 60, 90};
    const std::vector<int> locale;
    ProximityInfoState state;
    for (bool swipe : {false, true}) {
        for (int points : {3, 4}) {
            state.initInputParams(0, 10, &layout, codes, points, x, y, times, nullptr, swipe, &locale);
            check(swipe ? (state.size() >= 2 && state.size() <= points) : state.size() == points,
                    "sampled point count");
            for (int row = 0; row < state.size(); ++row) {
                for (int key = 0; key < 2; ++key) {
                    const double dx = state.getInputX(row) - (key * w + (w - 1) / 2);
                    const double dy = state.getInputY(row) - h / 2;
                    const double expected = (dx * dx + dy * dy) / (double(w) * w);
                    check(std::abs(state.getPointToKeyLength(row, 'a' + key) - expected) < 1e-6,
                            "cache lookup by code point");
                    check(std::abs(state.getPointToKeyByIdLength(row, key) - expected) < 1e-6,
                            "cache lookup by key id");
                }
            }
        }
    }
    std::vector<float> cache = {1.0f};
    const std::vector<int> empty;
    ProximityInfoStateUtils::initGeometricDistanceInfos(&layout, 0, 0, true, &empty, &empty, &cache);
    check(cache.empty(), "empty point cache");
}

int main() {
    using Utils = ProximityInfoStateUtils;
    constexpr int keys = MAX_KEY_COUNT_IN_A_KEYBOARD;
    constexpr int rows = std::numeric_limits<int>::max();
    static_assert(Utils::distanceCacheRowOffset(0, keys) == 0);
    static_assert(Utils::distanceCacheRowOffset(rows, 0) == 0);
    static_assert(Utils::distanceCacheRowOffset(rows, keys) == uint64_t(rows) * keys);
    const uint64_t limit = std::vector<float>().max_size();
    if (limit / keys < rows) {
        const int last = static_cast<int>(limit / keys);
        check(Utils::distanceCacheRowOffset(last, keys) <= limit, "last representable row count");
        check(Utils::distanceCacheRowOffset(last + 1, keys) > limit, "first rejected row count");
    } else {
        check(Utils::distanceCacheRowOffset(rows, keys) <= limit, "all int row counts fit");
    }

    std::remove_const_t<std::remove_pointer_t<decltype(JNIEnv::functions)>> functions{};
    functions.GetArrayLength = arrayLength;
    functions.GetIntArrayRegion = readInts;
    JNIEnv env{&functions};
    IntArray grid{'a', 'b'};
    grid.values.resize(MAX_PROXIMITY_CHARS_SIZE, NOT_A_CODE_POINT);
    double maxError = 0.0;
    for (int w : {64, 100, 250}) {
        const int h = w;
        IntArray left{0, w}, top{0, 0}, widths{w - 1, w - 1}, heights{h, h}, codes{'a', 'b'};
        ProximityInfo layout(&env, 2 * w, h, 1, 1, w, h, &grid, 2, &left, &top, &widths,
                &heights, &codes, nullptr, nullptr, nullptr);
        maxError = std::max(maxError, checkGeometry(layout, w, h));
        checkCache(layout, w, h);
    }
    ProximityInfo noKeys(&env, 100, 100, 1, 1, 100, 100, &grid, 0, nullptr, nullptr, nullptr,
            nullptr, nullptr, nullptr, nullptr, nullptr);
    check(noKeys.decomposeTapPosition(0, 0).empty(), "empty layout scores");
    std::vector<float> cache{1.0f};
    const std::vector<int> points{0, 1};
    Utils::initGeometricDistanceInfos(&noKeys, 2, 0, true, &points, &points, &cache);
    check(cache.empty(), "empty key cache");
    std::printf("%zu-bit layout checks passed, max absolute tap fraction error %.9g\n",
            sizeof(size_t) * 8, maxError);
}
