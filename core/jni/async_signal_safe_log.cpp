/*
 * Copyright 2018, The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
#include <async_signal_safe_log.h>
#include <async_safe/log.h>

extern "C" {
  int async_safe_format_log_va_list(int pri, const char* tag, const char* fmt, va_list ap);
}

int async_signal_safe_logi(const char* tag, const char* fmt, ...) {
  va_list args;
  va_start(args, fmt);
  int result = async_safe_format_log_va_list(ANDROID_LOG_INFO, tag, fmt, args);
  va_end(args);
  return result;
}

int async_signal_safe_logw(const char* tag, const char* fmt, ...) {
  va_list args;
  va_start(args, fmt);
  int result = async_safe_format_log_va_list(ANDROID_LOG_WARN, tag, fmt, args);
  va_end(args);
  return result;
}

int async_signal_safe_loge(const char* tag, const char* fmt, ...) {
  va_list args;
  va_start(args, fmt);
  int result = async_safe_format_log_va_list(ANDROID_LOG_ERROR, tag, fmt, args);
  va_end(args);
  return result;
}
