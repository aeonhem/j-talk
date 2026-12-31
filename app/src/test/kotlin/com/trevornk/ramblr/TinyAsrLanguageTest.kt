package com.trevornk.ramblr

import org.junit.Assert.*
import org.junit.Test

class TinyAsrLanguageTest {

    @Test fun `select one language supported by the active pack`() {
        val western = listOf("en", "es", "it", "pt")
        val eastern = listOf("en", "ru", "uk")
        for (pack in listOf(western, eastern)) {
            for (language in pack) {
                assertEquals(language, resolveTinyAsrLanguage(language, pack))
                assertEquals(language, resolveTinyAsrLanguage(language.uppercase(), pack))
            }
            for (invalid in listOf(null, "", " ", "auto", "fr", "es,ru")) {
                assertEquals("en", resolveTinyAsrLanguage(invalid, pack))
            }
        }
        assertEquals("en", resolveTinyAsrLanguage(null, emptyList()))
        assertEquals("es", resolveTinyAsrLanguage(" ES ", western))
        assertEquals("en", resolveTinyAsrLanguage("ru", western))
        assertEquals("en", resolveTinyAsrLanguage("it", eastern))
    }
}
