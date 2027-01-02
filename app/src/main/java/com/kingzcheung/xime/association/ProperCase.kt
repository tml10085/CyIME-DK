package com.kingzcheung.xime.association

/**
 * DK 01-02「monday、new year 这种该大写的词都没有适配」：英文、丹麦语里本来就大写的词（Monday、Christmas、YouTube、
 * Danmark、København）和词组（New Year、New York），打完按空格或标点时改成大写，候选栏第一个也给大写的。
 *
 * - 只把小写字母改成大写，不改拼写，不把大写改小：打的词里已经有大写（自己按了 Shift、全大写）就不动。
 * - 词从随包的大词表里取。英文 10 万词表里有常见小写意思的词是小写（mark、bill、smith、china、god），
 *   只有专有名词是大写，所以只认词表里本身大写的；少于 [MIN_LENGTH] 个字母的不认（Joe、Kay、Que、Eco，
 *   名字、缩写、外语词太多）；全大写的（US、IT、SAM）不认。
 * - 丹麦语词表是字幕语料，混着英文词（This、With、School）：英文词表里是小写的词不认，[DANISH_EXTRA] 里的除外。
 * - 词组只认 [PHRASES] 里这些（节日、地名），两三个词，中间一个空格。
 */
internal object ProperCase {
    const val MIN_LENGTH = 4
    /** 改的时候读光标前多少个字：够放下最长的词组。 */
    const val SPAN = 40
    private const val MAX_PHRASE_WORDS = 3

    /**
     * 英文词表里是小写、打的时候几乎总是专有名词的（词表因为 english、danish 有台球旋转、丹麦酥这类小写意思记成了小写）。
     * 有常见小写意思的（china 瓷器、polish 擦亮、turkey 火鸡、jack 千斤顶）不放。
     */
    private val ENGLISH_EXTRA = forms("English Danish French German Dutch Japan Berlin Brazil Wales Welsh John Peter Anna Maria")
    /** 词表里大写、平常却是小写的（grey 是颜色）。 */
    private val ENGLISH_EXCLUDED = setOf("grey")
    /** 丹麦语：英文里是小写词、丹麦语里却是专有名词的（Kina 中国、Island 冰岛、Fyn 菲英岛），和常见丹麦语名字。 */
    private val DANISH_EXTRA = forms(
        "Kina Kinas Island Japan Japans Berlin Fyn Peter John Anna Maria Martin Christian Jens Mads Søren Wales Hamburg")

    /** 要整个词组大写的（new year 单个词都不大写，连起来才是节日）。 */
    private val PHRASES: Map<String, String> = listOf(
        "New Year", "New Year's", "New Year's Eve", "New Year's Day", "Christmas Eve", "Christmas Day", "Boxing Day",
        "Easter Sunday", "Easter Monday", "Black Friday", "Valentine's Day", "Independence Day", "Thanksgiving Day",
        "New York", "New York City", "New Zealand", "New Jersey", "New Mexico", "New Delhi", "New England", "New Orleans",
        "New Hampshire", "Hong Kong", "Los Angeles", "Las Vegas", "San Francisco", "San Diego", "Sri Lanka", "Saudi Arabia",
        "South Africa", "South Korea", "North Korea", "Costa Rica", "Puerto Rico", "United States", "United Kingdom",
        "United Nations", "European Union", "Middle East", "North America", "South America", "Latin America",
        "Great Britain", "Silicon Valley",
    ).associateBy(::key)

    /** 光标前的 [typed] 要换成 [replacement]（词组时 [typed] 是整个词组）。 */
    data class Fix(val typed: String, val replacement: String)

    /** 小写的英文词 [lower] 该写成的样子（monday → Monday）；不用改时为 null。[listed]：词在英文大词表里的写法。 */
    fun english(lower: String, listed: (String) -> String?): String? {
        if (lower.isEmpty() || lower != lower.lowercase()) return null
        ENGLISH_EXTRA[lower]?.let { return it }
        if (lower in ENGLISH_EXCLUDED) return null
        return proper(lower, listed(lower))
    }

