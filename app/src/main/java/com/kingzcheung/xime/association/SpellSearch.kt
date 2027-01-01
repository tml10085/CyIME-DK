package com.kingzcheung.xime.association

import kotlin.math.min

/**
 * 纠错时沿词表的字母树往下搜（DK 01-01）：原来只把打的词改一处再查词表（[TypoCorrection.weightedEdits]），
 * zentense → sentence 这种差两处的（Z 按偏成 S 下面的 Z、再把 c 拼成 s）找不到。
 *
 * 做法同 Android 原生键盘（AOSP LatinIME）、Gboard：一边沿字母树往下走，一边算「打的字母」对上「树上这条路」最少要多少代价
 * （加权的编辑距离，按改了几处分层记），超过上限的枝整枝剪掉，所以错两处也找得到、又不用把所有改法列出来。
 * 每种改动的代价和原来一样（[TypoCorrection] 里的常数：按偏看落点或键距、对调、漏按、多按、双字母）；
 * 只改一处时找到的词和代价与原来逐个改出来的完全一样。另可加「读音相近」的拼法代价（[Sounds]，英文 c/s、ph/f 这类）。
 */
internal object SpellSearch {
    /** 词表按字母树走一遍：[Visit.enter] 进到下一个字母（返回 false 不往下走，也不用 [Visit.leave]），[Visit.word] 走到了一个整词。 */
    fun interface Tree {
        fun walk(visit: Visit)
    }

    interface Visit {
        fun enter(c: Char): Boolean
        fun leave()
        fun word()
    }

    /** 排好序的词（去重音小写）当字母树走：同一个前缀的词挨在一起，短的（前缀本身）在最前。 */
    class SortedTree(private val keys: Array<String>) : Tree {
        override fun walk(visit: Visit) = walk(0, keys.size, 0, visit)

        private fun walk(from: Int, to: Int, depth: Int, visit: Visit) {
            var i = from
            if (i < to && keys[i].length == depth) {
                visit.word()
                while (i < to && keys[i].length == depth) i++
            }
            while (i < to) {
                val c = keys[i][depth]
                var low = i + 1
                var high = to
                while (low < high) {
                    val middle = (low + high) ushr 1
                    if (keys[middle][depth] <= c) low = middle + 1 else high = middle
                }
                if (visit.enter(c)) {
                    walk(i, low, depth + 1, visit)
                    visit.leave()
                }
                i = low
            }
        }
    }

    /**
     * 「读音相近」的拼法混淆：[single] 打的是 a、本来是 b（a、b 都是一个字母，[next] 是打的下一个字母）时的代价，不算时为 null；
     * [pairs] 多个字母的（本来的写法, 打的写法, 代价），如 ph 打成 f。只在打的本身不是词时用。
     */
    class Sounds(val pairs: List<Triple<String, String, Double>>, val single: (typed: Char, intended: Char, next: Char?) -> Double?)

    /*
     * 代价（nat）在 codespell 的真实英文拼错表（改正词在 app 词表里的 33481 条）的一半上定，另一半只用来报数（SpellSearchTest）：
     * 读音相近 2.5–3.5、元音 3.0–4.5、多错一处另加 0–2 里，排第一的比例只差 86.1–87.0%，取最好的一组。
     */
    /** 一处读音相近的拼法混淆（c/s、s/z、c/k、ph/f…）：比多按、漏按一个字母（5.5）便宜，比对调、双字母（2.0）贵。 */
    internal const val SOUND = 3.0
    /** 非重读元音拼错（seperate、definately、existance）。 */
    internal const val VOWEL = 3.0

    private const val VOWELS = "aeiou"
    /** 一个词里每多错一处另加的代价（nat）：错两处比错一处少见；不加时只错一处的词排第一的少 0.6 个点。 */
    internal const val MORE_EDITS = 1.0

    /**
     * 英文（不是母语的人常拼混的）：c/s 在 e i y 前读音一样（sentense、neccesary），s/z（realise、zentense），c/k，
     * 非重读的元音，ph/f，ck/k/c，wh 漏了 h（wich）。
     */
    val ENGLISH = english()

    internal fun english(sound: Double = SOUND, vowel: Double = VOWEL) = Sounds(
        listOf(
            Triple("ph", "f", sound), Triple("f", "ph", sound),
            Triple("ck", "k", sound), Triple("k", "ck", sound), Triple("ck", "c", sound), Triple("c", "ck", sound),
            Triple("wh", "w", sound),
        ),
    ) { typed, intended, next ->
        when {
            (typed == 's' && intended == 'c' || typed == 'c' && intended == 's') && next != null && next in "eiy" -> sound
            typed == 's' && intended == 'z' || typed == 'z' && intended == 's' -> sound
            typed == 'c' && intended == 'k' || typed == 'k' && intended == 'c' -> sound
            typed in VOWELS && intended in VOWELS -> vowel
            else -> null
        }
    }

