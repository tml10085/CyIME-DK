package com.kingzcheung.xime.association

import com.kingzcheung.xime.glide.EnglishBigrams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.File
import kotlin.random.Random

/** 沿词表字母树搜的拼错纠正（DK 01-01）：只改一处时和原来逐个改出来的一样；打的不是词时也找差两处、读音相近的。 */
class SpellSearchTest {
    private val letters = "abcdefghijklmnopqrstuvwxyz"
    private val english: List<String> by lazy {
        File("src/main/assets/english.txt").readLines().map { it.trim().lowercase() }.filter { it.isNotEmpty() && it.all { c -> c in letters } }
    }

    private class Lexicon(words: List<String>) {
        val rankOf = HashMap<String, Int>().also { map -> words.forEachIndexed { i, w -> map.putIfAbsent(w, i) } }
        val tree = SpellSearch.SortedTree(rankOf.keys.sorted().toTypedArray())
        fun rank(w: String) = rankOf[w]?.let { w to it }
    }

    private fun slip(typed: String) = { j: Int, c: Char -> TypoCorrection.slipCost(TypoCorrection.QWERTY.distance(typed[j], c)) }

    @Test fun `one edit finds exactly what the old one-edit enumeration found`() {
        val lexicon = Lexicon(english.take(6000))
        val random = Random(7)
        val samples = ArrayList<String>()
        repeat(400) {
            val w = english[random.nextInt(6000)]
            samples += w
            val i = random.nextInt(w.length)
            samples += when (random.nextInt(4)) {
                0 -> w.removeRange(i, i + 1)
                1 -> w.substring(0, i) + letters[random.nextInt(26)] + w.substring(i)
                2 -> w.substring(0, i) + letters[random.nextInt(26)] + w.substring(i + 1)
                else -> if (i + 1 < w.length) w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2) else w + w.last()
            }
        }
        for (typed in samples.filter { it.length in 2..24 }) {
            val old = TypoCorrection.weightedEdits(typed, letters, TypoCorrection.QWERTY)
                .filterKeys { it in lexicon.rankOf }.mapValues { it.value.cost }
            val now = SpellSearch.search(typed, lexicon.tree, letters, 1, TypoCorrection.FAR_KEY, slip(typed))
            assertEquals("typed $typed", old.keys, now.keys)
            for ((w, cost) in old) assertEquals("typed $typed → $w", cost, now.getValue(w), 1e-9)
        }
    }

    @Test fun `a real word typed gets the same corrections as before`() {
        val lexicon = Lexicon(english.take(6000))
        for (typed in listOf("ot", "tea", "form", "there", "quiet", "affect")) {
            val old = TypoCorrection.scored(typed, letters, rank = lexicon::rank)
            val now = TypoCorrection.scored(typed, letters, tree = lexicon.tree, sounds = SpellSearch.ENGLISH, rank = lexicon::rank)
            assertEquals(typed, old, now)
        }
    }

    @Test fun `two slips and a spelling mix-up are found when the typed letters are not a word`() {
        val lexicon = Lexicon(english)
        fun fixes(typed: String) =
            TypoCorrection.scored(typed, letters, tree = lexicon.tree, sounds = SpellSearch.ENGLISH, rank = lexicon::rank).map { it.first }
        assertEquals("sentence", fixes("zentense").first())
        assertTrue(fixes("seperate").contains("separate"))
        assertTrue(fixes("definately").contains("definitely"))
        assertTrue(fixes("fone").contains("phone"))
        // 原来只改一处的找不到 sentence。
        assertFalse(TypoCorrection.scored("zentense", letters, rank = lexicon::rank).any { it.first == "sentence" })
        // 四个字母以下不找差两处的：zemt → sent 要改 z、m 两处。
        assertFalse(fixes("zemt").contains("sent"))
    }

    /**
     * codespell 的真实拼错表（misspelling->correction）回放。平时跳过：把 codespell 包里的 dictionary.txt 放到
     * app/build/codespell-dictionary.txt 再跑，结果写到 app/build/codespell-replay.txt。
     * 词表同 app（english.txt + english_completion_words.txt），词价按 english_bigrams 的单词概率（没有前一个词时 app 也这样）。
     */
    @Test fun codespellReplay() {
        val file = File("build/codespell-dictionary.txt")
        Assume.assumeTrue(file.exists())
        val extra = File("src/main/assets/english_completion_words.txt").readLines().mapNotNull { line ->
            val parts = line.trim().split(' ')
            if (parts.size == 2) parts[0].lowercase() to (parts[1].toIntOrNull() ?: return@mapNotNull null) else null
        }
        val rankOf = HashMap<String, Int>()
        english.forEachIndexed { i, w -> rankOf.putIfAbsent(w, i) }
        extra.forEach { (w, r) -> if (w.all { it in letters }) rankOf.putIfAbsent(w, r) }
        val tree = SpellSearch.SortedTree(rankOf.keys.sorted().toTypedArray())
        fun rank(w: String) = rankOf[w]?.let { w to it }
        val bigrams = EnglishBigrams(english + extra.map { it.first }, File("src/main/assets/english_bigrams.txt").bufferedReader().lineSequence())
        val lm = TypoCorrection.Context { previous, word -> bigrams.cost(previous, word) }

        val cases = file.readLines().mapNotNull { line ->
            val (typed, fix) = line.split("->").takeIf { it.size == 2 } ?: return@mapNotNull null
            val correction = fix.trim()
            if (',' in correction || typed.length < 3 || !typed.all { it in letters } || !correction.all { it in letters }) return@mapNotNull null
            if (typed in rankOf || correction !in rankOf) return@mapNotNull null
            typed to correction
        }.filterIndexed { i, _ -> i % 2 == 1 } // 代价在另一半（i % 2 == 0）上定的，这一半只报数。
        fun distance(a: String, b: String): Int {
            val d = Array(a.length + 1) { IntArray(b.length + 1) }
            for (i in 0..a.length) d[i][0] = i
            for (j in 0..b.length) d[0][j] = j
            for (i in 1..a.length) for (j in 1..b.length) {
                d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
            }
            return d[a.length][b.length]
        }
        val out = StringBuilder()
        fun line(s: String) { out.appendLine(s); println(s) }
        line("codespell cases with the correction in the app word list (the half not used for tuning): ${cases.size}")
        val models = linkedMapOf<String, (String) -> List<String>>(
            "one edit (now)" to { t -> TypoCorrection.scored(t, letters, context = lm, splits = true, rank = ::rank).map { it.first } },
            "tree, 2 edits" to { t -> TypoCorrection.scored(t, letters, context = lm, splits = true, tree = tree, rank = ::rank).map { it.first } },
            "tree, 2 edits + sounds" to { t ->
                TypoCorrection.scored(t, letters, context = lm, splits = true, tree = tree, sounds = SpellSearch.ENGLISH, rank = ::rank).map { it.first }
            },
        )
        val groups = cases.groupBy { (t, c) -> minOf(distance(t, c), 3) }
        line("%-26s %-22s %-22s %-22s %s".format("model", "1 edit top-1/top-3", "2 edits top-1/top-3", "3+ edits top-1/top-3", "ms/word"))
        for ((name, fixes) in models) {
            val cells = ArrayList<String>()
            var time = 0L
            var count = 0
            for (k in 1..3) {
                val group = groups[k].orEmpty()
                var top1 = 0; var top3 = 0
                for ((typed, correction) in group) {
                    val start = System.nanoTime()
                    val list = fixes(typed)
                    time += System.nanoTime() - start; count++
                    if (list.firstOrNull() == correction) top1++
                    if (correction in list.take(3)) top3++
                }
                cells += "%5.1f%% / %5.1f%% (%d)".format(100.0 * top1 / group.size, 100.0 * top3 / group.size, group.size)
            }
            line("%-26s %-22s %-22s %-22s %.2f".format(name, cells[0], cells[1], cells[2], time / 1e6 / count))
        }
        File("build/codespell-replay.txt").writeText(out.toString())
    }
}
