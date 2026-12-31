// JNI shim over tinyasr's C API (../tinyasr/include/tinyasr.h). See Engine.java.
#define _GNU_SOURCE
#include <android/asset_manager_jni.h>
#include <jni.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#include "tinyasr.h"

// How hard to listen for the user's words. On 18 phone calls with 23 mentions of 3 names: tinyasr's default (1.3) found 1,
// 4 found 9 with fewer errors overall and clean speech unharmed; 6 heard them everywhere (71).
#define WORDS_SCORE 4.0f

#define FN(name) Java_app_tinydictate_Engine_##name

static double now(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec + t.tv_nsec * 1e-9;
}

// tinyasr.h's advice: steps wait for their slowest thread, so use only the big cores. Returns how many; 0: unknown.
static int pin_to_big_cores(void) {
    int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++)
        if (max > 0 && cap[i] * 10 >= max * 9) {
            CPU_SET(i, &set);
            big++;
        }
    if (big > 0) sched_setaffinity(0, sizeof set, &set);
    return big;
}

static void fail(JNIEnv *env, const char *msg) {
    (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalStateException"), msg);
}

JNIEXPORT jlong JNICALL FN(load)(JNIEnv *env, jclass c, jobject assets, jstring model) {
    AAssetManager *am = AAssetManager_fromJava(env, assets);
    const char *name = (*env)->GetStringUTFChars(env, model, NULL);
    AAsset *asr = AAssetManager_open(am, name, AASSET_MODE_BUFFER);
    AAsset *vad = AAssetManager_open(am, "silero_vad.onnx", AASSET_MODE_BUFFER);
    (*env)->ReleaseStringUTFChars(env, model, name);
    char err[512] = "model missing from the app";
    tinyasr_models *m = NULL;
    if (asr && vad)
        m = tinyasr_load(AAsset_getBuffer(asr), AAsset_getLength(asr), AAsset_getBuffer(vad), AAsset_getLength(vad), err, sizeof err);
    if (asr) AAsset_close(asr);
    if (vad) AAsset_close(vad);
    if (m == NULL) {
        fail(env, err);
        return 0;
    }
    int big = pin_to_big_cores();
    tinyasr_set_threads(m, big == 0 ? 2 : big > 4 ? 4 : big);
    return (jlong)m;
}

JNIEXPORT void JNICALL FN(unload)(JNIEnv *env, jclass c, jlong m) { tinyasr_free((tinyasr_models *)m); }

JNIEXPORT jlong JNICALL FN(start)(JNIEnv *env, jclass c, jlong m, jstring lang, jstring words) {
    pin_to_big_cores(); // each dictation has its own thread
    const char *l = (*env)->GetStringUTFChars(env, lang, NULL), *w = (*env)->GetStringUTFChars(env, words, NULL);
    char err[512];
    tinyasr_session *s = tinyasr_session_new((tinyasr_models *)m, l, now, 0, 0, err, sizeof err);
    if (s == NULL) fail(env, err);
    else if (*w) tinyasr_session_set_context(s, w, NULL, NULL, WORDS_SCORE);
    (*env)->ReleaseStringUTFChars(env, lang, l);
    (*env)->ReleaseStringUTFChars(env, words, w);
    return (jlong)s;
}

JNIEXPORT jstring JNICALL FN(push)(JNIEnv *env, jclass c, jlong s, jfloatArray pcm, jint n) {
    jfloat *p = (*env)->GetFloatArrayElements(env, pcm, NULL);
    const char *json = tinyasr_session_push((tinyasr_session *)s, p, n);
    (*env)->ReleaseFloatArrayElements(env, pcm, p, JNI_ABORT);
    return (*env)->NewStringUTF(env, json);
}

JNIEXPORT jstring JNICALL FN(finish)(JNIEnv *env, jclass c, jlong s) {
    return (*env)->NewStringUTF(env, tinyasr_session_finish((tinyasr_session *)s));
}

// Recognizes n samples from `from` on at once: a JSON array of arrays of words.
JNIEXPORT jstring JNICALL FN(transcribe)(JNIEnv *env, jclass c, jlong m, jstring lang, jstring words, jfloatArray pcm, jint from, jint n) {
    const char *l = (*env)->GetStringUTFChars(env, lang, NULL), *w = (*env)->GetStringUTFChars(env, words, NULL);
    char err[512];
    tinyasr_file *f = tinyasr_file_new((tinyasr_models *)m, l, 0, err, sizeof err);
    if (f && *w) tinyasr_file_set_context(f, w, NULL, NULL, WORDS_SCORE);
    (*env)->ReleaseStringUTFChars(env, lang, l);
    (*env)->ReleaseStringUTFChars(env, words, w);
    if (f == NULL) {
        fail(env, err);
        return NULL;
    }
    jfloat *p = (*env)->GetFloatArrayElements(env, pcm, NULL);
    tinyasr_file_push(f, p + from, n);
    (*env)->ReleaseFloatArrayElements(env, pcm, p, JNI_ABORT);
    tinyasr_file_finish(f);
    size_t len = 1;
    char *all = malloc(3);
    if (all) strcpy(all, "[");
    for (const char *piece; all && (piece = tinyasr_file_next(f)) != NULL;) {
        size_t k = strlen(piece);
        char *more = realloc(all, len + k + 3);
        if (more == NULL) break;
        all = more;
        if (len > 1) all[len++] = ',';
        memcpy(all + len, piece, k + 1);
        len += k;
    }
    tinyasr_file_free(f);
    if (all == NULL) {
        fail(env, "out of memory");
        return NULL;
    }
    all[len] = ']'; // over the last NUL; there is room for another
    all[len + 1] = 0;
    jstring json = (*env)->NewStringUTF(env, all);
    free(all);
    return json;
}

JNIEXPORT void JNICALL FN(end)(JNIEnv *env, jclass c, jlong s) { tinyasr_session_free((tinyasr_session *)s); }
