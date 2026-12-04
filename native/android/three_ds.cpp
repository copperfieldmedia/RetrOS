#include <jni.h>
#include <array>
#include <ntd/n3ds/CtrKeyGenerator.h>
#include "ncch_flags.h"

extern "C" JNIEXPORT jbyteArray JNICALL
Java_org_retros_console_emulation_runtime_ThreeDsNative_normalKey(JNIEnv* env, jobject, jbyteArray x, jbyteArray y) {
    if (!x || !y || env->GetArrayLength(x) != 16 || env->GetArrayLength(y) != 16) return nullptr;
    std::array<uint8_t, 16> a{}, b{}, key{};
    env->GetByteArrayRegion(x, 0, 16, reinterpret_cast<jbyte*>(a.data()));
    env->GetByteArrayRegion(y, 0, 16, reinterpret_cast<jbyte*>(b.data()));
    if (env->ExceptionCheck()) return nullptr;
    ntd::n3ds::CtrKeyGenerator::GenerateKey(a.data(), b.data(), key.data());
    auto result = env->NewByteArray(16);
    if (result) env->SetByteArrayRegion(result, 0, 16, reinterpret_cast<const jbyte*>(key.data()));
    return result;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_org_retros_console_emulation_runtime_ThreeDsNative_markVerified(JNIEnv* env, jobject, jstring path) {
    if (!path) return JNI_FALSE;
    const char* file = env->GetStringUTFChars(path, nullptr);
    if (!file) return JNI_FALSE;
    const bool ok = ncch_flags_mark_decrypted(file) == 0;
    env->ReleaseStringUTFChars(path, file);
    return ok ? JNI_TRUE : JNI_FALSE;
}
