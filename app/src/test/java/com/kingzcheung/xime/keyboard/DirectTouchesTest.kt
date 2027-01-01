package com.kingzcheung.xime.keyboard

import com.kingzcheung.xime.association.TypoCorrection
import com.kingzcheung.xime.association.WordLexicon
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** 直接输入（英文、丹麦语）按每个字母的落点纠错（DK 01-01）：落点和正在打的词对齐、接进拼错纠正。 */
class DirectTouchesTest {
    private fun costs(vararg pairs: Pair<Char, Float>): Map<Char, Float> = mapOf(*pairs)
    private val byLetter = mapOf('h' to costs('j' to 1f), 'e' to costs('w' to 2f), 'l' to costs('k' to 3f), 'x' to costs('z' to 4f))
    private fun type(before: String, now: String, letter: Char? = now.last().lowercaseChar()) =
        DirectTouches.typed(before, now, letter) { byLetter[it] }

    @After fun clear() = DirectTouches.clear()

    @Test fun `each letter keeps its own touch, aligned with the word`() {
        type("", "h"); type("h", "he"); type("he", "hel")
        assertEquals(listOf(byLetter['h'], byLetter['e'], byLetter['l']), DirectTouches.forWord("hel"))
        // 句首自动大写：词里是 H，照样对得上。
        assertEquals(byLetter['h'], DirectTouches.forWord("HE")!![0])
    }

    @Test fun `deleting from the end keeps the touches before it`() {
        type("", "h"); type("h", "he"); type("he", "hel")
        type("he", "hex")
        assertEquals(listOf(byLetter['h'], byLetter['e'], byLetter['x']), DirectTouches.forWord("hex"))
    }

    @Test fun `a word that changed in the middle loses the touches it cannot match`() {
        type("", "h"); type("h", "he")
        // 选了候选、改过中间的：前面的位置对不上，记成没有落点。
        type("ha", "hal")
        val list = DirectTouches.forWord("hal")!!
        assertNull(list[0]); assertNull(list[1]); assertEquals(byLetter['l'], list[2])
        assertNull(DirectTouches.forWord("other"))
    }

    @Test fun `hardware keys have no touch, and no touch at all gives nothing`() {
        type("", "h", letter = null); type("h", "he", letter = null)
        assertNull(DirectTouches.forWord("he"))
    }

    /** DK 触点记录 01-01：想打 done，按在 S 靠 D 的边上（离 D 5 px），打成 sone。 */
    @Test fun `a touch on the edge of the next key beats key distance`() {
        val keys = HashMap<Char, LetterKeyRect>()
        "qwertyuiop".forEachIndexed { i, c -> keys[c] = LetterKeyRect(26f + 115f * i, 132f, 115f, 168f) }
        "asdfghjkl".forEachIndexed { i, c -> keys[c] = LetterKeyRect(83f + 115f * i, 300f, 115f, 168f) }
        "zxcvbnm".forEachIndexed { i, c -> keys[c] = LetterKeyRect(198f + 115f * i, 468f, 115f, 168f) }
        fun centre(c: Char) = keys.getValue(c).let { (it.x + it.width / 2) to (it.y + it.height / 2) }
        val near = encodeAllLetterNeighbors(keys).split(';').associate { it[0] to it.substring(2) }
        val points = listOf(308f to 384f, centre('o'), centre('n'), centre('e'))
        val touch = "sone".mapIndexed { i, c ->
            TouchCosts.costs(c, points[i].first, points[i].second, keys, 115f, 168f, near.getValue(c))
        }
        val ranks = mapOf("some" to 50, "done" to 80, "one" to 20)
        fun rank(w: String) = ranks[w]?.let { w to it }
        val letters = "abcdefghijklmnopqrstuvwxyz"
        assertEquals("some", TypoCorrection.scored("sone", letters, rank = ::rank).first().first)
        assertEquals("done", TypoCorrection.scored("sone", letters, touches = TypoCorrection.touches(touch), rank = ::rank).first().first)
    }

    /** 丹麦语：键上的 å 比对时是 a；按在 P 靠 Å 的边上打出 fpr，想打的 får 要排在常用的 for 前面。 */
    @Test fun `Danish keys fold before they are compared`() {
        val lexicon = WordLexicon(listOf("for", "får"))
        val distance = TypoCorrection.KeyDistance { a, b -> if (setOf(a, b) == setOf('p', 'o')) 1f else 3f }
        assertEquals("for", lexicon.corrections("fpr", 3, distance).first().first)
        val touch = listOf(null, costs('å' to 0.3f, 'o' to 4f), null)
        assertEquals("får", lexicon.corrections("fpr", 3, distance, touch).first().first)
        assertNotNull(TypoCorrection.touches(touch))
        assertNull(TypoCorrection.touches(listOf(null, null)))
    }
}
