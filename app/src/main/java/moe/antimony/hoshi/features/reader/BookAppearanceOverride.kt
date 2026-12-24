package moe.antimony.hoshi.features.reader

import moe.antimony.hoshi.epub.EpubTextLanguage
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject

// A variant ID is only meaningful within its font family. Keep that selection together,
// without freezing the profile's list of previously used variants.
@Serializable
internal data class BookFont(val name: String, val family: String?, val variant: String?)

private fun ReaderSettings.fontChoice() = BookFont(selectedFont, selectedFontFamilyId, selectedFontVariantId)

@Serializable
internal data class BookAppearanceOverride(
    val theme: ReaderTheme? = null,
    val font: BookFont? = null,
    val showReaderToggle: Boolean? = null,
    val verticalWriting: Boolean? = null,
    val fontSize: Int? = null,
    val autoFuriganaEnabled: Boolean? = null,
    val forceKuromoji: Boolean? = null,
    val distinguishAutoFurigana: Boolean? = null,
    val furiganaMode: FuriganaMode? = null,
    val viewMode: ReaderViewMode? = null,
    val disablePageSwipes: Boolean? = null,
    val pageTurnAnimation: ReaderPageTurnAnimation? = null,
    val paragraphMode: Boolean? = null,
    val maxSentencesPerPage: Int? = null,
    val splitDialogue: Boolean? = null,
    val centerText: Boolean? = null,
    val textAnimation: Boolean? = null,
    val textSpeed: Int? = null,
    val paragraphClickAdvance: Boolean? = null,
    val showStatisticsToggle: Boolean? = null,
    val showReadingSpeed: Boolean? = null,
    val showReadingTime: Boolean? = null,
    val horizontalPadding: Int? = null,
    val verticalPadding: Int? = null,
    val topSafeAreaDp: Int? = null,
    val bottomSafeAreaDp: Int? = null,
    val avoidPageBreak: Boolean? = null,
    val justifyText: Boolean? = null,
    val blurImages: Boolean? = null,
    val layoutAdvanced: Boolean? = null,
    val lineHeight: Double? = null,
    val characterSpacing: Double? = null,
    val paragraphSpacing: Double? = null,
    val showTitle: Boolean? = null,
    val showProgress: Boolean? = null,
    val showChapterProgress: Boolean? = null,
    val progressCount: ReaderProgressCount? = null,
    val showPercentage: Boolean? = null,
    val alwaysShowProgress: Boolean? = null,
    val showProgressTop: Boolean? = null,
    val showProgressScrubber: Boolean? = null,
    val showReaderBackButton: Boolean? = null,
    val popupWidth: Int? = null,
    val popupHeight: Int? = null,
    val popupScale: Double? = null,
    val popupActionBar: Boolean? = null,
    val popupFullWidth: Boolean? = null,
    val popupSwipeToDismiss: Boolean? = null,
    val popupSwipeThreshold: Int? = null,
    val popupReducedMotionScrolling: Boolean? = null,
    val popupReducedMotionScrollPercent: Int? = null,
    val popupReducedMotionSwipeThreshold: Int? = null,
) {
    val count: Int get() = Json.encodeToJsonElement(this).jsonObject.size

    // Compare against what the user actually saw. Comparing against global settings
    // would accidentally pin a publisher's direction on an unrelated slider edit.
    fun edited(before: ReaderSettings, after: ReaderSettings): BookAppearanceOverride = copy(
        theme = if (before.theme != after.theme) after.theme else theme,
        font = if (before.fontChoice() != after.fontChoice()) after.fontChoice() else font,
        verticalWriting = if (before.verticalWriting != after.verticalWriting) after.verticalWriting else verticalWriting,
        fontSize = if (before.fontSize != after.fontSize) after.fontSize else fontSize,
        autoFuriganaEnabled = if (before.autoFuriganaEnabled != after.autoFuriganaEnabled) after.autoFuriganaEnabled else autoFuriganaEnabled,
        forceKuromoji = if (before.forceKuromoji != after.forceKuromoji) after.forceKuromoji else forceKuromoji,
        distinguishAutoFurigana = if (before.distinguishAutoFurigana != after.distinguishAutoFurigana) after.distinguishAutoFurigana else distinguishAutoFurigana,
        furiganaMode = if (before.furiganaMode != after.furiganaMode) after.furiganaMode else furiganaMode,
        viewMode = if (before.viewMode != after.viewMode) after.viewMode else viewMode,
        disablePageSwipes = if (before.disablePageSwipes != after.disablePageSwipes) after.disablePageSwipes else disablePageSwipes,
        pageTurnAnimation = if (before.pageTurnAnimation != after.pageTurnAnimation) after.pageTurnAnimation else pageTurnAnimation,
        paragraphMode = if (before.paragraphMode != after.paragraphMode) after.paragraphMode else paragraphMode,
        maxSentencesPerPage = if (before.maxSentencesPerPage != after.maxSentencesPerPage) after.maxSentencesPerPage else maxSentencesPerPage,
        splitDialogue = if (before.splitDialogue != after.splitDialogue) after.splitDialogue else splitDialogue,
        centerText = if (before.centerText != after.centerText) after.centerText else centerText,
        textAnimation = if (before.textAnimation != after.textAnimation) after.textAnimation else textAnimation,
        textSpeed = if (before.textSpeed != after.textSpeed) after.textSpeed else textSpeed,
        paragraphClickAdvance = if (before.paragraphClickAdvance != after.paragraphClickAdvance) after.paragraphClickAdvance else paragraphClickAdvance,
        showStatisticsToggle = if (before.showStatisticsToggle != after.showStatisticsToggle) after.showStatisticsToggle else showStatisticsToggle,
        showReadingSpeed = if (before.showReadingSpeed != after.showReadingSpeed) after.showReadingSpeed else showReadingSpeed,
        showReadingTime = if (before.showReadingTime != after.showReadingTime) after.showReadingTime else showReadingTime,
        horizontalPadding = if (before.horizontalPadding != after.horizontalPadding) after.horizontalPadding else horizontalPadding,
        verticalPadding = if (before.verticalPadding != after.verticalPadding) after.verticalPadding else verticalPadding,
        topSafeAreaDp = if (before.topSafeAreaDp != after.topSafeAreaDp) after.topSafeAreaDp else topSafeAreaDp,
        bottomSafeAreaDp = if (before.bottomSafeAreaDp != after.bottomSafeAreaDp) after.bottomSafeAreaDp else bottomSafeAreaDp,
        avoidPageBreak = if (before.avoidPageBreak != after.avoidPageBreak) after.avoidPageBreak else avoidPageBreak,
        justifyText = if (before.justifyText != after.justifyText) after.justifyText else justifyText,
        blurImages = if (before.blurImages != after.blurImages) after.blurImages else blurImages,
        layoutAdvanced = if (before.layoutAdvanced != after.layoutAdvanced) after.layoutAdvanced else layoutAdvanced,
        lineHeight = if (before.lineHeight != after.lineHeight) after.lineHeight else lineHeight,
        characterSpacing = if (before.characterSpacing != after.characterSpacing) after.characterSpacing else characterSpacing,
        paragraphSpacing = if (before.paragraphSpacing != after.paragraphSpacing) after.paragraphSpacing else paragraphSpacing,
        showTitle = if (before.showTitle != after.showTitle) after.showTitle else showTitle,
        showProgress = if (before.showProgress != after.showProgress) after.showProgress else showProgress,
        showChapterProgress = if (before.showChapterProgress != after.showChapterProgress) after.showChapterProgress else showChapterProgress,
        progressCount = if (before.progressCount != after.progressCount) after.progressCount else progressCount,
        showPercentage = if (before.showPercentage != after.showPercentage) after.showPercentage else showPercentage,
        alwaysShowProgress = if (before.alwaysShowProgress != after.alwaysShowProgress) after.alwaysShowProgress else alwaysShowProgress,
        showProgressTop = if (before.showProgressTop != after.showProgressTop) after.showProgressTop else showProgressTop,
        showProgressScrubber = if (before.showProgressScrubber != after.showProgressScrubber) after.showProgressScrubber else showProgressScrubber,
        showReaderBackButton = if (before.showReaderBackButton != after.showReaderBackButton) after.showReaderBackButton else showReaderBackButton,
        popupWidth = if (before.popupWidth != after.popupWidth) after.popupWidth else popupWidth,
        popupHeight = if (before.popupHeight != after.popupHeight) after.popupHeight else popupHeight,
        popupScale = if (before.popupScale != after.popupScale) after.popupScale else popupScale,
        popupActionBar = if (before.popupActionBar != after.popupActionBar) after.popupActionBar else popupActionBar,
        popupFullWidth = if (before.popupFullWidth != after.popupFullWidth) after.popupFullWidth else popupFullWidth,
        popupSwipeToDismiss = if (before.popupSwipeToDismiss != after.popupSwipeToDismiss) after.popupSwipeToDismiss else popupSwipeToDismiss,
        popupSwipeThreshold = if (before.popupSwipeThreshold != after.popupSwipeThreshold) after.popupSwipeThreshold else popupSwipeThreshold,
        popupReducedMotionScrolling = if (before.popupReducedMotionScrolling != after.popupReducedMotionScrolling) after.popupReducedMotionScrolling else popupReducedMotionScrolling,
        popupReducedMotionScrollPercent = if (before.popupReducedMotionScrollPercent != after.popupReducedMotionScrollPercent) after.popupReducedMotionScrollPercent else popupReducedMotionScrollPercent,
        popupReducedMotionSwipeThreshold = if (before.popupReducedMotionSwipeThreshold != after.popupReducedMotionSwipeThreshold) after.popupReducedMotionSwipeThreshold else popupReducedMotionSwipeThreshold,
    )
}

