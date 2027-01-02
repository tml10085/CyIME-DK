package com.kingzcheung.xime.settings

import android.content.Context
import android.content.SharedPreferences

/**
 * DK 并装包的默认值：英文下一词、拼错纠正、单独的 i 改成 I 在上游默认关，DK 一直是开着的；
 * 该大写的词自动大写（DK 01-02 加的）同样默认开。
 * 没设置过的打开；用户在设置里关过（存了 false）的不动。
 *
 * 空格上的布局名：DK 1.16.9 一直显示，上游 1.16.14 加了「换布局后淡出」并默认开（DK 12-31：「以前的 dk 版本不是这样的」）。
 * 键盘设置一保存就把所有开关整份写进去（KeyboardInputPreferences.save），所以只补没存过的不够：
 * 装上这一版后头一次启动关掉一次，记一个标记，之后用户在设置里再打开就不动了。
 */
internal object DkDefaults {
    private val englishOptions = listOf(
        com.kingzcheung.xime.service.EnglishNextWords.PREF_KEY,
        com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences.ENGLISH_TYPO_CORRECTION_KEY,
        com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences.ENGLISH_CAPITAL_I_KEY,
        com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences.ENGLISH_PROPER_CASE_KEY,
    )

    internal const val SPACE_NAME_KEPT_MARK = "dk_space_name_kept_v1"

    fun apply(context: Context) {
        if (com.kingzcheung.xime.BuildConfig.SIDE_BY_SIDE) apply(SettingsPreferences.getPrefsPublic(context))
    }

    /** 不看是不是 DK 包，测试直接调。 */
    internal fun apply(prefs: SharedPreferences) {
        val missing = englishOptions.filterNot(prefs::contains)
        val keepSpaceName = !prefs.getBoolean(SPACE_NAME_KEPT_MARK, false)
        if (missing.isEmpty() && !keepSpaceName) return
        prefs.edit().apply {
            missing.forEach { putBoolean(it, true) }
            if (keepSpaceName) {
                putBoolean(com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences.SPACE_NAME_FADE_KEY, false)
                putBoolean(SPACE_NAME_KEPT_MARK, true)
            }
        }.apply()
    }
}
