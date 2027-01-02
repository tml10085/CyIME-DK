package com.kingzcheung.xime.service

import android.view.inputmethod.InputConnection

/** Auto-capitalize only an independent pronoun at the current insertion point. */
internal fun InputConnection.hasStandaloneEnglishI(): Boolean {
    val caret = SelectedEnglishCompletion.caret(this) ?: return false
    return try {
        val before = getTextBeforeCursor(2, 0)?.toString() ?: return false
        val following = getTextAfterCursor(1, 0) ?: return false
        val after = following.firstOrNull()
        if (!before.endsWith("i") || before.length == 1 && caret != 1) return false
        val left = before.getOrNull(before.length - 2)
        if (left != null && !left.isWhitespace() && left !in "([{（“「『") return false
        if (after != null && !after.isWhitespace() && after !in ".,!?;:)]}，。！？；：）”」』") return false
        SelectedEnglishCompletion.caret(this) == caret
    } catch (_: RuntimeException) {
        false
    }
}

internal fun InputConnection.capitalizeStandaloneEnglishI(): Boolean =
    hasStandaloneEnglishI() && commitEnglishCompletion("i", "I")

internal fun englishDirectOptionsAllowed(ascii: Boolean, profile: com.kingzcheung.xime.settings.InputProfile,
    secret: Boolean, scoped: Boolean, internal: Boolean): Boolean =
    !secret && !scoped && !internal && (ascii || profile.typesLettersDirectly &&
        profile.language == com.kingzcheung.xime.settings.InputLanguage.ENGLISH)

/**
 * 直接上屏的词打完按空格。[proper]：「该大写的词自动大写」开着时给出词该写成的样子（见 ProperCase），
 * 光标前的词（或 new year 这样的词组）先改成大写再打空格。返回上屏的最后一个词（查下一词用）。
 */
internal fun commitDirectEnglishSpace(pending: String, capitalize: Boolean, connection: InputConnection?,
    proper: ((String) -> String?)? = null, space: () -> Unit): String {
    val upper = pending == "i" && capitalize && connection?.capitalizeStandaloneEnglishI() == true
    val cased = if (upper || proper == null) null else connection?.capitalizeProperWord(pending, proper)
    space()
    return if (upper) "I" else cased ?: pending
}

/** 光标前刚打完的 [typed] 前后都不挨着字母（是一个完整的词），候选栏才把大写的放第一个。 */
internal fun InputConnection.hasStandaloneWord(typed: String): Boolean = try {
    getSelectedText(0).isNullOrEmpty() && com.kingzcheung.xime.association.ProperCase.standalone(
        getTextBeforeCursor(typed.length + 1, 0)?.toString().orEmpty(), getTextAfterCursor(1, 0)?.firstOrNull(), typed)
} catch (_: RuntimeException) {
    false
}

/**
 * 把光标前刚打完的 [typed]（或以它结尾的词组）改成该大写的样子（monday → Monday、new year → New Year），
 * 见 ProperCase.fix。改了时返回改好的最后一个词；不用改、或输入框不让改时为 null，什么都不动。
 */
internal fun InputConnection.capitalizeProperWord(typed: String, proper: (String) -> String?): String? = try {
    if (!getSelectedText(0).isNullOrEmpty()) null else {
        val before = getTextBeforeCursor(com.kingzcheung.xime.association.ProperCase.SPAN, 0)?.toString()
        val fix = before?.let {
            com.kingzcheung.xime.association.ProperCase.fix(it, getTextAfterCursor(1, 0)?.firstOrNull(), typed, proper)
        }
        fix?.takeIf { commitVerifiedCandidate(it.typed, it.replacement) }?.replacement?.substringAfterLast(' ')
    }
} catch (_: RuntimeException) {
    null // The host may close the connection when its comment editor loses focus.
}

/**
 * 候选栏：单独的 i（[capitalI]）或该大写的词（[cased]，如 monday 的 Monday）排第一，不再另给打的小写原词。
 */
internal fun CandidateState.withEnglishWords(words: List<String>, capitalI: Boolean, cased: String? = null): CandidateState {
    val first = when {
        capitalI && pendingEnglishText == "i" && "I" in words -> "I"
        else -> cased?.takeIf { it != pendingEnglishText && it.equals(pendingEnglishText, ignoreCase = true) }
    }
    val ordered = if (first != null) listOf(first) + words.filterNot { it.equals(pendingEnglishText, ignoreCase = true) } else words
    return copy(associationCandidates = ordered, englishFirstCompletionPending = false, englishCasedFirst = first != null)
}
