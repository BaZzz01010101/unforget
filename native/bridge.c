#include <jni.h>
#include <string.h>
#include "tinyasr.h"

#define JNI(name) JNICALL Java_io_github_bazzz01010101_unforget_TinyNative_##name

JNIEXPORT jlong JNI(load)(JNIEnv *env, jobject self, jstring model, jstring vad) {
    const char *path = (*env)->GetStringUTFChars(env, model, NULL);
    if (!path) return 0;
    const char *voice = (*env)->GetStringUTFChars(env, vad, NULL);
    char err[512];
    tinyasr_models *m = voice ? tinyasr_load_file(path, voice, err, sizeof(err)) : NULL;
    if (voice) (*env)->ReleaseStringUTFChars(env, vad, voice);
    (*env)->ReleaseStringUTFChars(env, model, path);
    if (m) tinyasr_set_threads(m, 2);
    return (jlong)(intptr_t)m;
}

JNIEXPORT jlong JNI(start)(JNIEnv *env, jobject self, jlong model, jstring lang) {
    const char *code = (*env)->GetStringUTFChars(env, lang, NULL);
    if (!code) return 0;
    char err[512];
    tinyasr_session *s = tinyasr_session_new((tinyasr_models *)(intptr_t)model, code, NULL, 4, 0, err, sizeof(err));
    (*env)->ReleaseStringUTFChars(env, lang, code);
    return (jlong)(intptr_t)s;
}

// Standard UTF-8 bytes avoid JNI modified UTF-8 for non-BMP characters.
JNIEXPORT jbyteArray JNI(step)(JNIEnv *env, jobject self, jlong handle, jfloatArray pcm) {
    tinyasr_session *s = (tinyasr_session *)(intptr_t)handle;
    const char *result;
    if (pcm) {
        jsize size = (*env)->GetArrayLength(env, pcm);
        float *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
        if (!samples) return NULL;
        result = tinyasr_session_push(s, samples, size);
        (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
    } else result = tinyasr_session_finish(s);
    if (!result) return NULL;
    jsize n = (jsize)strlen(result);
    jbyteArray out = (*env)->NewByteArray(env, n);
    if (out) (*env)->SetByteArrayRegion(env, out, 0, n, (const jbyte *)result);
    return out;
}

extern size_t uf_review(const tinyasr_models *, const float *, size_t, int, unsigned char *, size_t);

JNIEXPORT jbyteArray JNI(review)(JNIEnv *env, jobject self, jlong model, jfloatArray pcm, jint kind) {
    unsigned char text[8192];
    jsize n = (*env)->GetArrayLength(env, pcm);
    float *samples = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (!samples) return NULL;
    size_t len = uf_review((const tinyasr_models *)(intptr_t)model, samples, n, kind, text, sizeof(text));
    (*env)->ReleaseFloatArrayElements(env, pcm, samples, JNI_ABORT);
    jbyteArray result = (*env)->NewByteArray(env, (jsize)len);
    if (result && len) (*env)->SetByteArrayRegion(env, result, 0, (jsize)len, (const jbyte *)text);
    return result;
}

JNIEXPORT void JNI(close)(JNIEnv *env, jobject self, jlong session) {
    tinyasr_session_free((tinyasr_session *)(intptr_t)session);
}
JNIEXPORT void JNI(unload)(JNIEnv *env, jobject self, jlong model) {
    tinyasr_free((tinyasr_models *)(intptr_t)model);
}
