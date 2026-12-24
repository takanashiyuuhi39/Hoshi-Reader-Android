package moe.antimony.hoshi.epub

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EpubLanguageDetectorTest {
    @get:Rule val folder = TemporaryFolder()
    private val chinese = "今天我们一起去图书馆读书。".repeat(160)
    private val japanese = "今日は図書館で本を読んだ。".repeat(150)

    private fun chapter(html: String, id: String = "chapter") =
        EpubChapter(id, "$id.xhtml", "application/xhtml+xml", html)

    private fun book(language: String?, vararg chapters: EpubChapter) =
        EpubBook("Sample", language, chapters.toList(), bookInfo = BookInfo(0, emptyMap()))

    private fun detect(html: String, language: String?) = book(language, chapter(html)).textLanguage

    @Test fun chineseProseOverridesJapaneseOrMissingMetadata() {
        for (tag in listOf("zh-CN", "zh-TW", "ja", null)) {
            assertEquals(EpubTextLanguage.Chinese, detect("みゆきとカナダ" + chinese, tag))
        }
        assertEquals(EpubTextLanguage.Chinese, detect("あ".repeat(99) + "漢".repeat(1901), "ja"))
        assertEquals(EpubTextLanguage.Japanese, detect("あ".repeat(100) + "漢".repeat(1900), "en"))
    }

    @Test fun japaneseAndWesternProseOverrideMetadata() {
        for (tag in listOf("ja", "en", "und", "zh-Hans")) {
            assertEquals(EpubTextLanguage.Japanese, detect(japanese, tag))
        }
        assertEquals(EpubTextLanguage.Japanese, detect("ｶﾀｶﾅ".repeat(25), "zh"))
        assertEquals(EpubTextLanguage.Other, detect("English text ".repeat(20), "ja"))
        assertEquals(EpubTextLanguage.Other, detect("한국어".repeat(40), "ja"))
    }

    @Test fun samplesOnlyProseAndIgnoresPublisherReadings() {
        val noise = "あ".repeat(2200)
        val prose = "<style>$noise</style><script>$noise</script><ruby>本<rt>$noise</rt><rp>$noise</rp></ruby>" +
            "・。！？".repeat(100) + chinese
        val sample = book("ja", chapter(noise, "cover"), chapter(noise, "copyright"),
            chapter(noise, "guide").copy(isGuideToc = true), chapter(noise, "toc2").copy(properties = "nav"),
            chapter("あ".repeat(15), "short"), chapter(prose))
        assertEquals(EpubTextLanguage.Chinese, sample.textLanguage)
        assertEquals(EpubTextLanguage.Japanese, book("zh", chapter(chinese), chapter(japanese, "second")).textLanguage)
    }

    @Test fun shortAndIllustratedBooksFallBackToPrimaryLanguage() {
        assertEquals(EpubTextLanguage.Other, detect("", "en"))
        for (tag in listOf("zh", "zh-CN", "ZH_tw", "zh-Hans", "zh-Hant", "zho")) {
            assertEquals(EpubTextLanguage.Chinese, detect("<img src='a'/>", tag))
        }
        for (tag in listOf("en-US", "ko", "fr", "eng")) assertTrue(detect("文", tag).skipFurigana)
        for (tag in listOf("ja-JP", "jpn", null, "und", "", "unknown", "mul", "xxx")) {
            assertFalse(detect("文", tag).skipFurigana)
        }
    }

    @Test fun cachedSpineReadsOnlyOnceAndFailuresFailOpen() {
        val root = folder.newFolder()
        val file = root.resolve("chapter.xhtml")
        file.writeText(chinese)
        val sample = book("ja", chapter("")).copy(rootDirectory = root)
        assertEquals(EpubTextLanguage.Chinese, sample.textLanguage)
        assertEquals(chinese, file.readText())
        file.writeText(japanese)
        assertEquals(EpubTextLanguage.Chinese, sample.textLanguage)
        assertEquals(EpubTextLanguage.Japanese, sample.copy().textLanguage)
        assertEquals(EpubTextLanguage.Unknown, book("zh", chapter("", "missing")).copy(rootDirectory = root).textLanguage)
        assertEquals(EpubTextLanguage.Unknown, book("en", chapter("", "../outside")).copy(rootDirectory = root).textLanguage)
    }
}
