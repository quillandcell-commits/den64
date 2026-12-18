// JNI surface of :emubridge. Kotlin side: com.quillandcell.den64.bridge.NativeBridge.
// Methods are bound with RegisterNatives so a signature mismatch fails loudly at load time.
#include <android/native_window_jni.h>
#include <jni.h>

#include <string>
#include <vector>

#include "emu_session.h"
#include "log.h"

using n64::EmuSession;

namespace {

std::string str(JNIEnv* env, jstring s) {
    if (!s) return {};
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string out(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

jstring nStart(JNIEnv* env, jclass, jstring coreLib, jstring systemDir, jstring saveDir) {
    std::string err;
    if (EmuSession::instance().start(str(env, coreLib), str(env, systemDir), str(env, saveDir), &err))
        return nullptr;
    return env->NewStringUTF(err.c_str());
}

void nStop(JNIEnv*, jclass) { EmuSession::instance().stop(); }

jstring nLoadGame(JNIEnv* env, jclass, jbyteArray rom, jstring virtualPath, jstring saveRamPath) {
    jsize n = env->GetArrayLength(rom);
    std::vector<uint8_t> bytes(static_cast<size_t>(n));
    env->GetByteArrayRegion(rom, 0, n, reinterpret_cast<jbyte*>(bytes.data()));
    std::string err = EmuSession::instance().loadGame(std::move(bytes), str(env, virtualPath), str(env, saveRamPath));
    return err.empty() ? nullptr : env->NewStringUTF(err.c_str());
}

// ROM in a direct ByteBuffer (native memory, never on the Java heap): passed straight to the core.
jstring nLoadGameDirect(JNIEnv* env, jclass, jobject buffer, jint size, jstring virtualPath, jstring saveRamPath) {
    auto* data = static_cast<const uint8_t*>(env->GetDirectBufferAddress(buffer));
    jlong cap = env->GetDirectBufferCapacity(buffer);
    if (!data || size <= 0 || cap < size) return env->NewStringUTF("ROM buffer is not a valid direct buffer");
    std::string err = EmuSession::instance().loadGame(data, static_cast<size_t>(size), str(env, virtualPath),
                                                      str(env, saveRamPath));
    return err.empty() ? nullptr : env->NewStringUTF(err.c_str());
}

void nSetOption(JNIEnv* env, jclass, jstring key, jstring value) {
    EmuSession::instance().setOption(str(env, key), str(env, value));
}

void nSetSurface(JNIEnv* env, jclass, jobject surface) {
    ANativeWindow* w = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    EmuSession::instance().setSurface(w);
    if (w) ANativeWindow_release(w);  // session took its own reference
}

void nSetPaused(JNIEnv*, jclass, jboolean paused) { EmuSession::instance().setPaused(paused); }
void nReset(JNIEnv*, jclass) { EmuSession::instance().reset(); }
void nSetFastForward(JNIEnv*, jclass, jint speed) { EmuSession::instance().setFastForward(speed); }

void nSetInput(JNIEnv*, jclass, jint port, jint buttons, jint lx, jint ly, jint rx, jint ry) {
    auto clamp = [](jint v) { return static_cast<int16_t>(v < -32768 ? -32768 : (v > 32767 ? 32767 : v)); };
    EmuSession::instance().host().setInput(static_cast<unsigned>(port), static_cast<uint32_t>(buttons), clamp(lx),
                                           clamp(ly), clamp(rx), clamp(ry));
}

jboolean nSaveState(JNIEnv* env, jclass, jstring path) { return EmuSession::instance().saveState(str(env, path)); }
jboolean nLoadState(JNIEnv* env, jclass, jstring path) { return EmuSession::instance().loadState(str(env, path)); }
jboolean nFlushSaveRam(JNIEnv*, jclass) { return EmuSession::instance().flushSaveRam(); }

// Returns [width, height, argb...] or null.
jintArray nCaptureFrame(JNIEnv* env, jclass) {
    std::vector<uint32_t> argb;
    unsigned w = 0, h = 0;
    if (!EmuSession::instance().captureFrame(argb, w, h) || argb.empty()) return nullptr;
    jintArray out = env->NewIntArray(static_cast<jsize>(argb.size() + 2));
    jint wh[2] = {static_cast<jint>(w), static_cast<jint>(h)};
    env->SetIntArrayRegion(out, 0, 2, wh);
    env->SetIntArrayRegion(out, 2, static_cast<jsize>(argb.size()), reinterpret_cast<const jint*>(argb.data()));
    return out;
}

// [framesRun, videoFrames, hwFrames, swFrames, dupeFrames, audioFrames, audioNonSilent, width, height]
jlongArray nGetStats(JNIEnv* env, jclass) {
    auto& s = EmuSession::instance().host().stats();
    jlong v[9] = {(jlong)s.framesRun.load(), (jlong)s.videoFrames.load(), (jlong)s.hwFrames.load(),
                  (jlong)s.swFrames.load(),  (jlong)s.dupeFrames.load(),  (jlong)s.audioFrames.load(),
                  (jlong)s.audioNonSilent.load(), (jlong)s.lastWidth.load(), (jlong)s.lastHeight.load()};
    jlongArray out = env->NewLongArray(9);
    env->SetLongArrayRegion(out, 0, 9, v);
    return out;
}

void nSetScreenFilter(JNIEnv*, jclass, jint filter) { EmuSession::instance().setScreenFilter(filter); }
void nSetVolume(JNIEnv*, jclass, jfloat v) { EmuSession::instance().setVolume(v); }

// codes: one String per enabled cheat (GameShark lines separated by '\n'); empty array = none.
jboolean nSetCheats(JNIEnv* env, jclass, jobjectArray codes) {
    std::vector<std::string> list;
    const jsize n = codes ? env->GetArrayLength(codes) : 0;
    for (jsize i = 0; i < n; i++) {
        auto s = static_cast<jstring>(env->GetObjectArrayElement(codes, i));
        if (s) list.push_back(str(env, s));
        env->DeleteLocalRef(s);
    }
    return EmuSession::instance().setCheats(std::move(list));
}

jint nGetRumble(JNIEnv*, jclass, jint port) {
    return EmuSession::instance().host().rumbleStrength(static_cast<unsigned>(port));
}

jstring nCoreName(JNIEnv* env, jclass) {
    return env->NewStringUTF(EmuSession::instance().host().coreName().c_str());
}

const JNINativeMethod kMethods[] = {
    {"nativeStart", "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;", (void*)nStart},
    {"nativeStop", "()V", (void*)nStop},
    {"nativeLoadGame", "([BLjava/lang/String;Ljava/lang/String;)Ljava/lang/String;", (void*)nLoadGame},
    {"nativeLoadGameDirect", "(Ljava/nio/ByteBuffer;ILjava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
     (void*)nLoadGameDirect},
    {"nativeSetOption", "(Ljava/lang/String;Ljava/lang/String;)V", (void*)nSetOption},
    {"nativeSetSurface", "(Landroid/view/Surface;)V", (void*)nSetSurface},
    {"nativeSetPaused", "(Z)V", (void*)nSetPaused},
    {"nativeReset", "()V", (void*)nReset},
    {"nativeSetFastForward", "(I)V", (void*)nSetFastForward},
    {"nativeSetInput", "(IIIIII)V", (void*)nSetInput},
    {"nativeSaveState", "(Ljava/lang/String;)Z", (void*)nSaveState},
    {"nativeLoadState", "(Ljava/lang/String;)Z", (void*)nLoadState},
    {"nativeFlushSaveRam", "()Z", (void*)nFlushSaveRam},
    {"nativeCaptureFrame", "()[I", (void*)nCaptureFrame},
    {"nativeGetStats", "()[J", (void*)nGetStats},
    {"nativeGetRumble", "(I)I", (void*)nGetRumble},
    {"nativeSetScreenFilter", "(I)V", (void*)nSetScreenFilter},
    {"nativeSetVolume", "(F)V", (void*)nSetVolume},
    {"nativeSetCheats", "([Ljava/lang/String;)Z", (void*)nSetCheats},
    {"nativeCoreName", "()Ljava/lang/String;", (void*)nCoreName},
};

}  // namespace

JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass cls = env->FindClass("com/quillandcell/den64/bridge/NativeBridge");
    if (!cls) return JNI_ERR;
    if (env->RegisterNatives(cls, kMethods, sizeof(kMethods) / sizeof(kMethods[0])) != JNI_OK) return JNI_ERR;
    return JNI_VERSION_1_6;
}
