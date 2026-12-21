package moe.antimony.hoshi.features.reader.furigana

import org.junit.Assert.assertEquals
import org.junit.Test

class OkuriganaSplitterTest {
    @Test fun splitOnlyTheKanjiRunsAndPreserveTokenOffsets() {
        assertEquals(listOf(RubySpan(0, 1, "み"), RubySpan(2, 3, "め")), splitOkurigana("見た目", "ミタメ"))
        assertEquals(listOf(RubySpan(0, 1, "く"), RubySpan(2, 3, "こ")), splitOkurigana("食い込んだ", "クイコンダ"))
        assertEquals(listOf(RubySpan(0, 1, "と"), RubySpan(2, 3, "もど")), splitOkurigana("取り戻す", "トリモドス"))
        assertEquals(listOf(RubySpan(0, 1, "もう"), RubySpan(2, 3, "こ")), splitOkurigana("申し込み", "モウシコミ"))
        // The first い cannot be the anchor: 言 must consume at least one kana.
        assertEquals(listOf(RubySpan(0, 1, "い"), RubySpan(2, 3, "だ")), splitOkurigana("言い出す", "イイダス"))
        assertEquals(listOf(RubySpan(1, 2, "ちゃ")), splitOkurigana("お茶", "オチャ"))
        assertEquals(listOf(RubySpan(0, 1, "た")), splitOkurigana("食べる", "タベル"))
        assertEquals(listOf(RubySpan(3, 4, "いわ")), splitOkurigana("お祝い", "オイワイ", 2))
    }

    @Test fun multipleAnchorsMustAlignGloballyAndKeepConsecutiveKanjiTogether() {
        assertEquals(listOf(RubySpan(2, 4, "とうきょう"), RubySpan(6, 8, "おおさか"), RubySpan(9, 10, "たび")),
            splitOkurigana("東京カラ大阪の旅", "とうきょうからおおさかのたび", 2))
        assertEquals(listOf(RubySpan(0, 1, "か"), RubySpan(2, 3, "な"), RubySpan(4, 5, "い")),
            splitOkurigana("甲い乙い丙", "かいないい"))
    }

    @Test fun ambiguousMissingAndEmptyRunAlignmentsKeepTheTrimmedStem() {
        // Synthetic readings exercise both possible placements of の and overlapping anchors.
        assertEquals(listOf(RubySpan(1, 4, "やまののかわ")), splitOkurigana("お山の川で", "おやまののかわで"))
        assertEquals(listOf(RubySpan(0, 4, "あいいいう")), splitOkurigana("甲いい乙", "あいいいう"))
        assertEquals(listOf(RubySpan(0, 3, "やまかわ")), splitOkurigana("山の川", "やまかわ"))
        assertEquals(listOf(RubySpan(0, 3, "みた")), splitOkurigana("見た目", "みた"))
        assertEquals(listOf(RubySpan(0, 5, "かいのき")), splitOkurigana("甲い乙の丙", "かいのき"))
    }

    @Test fun rejectsMissingOrMismatchedReadings() {
        for (reading in listOf(null, "", "*", "  ", "茶", "オ", "チャ")) {
            assertEquals(emptyList<RubySpan>(), splitOkurigana("お茶", reading))
        }
        assertEquals(emptyList<RubySpan>(), splitOkurigana("食べる", "タベタ"))
        assertEquals(emptyList<RubySpan>(), splitOkurigana("かな", "カナ"))
        assertEquals(emptyList<RubySpan>(), splitOkurigana("カナ", "カナ"))
    }
}
