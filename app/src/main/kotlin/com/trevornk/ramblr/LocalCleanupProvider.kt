package com.trevornk.ramblr

import android.content.Context

/** Shared prompt rules. J-Talk has no on-device cleanup engine. */
object LocalCleanupProvider {
    /** Rendered [PostProcessor.SIMPLE_PROMPT] with its vocabulary placeholder stripped cleanly. */
    val RENDERED_SIMPLE_PROMPT: String =
        PostProcessor.interpolateVocabulary(PostProcessor.SIMPLE_PROMPT, emptyList())

    /** Keep saved local entries for TinyASR speech recognition only. */
    fun cleanupChain(context: Context): ProviderChain =
        ProviderChain(ProviderChainStore.load(context).entries.filterNot { it.kind == ProviderKind.LOCAL })

    @Suppress("UNUSED_PARAMETER")
    fun selectedModel(ctx: Context): Model? = null

    fun selectedSystemPrompt(ctx: Context): String = selectedModel(ctx)?.let(::systemPromptFor) ?: RENDERED_SIMPLE_PROMPT

    /**
     * The model's own [Model.localSystemPrompt] when it declares one (a fine-tuned model like
     * `mumble-cleanup-2stage` that requires its exact training prompt), otherwise the
     * general-purpose [PostProcessor.SIMPLE_PROMPT].
     *
     * **The personal-vocabulary clause is deliberately NOT interpolated here (#182).** It is
     * still sent to cloud cleanup, where it works; on-device it made cleanup dramatically worse.
     * Measured on 10 real transcripts with the shipping validator, LFM2.5's valid-output rate
     * fell monotonically with the number of configured terms:
     *
     *   0 terms -> 8/10      5 terms -> 4/10      22 terms -> 2/10
     *
     * The failure is that a 350M model cannot reliably tell a 300-character list of proper nouns
     * in its instructions from content it is supposed to emit, so it returns the term list itself
     * as the "cleaned" transcript -- names and email addresses where the user's words should be.
     * Rewording did not fix it: a terser clause scored 4/10, moving it after the output
     * instruction 6/10, and moving it into the user message 3/10, all below the 8/10 baseline of
     * simply not sending it.
     *
     * Note this is not a regression for the other catalog entry: `mumble-cleanup-2stage` declares
     * its own [Model.localSystemPrompt], which carries no [PostProcessor.VOCABULARY_PLACEHOLDER],
     * so interpolation was always a no-op for it. Vocabulary support for local cleanup is instead
     * delivered by [VocabularyPostCorrector] (#182 option 2): a deterministic fuzzy-match
     * correction pass applied to the model's ACCEPTED output in the executor's LOCAL_LLM branch.
     * Being output-side and model-agnostic, it works identically for both catalog entries and
     * leaves the tuned model's training prompt intact.
     *
     * The placeholder must still be *removed* rather than left in the string. Shipping a literal
     * `{{vocabulary}}` to the model was the original on-device bug: LFM2.5 echoed it back as the
     * entire cleaned transcript. Interpolating an empty term list renders the surrounding
     * sentence cleanly (see [PostProcessor.vocabularyClause]).
     */
    fun systemPromptFor(model: Model): String =
        model.localSystemPrompt ?: RENDERED_SIMPLE_PROMPT

    /**
     * True when [localPrompt] is the generic [PostProcessor.SIMPLE_PROMPT] contract (exact match
     * to [RENDERED_SIMPLE_PROMPT], or the unrendered [PostProcessor.SIMPLE_PROMPT] default),
     * rather than a fine-tuned model's required training prompt.
     */
    fun isGenericSimplePrompt(localPrompt: String): Boolean =
        localPrompt == RENDERED_SIMPLE_PROMPT || localPrompt == PostProcessor.SIMPLE_PROMPT

    /**
     * Returns the actual [CleanupProcessingProfile] a LOCAL_LLM step using [localPrompt] can
     * execute for [styleIntent], or null if this local route is incompatible with [styleIntent].
     *
     * - `null` (legacy callers/tests): eligible, reporting the actual local profile.
     * - [CleanupStyleIntent.NATURAL]: eligible on both generic SIMPLE and tuned local models,
     *   explicitly reporting [CleanupProcessingProfile.LOCAL_GENERIC_SIMPLE] or
     *   [CleanupProcessingProfile.LOCAL_TUNED_NATURAL] (never the cloud Natural template).
     * - [CleanupStyleIntent.CASUAL]: eligible only on generic SIMPLE.
     * - Structured, styled, translation, and verbatim intents:
     *   incompatible.
     */
    fun processingProfileFor(
        styleIntent: CleanupStyleIntent?,
        localPrompt: String,
    ): CleanupProcessingProfile? {
        val genericSimple = isGenericSimplePrompt(localPrompt)
        val localProfile = if (genericSimple) {
            CleanupProcessingProfile.LOCAL_GENERIC_SIMPLE
        } else {
            CleanupProcessingProfile.LOCAL_TUNED_NATURAL
        }
        return when (styleIntent) {
            null, CleanupStyleIntent.NATURAL -> localProfile
            CleanupStyleIntent.CASUAL -> if (genericSimple) CleanupProcessingProfile.LOCAL_GENERIC_SIMPLE else null
            CleanupStyleIntent.STYLED,
            CleanupStyleIntent.STRUCTURED,
            CleanupStyleIntent.TRANSLATION,
            CleanupStyleIntent.VERBATIM,
            -> null
        }
    }

    fun supportsStyleIntent(styleIntent: CleanupStyleIntent?, localPrompt: String): Boolean =
        processingProfileFor(styleIntent, localPrompt) != null

    // A `run(text, prompt, modelPath, engine)` helper used to live here, kdoc-claiming the
    // Settings "Test" button drove local steps through it -- it never had a production caller
    // (Test goes through PostProcessor.processProviderChain like everything else), and its trim was
    // the only trimming local path while the executor injected untrimmed output. Deleted in #84;
    // the executor's LOCAL_LLM branch now trims, matching the cloud parsers.
}
