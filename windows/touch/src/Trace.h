#pragma once

#include <string>

namespace touch {

/** Starts writing touch and input events to a file, for diagnosing a stream's touches. */
void startTrace(const std::wstring& path);
bool tracing();
/** One printf-style line with a millisecond time stamp. Does nothing unless tracing. */
void trace(const char* format, ...);

}  // namespace touch
