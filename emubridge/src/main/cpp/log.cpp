#include "log.h"

#include <cstdio>

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace n64 {

void logv(LogLevel level, const char* tag, const char* fmt, va_list ap) {
#ifdef __ANDROID__
    int prio = ANDROID_LOG_DEBUG;
    switch (level) {
        case LogLevel::Debug: prio = ANDROID_LOG_DEBUG; break;
        case LogLevel::Info: prio = ANDROID_LOG_INFO; break;
        case LogLevel::Warn: prio = ANDROID_LOG_WARN; break;
        case LogLevel::Error: prio = ANDROID_LOG_ERROR; break;
    }
    __android_log_vprint(prio, tag, fmt, ap);
#else
    static const char* names[] = {"D", "I", "W", "E"};
    std::fprintf(stderr, "%s/%s: ", names[static_cast<int>(level)], tag);
    std::vfprintf(stderr, fmt, ap);
    std::fputc('\n', stderr);
#endif
}

void log(LogLevel level, const char* fmt, ...) {
    va_list ap;
    va_start(ap, fmt);
    logv(level, "N64Bridge", fmt, ap);
    va_end(ap);
}

}  // namespace n64
