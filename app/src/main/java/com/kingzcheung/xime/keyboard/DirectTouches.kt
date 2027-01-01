package com.kingzcheung.xime.keyboard

/**
 * 不走引擎的直接输入（英文、丹麦语等字母语言）正在打的词里每个字母的落点代价（DK 01-01）。
 *
 * 拼错纠正（association/TypoCorrection.kt）原来只看两个键中心离多远：按在 S 正中和按在 S 靠 D 的边上，改成 D 的代价一样。
 * 中文交给引擎的早就按每一下的实际落点算了（[TouchCosts]），这里把同一个模型用到直接输入上：打一个字母时弹出它的落点，
 * 算好「本来想按的是别的各个键」的代价记下来，纠错时按位置取。DK 的触点记录里，英文、丹麦语按错邻键的一半落在离目标键
 * 不到 15 px 的边上。
 *
 * 和正在打的词对齐的办法同 [TouchTrail]：每打一个字母，拿这个字母前正在打的词对一遍，原样接着打、从后面删过的位置留着，
 * 中间或前面变过的（选了候选、滑行、越南语改声调、上屏后另起）记成没有落点，纠错时这些位置照旧按键距算。
 * 主线程写，后台线程读（整份换掉，不改旧的）。
 */
object DirectTouches {
    private class Trail(val word: String, val costs: List<Map<Char, Float>?>)

    @Volatile private var trail = Trail("", emptyList())

    /**
     * 正在打的词从 [before] 变成了 [now]（后面接了一个字母）；[letter] 是按的键（小写），实体键盘、没有落点时给 null。
     * [costsFor] 测试里换掉，平时从 [LiveTouch] 弹出这个字母的落点。
     */
    fun typed(before: String, now: String, letter: Char?,
              costsFor: (Char) -> Map<Char, Float>? = LiveTouch::directCostsFor) {
        val old = trail
        val same = old.word.startsWith(before, ignoreCase = true)
        val kept = ArrayList<Map<Char, Float>?>(now.length)
        for (i in before.indices) kept += if (same) old.costs.getOrNull(i) else null
        val appended = now.length == before.length + 1 && now.startsWith(before, ignoreCase = true)
        if (appended) kept += letter?.let(costsFor)
        else {
            kept.clear()
            repeat(now.length) { kept += null }
        }
        trail = Trail(now, kept)
    }

    fun clear() {
        trail = Trail("", emptyList())
    }

    /**
     * [word]（正在打的词，大小写不论；删过字时是记下的词的开头）每个字母的落点代价，对不上的位置为 null；
     * 对不上、或一个落点都没有时整个为 null。
     */
    fun forWord(word: String): List<Map<Char, Float>?>? {
        val now = trail
        if (word.isEmpty() || !now.word.startsWith(word, ignoreCase = true)) return null
        return now.costs.take(word.length).takeIf { list -> list.any { it != null } }
    }
}
