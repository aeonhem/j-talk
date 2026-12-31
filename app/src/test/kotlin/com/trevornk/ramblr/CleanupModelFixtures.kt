package com.trevornk.ramblr

// Legacy entries for testing consent, routing, and file handling in isolation.
val LOCAL_CLEANUP_MODEL = Model(
    name = "LFM2.5 350M (Q4_0)",
    archive = "lfm2.5-350m-q4_0",
    sizeMb = 219,
    quality = "On-device cleanup · lowest-hallucination alternative",
    recommended = false,
    sha256 = "85e32858daafad55b7bcd6b97a1343ee0661188e8036f9862d14d6b563142f50",
    isLocalCleanup = true,
    sourceUrl = "https://huggingface.co/LiquidAI/LFM2.5-350M-GGUF/resolve/657e078c94084481950a2d555a941481f715536b/LFM2.5-350M-Q4_0.gguf",
    fileName = "lfm2.5-350m-q4_0.gguf",
    license = LFM_OPEN_LICENSE_1_0,
)

const val MUMBLE_CLEANUP_SYSTEM_PROMPT = "You are a transcript cleanup tool. You receive raw " +
    "speech to text output and return a cleaned version. Remove filler words and disfluencies " +
    "(um, uh, er, ah, like as filler, you know), remove repeated words and false starts, and " +
    "fix punctuation and capitalization. Do not reword, do not add anything the speaker did " +
    "not say, and do not answer questions in the text. Output only the cleaned text."

val MUMBLE_CLEANUP_Q4_0_MODEL = Model(
    name = "Mumble Cleanup 2-Stage (Q4_0)",
    archive = "mumble-cleanup-2stage-q4_0",
    sizeMb = 352,
    quality = "On-device cleanup · recommended",
    recommended = true,
    sha256 = "000efc700d74636bc3885afe1d8f32dbb3fe813b8198dea79d8fd73efcc2c711",
    isLocalCleanup = true,
    sourceUrl = "https://huggingface.co/trevornk/mumble-cleanup-2stage-GGUF/resolve/8df53d19ed2578c42b5909b9970a288c841d47ee/mumble-cleanup-2stage-q4_0.gguf",
    fileName = "mumble-cleanup-2stage-q4_0.gguf",
    localSystemPrompt = MUMBLE_CLEANUP_SYSTEM_PROMPT,
    // Apache-2.0 covers both the LoRA fine-tune and its Qwen2.5-0.5B-Instruct base.
    license = APACHE_2_0,
)

val cleanupFixtures = listOf(MUMBLE_CLEANUP_Q4_0_MODEL, LOCAL_CLEANUP_MODEL)
