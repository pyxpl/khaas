#include "khaas_whisper_core.h"

#include <cstdio>
#include <cstring>
#include <memory>
#include <new>

static void quiet_log(enum ggml_log_level, const char *, void *) {}
static bool should_abort(void * userData) {
    const auto * handle = static_cast<const KwHandle *>(userData);
    return handle == nullptr || handle->cancelled.load(std::memory_order_relaxed);
}

KwHandle * kw_init(const char * modelPath, std::string & error) {
    if (modelPath == nullptr || *modelPath == '\0') {
        error = "model path is empty";
        return nullptr;
    }
    whisper_log_set(quiet_log, nullptr);
    whisper_context_params params = whisper_context_default_params();
    params.use_gpu = false;
    params.flash_attn = false;
    whisper_context * context = whisper_init_from_file_with_params(modelPath, params);
    if (context == nullptr) {
        error = "Whisper could not load the model file";
        return nullptr;
    }
    auto * handle = new (std::nothrow) KwHandle();
    if (handle == nullptr) {
        whisper_free(context);
        error = "not enough memory for Whisper context";
        return nullptr;
    }
    handle->context = context;
    return handle;
}

void kw_free(KwHandle * handle) {
    if (handle == nullptr) return;
    if (handle->context != nullptr) whisper_free(handle->context);
    delete handle;
}

void kw_cancel(KwHandle * handle) {
    if (handle != nullptr) handle->cancelled.store(true, std::memory_order_relaxed);
}

void kw_reset_cancel(KwHandle * handle) {
    if (handle != nullptr) handle->cancelled.store(false, std::memory_order_relaxed);
}

int kw_transcribe(KwHandle * handle, const float * pcm, int count, const char * language,
                  const char * prompt, int threads, std::string & output, std::string & error) {
    if (handle == nullptr || handle->context == nullptr) {
        error = "Whisper context is not loaded";
        return -1;
    }
    if (pcm == nullptr || count < 1600) return 0;

    std::lock_guard<std::mutex> guard(handle->runMutex);
    if (should_abort(handle)) return 1;

    whisper_full_params params = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    params.n_threads = threads < 1 ? 1 : threads;
    params.print_progress = false;
    params.print_realtime = false;
    params.print_timestamps = false;
    params.print_special = false;
    params.translate = false;
    params.no_context = true;            // each overlapping window is decoded independently
    params.token_timestamps = true;
    params.max_len = 1;
    params.split_on_word = true;
    params.thold_pt = 0.01f;
    params.suppress_blank = true;
    params.suppress_nst = true;
    params.temperature = 0.0f;
    params.temperature_inc = 0.0f;
    params.no_speech_thold = 0.6f;
    params.greedy.best_of = 1;

    const bool autoLanguage = language == nullptr || *language == '\0' || std::strcmp(language, "auto") == 0;
    params.language = autoLanguage ? "auto" : language;
    params.detect_language = false;
    params.initial_prompt = (prompt != nullptr && *prompt != '\0') ? prompt : nullptr;
    params.abort_callback = should_abort;
    params.abort_callback_user_data = handle;

    const int rc = whisper_full(handle->context, params, pcm, count);
    if (should_abort(handle)) return 1;
    if (rc != 0) {
        error = "Whisper inference failed (" + std::to_string(rc) + ")";
        return -1;
    }

    output.clear();
    const int languageId = whisper_full_lang_id(handle->context);
    const char * detectedLanguage = languageId >= 0 ? whisper_lang_str(languageId) : nullptr;
    output += "L\t";
    output += detectedLanguage != nullptr ? detectedLanguage : (autoLanguage ? "" : language);
    output += "\n";

    const int segmentCount = whisper_full_n_segments(handle->context);
    for (int i = 0; i < segmentCount; ++i) {
        const char * text = whisper_full_get_segment_text(handle->context, i);
        if (text == nullptr || *text == '\0') continue;

        double probabilitySum = 0.0;
        int probabilityCount = 0;
        const whisper_token endOfText = whisper_token_eot(handle->context);
        const int tokenCount = whisper_full_n_tokens(handle->context, i);
        for (int k = 0; k < tokenCount; ++k) {
            const whisper_token_data token = whisper_full_get_token_data(handle->context, i, k);
            if (token.id >= endOfText) continue;
            probabilitySum += token.p;
            ++probabilityCount;
        }
        const float probability = probabilityCount > 0
            ? static_cast<float>(probabilitySum / probabilityCount) : 0.0f;

        // whisper.cpp timestamps are in centiseconds (10 ms units).
        const float noSpeechProbability = whisper_full_get_segment_no_speech_prob(handle->context, i);
        char header[112];
        std::snprintf(header, sizeof(header), "S\t%lld\t%lld\t%.4f\t%.4f\t",
            static_cast<long long>(whisper_full_get_segment_t0(handle->context, i)),
            static_cast<long long>(whisper_full_get_segment_t1(handle->context, i)),
            noSpeechProbability, probability);
        output += header;
        for (const char * p = text; *p != '\0'; ++p) {
            output += (*p == '\t' || *p == '\n' || *p == '\r') ? ' ' : *p;
        }
        output += '\n';
    }
    return 0;
}
