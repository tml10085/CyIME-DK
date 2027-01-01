package com.kingzcheung.xime.association

import org.junit.Assert.assertEquals
import org.junit.Test

/** 丹麦语拼错纠正按前一个词排（DK 01-01）：前一个词后面常跟的词排前面，没有前一个词时照旧按词频。 */
class DanishCorrectionContextTest {
    // 词频：det 最常用，dem、den 次之。dex 改一个字母三个都行，键距一样，只看词价。
    private val lexicon = WordLexicon(listOf("det", "dem", "den", "ikke", "går", "på"))
    private val sameDistance = TypoCorrection.KeyDistance { _, _ -> 1f }

    @Test fun `without a previous word the most common word wins`() {
        assertEquals("det", lexicon.corrections("dex", 3, sameDistance).first().first)
    }

    @Test fun `a word that usually follows the previous word moves up`() {
        val before = WordLexicon.Before("giv", listOf("dem", "ikke"))
        assertEquals("dem", lexicon.corrections("dex", 3, sameDistance, before = before).first().first)
    }

    @Test fun `a previous word with Danish letters still counts`() {
        val before = WordLexicon.Before("På", listOf("den"))
        assertEquals("den", lexicon.corrections("dex", 3, sameDistance, before = before).first().first)
    }

    @Test fun `words not in the list keep their frequency order`() {
        val before = WordLexicon.Before("giv", listOf("ikke"))
        assertEquals(listOf("det", "dem", "den"), lexicon.corrections("dex", 3, sameDistance, before = before).map { it.first })
    }

    @Test fun `completions and corrections are merged with the same context`() {
        val before = WordLexicon.Before("giv", listOf("dem"))
        assertEquals("dem", lexicon.completeAndCorrect("dex", 6, sameDistance, before = before).first())
    }
}
