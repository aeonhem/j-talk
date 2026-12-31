#include <jni.h>
#include <cstring>
#include "tinyasr.h"

namespace {
// Kotlin supplies NUL-terminated UTF-8. JNI modified UTF-8 cannot represent
// supplementary characters in vocabulary terms as Rust expects.
struct Utf8 {
    JNIEnv* env;
    jbyteArray bytes;
    jbyte* data;
    Utf8(JNIEnv* e, jbyteArray b) : env(e), bytes(b), data(e->GetByteArrayElements(b, nullptr)) {}
    ~Utf8() { if (data) env->ReleaseByteArrayElements(bytes, data, JNI_ABORT); }
    const char* get() const { return reinterpret_cast<const char*>(data); }
};

jbyteArray json(JNIEnv* env, const char* text) {
    if (!text) return nullptr;
    auto size = static_cast<jsize>(strlen(text));
    auto result = env->NewByteArray(size);
    if (result) env->SetByteArrayRegion(result, 0, size, reinterpret_cast<const jbyte*>(text));
    return result;
}
}

#define JNI(name) Java_com_trevornk_ramblr_TinyAsrNative_##name
extern "C" {
JNIEXPORT jlong JNICALL JNI(load)(JNIEnv* env, jobject, jbyteArray asr, jbyteArray vad, jint threads) {
    Utf8 a(env, asr), v(env, vad);
    if (!a.data || !v.data) return 0;
    auto m = tinyasr_load_file(a.get(), v.get(), nullptr, 0);
    if (m) tinyasr_set_threads(m, threads);
    return reinterpret_cast<jlong>(m);
}

JNIEXPORT void JNICALL JNI(freeModel)(JNIEnv*, jobject, jlong model) {
    tinyasr_free(reinterpret_cast<tinyasr_models*>(model));
}

JNIEXPORT jstring JNICALL JNI(language)(JNIEnv* env, jobject, jlong model, jint index) {
    auto code = tinyasr_lang(reinterpret_cast<tinyasr_models*>(model), index);
    return code ? env->NewStringUTF(code) : nullptr;
}

JNIEXPORT jlong JNICALL JNI(start)(JNIEnv* env, jobject, jlong model, jbyteArray language,
                                  jbyteArray context, jboolean live) {
    auto m = reinterpret_cast<tinyasr_models*>(model);
    Utf8 lang(env, language), terms(env, context);
    if (!lang.data || !terms.data || !*lang.get()) return 0;
    if (live) {
        auto s = tinyasr_session_new(m, lang.get(), nullptr, 0, 1, nullptr, 0);
        if (s) tinyasr_session_set_context(s, terms.get(), nullptr, nullptr, 0);
        return reinterpret_cast<jlong>(s);
    }
    auto f = tinyasr_file_new(m, lang.get(), 0, nullptr, 0);
    if (f) tinyasr_file_set_context(f, terms.get(), nullptr, nullptr, 0);
    return reinterpret_cast<jlong>(f);
}

JNIEXPORT jbyteArray JNICALL JNI(push)(JNIEnv* env, jobject, jlong handle, jfloatArray pcm,
                                      jint offset, jint count, jboolean live) {
    // Copy only a bounded slice, without pinning the JVM heap during inference.
    float samples[4096];
    if (count <= 0 || count > 4096) return nullptr;
    env->GetFloatArrayRegion(pcm, offset, count, samples);
    if (env->ExceptionCheck()) return nullptr;
    if (live) return json(env, tinyasr_session_push(reinterpret_cast<tinyasr_session*>(handle), samples, count));
    tinyasr_file_push(reinterpret_cast<tinyasr_file*>(handle), samples, count);
    return nullptr;
}

JNIEXPORT void JNICALL JNI(finishFile)(JNIEnv*, jobject, jlong handle) {
    tinyasr_file_finish(reinterpret_cast<tinyasr_file*>(handle));
}

JNIEXPORT jbyteArray JNICALL JNI(next)(JNIEnv* env, jobject, jlong handle) {
    return json(env, tinyasr_file_next(reinterpret_cast<tinyasr_file*>(handle)));
}

JNIEXPORT void JNICALL JNI(close)(JNIEnv*, jobject, jlong handle, jboolean live) {
    if (live) tinyasr_session_free(reinterpret_cast<tinyasr_session*>(handle));
    else tinyasr_file_free(reinterpret_cast<tinyasr_file*>(handle));
}
}
