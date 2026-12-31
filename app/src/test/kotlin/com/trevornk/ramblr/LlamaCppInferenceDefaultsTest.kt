package com.trevornk.ramblr

import org.junit.Assert.assertEquals
import org.junit.Test

class LlamaCppInferenceDefaultsTest {
    @Test fun `legacy chunking retains its context budget`() {
        assertEquals(2048L, LlamaCppInference.DEFAULT_CONTEXT_SIZE)
    }
}
