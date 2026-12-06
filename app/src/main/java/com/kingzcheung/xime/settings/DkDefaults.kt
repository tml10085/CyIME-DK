package com.kingzcheung.xime.settings

import android.content.Context

/**
 * DK 并装包的默认值：英文下一词、拼错纠正、单独的 i 改成 I 在上游默认关，DK 一直是开着的。
 * 没设置过的打开；用户在设置里关过（存了 false）的不动。
 */
internal object DkDefaults {
    private val englishOptions = listOf(
        com.kingzcheung.xime.service.EnglishNextWords.PREF_KEY,
        com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences.ENGLISH_TYPO_CORRECTION_KEY,
        com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences.ENGLISH_CAPITAL_I_KEY,
    )

    fun apply(context: Context) {
        if (!com.kingzcheung.xime.BuildConfig.SIDE_BY_SIDE) return
        val prefs = SettingsPreferences.getPrefsPublic(context)
        val missing = englishOptions.filterNot(prefs::contains)
        if (missing.isEmpty()) return
        prefs.edit().apply { missing.forEach { putBoolean(it, true) } }.apply()
    }
}