    /**
     * 在 [tree] 里找和 [typed] 相差最多 [maxEdits] 处、总代价不超过 [budget] 的词（树上的写法 → 代价，不含 [typed] 本身）。
     * [sub]：第 j 个字母打的是 typed[j]、本来是 c（c ≠ typed[j]）的代价；[alphabet] 以外的字母不往下走（同原来只换、只插这些字母）。
     */
    fun search(typed: String, tree: Tree, alphabet: String, maxEdits: Int, budget: Double, sub: (Int, Char) -> Double,
               sounds: Sounds? = null, moreEdits: Double = MORE_EDITS): Map<String, Double> {
        val visit = Search(typed, alphabet, maxEdits, budget, sub, sounds, moreEdits)
        tree.walk(visit)
        return visit.found
    }

    private const val INF = Double.POSITIVE_INFINITY

    /** 按深度一行一行算：rows[d] 里第 e 层第 j 格 = 树上前 d 个字母对上打的前 j 个字母、正好改了 e 处的最少代价。 */
    private class Search(
        private val typed: String,
        private val alphabet: String,
        private val maxEdits: Int,
        private val budget: Double,
        private val sub: (Int, Char) -> Double,
        private val sounds: Sounds?,
        private val moreEdits: Double,
    ) : Visit {
        val found = HashMap<String, Double>()
        private val n = typed.length
        private val width = n + 1
        private val layers = maxEdits + 1
        private val maxDepth = n + maxEdits
        private val rows = Array(maxDepth + 1) { DoubleArray(layers * width) }
        private val path = CharArray(maxDepth)
        private var depth = 0
        /** 多打了 typed[j]：和旁边的字母一样（双字母多打一个）便宜。 */
        private val extra = DoubleArray(n) { j ->
            if ((j > 0 && typed[j - 1] == typed[j]) || (j + 1 < n && typed[j + 1] == typed[j])) TypoCorrection.SWAP_OR_DOUBLE
            else TypoCorrection.MISS_OR_EXTRA
        }
        /** 树上的字母 c → 它换掉打的每个字母的代价（每个字母只算一次）。 */
        private val columns = HashMap<Char, DoubleArray>()

        init {
            val first = rows[0]
            first.fill(INF)
            first[0] = 0.0
            // 一个字母都没对上时：打的前 j 个全是多打的。
            var cost = 0.0
            for (j in 1..minOf(n, maxEdits)) {
                cost += extra[j - 1]
                first[j * width + j] = cost
            }
        }

        private fun column(c: Char): DoubleArray = columns.getOrPut(c) {
            DoubleArray(n) { j ->
                if (typed[j] == c) 0.0 else {
                    val slip = sub(j, c)
                    val sound = sounds?.single?.invoke(typed[j], c, typed.getOrNull(j + 1))
                    if (sound != null) min(slip, sound) else slip
                }
            }
        }

        /** 漏按了本来的 c（打的第 j 个字母前）：和旁边打的字母一样（双字母少打一个）便宜。 */
        private fun miss(j: Int, c: Char): Double =
            if ((j > 0 && typed[j - 1] == c) || (j < n && typed[j] == c)) TypoCorrection.SWAP_OR_DOUBLE
            else TypoCorrection.MISS_OR_EXTRA

        override fun enter(c: Char): Boolean {
            if (depth >= maxDepth || alphabet.indexOf(c) < 0) return false
            val d = depth + 1
            path[depth] = c
            val cur = rows[d]
            val prev = rows[d - 1]
            val column = column(c)
            // 树上到这里的结尾能套上哪些多字母的读音混淆（ph、ck、wh…）。
            val rules = sounds?.pairs?.filter { (intended, _, _) ->
                intended.length <= d && (0 until intended.length).all { path[d - intended.length + it] == intended[it] }
            }
            var best = INF
            for (e in 0 until layers) {
                val at = e * width
                val below = (e - 1) * width
                for (j in 0..n) {
                    var v = INF
                    if (j > 0) {
                        v = if (typed[j - 1] == c) prev[at + j - 1] else if (e > 0) prev[below + j - 1] + column[j - 1] else INF
                        if (e > 0) v = min(v, cur[below + j - 1] + extra[j - 1])
                    }
                    if (e > 0) {
                        v = min(v, prev[below + j] + miss(j, c))
                        if (d >= 2 && j >= 2 && typed[j - 2] == c && typed[j - 1] == path[d - 2] && typed[j - 2] != typed[j - 1])
                            v = min(v, rows[d - 2][below + j - 2] + TypoCorrection.SWAP_OR_DOUBLE)
                        if (!rules.isNullOrEmpty()) for ((intended, written, cost) in rules) {
                            val b = written.length
                            if (j >= b && typed.regionMatches(j - b, written, 0, b))
                                v = min(v, rows[d - intended.length][below + j - b] + cost)
                        }
                    }
                    cur[at + j] = v
                    if (v + extraFor(e) < best) best = v + extraFor(e)
                }
            }
            if (best > budget) return false
            depth = d
            return true
        }

        /** 改了 e 处时另加的：每多一处加 [moreEdits]（一个词里错两处比错一处少见）。 */
        private fun extraFor(e: Int): Double = if (e > 1) (e - 1) * moreEdits else 0.0

        override fun leave() {
            depth--
        }

        override fun word() {
            if (depth == 0) return
            val row = rows[depth]
            var best = INF
            for (e in 1 until layers) best = min(best, row[e * width + n] + extraFor(e))
            if (best > budget) return
            val word = String(path, 0, depth)
            if (word == typed) return
            val old = found[word]
            if (old == null || best < old) found[word] = best
        }
    }
}
