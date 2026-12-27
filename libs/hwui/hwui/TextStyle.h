/*
 * Copyright (C) 2026 The helluvaOS Project and Co.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

#pragma once

#include <SkFont.h>
#include <SkFontTypes.h>
#include <SkSurfaceProps.h>

#include <cmath>
#include <cstdint>

namespace android::textstyle {

/**
 * Strength of the letter edges. Gamma 1.0 keeps the shape of the font for light text. The contrast
 * makes dark text stronger. The defaults of Skia for Android (gamma 1.4, contrast 0) make dark text
 * thinner than the font and light text thicker.
 */
constexpr float kContrast = 0.5f;
constexpr float kGamma = 1.0f;

inline SkSurfaceProps surfaceProps(uint32_t flags = 0) {
    return SkSurfaceProps(flags, kUnknown_SkPixelGeometry, kContrast, kGamma);
}

/**
 * Exact letter widths and positions. All code that measures or draws text must use this, because
 * the two must agree. The flags of the app do not matter: Compose turns both off by default.
 */
inline void useExactSpacing(SkFont* font) {
    font->setLinearMetrics(true);
    font->setSubpixel(true);
    font->setHinting(SkFontHinting::kNone);
}

/**
 * Optical size (axis "opsz") for text of a size in px: the size in dp, in steps of 1/4. Growing
 * text gets a narrower shape at each step, so large steps would make it shrink for a moment.
 */
inline float opticalSize(float sizePx, int densityDpi) {
    return std::round(sizePx * 160 * 4 / densityDpi) / 4;
}

}  // namespace android::textstyle