// A pending request never mutates either settings store. Only confirmation commits it.
internal fun requestAutoFurigana(
    bookOnly: Boolean,
    language: EpubTextLanguage,
    enable: Boolean,
    commit: (Boolean) -> Unit,
): Boolean {
    if (bookOnly && language.skipFurigana && enable) return true
    commit(enable)
    return false
}

internal fun resolveEffectiveReaderSettings(
    global: ReaderSettings,
    nativeVertical: Boolean?,
    overrides: BookAppearanceOverride,
    textLanguage: EpubTextLanguage = EpubTextLanguage.Unknown,
): ReaderSettings = with(overrides) {
    val family = font?.family
    val variant = font?.variant
    global.copy(
        // The global display projection would otherwise take precedence over a book palette.
        displaySettings = if (theme == null) global.displaySettings else null,
        theme = theme ?: global.theme,
        sepiaInvertInDark = theme == null && global.sepiaInvertInDark,
        selectedFont = font?.name ?: global.selectedFont,
        selectedFontFamilyId = if (font == null) global.selectedFontFamilyId else family,
        selectedFontVariantId = if (font == null) global.selectedFontVariantId else variant,
        fontVariantSelections = if (family != null && variant != null) {
            global.fontVariantSelections + (family to variant)
        } else global.fontVariantSelections,
        verticalWriting = verticalWriting ?: nativeVertical ?: global.verticalWriting,
        fontSize = fontSize ?: global.fontSize,
        autoFuriganaEnabled = autoFuriganaEnabled ?: (global.autoFuriganaEnabled && !textLanguage.skipFurigana),
        forceKuromoji = forceKuromoji ?: global.forceKuromoji,
        distinguishAutoFurigana = distinguishAutoFurigana ?: global.distinguishAutoFurigana,
        furiganaMode = furiganaMode ?: global.furiganaMode,
        viewMode = viewMode ?: global.viewMode,
        disablePageSwipes = disablePageSwipes ?: global.disablePageSwipes,
        pageTurnAnimation = pageTurnAnimation ?: global.pageTurnAnimation,
        paragraphMode = paragraphMode ?: global.paragraphMode,
        maxSentencesPerPage = maxSentencesPerPage ?: global.maxSentencesPerPage,
        splitDialogue = splitDialogue ?: global.splitDialogue,
        centerText = centerText ?: global.centerText,
        textAnimation = textAnimation ?: global.textAnimation,
        textSpeed = textSpeed ?: global.textSpeed,
        paragraphClickAdvance = paragraphClickAdvance ?: global.paragraphClickAdvance,
        showStatisticsToggle = showStatisticsToggle ?: global.showStatisticsToggle,
        showReadingSpeed = showReadingSpeed ?: global.showReadingSpeed,
        showReadingTime = showReadingTime ?: global.showReadingTime,
        horizontalPadding = horizontalPadding ?: global.horizontalPadding,
        verticalPadding = verticalPadding ?: global.verticalPadding,
        topSafeAreaDp = topSafeAreaDp ?: global.topSafeAreaDp,
        bottomSafeAreaDp = bottomSafeAreaDp ?: global.bottomSafeAreaDp,
        avoidPageBreak = avoidPageBreak ?: global.avoidPageBreak,
        justifyText = justifyText ?: global.justifyText,
        blurImages = blurImages ?: global.blurImages,
        layoutAdvanced = layoutAdvanced ?: global.layoutAdvanced,
        lineHeight = lineHeight ?: global.lineHeight,
        characterSpacing = characterSpacing ?: global.characterSpacing,
        paragraphSpacing = paragraphSpacing ?: global.paragraphSpacing,
        showTitle = showTitle ?: global.showTitle,
        showProgress = showProgress ?: global.showProgress,
        showChapterProgress = showChapterProgress ?: global.showChapterProgress,
        progressCount = progressCount ?: global.progressCount,
        showPercentage = showPercentage ?: global.showPercentage,
        alwaysShowProgress = alwaysShowProgress ?: global.alwaysShowProgress,
        showProgressTop = showProgressTop ?: global.showProgressTop,
        showProgressScrubber = showProgressScrubber ?: global.showProgressScrubber,
        showReaderBackButton = showReaderBackButton ?: global.showReaderBackButton,
        popupWidth = popupWidth ?: global.popupWidth,
        popupHeight = popupHeight ?: global.popupHeight,
        popupScale = popupScale ?: global.popupScale,
        popupActionBar = popupActionBar ?: global.popupActionBar,
        popupFullWidth = popupFullWidth ?: global.popupFullWidth,
        popupSwipeToDismiss = popupSwipeToDismiss ?: global.popupSwipeToDismiss,
        popupSwipeThreshold = popupSwipeThreshold ?: global.popupSwipeThreshold,
        popupReducedMotionScrolling = popupReducedMotionScrolling ?: global.popupReducedMotionScrolling,
        popupReducedMotionScrollPercent = popupReducedMotionScrollPercent ?: global.popupReducedMotionScrollPercent,
        popupReducedMotionSwipeThreshold = popupReducedMotionSwipeThreshold ?: global.popupReducedMotionSwipeThreshold,
    )
}
