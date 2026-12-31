package com.trevornk.ramblr

import org.junit.Assert.*
import org.junit.Test

class TinyAsrJsonParserTest {

    @Test fun `file results preserve Unicode punctuation and join flags`() {
        val json = """[{"text":"Привіт","start":0.52,"end":0.9},{"text":",","join":true},{"text":"світе!"}]"""
        assertEquals("Привіт, світе!", TinyAsrJsonParser.text(json))
    }

    @Test fun `partial combines open and tail while commit and replace remain distinct`() {
        val events = TinyAsrJsonParser.events("""
            [
                {"type":"partial","open":[{"text":"Un"}],"tail":[{"text":"día"}]},
                {"type":"commit","words":[{"text":"Un"},{"text":"día."}]},
                {"type":"eou","at":3.1,"p":0.93},
                {"type":"replace","words":[{"text":"Un"},{"text":"día!"}]}
            ]
        """)
        assertEquals(listOf("partial" to "Un día", "commit" to "Un día.", "replace" to "Un día!"),
            events.map { it.type to it.text })
    }

    @Test fun `missing empty and malformed results contain no speech`() {
        for (json in listOf(null, "", "[]", "{", "null", "{}", "[42]")) {
            assertEquals(json, "", TinyAsrJsonParser.text(json))
            assertTrue(json, TinyAsrJsonParser.events(json).isEmpty())
        }
    }
}
