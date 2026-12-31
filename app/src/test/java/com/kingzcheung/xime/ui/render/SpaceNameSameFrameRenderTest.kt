package com.kingzcheung.xime.ui.render

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kingzcheung.xime.rime.T9InputController
import com.kingzcheung.xime.settings.KeysConfigHelper
import com.kingzcheung.xime.settings.SettingsPreferences
import com.kingzcheung.xime.ui.keyboard.AppFonts
import com.kingzcheung.xime.ui.keyboard.KeyboardCallbacks
import com.kingzcheung.xime.ui.keyboard.KeyboardInputPreferences
import com.kingzcheung.xime.ui.keyboard.KeyboardLayoutScreen
import com.kingzcheung.xime.ui.keyboard.KeyboardLayoutState
import com.kingzcheung.xime.ui.keyboard.LocalKeyboardInputPreferences
import com.kingzcheung.xime.ui.keyboard.SpaceLanguageFlash
import com.kingzcheung.xime.ui.keyboard.rememberKeyboardInputPreferences
import com.kingzcheung.xime.ui.theme.KeyboardThemes
import com.kingzcheung.xime.ui.theme.XimeTheme
import com.kingzcheung.xime.viewmodel.KeyboardUiState
import com.kingzcheung.xime.viewmodel.KeyboardViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

/**
 * 换语言时空格上的布局名和新键盘同一帧出来（DK 录屏 12-31）。
 *
 * 以前名字要等两个 LaunchedEffect（先记下这次闪示、再把透明度拨到 1）跑完，新键盘画出来以后一两帧才「突然跳出来」。
 * 这里换了名字只走一帧、不让效果跑，空格上就应该已经有名字。
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], application = Application::class, qualifiers = "zh-rCN-sw360dp-w360dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SpaceNameSameFrameRenderTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @Test fun newLanguageNameIsOnTheSpaceBarInTheFirstFrame() {
        val app = rule.activity.application
        KeysConfigHelper.loadConfig(app)
        KeyboardThemes.initFromConfig(app)
        AppFonts.initialize(app)
        SpaceLanguageFlash.resetForTest()
        SettingsPreferences.getPrefsPublic(app).edit()
            .putBoolean(KeyboardInputPreferences.SPACE_NAME_FADE_KEY, true).commit()
        val vm = KeyboardViewModel(app)
        val controller = mock<T9InputController> {
            on { leftPanelState } doReturn T9InputController.LeftPanelState.IDLE
            on { firstOptions } doReturn emptyList()
        }
        val callbacks = KeyboardCallbacks(onKeyPress = { _, _ -> }, onCandidateSelect = {})
        val name = mutableStateOf("中文26键")
        rule.setContent {
            XimeTheme(darkTheme = true, themeId = "lavender_purple") {
                CompositionLocalProvider(LocalKeyboardInputPreferences provides rememberKeyboardInputPreferences(true)) {
                    Box(Modifier.requiredSize(360.dp, 250.dp)) {
                        KeyboardLayoutScreen(KeyboardLayoutState.Chinese,
                            KeyboardUiState(currentSchemaId = "rime_ice", schemaName = name.value,
                                themeId = "lavender_purple", isDarkTheme = true),
                            vm, callbacks, onKeyPress = {},
                            modifier = Modifier.requiredSize(360.dp, 250.dp), t9Controller = controller)
                    }
                }
            }
        }
        fun flashes() = rule.onAllNodesWithTag("space-language-flash", useUnmergedTree = true).fetchSemanticsNodes().size
        rule.waitForIdle()
        assertEquals("第一次显示键盘不闪", 0, flashes())

        rule.mainClock.autoAdvance = false
        rule.runOnIdle { name.value = "英文" }
        // 先让主线程把这次改动交给 Compose（不走时钟，效果不会跑），再只画一帧。
        shadowOf(Looper.getMainLooper()).idle()
        rule.mainClock.advanceTimeByFrame()
        assertEquals("换成英文的第一帧，空格上就应写着「英文」", 1, flashes())
        rule.mainClock.autoAdvance = true
    }
}