    /**
     * 小写的丹麦语词 [lower] 该写成的样子（danmark → Danmark）。[english]：词在英文大词表里的写法；
     * 英文词表还没读进来时为 null，这时只认 [DANISH_EXTRA]（不知道是不是英文词，宁可不改）。
     */
    fun danish(lower: String, listed: (String) -> String?, english: ((String) -> String?)?): String? {
        if (lower.isEmpty() || lower != lower.lowercase()) return null
        DANISH_EXTRA[lower]?.let { return it }
        val form = proper(lower, listed(lower)) ?: return null
        val englishForm = (english ?: return null)(lower)
        return form.takeIf { englishForm != lower }
    }

    /**
     * 打完 [typed]（光标前是 [before]，光标后第一个字是 [after]）时要怎么改；不用改时为 null。
     * 先看光标前几个词连起来是不是 [PHRASES] 里的词组，再看 [typed] 这一个词（[word] 给出它该写成的样子）。
     */
    fun fix(before: String, after: Char?, typed: String, word: (String) -> String?): Fix? {
        if (typed.isEmpty() || !before.endsWith(typed) || after != null && joins(after)) return null
        for (count in MAX_PHRASE_WORDS downTo 2) {
            val span = lastWords(before, count) ?: continue
            if (span.substringAfterLast(' ') != typed) continue
            val form = PHRASES[key(span)] ?: continue
            return raise(span, form).takeIf { it != span }?.let { Fix(span, it) }
        }
        if (!standalone(before, after, typed) || typed.any(Char::isUpperCase)) return null
        // 所有格（monday's → Monday's）：按去掉 's 的词找。
        val possessive = typed.length > 2 && typed[typed.length - 2].let { it == '\'' || it == '’' } && typed.last() == 's'
        val form = word(typed) ?: if (possessive) word(typed.dropLast(2))?.let { it + typed.takeLast(2) } else null
        form ?: return null
        return raise(typed, form).takeIf { it != typed }?.let { Fix(typed, it) }
    }

    /** 光标前正好是一个完整的 [typed]：前后都不挨着字母、数字（不改 xmonday 里的 monday）。 */
    fun standalone(before: String, after: Char?, typed: String): Boolean {
        if (typed.isEmpty() || !before.endsWith(typed) || after != null && joins(after)) return false
        val left = before.getOrNull(before.length - typed.length - 1)
        return left == null || !joins(left)
    }

    private fun proper(lower: String, form: String?): String? {
        if (form == null || lower.length < MIN_LENGTH || form == lower || form.lowercase() != lower) return null
        // 全大写的（USA、NASA、SAM、EVA）不认：和常用词、名字撞得太多。
        return form.takeIf { it.any(Char::isLowerCase) }
    }

    /** 光标前最后 [count] 个词（中间各一个空格）；不够、或前面还挨着字母时为 null。 */
    private fun lastWords(before: String, count: Int): String? {
        var end = before.length
        var start = end
        repeat(count) { index ->
            var position = end
            while (position > 0 && isWordChar(before[position - 1])) position--
            if (position == end) return null
            start = position
            if (index < count - 1) {
                if (position == 0 || before[position - 1] != ' ') return null
                end = position - 1
            }
        }
        return before.substring(start).takeIf { start == 0 || !joins(before[start - 1]) }
    }

    /** 把 [typed] 里 [form] 是大写的那几位改成大写，别的位不动。 */
    private fun raise(typed: String, form: String): String {
        if (typed.length != form.length || key(typed) != key(form)) return typed
        return buildString(typed.length) {
            typed.forEachIndexed { index, char -> append(if (form[index].isUpperCase()) char.uppercaseChar() else char) }
        }
    }

    private fun isWordChar(char: Char) = char.isLetter() || char == '\'' || char == '’'
    private fun joins(char: Char) = isWordChar(char) || char.isDigit()
    private fun key(text: String) = text.lowercase().replace('’', '\'')
    private fun forms(words: String): Map<String, String> = words.split(' ').associateBy { it.lowercase() }
}
