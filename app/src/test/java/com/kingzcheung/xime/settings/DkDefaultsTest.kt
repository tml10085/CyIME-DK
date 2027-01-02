package com.kingzcheung.xime.settings

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.kingzcheung.xime.service.EnglishNextWords
import com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class DkDefaultsTest {
    private val prefs = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("dk_defaults_test", Context.MODE_PRIVATE).also { it.edit().clear().commit() }
    private val fade get() = prefs.getBoolean(KeyboardInputPreferences.SPACE_NAME_FADE_KEY, true)

    @Test
    fun `fresh install keeps the space name and turns the English options on`() {
        DkDefaults.apply(prefs)
        assertFalse(fade)
        assertTrue(prefs.getBoolean(EnglishNextWords.PREF_KEY, false))
        assertTrue(prefs.getBoolean(KeyboardInputPreferences.ENGLISH_CAPITAL_I_KEY, false))
        assertTrue(prefs.getBoolean(KeyboardInputPreferences.ENGLISH_PROPER_CASE_KEY, false))
    }

    @Test
    fun `a fade saved along with other keyboard settings is turned off once`() {
        // KeyboardInputPreferences.save writes every switch, the upstream default (fade on) included.
        prefs.edit().putBoolean(KeyboardInputPreferences.SPACE_NAME_FADE_KEY, true).commit()
        DkDefaults.apply(prefs)
        assertFalse(fade)
    }

    @Test
    fun `turning the fade back on afterwards is kept`() {
        DkDefaults.apply(prefs)
        prefs.edit().putBoolean(KeyboardInputPreferences.SPACE_NAME_FADE_KEY, true).commit()
        DkDefaults.apply(prefs)
        assertTrue(fade)
    }

    @Test
    fun `English options switched off by the user stay off`() {
        prefs.edit().putBoolean(KeyboardInputPreferences.ENGLISH_CAPITAL_I_KEY, false).commit()
        DkDefaults.apply(prefs)
        assertFalse(prefs.getBoolean(KeyboardInputPreferences.ENGLISH_CAPITAL_I_KEY, true))
    }
}
