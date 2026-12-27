/*
 * Copyright (C) 2014 The Android Open Source Project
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

#include "MinikinUtils.h"

#include <log/log.h>
#include <minikin/FamilyVariant.h>
#include <minikin/MeasuredText.h>
#include <minikin/Measurement.h>

#include <algorithm>
#include <atomic>
#include <optional>
#include <string>
#include <string_view>
#include <vector>

#include "FeatureFlags.h"
#include "Paint.h"
#include "SkPathMeasure.h"
#include "TextStyle.h"
#include "Typeface.h"

namespace android {

static std::atomic<int> sDefaultDensity = 0;

static constexpr minikin::AxisTag kOpticalSizeTag = 0x6F70737A;  // opsz

static bool hasOpticalSize(const minikin::VariationSettings& settings) {
    return std::any_of(settings.begin(), settings.end(), [](const minikin::FontVariation& v) {
        return v.axisTag == kOpticalSizeTag;
    });
}

// A family of the system that sets one optical size for all text sizes. The value fits only one of
// them. Families without a value and the fonts of apps keep their shape.
static bool hasFixedOpticalSize(const Typeface* typeface) {
    const auto& family = typeface->getBaseFontCollection()->getFamilyAt(0);
    const minikin::MinikinFont* font = family->getFont(0)->baseTypeface().get();
    if (!hasOpticalSize(font->GetAxes())) return false;
    const std::string_view path = font->GetFontPath();
    return path.starts_with("/system/fonts/") || path.starts_with("/product/fonts/") ||
           path.starts_with("/system_ext/fonts/") || path.starts_with("/data/fonts/");
}

// A Typeface with its own variation settings, for example the weight that Compose sets, ignores the
// settings of the paint. Use its base collection then and apply all settings here.
static void applyOpticalSize(const Typeface* typeface, minikin::MinikinPaint* paint) {
    const minikin::VariationSettings& settings = typeface->isVariationInstance()
                                                         ? typeface->getVariations()
                                                         : paint->fontVariationSettings;
    const int density = sDefaultDensity.load(std::memory_order_relaxed);
    if (density <= 0 || hasOpticalSize(settings) || !hasFixedOpticalSize(typeface)) return;
    std::vector<minikin::FontVariation> result(settings.begin(), settings.end());
    result.emplace_back(kOpticalSizeTag, textstyle::opticalSize(paint->size, density));
    paint->font = typeface->getBaseFontCollection();
    paint->fontVariationSettings = minikin::VariationSettings(result, false /* sorted */);
}

void MinikinUtils::setDefaultDensity(int densityDpi) {
    sDefaultDensity.store(densityDpi, std::memory_order_relaxed);
}

minikin::MinikinPaint MinikinUtils::prepareMinikinPaint(const Paint* paint,
                                                        const Typeface* typeface) {
    const Typeface* resolvedFace = Typeface::resolveDefault(typeface);
    SkFont font = paint->getSkFont();
    textstyle::useExactSpacing(&font);

    minikin::MinikinPaint minikinPaint(resolvedFace->getFontCollection());
    /* Prepare minikin Paint */
    minikinPaint.size = font.getSize();
    minikinPaint.scaleX = font.getScaleX();
    minikinPaint.skewX = font.getSkewX();
    minikinPaint.letterSpacing = paint->getLetterSpacing();
    minikinPaint.wordSpacing = paint->getWordSpacing();
    minikinPaint.fontFlags = MinikinFontSkia::packFontFlags(font);
    minikinPaint.localeListId = paint->getMinikinLocaleListId();
    minikinPaint.fontStyle = resolvedFace->getFontStyle();
    minikinPaint.fontFeatureSettings = paint->getFontFeatureSettings();
    if (!resolvedFace->isVariationInstance()) {
        // This is an optimization for direct private API use typically done by System UI.
        // In the public API surface, if Typeface is already configured for variation instance
        // (Target SDK <= 35) the font variation settings of Paint is not set.
        // On the other hand, if Typeface is not configured so (Target SDK >= 36), the font
        // variation settings are configured dynamically.
        minikinPaint.fontVariationSettings = paint->getFontVariationOverride();
    }
    applyOpticalSize(resolvedFace, &minikinPaint);
    minikinPaint.verticalText = paint->isVerticalText();

    const std::optional<minikin::FamilyVariant>& familyVariant = paint->getFamilyVariant();
    if (familyVariant.has_value()) {
        minikinPaint.familyVariant = familyVariant.value();
    } else {
        minikinPaint.familyVariant = minikin::FamilyVariant::ELEGANT;
    }
    return minikinPaint;
}

