package com.trevornk.ramblr

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalNumericCleanupDeviceTest {

    private data class Case(val name: String, val raw: String)

    /** The issue's three measured real-world failures first, then one per major category. */
    private val cases = listOf(
        Case("issue_million_dollars", "we raised one point two million dollars last quarter"),
        Case("issue_percent", "we saw like a twenty three percent increase"),
        Case("issue_phone", "call me at five five five one two three four five six seven"),
        Case("currency", "the invoice total is four hundred fifty dollars"),
        Case("time", "the meeting got moved to four thirty pm"),
        Case("ordinal", "she finished in twenty first place"),
        Case("cardinal_compound", "there were three hundred forty two people at the event"),
        Case("date_year", "the contract expires in twenty twenty six"),
        Case("decimal", "the board is two point five inches thick"),
        Case("time_no_context", "The meeting is eight thirty tomorrow."),
        Case("year_no_context", "Twenty twenty six was a good year."),
        Case("digit_list", "One, two, three, four, five, six."),
        Case("hyphenated_time_year", "Let's meet at eight-thirty in twenty twenty-six."),
        Case("plain_prose_control", "let's grab coffee tomorrow and talk about the project"),
    )

    @Test
    fun legacyCleanupCannotGenerateAlteredNumbers() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assertNull(LocalCleanupProvider.selectedModel(ctx))
        for (case in cases) {
            val normalized = SpokenNumberNormalizer.normalize(case.raw)
            val result = RealLocalInferenceEngine.complete(
                LocalCleanupProvider.selectedSystemPrompt(ctx), normalized.text,
                "legacy.gguf", Long.MAX_VALUE,
            ) { false }
            assertTrue(case.name, result is LocalInferenceResult.Failure)
            assertTrue(case.name, NumericPreservationVerifier.verify(normalized, normalized.text) is NumericPreservation.Valid)
        }
    }
}
