package com.kingzcheung.xime.association

import com.kingzcheung.xime.keyboard.LetterKeyRect
import com.kingzcheung.xime.keyboard.LiveLetterKeys
import com.kingzcheung.xime.keyboard.TouchCosts
import com.kingzcheung.xime.keyboard.encodeAllLetterNeighbors
import org.junit.Assume
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/**
 * DK 触点记录回放（01-01）：英文、丹麦语的拼错纠正按每个字母的落点算（keyboard/DirectTouches.kt）和原来按两个键的距离算，
 * 哪个更能把按错的词纠回来、给打对的词添多少乱。平时跳过；把设置里导出的触点记录放到 app/build/touch-log.csv 再跑，
 * 结果写到 app/build/touch-replay.txt。记录只在本机，不进仓库。
 *
 * 触点记录不记空格和选了哪个候选，拼不回整句，所以按记录模拟打词：
 * - 键位：记录里 26 键和丹麦语 29 键每个字母键的位置（A、L 带行首留白的按画出来的 115 px 算；丹麦语没打过的 z x 按 c 往左推）。
 * - 打对的字母：落点 = 键中心 + 这个人按这个键（按对、后面没删）时的一个真实偏移。
 * - 按错的那个字母：从记录里「按了 X、删掉、改打旁边的 Y」的真实落点里抽一个，把「落点相对想按的 Y 的偏移」搬到要打的字母上，
 *   落到哪个键就打出哪个字母（和两种语言无关：同一双手、同一块键盘）。
 * - 词按词频抽（排名越前越常打），用 app 里真的 [WordLexicon.completeAndCorrect]（补全 + 改正一起排）；
 *   英文在 app 里词价按双词表算，这里两种语言都按词频排名算，两个模型一样比。
 */
class TouchCorrectionReplayTest {
    private class Tap(val key: Char, val left: Float, val top: Float, val width: Float, val height: Float,
                      val x: Float, val y: Float, val t: Long)
    private class Layout(val name: String, val visual: Map<Char, LetterKeyRect>, val hit: Map<Char, LetterKeyRect>) {
        val pitch = LiveLetterKeys.pitch(visual.values)
        val rowPitch = LiveLetterKeys.rowPitch(visual.values)
        val near = encodeAllLetterNeighbors(visual).split(';').filter { it.length > 2 }.associate { it[0] to it.substring(2) }
        fun centre(c: Char) = visual[c]?.let { (it.x + it.width / 2) to (it.y + it.height / 2) }
        fun hitKey(x: Float, y: Float): Char? = hit.entries.firstOrNull { (_, r) ->
            x >= r.x && x < r.x + r.width && y >= r.y && y < r.y + r.height }?.key
        val distance = TypoCorrection.KeyDistance { a, b ->
            val pa = centre(a.lowercaseChar()) ?: return@KeyDistance null
            val pb = centre(b.lowercaseChar()) ?: return@KeyDistance null
            hypot(pa.first - pb.first, pa.second - pb.second) / pitch
        }
    }
    /** 按错的一下：落点相对想按的键中心的偏移（单位：键距、行距），和它属于哪一类。 */
    private class Miss(val dx: Float, val dy: Float, val kind: String)