minikin::Layout MinikinUtils::doLayout(const Paint* paint, minikin::Bidi bidiFlags,
                                       const Typeface* typeface, const uint16_t* buf,
                                       size_t bufSize, size_t start, size_t count,
                                       size_t contextStart, size_t contextCount,
                                       minikin::MeasuredText* mt) {
    minikin::MinikinPaint minikinPaint = prepareMinikinPaint(paint, typeface);

    const minikin::U16StringPiece textBuf(buf, bufSize);
    const minikin::Range range(start, start + count);
    const minikin::Range contextRange(contextStart, contextStart + contextCount);
    const minikin::StartHyphenEdit startHyphen = paint->getStartHyphenEdit();
    const minikin::EndHyphenEdit endHyphen = paint->getEndHyphenEdit();
    const minikin::RunFlag minikinRunFlag = text_feature::letter_spacing_justification()
                                                    ? paint->getRunFlag()
                                                    : minikin::RunFlag::NONE;

    if (mt == nullptr) {
        return minikin::Layout(textBuf.substr(contextRange), range - contextStart, bidiFlags,
                               minikinPaint, startHyphen, endHyphen, minikinRunFlag);
    } else {
        return mt->buildLayout(textBuf, range, contextRange, minikinPaint, startHyphen, endHyphen);
    }
}

void MinikinUtils::getBounds(const Paint* paint, minikin::Bidi bidiFlags, const Typeface* typeface,
                             const uint16_t* buf, size_t bufSize, minikin::MinikinRect* out) {
    minikin::MinikinPaint minikinPaint = prepareMinikinPaint(paint, typeface);

    const minikin::U16StringPiece textBuf(buf, bufSize);
    const minikin::StartHyphenEdit startHyphen = paint->getStartHyphenEdit();
    const minikin::EndHyphenEdit endHyphen = paint->getEndHyphenEdit();

    minikin::getBounds(textBuf, minikin::Range(0, textBuf.size()), bidiFlags, minikinPaint,
        startHyphen, endHyphen, out);
}

float MinikinUtils::measureText(const Paint* paint, minikin::Bidi bidiFlags,
                                const Typeface* typeface, const uint16_t* buf, size_t start,
                                size_t count, size_t bufSize, float* advances,
                                minikin::MinikinRect* bounds, uint32_t* clusterCount) {
    minikin::MinikinPaint minikinPaint = prepareMinikinPaint(paint, typeface);
    const minikin::U16StringPiece textBuf(buf, bufSize);
    const minikin::Range range(start, start + count);
    const minikin::StartHyphenEdit startHyphen = paint->getStartHyphenEdit();
    const minikin::EndHyphenEdit endHyphen = paint->getEndHyphenEdit();
    const minikin::RunFlag minikinRunFlag = text_feature::letter_spacing_justification()
                                                    ? paint->getRunFlag()
                                                    : minikin::RunFlag::NONE;

    return minikin::Layout::measureText(textBuf, range, bidiFlags, minikinPaint, startHyphen,
                                        endHyphen, advances, bounds, clusterCount, minikinRunFlag);
}

minikin::MinikinExtent MinikinUtils::getFontExtent(const Paint* paint, minikin::Bidi bidiFlags,
                                                   const Typeface* typeface, const uint16_t* buf,
                                                   size_t start, size_t count, size_t bufSize) {
    minikin::MinikinPaint minikinPaint = prepareMinikinPaint(paint, typeface);
    const minikin::U16StringPiece textBuf(buf, bufSize);
    const minikin::Range range(start, start + count);

    return minikin::getFontExtent(textBuf, range, bidiFlags, minikinPaint);
}

bool MinikinUtils::hasVariationSelector(const Typeface* typeface, uint32_t codepoint, uint32_t vs) {
    const Typeface* resolvedFace = Typeface::resolveDefault(typeface);
    return resolvedFace->getFontCollection()->hasVariationSelector(codepoint, vs);
}

float MinikinUtils::xOffsetForTextAlign(Paint* paint, const minikin::Layout& layout) {
    switch (paint->getTextAlign()) {
        case Paint::kCenter_Align:
            return layout.getAdvance() * -0.5f;
            break;
        case Paint::kRight_Align:
            return -layout.getAdvance();
            break;
        default:
            break;
    }
    return 0;
}

float MinikinUtils::hOffsetForTextAlign(Paint* paint, const minikin::Layout& layout,
                                        const SkPath& path) {
    float align = 0;
    switch (paint->getTextAlign()) {
        case Paint::kCenter_Align:
            align = -0.5f;
            break;
        case Paint::kRight_Align:
            align = -1;
            break;
        default:
            return 0;
    }
    SkPathMeasure measure(path, false);
    return align * (layout.getAdvance() - measure.getLength());
}
}  // namespace android
