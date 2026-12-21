package moe.antimony.hoshi.features.reader.furigana

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OkuriganaSplitterTest {
    @Test fun exactEdgesAndInternalKana() {
        assertEquals(RubySpan(1, 2, "ちゃ"), splitOkurigana("お茶", "オチャ"))
        assertEquals(RubySpan(0, 1, "た"), splitOkurigana("食べる", "タベル"))
        assertEquals(RubySpan(0, 3, "とりもど"), splitOkurigana("取り戻す", "トリモドス"))
        assertEquals(RubySpan(3, 4, "いわ"), splitOkurigana("お祝い", "オイワイ", 2))
    }

    @Test fun rejectsMissingOrMismatchedReadings() {
        for (reading in listOf(null, "", "*", "  ", "茶", "オ")) assertNull(splitOkurigana("お茶", reading))
        assertNull(splitOkurigana("お茶", "チャ"))
        assertNull(splitOkurigana("食べる", "タベタ"))
        assertNull(splitOkurigana("かな", "カナ"))
        assertNull(splitOkurigana("カナ", "カナ"))
    }
}