    @Test fun replay() {
        val log = File("build/touch-log.csv")
        Assume.assumeTrue("no touch log at ${log.absolutePath}", log.exists())
        val rows = log.readLines().drop(1).map { it.split(',') }
        val events = rows.mapNotNull { f ->
            if (f.size < 11) return@mapNotNull null
            val key = f[1]
            if (key == "delete") return@mapNotNull Tap('\u0000', 0f, 0f, 0f, 0f, 0f, 0f, f[0].toLong())
            val c = key.singleOrNull()?.lowercaseChar()?.takeIf { it.isLetter() } ?: return@mapNotNull null
            Tap(c, f[2].toFloat(), f[3].toFloat(), f[4].toFloat(), f[5].toFloat(), f[6].toFloat(), f[7].toFloat(), f[0].toLong())
        }
        fun danish(t: Tap) = t.width in listOf(104f, 105f, 117f)
        fun layoutOf(taps: List<Tap>, name: String): Layout {
            val hit = taps.groupBy { it.key }.mapValues { (_, list) ->
                list.groupingBy { listOf(it.left, it.top, it.width, it.height) }.eachCount().maxBy { it.value }.key
                    .let { LetterKeyRect(it[0], it[1], it[2], it[3]) }
            }.toMutableMap()
            if (name == "da") hit['c']?.let { c ->
                hit.putIfAbsent('x', LetterKeyRect(c.x - c.width, c.y, c.width, c.height))
                hit.putIfAbsent('z', LetterKeyRect(c.x - 2 * c.width, c.y, c.width, c.height))
            }
            val visual = hit.mapValues { (c, r) ->
                if (r.width > 150f) LetterKeyRect(if (c == 'a') r.x + r.width - 115f else r.x, r.y, 115f, r.height) else r
            }
            return Layout(name, visual, hit)
        }
        val letters = events.filter { it.key != '\u0000' }
        val en = layoutOf(letters.filter { !danish(it) && it.width in listOf(114f, 115f, 172f) && it.key in 'a'..'z' }, "26")
        val da = layoutOf(letters.filter { danish(it) }, "da")
        fun layoutFor(t: Tap) = if (danish(t)) da else en

        // 按对的偏移（按字母，单位键距/行距）；后面紧跟删除的不算。
        val offsets = HashMap<Char, MutableList<Pair<Float, Float>>>()
        val all = ArrayList<Pair<Float, Float>>()
        for ((i, t) in events.withIndex()) {
            if (t.key == '\u0000' || events.getOrNull(i + 1)?.key == '\u0000') continue
            val lay = layoutFor(t)
            val (cx, cy) = lay.centre(t.key) ?: continue
            val o = (t.x - cx) / lay.pitch to (t.y - cy) / lay.rowPitch
            offsets.getOrPut(t.key) { ArrayList() } += o
            all += o
        }
        // 按了 X、删一下、改打旁边的 Y。
        val misses = ArrayList<Miss>()
        for (i in 0 until events.size - 2) {
            val x = events[i]; val d = events[i + 1]; val y = events[i + 2]
            if (x.key == '\u0000' || d.key != '\u0000' || y.key == '\u0000' || y.key == x.key || y.t - x.t > 5000) continue
            if (events.getOrNull(i + 3)?.key == '\u0000') continue
            val lay = layoutFor(x)
            val a = lay.centre(x.key) ?: continue
            val b = lay.centre(y.key) ?: continue
            if (abs(a.first - b.first) > 1.6f * lay.pitch || abs(a.second - b.second) > 1.2f * lay.rowPitch) continue
            val ux = b.first - a.first; val uy = b.second - a.second; val n = hypot(ux, uy)
            val proj = ((x.x - a.first) * ux + (x.y - a.second) * uy) / n
            val r = lay.hit[x.key]!!
            val half = abs(ux / n) * (if (r.width > 150f) 115f else r.width) / 2 + abs(uy / n) * r.height / 2
            val kind = when { half - proj <= 15f -> "edge"; proj > 0f -> "leaning"; else -> "square" }
            misses += Miss((x.x - b.first) / lay.pitch, (x.y - b.second) / lay.rowPitch, kind)
        }

        val out = StringBuilder()
        fun line(s: String) { out.appendLine(s); println(s) }
        line("taps ${letters.size}, correct-tap offsets ${all.size}, neighbour misses ${misses.size} " +
            misses.groupingBy { it.kind }.eachCount().toString())
        line("26-key pitch ${en.pitch} row ${en.rowPitch}; Danish keys ${da.visual.size} pitch ${da.pitch} row ${da.rowPitch}")

        val assets = File("src/main/assets")
        fun words(file: String, layout: Layout): Pair<WordLexicon, List<String>> {
            val lines = File(assets, file).readLines().map { it.trim() }.filter { it.isNotEmpty() }
            val pool = lines.asSequence().map { it.lowercase() }.filter { w -> w.length in 3..12 && w.all { it in layout.visual } }
                .distinct().take(5000).toList()
            return WordLexicon(lines) to pool
        }
        for ((name, layout, file) in listOf(Triple("English", en, "english.txt"), Triple("Danish", da, "cyime-words-da-v1.txt"))) {
            val (lexicon, pool) = words(file, layout)
            val weights = pool.indices.map { 1.0 / (it + 10) }
            val total = weights.sum()
            val random = Random(20270101)
            fun pick(): String {
                var r = random.nextDouble() * total
                for ((i, w) in weights.withIndex()) { r -= w; if (r <= 0) return pool[i] }
                return pool.last()
            }
            fun offset(c: Char) = (offsets[c]?.takeIf { it.size >= 20 } ?: all).let { it[random.nextInt(it.size)] }
            // 一个词打出来的样子：每个字母的落点和按到的键。
            class Typed(val text: String, val points: List<Pair<Float, Float>>, val kind: String?)
            fun type(word: String, missAt: Int?, alsoMissAt: Int? = null): Typed? {
                val pts = ArrayList<Pair<Float, Float>>(); val sb = StringBuilder(); var kind: String? = null
                for ((i, ch) in word.withIndex()) {
                    val (cx, cy) = layout.centre(ch) ?: return null
                    var p: Pair<Float, Float>? = null; var k: Char? = null
                    if (i == missAt || i == alsoMissAt) {
                        for (attempt in 0 until 30) {
                            val m = misses[random.nextInt(misses.size)]
                            val q = cx + m.dx * layout.pitch to cy + m.dy * layout.rowPitch
                            val hit = layout.hitKey(q.first, q.second)
                            if (hit != null && hit != ch) { p = q; k = hit; kind = m.kind; break }
                        }
                        if (p == null) return null
                    } else {
                        for (attempt in 0 until 10) {
                            val o = offset(ch)
                            val q = cx + o.first * layout.pitch to cy + o.second * layout.rowPitch
                            val hit = layout.hitKey(q.first, q.second) ?: continue
                            p = q; k = hit; break
                        }
                        if (p == null) return null
                    }
                    pts += p!!; sb.append(k!!)
                }
                return Typed(sb.toString(), pts, kind)
            }
            fun touchCosts(t: Typed, sigma: Float): List<Map<Char, Float>?> = t.text.indices.map { i ->
                TouchCosts.costs(t.text[i], t.points[i].first, t.points[i].second, layout.visual, layout.pitch, layout.rowPitch,
                    layout.near[t.text[i]].orEmpty(), sigma = sigma)
            }
            val models = linkedMapOf<String, (Typed) -> List<Map<Char, Float>?>?>(
                "key distance (now)" to { _ -> null },
                "touch point σ0.26" to { t -> touchCosts(t, TouchCosts.SIGMA) },
                "touch point σ0.20" to { t -> touchCosts(t, 0.20f) },
            )
            class Score { var n = 0; var top1 = 0; var top3 = 0; val byKind = HashMap<String, IntArray>(); var clean = 0; var noisy = 0 }
            val scores = models.keys.associateWith { Score() }
            var samples = 0
            while (samples < 3000) {
                val word = pick()
                val wrong = type(word, random.nextInt(word.length)) ?: continue
                val right = type(word, null) ?: continue
                samples++
                for ((model, touches) in models) {
                    val s = scores.getValue(model)
                    if (wrong.text != word) {
                        val list = lexicon.completeAndCorrect(wrong.text, 6, layout.distance, touches(wrong)).map { it.lowercase() }
                        s.n++
                        val k = s.byKind.getOrPut(wrong.kind ?: "?") { IntArray(3) }
                        k[0]++
                        if (list.firstOrNull() == word) { s.top1++; k[1]++ }
                        if (word in list.take(3)) { s.top3++; k[2]++ }
                    }
                    if (right.text == word) {
                        val list = lexicon.completeAndCorrect(right.text, 6, layout.distance, touches(right)).map { it.lowercase() }
                        s.clean++
                        // 打对的词：前 3 个里混进了不是它的补全的改正词（候选栏里的乱）。
                        if (list.take(3).any { !it.startsWith(word) }) s.noisy++
                    }
                }
            }
            // 一个词里按错两个邻键（5 个字母以上，DK 01-01 起沿词表字母树找差两处的）。
            var twoN = 0; var two1 = 0; var two3 = 0; var nanos = 0L; var calls = 0
            while (twoN < 1500) {
                val word = pick()
                if (word.length < TypoCorrection.TWO_EDIT_LENGTH) continue
                val a = random.nextInt(word.length)
                val b = (a + 1 + random.nextInt(word.length - 1)) % word.length
                val wrong = type(word, a, b) ?: continue
                if (wrong.text == word) continue
                twoN++
                val start = System.nanoTime()
                val list = lexicon.completeAndCorrect(wrong.text, 6, layout.distance, touchCosts(wrong, TouchCosts.SIGMA)).map { it.lowercase() }
                nanos += System.nanoTime() - start; calls++
                if (list.firstOrNull() == word) two1++
                if (word in list.take(3)) two3++
            }
            line("")
            line("== $name ($samples words)")
            line("two neighbour slips in one word (touch point σ0.26): top-1 %.1f%%, top-3 %.1f%% of $twoN; %.2f ms per lookup"
                .format(100.0 * two1 / twoN, 100.0 * two3 / twoN, nanos / 1e6 / calls))
            line("%-22s %8s %8s   %-40s %s".format("model", "top-1", "top-3", "top-3 by miss type (edge / leaning / square)", "clean words with a wrong fix in top-3"))
            for ((model, s) in scores) {
                fun pct(a: Int, b: Int) = if (b == 0) "-" else "%.1f%%".format(100.0 * a / b)
                val kinds = listOf("edge", "leaning", "square").joinToString(" / ") { k -> s.byKind[k]?.let { pct(it[2], it[0]) } ?: "-" }
                line("%-22s %8s %8s   %-40s %s".format(model, pct(s.top1, s.n), pct(s.top3, s.n), kinds, pct(s.noisy, s.clean)))
            }
        }
        File("build/touch-replay.txt").writeText(out.toString())
    }
}
