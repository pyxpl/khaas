#include <jni.h>
#include <cstdint>
#include <limits>
#include <string>
#include <vector>
#include "khaas_whisper_core.h"


// JNI's GetStringUTFChars/NewStringUTF use Modified UTF-8. Whisper expects standard UTF-8,
// and NewStringUTF cannot safely return four-byte UTF-8 characters (for example emoji).
// Convert explicitly so Hindi, Punjabi, emoji and other Unicode lyric text survive the bridge.
static std::string toUtf8(JNIEnv * env, jstring value) {
    const jsize length = env->GetStringLength(value);
    const jchar * chars = env->GetStringChars(value, nullptr);
    if (chars == nullptr) return {};
    std::string out;
    out.reserve(static_cast<size_t>(length) * 3);
    for (jsize i = 0; i < length; ++i) {
        uint32_t cp = chars[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < length) {
            const uint32_t low = chars[i + 1];
            if (low >= 0xDC00 && low <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (low - 0xDC00);
                ++i;
            } else cp = 0xFFFD;
        } else if (cp >= 0xDC00 && cp <= 0xDFFF) cp = 0xFFFD;

        if (cp <= 0x7F) out.push_back(static_cast<char>(cp));
        else if (cp <= 0x7FF) {
            out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else if (cp <= 0xFFFF) {
            out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        }
    }
    env->ReleaseStringChars(value, chars);
    return out;
}

static jstring toJavaString(JNIEnv * env, const std::string & value) {
    std::vector<jchar> out;
    out.reserve(value.size());
    const auto * bytes = reinterpret_cast<const unsigned char *>(value.data());
    size_t i = 0;
    while (i < value.size()) {
        uint32_t cp = 0xFFFD;
        const unsigned char b0 = bytes[i];
        size_t count = 1;
        if (b0 < 0x80) cp = b0;
        else if ((b0 & 0xE0) == 0xC0 && i + 1 < value.size()) {
            const unsigned char b1 = bytes[i + 1];
            if ((b1 & 0xC0) == 0x80) { cp = ((b0 & 0x1F) << 6) | (b1 & 0x3F); count = 2; if (cp < 0x80) cp = 0xFFFD; }
        } else if ((b0 & 0xF0) == 0xE0 && i + 2 < value.size()) {
            const unsigned char b1 = bytes[i + 1], b2 = bytes[i + 2];
            if ((b1 & 0xC0) == 0x80 && (b2 & 0xC0) == 0x80) {
                cp = ((b0 & 0x0F) << 12) | ((b1 & 0x3F) << 6) | (b2 & 0x3F); count = 3;
                if (cp < 0x800 || (cp >= 0xD800 && cp <= 0xDFFF)) cp = 0xFFFD;
            }
        } else if ((b0 & 0xF8) == 0xF0 && i + 3 < value.size()) {
            const unsigned char b1 = bytes[i + 1], b2 = bytes[i + 2], b3 = bytes[i + 3];
            if ((b1 & 0xC0) == 0x80 && (b2 & 0xC0) == 0x80 && (b3 & 0xC0) == 0x80) {
                cp = ((b0 & 0x07) << 18) | ((b1 & 0x3F) << 12) | ((b2 & 0x3F) << 6) | (b3 & 0x3F); count = 4;
                if (cp < 0x10000 || cp > 0x10FFFF) cp = 0xFFFD;
            }
        }
        i += count;
        if (cp <= 0xFFFF) out.push_back(static_cast<jchar>(cp));
        else {
            cp -= 0x10000;
            out.push_back(static_cast<jchar>(0xD800 + (cp >> 10)));
            out.push_back(static_cast<jchar>(0xDC00 + (cp & 0x3FF)));
        }
        if (out.size() > static_cast<size_t>(std::numeric_limits<jsize>::max())) return nullptr;
    }
    return env->NewString(out.data(), static_cast<jsize>(out.size()));
}

static void throwIllegalState(JNIEnv * env, const std::string & message) {
    jclass cls = env->FindClass("java/lang/IllegalStateException");
    if (cls != nullptr) env->ThrowNew(cls, message.c_str());
}

extern "C" {
JNIEXPORT jlong JNICALL Java_com_khaas_player_lyrics_WhisperNative_init(JNIEnv * env, jobject, jstring path) {
    if (path == nullptr) { throwIllegalState(env, "model path is null"); return 0; }
    const std::string nativePath = toUtf8(env, path);
    if (env->ExceptionCheck()) return 0;
    std::string error;
    KwHandle * handle = kw_init(nativePath.c_str(), error);
    if (handle == nullptr) { throwIllegalState(env, error); return 0; }
    return reinterpret_cast<jlong>(handle);
}

JNIEXPORT void JNICALL Java_com_khaas_player_lyrics_WhisperNative_free(JNIEnv *, jobject, jlong value) {
    kw_free(reinterpret_cast<KwHandle *>(value));
}

JNIEXPORT void JNICALL Java_com_khaas_player_lyrics_WhisperNative_cancel(JNIEnv *, jobject, jlong value) {
    kw_cancel(reinterpret_cast<KwHandle *>(value));
}

JNIEXPORT void JNICALL Java_com_khaas_player_lyrics_WhisperNative_resetCancel(JNIEnv *, jobject, jlong value) {
    kw_reset_cancel(reinterpret_cast<KwHandle *>(value));
}

JNIEXPORT jstring JNICALL Java_com_khaas_player_lyrics_WhisperNative_transcribe(
    JNIEnv * env, jobject, jlong value, jfloatArray samples, jstring lang, jstring prompt, jint threads) {
    auto * handle = reinterpret_cast<KwHandle *>(value);
    if (handle == nullptr || samples == nullptr || lang == nullptr || prompt == nullptr) {
        throwIllegalState(env, "invalid Whisper transcription input");
        return nullptr;
    }
    const jsize count = env->GetArrayLength(samples);
    jfloat * pcm = env->GetFloatArrayElements(samples, nullptr);
    if (pcm == nullptr) return nullptr;
    const std::string language = toUtf8(env, lang);
    if (env->ExceptionCheck()) { env->ReleaseFloatArrayElements(samples, pcm, JNI_ABORT); return nullptr; }
    const std::string context = toUtf8(env, prompt);
    if (env->ExceptionCheck()) { env->ReleaseFloatArrayElements(samples, pcm, JNI_ABORT); return nullptr; }

    std::string output;
    std::string error;
    const int rc = kw_transcribe(handle, pcm, count, language.c_str(), context.c_str(), threads, output, error);
    env->ReleaseFloatArrayElements(samples, pcm, JNI_ABORT);
    if (rc == 1) return nullptr;
    if (rc != 0) { throwIllegalState(env, error); return nullptr; }
    return toJavaString(env, output);
}
}
