// JNI side of the Rust core (rust/khaas-core). All the maths is in Rust; this file only checks what Java hands over
// and calls it. Written in C so the signatures are checked against the real jni.h.
#include <jni.h>
#include <stdint.h>
#include <stddef.h>

int32_t khaas_eq_process(const uint8_t *in, size_t in_len, uint8_t *out, size_t out_len, int32_t enc, int32_t channels,
                         double preamp, const double *coef, uint32_t active, double *z, size_t z_len);
int32_t khaas_flac_encode(const int32_t *left, const int32_t *right, size_t n, uint64_t frame_no, const double *window,
                          uint8_t *out, size_t out_len);
int64_t khaas_flac_decode(const uint8_t *data, size_t len, int32_t *left, int32_t *right, size_t cap);

int32_t khaas_analyze(const uint8_t *data, size_t data_len, size_t frames, int32_t channels, int32_t float_pcm, double *state,
                      size_t hop_len, double *hops, size_t hops_len, float *peaks, size_t peaks_len);

#define KHAAS_FAILED (-2)
#define EQ_BANDS 10
#define EQ_MAX_CHANNELS 8

JNIEXPORT jint JNICALL Java_com_khaas_player_nativecore_KhaasCore_nVersion(JNIEnv *env, jclass cls) {
    (void) env; (void) cls;
    return 1;
}

// Filters inLen bytes starting at inOff of one direct buffer into another. coef = 50 doubles, z = channels * 20 doubles.
JNIEXPORT jint JNICALL Java_com_khaas_player_nativecore_KhaasCore_nEq(
        JNIEnv *env, jclass cls, jobject in, jint inOff, jint inLen, jobject out, jint outOff, jint outLen, jint enc,
        jint channels, jdouble preamp, jdoubleArray coef, jint active, jdoubleArray z) {
    (void) cls;
    if (!in || !out || !coef || !z || inOff < 0 || inLen < 0 || outOff < 0 || outLen < 0) return KHAAS_FAILED;
    if (channels < 1 || channels > EQ_MAX_CHANNELS) return KHAAS_FAILED;
    uint8_t *ip = (*env)->GetDirectBufferAddress(env, in);
    uint8_t *op = (*env)->GetDirectBufferAddress(env, out);
    jlong ic = (*env)->GetDirectBufferCapacity(env, in);
    jlong oc = (*env)->GetDirectBufferCapacity(env, out);
    if (!ip || !op || ic < 0 || oc < 0) return KHAAS_FAILED;                       // not a direct buffer
    if ((jlong) inOff + inLen > ic || (jlong) outOff + outLen > oc) return KHAAS_FAILED;
    // the two ranges must not overlap
    if (ip + inOff < op + outOff + outLen && op + outOff < ip + inOff + inLen) return KHAAS_FAILED;
    size_t zLen = (size_t) channels * EQ_BANDS * 2;
    if ((*env)->GetArrayLength(env, coef) != EQ_BANDS * 5 || (*env)->GetArrayLength(env, z) != (jsize) zLen) return KHAAS_FAILED;
    double c[EQ_BANDS * 5];
    double zs[EQ_MAX_CHANNELS * EQ_BANDS * 2];
    (*env)->GetDoubleArrayRegion(env, coef, 0, EQ_BANDS * 5, c);
    (*env)->GetDoubleArrayRegion(env, z, 0, (jsize) zLen, zs);
    if ((*env)->ExceptionCheck(env)) return KHAAS_FAILED;
    int32_t r = khaas_eq_process(ip + inOff, (size_t) inLen, op + outOff, (size_t) outLen, enc, channels, preamp, c,
                                 (uint32_t) active, zs, zLen);
    if (r == 0) (*env)->SetDoubleArrayRegion(env, z, 0, (jsize) zLen, zs);
    return r;
}

