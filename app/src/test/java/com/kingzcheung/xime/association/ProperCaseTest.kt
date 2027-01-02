package com.kingzcheung.xime.association

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class ProperCaseTest {
    private fun asset(name: String) = listOf(File("src/main/assets/$name"), File("app/src/main/assets/$name")).first { it.isFile }
    private val englishList by lazy { WordLexicon(asset("cyime-words-en-v1.txt").readLines().map(String::trim).filter(String::isNotEmpty)) }
    private val danishList by lazy { WordLexicon(asset("cyime-words-da-v1.txt").readLines().map(String::trim).filter(String::isNotEmpty)) }
    private fun english(word: String) = ProperCase.english(word, englishList::form)
    private fun danish(word: String) = ProperCase.danish(word, danishList::form, englishList::form)
    private val listed = mapOf("monday" to "Monday", "youtube" to "YouTube", "usa" to "USA", "joe" to "Joe", "grey" to "Grey",
        "mark" to "mark")
    private fun fix(before: String, typed: String = before.substringAfterLast(' '), after: Char? = null) =
        ProperCase.fix(before, after, typed) { ProperCase.english(it, listed::get) }

    @Test fun onlyWordsTheListItselfCapitalizes() {
        assertEquals("Monday", ProperCase.english("monday", listed::get))
        assertEquals("YouTube", ProperCase.english("youtube", listed::get))
        // All capitals, short names, words with a common lowercase sense and words already typed with capitals stay.
        for (word in listOf("usa", "joe", "grey", "mark", "Monday", "tuesday")) assertNull(word, ProperCase.english(word, listed::get))
        assertEquals("English", ProperCase.english("english", listed::get))
    }

    @Test fun realEnglishList() {
        val expected = mapOf("monday" to "Monday", "friday" to "Friday", "january" to "January", "december" to "December",
            "christmas" to "Christmas", "easter" to "Easter", "denmark" to "Denmark", "copenhagen" to "Copenhagen",
            "london" to "London", "america" to "America", "american" to "American", "chinese" to "Chinese",
            "english" to "English", "danish" to "Danish", "youtube" to "YouTube", "iphone" to "iPhone", "james" to "James")
        for ((typed, form) in expected) assertEquals(typed, form, english(typed))
        // may, march, august, china, turkey, polish, mark, bill, will, god, smith: common lowercase words.
        for (typed in listOf("may", "march", "august", "china", "turkey", "polish", "mark", "bill", "will", "god", "smith",
                "grey", "the", "us", "it", "sam", "ok", "tv", "eco", "new", "year", "york", "hello")) assertNull(typed, english(typed))
    }

    @Test fun realDanishListLeavesEnglishWordsAndDanishCommonWordsAlone() {
        val expected = mapOf("danmark" to "Danmark", "københavn" to "København", "aarhus" to "Aarhus", "odense" to "Odense",
            "jylland" to "Jylland", "europa" to "Europa", "tyskland" to "Tyskland", "sverige" to "Sverige", "kina" to "Kina",
            "island" to "Island", "fyn" to "Fyn", "london" to "London", "peter" to "Peter", "jens" to "Jens")
        for ((typed, form) in expected) assertEquals(typed, form, danish(typed))
        // Days, months, holidays and languages are lowercase in Danish; this, with, school slipped in from English subtitles.
        for (typed in listOf("mandag", "januar", "jul", "påske", "nytår", "dansk", "engelsk", "gud", "hans", "per",
                "this", "with", "school", "street", "down", "them", "said")) assertNull(typed, danish(typed))
        assertNull("no English list yet", ProperCase.danish("danmark", danishList::form, null))
    }

    @Test fun fixesTheWordJustTyped() {
        assertEquals(ProperCase.Fix("monday", "Monday"), fix("see you on monday"))
        assertEquals(ProperCase.Fix("monday", "Monday"), fix("monday"))
        assertEquals(ProperCase.Fix("monday's", "Monday's"), fix("monday's"))
        assertEquals(ProperCase.Fix("monday", "Monday"), fix("(monday", "monday"))
        assertNull(fix("Monday"))
        assertNull(fix("MONDAY"))
        assertNull(fix("xmonday", "monday"))
        assertNull(fix("7monday", "monday"))
        assertNull(fix("monday", after = 's'))
        assertNull(fix("on mark"))
    }

    @Test fun fixesWholePhrases() {
        assertEquals(ProperCase.Fix("new year", "New Year"), fix("happy new year"))
        assertEquals(ProperCase.Fix("New year", "New Year"), fix("New year"))
        assertEquals(ProperCase.Fix("new year's", "New Year's"), fix("on new year's"))
        assertEquals(ProperCase.Fix("New Year's eve", "New Year's Eve"), fix("on New Year's eve"))
        assertEquals(ProperCase.Fix("new year’s eve", "New Year’s Eve"), fix("new year’s eve"))
        assertEquals(ProperCase.Fix("new york city", "New York City"), fix("in new york city"))
        assertEquals(ProperCase.Fix("hong kong", "Hong Kong"), fix("hong kong"))
        assertNull(fix("New Year"))
        assertNull(fix("NEW YEAR"))
        assertNull(fix("renew year", "year"))
        assertNull(fix("new  year"))
        assertNull(fix("new year", "ear"))
    }
}
