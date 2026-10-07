// tostinfo.cpp — smart debug-only kill toast dispatcher.

#include <jni.h>
#include <string>
#include <atomic>
#include <cstdlib>
#include <unistd.h>
#include <pthread.h>
#include <signal.h>

namespace {
    std::atomic<bool> g_debug_enabled{true};
    std::atomic<bool> g_runtime_debug{true};

    template <size_t N>
    struct O {
        char d[N];
        constexpr O(const char (&s)[N]) : d{} {
            for (size_t i = 0; i < N; i++)
                d[i] = static_cast<char>(static_cast<uint8_t>(s[i]) ^ (0x3Au + (i * 11u)));
        }
        std::string dec() const {
            std::string r; r.reserve(N);
            for (size_t i = 0; i + 1 < N; i++)
                r.push_back(static_cast<char>(static_cast<uint8_t>(d[i]) ^ (0x3Au + (i * 11u))));
            return r;
        }
    };

    static constexpr O PFX{"⚠ APiX Guard: "};
    static constexpr O ARR{" :: "};

    JavaVM* g_vm = nullptr;
    jclass  g_tost_cls = nullptr;
    jmethodID g_show_mid = nullptr;
}

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    g_vm = vm;
    return JNI_VERSION_1_6;
}

extern "C" JNIEXPORT void JNICALL
Java_com_apix_app_security_TostInfo_jniSetDebugEnabled(JNIEnv*, jclass, jboolean enabled) {
    g_debug_enabled.store(enabled == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_apix_app_security_TostInfo_jniSetRuntimeDebug(JNIEnv*, jclass, jboolean enabled) {
    g_runtime_debug.store(enabled == JNI_TRUE);
}

extern "C" JNIEXPORT void JNICALL
Java_com_apix_app_security_TostInfo_jniBind(JNIEnv* env, jclass cls) {
    if (g_tost_cls == nullptr) {
        g_tost_cls = reinterpret_cast<jclass>(env->NewGlobalRef(cls));
        g_show_mid = env->GetStaticMethodID(cls, "showToastStatic", "(Ljava/lang/String;)V");
    }
}

static void tinfo_dispatch(const char* file, const char* func) {
#if APIX_RELEASE_BUILD
    (void)file;
    (void)func;
    kill(getpid(), SIGKILL);
    _exit(137);
#else
    // في نسخة Debug: نظهر التوست فوراً ليخبرك بالتهديد المكتشف بدون قتل التطبيق نهائياً
    if (g_vm == nullptr || g_tost_cls == nullptr || g_show_mid == nullptr) {
        return;
    }
    JNIEnv* env = nullptr;
    bool attached = false;
    if (g_vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) {
        if (g_vm->AttachCurrentThread(&env, nullptr) != JNI_OK) {
            return;
        }
        attached = true;
    }
    std::string msg = PFX.dec();
    msg += (file ? file : "?");
    msg += ARR.dec();
    msg += (func ? func : "?");
    jstring js = env->NewStringUTF(msg.c_str());
    env->CallStaticVoidMethod(g_tost_cls, g_show_mid, js);
    env->DeleteLocalRef(js);
    if (attached) g_vm->DetachCurrentThread();

    // لا يتم استدعاء kill أو _exit في الديباج إطلاقاً
#endif
}

extern "C" void tinfo_report(const char* file, const char* func) {
    tinfo_dispatch(file, func);
}

extern "C" JNIEXPORT void JNICALL
Java_com_apix_app_security_TostInfo_jniReport(JNIEnv* env, jclass, jstring jfile, jstring jfunc) {
    const char* f = jfile ? env->GetStringUTFChars(jfile, nullptr) : nullptr;
    const char* n = jfunc ? env->GetStringUTFChars(jfunc, nullptr) : nullptr;
    std::string ff = f ? f : "";
    std::string nn = n ? n : "";
    if (f) env->ReleaseStringUTFChars(jfile, f);
    if (n) env->ReleaseStringUTFChars(jfunc, n);
    tinfo_dispatch(ff.c_str(), nn.c_str());
}
