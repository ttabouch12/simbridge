#include <jni.h>

#include <string>

#include "translate.h"

namespace {

void fail(JNIEnv* env, const char* message) {
  jclass c = env->FindClass("java/lang/IllegalStateException");
  if (c) env->ThrowNew(c, message);
}

std::string bytes(JNIEnv* env, jbyteArray a) {
  if (!a) return {};
  std::string s(static_cast<size_t>(env->GetArrayLength(a)), '\0');
  env->GetByteArrayRegion(a, 0, static_cast<jsize>(s.size()), reinterpret_cast<jbyte*>(s.data()));
  return s;
}

}  // namespace

// Text crosses as UTF-8 bytes: JNI's own strings use a different encoding for emoji.
extern "C" JNIEXPORT jlong JNICALL Java_io_github_simbridge_NativeTranslate_open(
    JNIEnv* env, jobject, jbyteArray model, jbyteArray lex, jbyteArray source, jbyteArray target) {
  try {
    return reinterpret_cast<jlong>(new translate::ModelPtr(
        translate::load(bytes(env, model), bytes(env, lex), bytes(env, source), bytes(env, target))));
  } catch (const std::exception& e) {
    fail(env, e.what());
  } catch (...) {
    fail(env, "could not load the model");
  }
  return 0;
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_io_github_simbridge_NativeTranslate_translate(
    JNIEnv* env, jobject, jlong first, jlong second, jbyteArray text) {
  if (!first) { fail(env, "no model"); return nullptr; }
  try {
    auto a = *reinterpret_cast<translate::ModelPtr*>(first);
    auto b = second ? *reinterpret_cast<translate::ModelPtr*>(second) : translate::ModelPtr();
    std::string out = translate::run(a, b, bytes(env, text));
    jbyteArray r = env->NewByteArray(static_cast<jsize>(out.size()));
    if (r) env->SetByteArrayRegion(r, 0, static_cast<jsize>(out.size()), reinterpret_cast<const jbyte*>(out.data()));
    return r;
  } catch (const std::exception& e) {
    fail(env, e.what());
  } catch (...) {
    fail(env, "translation failed");
  }
  return nullptr;
}

extern "C" JNIEXPORT void JNICALL Java_io_github_simbridge_NativeTranslate_close(JNIEnv*, jobject, jlong model) {
  delete reinterpret_cast<translate::ModelPtr*>(model);
}