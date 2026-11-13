package com.kingzcheung.xime.service

import android.content.Context
import com.kingzcheung.xime.association.WordBigramPredictor
import com.kingzcheung.xime.settings.InputLanguage
import com.kingzcheung.xime.settings.LetterLanguage

/**
 * 字母直接上屏的下一词（DK 11-13 起有英文、丹麦语两种；12-31 并入原版英文下一词的入口，出不出、什么时候清掉全照原版规矩，
 * 见 ImeKeyRouter.requestEnglishNextWords）。
 * - 英文：你自己打过的搭配、常用口语搭配（I → am）在前，接着原版双词表 [EnglishNextWords]，查不到时补常用词。
 * - 丹麦语：内置双词表 danish_bigrams.txt 加你打过的搭配（[WordBigramPredictor]）。
 * 打完一个词出下一词时，把「前一个词 → 这个词」记下来（无痕不记），下次排前面。
 */
internal object LetterNextWords {
    /** 丹麦语键盘直接上屏（不是中文键盘切的英文）。 */
    fun danish(isAsciiMode: Boolean, language: InputLanguage): Boolean = !isAsciiMode && language == InputLanguage.DANISH

    /** 能查下一词的写法；不是这种语言的字母词时为 null。 */
    fun key(word: String, danish: Boolean): String? =
        if (!danish) EnglishNextWords.key(word)
        else WordBigramPredictor.normalizeDanishKey(word.trim().substringAfterLast(' '))
            .takeIf { it.isNotEmpty() && it.all { char -> char.isLetter() } }

    /** 须在后台线程调用（第一次要读词表）。 */
    suspend fun predict(context: Context, word: String, danish: Boolean): List<String> {
        if (danish) return WordBigramPredictor.predictNextWords(context, word, isAsciiMode = false,
            letterLanguage = LetterLanguage.DANISH, limit = EnglishNextWords.LIMIT)
        val fromTable = EnglishNextWords.predict(context, word)
        val fallback = if (fromTable.isEmpty() && (EnglishNextWords.key(word)?.length ?: 0) < 2) emptyList()
            else WordBigramPredictor.englishFallbackWords
        return merge(word, WordBigramPredictor.englishPersonal(context, word) + fromTable + fallback)
    }

    internal fun merge(word: String, words: List<String>): List<String> =
        words.map { if (it == "i") "I" else it }.distinctBy { it.lowercase() }
            .filter { !it.equals(word.trim(), ignoreCase = true) }.take(EnglishNextWords.LIMIT)

    /**
     * 光标前是「前一个词 + 空格 + [word] + 空格」时记下这一对；中间隔着句号、换行、符号时不记（当句首）。
     * [textBeforeCursor] 是光标前的原文，末尾是打完 [word] 后的那个空格。
     */
    fun record(context: Context, textBeforeCursor: String?, word: String, danish: Boolean) {
        if (com.kingzcheung.xime.settings.IncognitoState.active) return
        val previous = previousWord(textBeforeCursor, word) ?: return
        WordBigramPredictor.recordWordPair(previous, word.trim(), isDanish = danish, context = context)
    }

    internal fun previousWord(textBeforeCursor: String?, word: String): String? {
        val text = textBeforeCursor?.removeSuffix(" ") ?: return null
        return EnglishPreviousWord.before(text, word.trim())
    }
}
