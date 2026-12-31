package com.trevornk.ramblr

/** Legacy limits for the pure cleanup chunking and response budget calculations. */
object LlamaCppInference {
    const val DEFAULT_CONTEXT_SIZE = 2048L
    const val MAX_RESPONSE_TOKENS = 512
}
