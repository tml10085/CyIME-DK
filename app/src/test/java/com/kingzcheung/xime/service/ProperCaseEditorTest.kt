package com.kingzcheung.xime.service

import android.app.Application
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.test.core.app.ApplicationProvider
import com.kingzcheung.xime.association.ProperCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** DK 01-02：monday、new year 按空格时改成 Monday、New Year；候选第一个是大写的。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProperCaseEditorTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val listed = mapOf("monday" to "Monday", "danmark" to "Danmark")
    private val proper: (String) -> String? = { ProperCase.english(it, listed::get) }

    private fun space(before: String, pending: String = before.substringAfterLast(' '), after: String = "",
                      lookup: ((String) -> String?)? = proper): Pair<String, String> {
        val editor = EditText(app)
        editor.setText(before + after)
        editor.setSelection(before.length)
        val ic = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
        val word = commitDirectEnglishSpace(pending, false, ic, lookup) { ic.commitText(" ", 1) }
        return editor.text.toString() to word
    }

    @Test fun spaceCapitalizesTheWordOrPhraseJustTyped() {
        assertEquals("see you on Monday " to "Monday", space("see you on monday"))
        assertEquals("happy New Year " to "Year", space("happy new year"))
        assertEquals("New York " to "York", space("New york"))
        // Switched off, typed with capitals, inside a longer word, or the caret in the middle of a word: nothing changes.
        assertEquals("monday " to "monday", space("monday", lookup = null))
        assertEquals("MONDAY " to "MONDAY", space("MONDAY"))
        assertEquals("xmonday " to "monday", space("xmonday", "monday"))
        assertEquals("monday s" to "monday", space("monday", after = "s"))
    }

    @Test fun candidateBarPutsTheCapitalizedWordFirstAndPicksIt() {
        val editor = EditText(app)
        editor.setText("on monday")
        editor.setSelection(editor.text.length)
        val ic = requireNotNull(editor.onCreateInputConnection(EditorInfo()))
        assertTrue(ic.hasStandaloneWord("monday"))
        val state = CandidateState(pendingEnglishText = "monday").withEnglishWords(listOf("Monday", "mondays"), false, "Monday")
        assertFalse(state.showsTypedEnglishWord)
        assertEquals("Monday", associationWordAt(state, 0))
        assertEquals("mondays", associationWordAt(state, 1))
        assertTrue(commitAssociationSelection(state, 0, { false }, ic::commitEnglishCompletion))
        assertEquals("on Monday", editor.text.toString())
        // Without a capitalized form the typed word stays first as before.
        val plain = CandidateState(pendingEnglishText = "mon").withEnglishWords(listOf("Monday", "money"), false, null)
        assertTrue(plain.showsTypedEnglishWord)
        assertEquals("mon", associationWordAt(plain, 0))
        assertFalse(ic.hasStandaloneWord("onday"))
    }
}
