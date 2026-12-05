#include "Trace.h"

#include <windows.h>

#include <cstdarg>
#include <cstdio>
#include <share.h>

namespace touch {

static FILE* traceFile = nullptr;

void startTrace(const std::wstring& path) {
    if (traceFile) return;
    // Shared, so the trace can be read while the app runs.
    traceFile = _wfsopen(path.c_str(), L"w", _SH_DENYNO);
}

bool tracing() { return traceFile != nullptr; }

void trace(const char* format, ...) {
    if (!traceFile) return;
    SYSTEMTIME t;
    GetLocalTime(&t);
    std::fprintf(traceFile, "%02d:%02d:%02d.%03d ", t.wHour, t.wMinute, t.wSecond, t.wMilliseconds);
    va_list args;
    va_start(args, format);
    std::vfprintf(traceFile, format, args);
    va_end(args);
    std::fputc('\n', traceFile);
    std::fflush(traceFile);
}

}  // namespace touch
