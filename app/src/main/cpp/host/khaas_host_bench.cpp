// Host-side benchmark for the SAME native core the Android app uses (khaas_whisper_core.cpp).
// Not part of the APK. Measures model load time, per-window and total processing time, real-time factor and peak memory
// on whatever computer runs it, and prints the recognised words in the app's tab-separated format.
//
//   usage: khaas_host_bench <ggml-tiny.bin> <16kHz-mono-16bit.wav> [language=auto] [threads=4] [prompt]
//
// Phone numbers will differ (arm64 little cores, thermal limits): use this for relative comparisons and regressions, and use the
// app's own whisper_bench.csv (see WhisperBench.kt) for real on-device figures.
#include "../khaas_whisper_core.h"

#include <sys/resource.h>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <vector>

static bool read_wav16(const char * path, std::vector<float> & out) {
    std::ifstream f(path, std::ios::binary);
    if (!f) return false;
    std::vector<char> b((std::istreambuf_iterator<char>(f)), std::istreambuf_iterator<char>());
    if (b.size() < 44 || std::memcmp(b.data(), "RIFF", 4) != 0) return false;
    size_t p = 12;
    uint16_t channels = 1, bits = 16; uint32_t rate = 16000;
    while (p + 8 <= b.size()) {
        uint32_t n; std::memcpy(&n, &b[p + 4], 4);
        if (!std::memcmp(&b[p], "fmt ", 4)) {
            std::memcpy(&channels, &b[p + 10], 2); std::memcpy(&rate, &b[p + 12], 4); std::memcpy(&bits, &b[p + 22], 2);
        } else if (!std::memcmp(&b[p], "data", 4)) {
            if (channels != 1 || bits != 16 || rate != 16000) { std::fprintf(stderr, "need 16 kHz mono 16-bit (got %u Hz, %u ch, %u bit)\n", rate, channels, bits); return false; }
            size_t count = std::min<size_t>(n, b.size() - p - 8) / 2;
            out.resize(count);
            for (size_t i = 0; i < count; ++i) { int16_t s; std::memcpy(&s, &b[p + 8 + i * 2], 2); out[i] = s / 32768.0f; }
            return true;
        }
        p += 8 + n + (n & 1);
    }
    return false;
}

int main(int argc, char ** argv) {
    if (argc < 3) { std::fprintf(stderr, "usage: %s model.bin audio.wav [language] [threads] [prompt]\n", argv[0]); return 2; }
    const char * lang = argc > 3 ? argv[3] : "auto";
    const int threads = argc > 4 ? std::atoi(argv[4]) : 4;
    const char * prompt = argc > 5 ? argv[5] : "";
    std::vector<float> pcm;
    if (!read_wav16(argv[2], pcm)) { std::fprintf(stderr, "cannot read %s\n", argv[2]); return 2; }
    using clk = std::chrono::steady_clock;
    auto ms = [](clk::time_point a, clk::time_point b) { return std::chrono::duration<double, std::milli>(b - a).count(); };

    std::string err;
    auto t0 = clk::now();
    KwHandle * h = kw_init(argv[1], err);
    auto t1 = clk::now();
    if (!h) { std::fprintf(stderr, "load failed: %s\n", err.c_str()); return 1; }
    const double loadMs = ms(t0, t1);

    const size_t win = 16000 * 30, step = 16000 * 25;   // the app's 30 s windows every 25 s
    double procMs = 0; int windows = 0; std::string all;
    for (size_t at = 0; at < pcm.size(); at += step) {
        size_t n = std::min(win, pcm.size() - at);
        if (n < 16000) break;
        std::string out, e;
        auto a = clk::now();
        int rc = kw_transcribe(h, pcm.data() + at, (int)n, lang, prompt, threads, out, e);
        auto b = clk::now();
        if (rc < 0) { std::fprintf(stderr, "window %d failed: %s\n", windows, e.c_str()); kw_free(h); return 1; }
        procMs += ms(a, b); ++windows;
        std::fprintf(stderr, "window %d (%.1f s of audio): %.0f ms\n", windows, n / 16000.0, ms(a, b));
        all += out;
        if (at + n >= pcm.size()) break;
    }
    struct rusage ru; getrusage(RUSAGE_SELF, &ru);
    const double audioS = pcm.size() / 16000.0;
    std::printf("%s", all.c_str());
    std::fprintf(stderr, "\nload_ms=%.0f process_ms=%.0f audio_s=%.1f realtime_factor=%.3f windows=%d threads=%d peak_rss_mb=%.0f\n",
        loadMs, procMs, audioS, procMs / 1000.0 / audioS, windows, threads, ru.ru_maxrss / 1024.0);
    kw_free(h);
    return 0;
}
