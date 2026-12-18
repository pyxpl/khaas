#pragma once
#include <atomic>
#include <mutex>
#include <string>
#include "whisper.h"

struct KwHandle {
    whisper_context * context = nullptr;
    std::atomic<bool> cancelled{false};
    std::mutex runMutex;
};

KwHandle * kw_init(const char * modelPath, std::string & error);
void kw_free(KwHandle * handle);
void kw_cancel(KwHandle * handle);
void kw_reset_cancel(KwHandle * handle);
int kw_transcribe(KwHandle * handle, const float * pcm, int count, const char * language,
                  const char * prompt, int threads, std::string & output, std::string & error);
