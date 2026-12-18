#pragma once

#include <cstdarg>

namespace n64 {
enum class LogLevel { Debug, Info, Warn, Error };
void logv(LogLevel level, const char* tag, const char* fmt, va_list ap);
void log(LogLevel level, const char* fmt, ...) __attribute__((format(printf, 2, 3)));
}  // namespace n64

#define LOGD(...) ::n64::log(::n64::LogLevel::Debug, __VA_ARGS__)
#define LOGI(...) ::n64::log(::n64::LogLevel::Info, __VA_ARGS__)
#define LOGW(...) ::n64::log(::n64::LogLevel::Warn, __VA_ARGS__)
#define LOGE(...) ::n64::log(::n64::LogLevel::Error, __VA_ARGS__)