JNIEXPORT jint JNICALL Java_com_khaas_player_nativecore_KhaasCore_nFlacEncode(
        JNIEnv *env, jclass cls, jintArray left, jintArray right, jint n, jlong frameNo, jdoubleArray window, jbyteArray out) {
    (void) cls;
    if (!left || !right || !window || !out || n < 1 || n > 4096 || frameNo < 0) return KHAAS_FAILED;
    if ((*env)->GetArrayLength(env, left) < n || (*env)->GetArrayLength(env, right) < n ||
        (*env)->GetArrayLength(env, window) != 4096) return KHAAS_FAILED;
    jsize outLen = (*env)->GetArrayLength(env, out);
    jint *l = (*env)->GetPrimitiveArrayCritical(env, left, NULL);
    if (!l) return KHAAS_FAILED;
    jint *r = (*env)->GetPrimitiveArrayCritical(env, right, NULL);
    jdouble *w = r ? (*env)->GetPrimitiveArrayCritical(env, window, NULL) : NULL;
    jbyte *o = w ? (*env)->GetPrimitiveArrayCritical(env, out, NULL) : NULL;
    int32_t res = KHAAS_FAILED;
    if (o) res = khaas_flac_encode(l, r, (size_t) n, (uint64_t) frameNo, w, (uint8_t *) o, (size_t) outLen);
    // no JNI calls between Get and Release of critical arrays
    if (o) (*env)->ReleasePrimitiveArrayCritical(env, out, o, 0);
    if (w) (*env)->ReleasePrimitiveArrayCritical(env, window, w, JNI_ABORT);
    if (r) (*env)->ReleasePrimitiveArrayCritical(env, right, r, JNI_ABORT);
    (*env)->ReleasePrimitiveArrayCritical(env, left, l, JNI_ABORT);
    return res;
}

// Decodes the FLAC frame at data[off]. Returns (bytes used << 32 | samples), -1 = need more bytes, -2 = decode in Kotlin.
JNIEXPORT jlong JNICALL Java_com_khaas_player_nativecore_KhaasCore_nFlacDecode(
        JNIEnv *env, jclass cls, jbyteArray data, jint off, jint len, jintArray left, jintArray right) {
    (void) cls;
    if (!data || !left || !right || off < 0 || len < 0) return KHAAS_FAILED;
    if ((jlong) off + len > (*env)->GetArrayLength(env, data)) return KHAAS_FAILED;
    jsize cap = (*env)->GetArrayLength(env, left);
    if ((*env)->GetArrayLength(env, right) < cap) cap = (*env)->GetArrayLength(env, right);
    jbyte *d = (*env)->GetPrimitiveArrayCritical(env, data, NULL);
    if (!d) return KHAAS_FAILED;
    jint *l = (*env)->GetPrimitiveArrayCritical(env, left, NULL);
    jint *r = l ? (*env)->GetPrimitiveArrayCritical(env, right, NULL) : NULL;
    int64_t res = KHAAS_FAILED;
    if (r) res = khaas_flac_decode((const uint8_t *) d + off, (size_t) len, l, r, (size_t) cap);
    if (r) (*env)->ReleasePrimitiveArrayCritical(env, right, r, 0);
    if (l) (*env)->ReleasePrimitiveArrayCritical(env, left, l, 0);
    (*env)->ReleasePrimitiveArrayCritical(env, data, d, JNI_ABORT);
    return (jlong) res;
}

// Envelope filter and peaks for one decoded buffer. state = 8 doubles (see analyze.rs). Returns the hop count or < 0.
JNIEXPORT jint JNICALL Java_com_khaas_player_nativecore_KhaasCore_nAnalyze(
        JNIEnv *env, jclass cls, jobject buf, jint off, jint frames, jint channels, jint floatPcm, jdoubleArray state, jint hopLen,
        jdoubleArray hops, jfloatArray peaks) {
    (void) cls;
    if (!buf || !state || !hops || !peaks || off < 0 || frames < 0 || channels < 1 || hopLen < 1) return KHAAS_FAILED;
    uint8_t *p = (*env)->GetDirectBufferAddress(env, buf);
    jlong cap = (*env)->GetDirectBufferCapacity(env, buf);
    if (!p || cap < 0 || off > cap) return KHAAS_FAILED;
    if ((*env)->GetArrayLength(env, state) != 8) return KHAAS_FAILED;
    jsize hopsLen = (*env)->GetArrayLength(env, hops);
    jsize peaksLen = (*env)->GetArrayLength(env, peaks);
    double st[8];
    (*env)->GetDoubleArrayRegion(env, state, 0, 8, st);
    if ((*env)->ExceptionCheck(env)) return KHAAS_FAILED;
    // hops and peaks are filled by Rust into temporary copies so no array is pinned during the call
    double *h = (double *) (*env)->GetPrimitiveArrayCritical(env, hops, NULL);
    if (!h) return KHAAS_FAILED;
    float *pk = (float *) (*env)->GetPrimitiveArrayCritical(env, peaks, NULL);
    int32_t res = KHAAS_FAILED;
    if (pk) res = khaas_analyze(p + off, (size_t) (cap - off), (size_t) frames, channels, floatPcm, st, (size_t) hopLen, h,
                                (size_t) hopsLen, pk, (size_t) peaksLen);
    if (pk) (*env)->ReleasePrimitiveArrayCritical(env, peaks, pk, 0);
    (*env)->ReleasePrimitiveArrayCritical(env, hops, h, 0);
    if (res >= 0) (*env)->SetDoubleArrayRegion(env, state, 0, 8, st);
    return res;
}
