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
#ifndef _ANDROID_ASYNC_SIGNAL_SAFE_LOG_H
#define _ANDROID_ASYNC_SIGNAL_SAFE_LOG_H

/*
 * Some MACROS defined in liblog and libasync_safe are duplicated, so we can't include both of them in one c/cpp
 * source file at the same time, or compilers would complain about it.
 * As a workaround for now, use the following wrapper apis as instead
 */
int async_signal_safe_logi(const char* tag, const char* fmt, ...);

int async_signal_safe_logw(const char* tag, const char* fmt, ...);

int async_signal_safe_loge(const char* tag, const char* fmt, ...);

#endif // end _ANDROID_ASYNC_SIGNAL_SAFE_LOG_H