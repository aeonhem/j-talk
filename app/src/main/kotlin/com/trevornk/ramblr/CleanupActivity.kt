package com.trevornk.ramblr

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.radiobutton.MaterialRadioButton

/**
 * "Cleanup" category screen (#93 restructure, updated #95 Phase 3, #103 Style manager): on/off
 * switch, a link into the Style manager, a choice between raw text and cloud cleanup,
 * preview-before-inject toggle. Cloud provider/credential management now lives entirely on the
 * unified CloudProviderActivity -- this screen just links to it (see [CloudProviderActivity.subtitle])
 * rather than duplicating any key-entry UI.
 *
 * The flat built-in-only prompt-preset radio list (#3, #40) that used to live directly on this
 * screen has been replaced by a single summary row linking to [StyleManagerActivity] (#103): full
 * persona CRUD (create/edit/delete/quick-menu selection) didn't fit as an inline radio list once
 * custom personas joined the five built-ins, so it moved to its own screen. Day-to-day switching
 * between styles now happens via the floating icon's long-press quick menu, not here.
 */
class CleanupActivity : BaseSettingsActivity() {

    private lateinit var postProcessSwitch: MaterialSwitch
    private lateinit var postProcessRowSub: TextView
    private lateinit var cleanupDetailContainer: LinearLayout
    private lateinit var styleSummaryRow: LinearLayout
    private lateinit var styleSummaryRowTitle: TextView
    private lateinit var cleanupLocalRadio: MaterialRadioButton
    private lateinit var cleanupCloudRadio: MaterialRadioButton
    private lateinit var cleanupCloudGroup: View
    private lateinit var cloudLinkRowSub: TextView
    private lateinit var previewBeforeInjectSwitch: MaterialSwitch
    private lateinit var routingSummaryRowSub: TextView
    private lateinit var postProcessRowDetails: TextView
    private lateinit var perAppPersonaSwitch: MaterialSwitch
    private lateinit var rawTextRetrySwitch: MaterialSwitch
    private lateinit var translationLanguagesRowSub: TextView

    private var legacyConsentDialog: android.app.AlertDialog? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = vertical(0, 0)

        val header = TextView(this).apply {
            text = "AI cleanup"
            textSize = 32f
            setPadding(dp(24), dp(64), dp(24), dp(24))
        }
        root.addView(header)

        val isPostProcessing = prefs().getBoolean("use_post_processing", false)
        postProcessSwitch = MaterialSwitch(this).apply {
            isChecked = isPostProcessing
            isClickable = false
        }
        val postProcessRow = settingsRow(
            "Improve my dictation with AI", cleanupSubtitle(), postProcessSwitch, details = cleanupCostNote().orEmpty(),
        ) {
            val newVal = !postProcessSwitch.isChecked
            val useLocal = prefs().getBoolean("use_local", true)
            applyLocalCleanupChange(useLocal, newVal)
        }
        postProcessRowSub = postProcessRow.findViewWithTag("subtitle")
        postProcessRowDetails = postProcessRow.findViewWithTag("details")
        root.addView(postProcessRow)

        // Everything below only matters once cleanup is on -- shown/hidden as one unit in refresh().
        cleanupDetailContainer = vertical(0)

        val styleGroup = nestedGroup()
        styleGroup.content.addView(subsectionHeader("Style", indent = 0))
        styleSummaryRow = settingsRow(
            currentPersonaSummary(),
            "Manage styles, quick-menu selection, and custom prompts",
            indent = 0
        ) { startActivity(Intent(this, StyleManagerActivity::class.java)) }
        styleSummaryRowTitle = styleSummaryRow.findViewWithTag("title")
        styleGroup.content.addView(styleSummaryRow)
        cleanupDetailContainer.addView(styleGroup.outer)

        cleanupDetailContainer.addView(subsectionHeader("How cleanup runs", indent = 0))

        cleanupLocalRadio = MaterialRadioButton(this).apply {
            isClickable = false
            buttonTintList = ColorStateList.valueOf(attrColor(com.google.android.material.R.attr.colorPrimary))
        }
        cleanupDetailContainer.addView(
            settingsRow("Raw text", "Keep the transcript without cloud cleanup", cleanupLocalRadio) {
                onSelectSimpleCleanup(SimpleCleanupChoice.LOCAL)
            }
        )
        cleanupCloudRadio = MaterialRadioButton(this).apply {
            isClickable = false
            buttonTintList = ColorStateList.valueOf(attrColor(com.google.android.material.R.attr.colorPrimary))
        }
        cleanupDetailContainer.addView(
            settingsRow("Cloud", "Configure providers and keys under Cloud providers", cleanupCloudRadio) {
                onSelectSimpleCleanup(SimpleCleanupChoice.CLOUD)
            }
        )

        val cleanupCloudNested = nestedGroup()

        // #95 Phase 3: the contextual OpenAI key row here is replaced by a link into the new
        // unified CloudProviderActivity -- provider/credential management for cleanup no longer
        // lives on this screen at all, it's one shared surface for both features.
        val cloudLinkRow = settingsRow("Cloud provider chain", CloudProviderActivity.subtitle(this), indent = 0) {
            startActivity(Intent(this, CloudProviderActivity::class.java))
        }
        cloudLinkRowSub = cloudLinkRow.findViewWithTag("subtitle")
        cleanupCloudNested.content.addView(cloudLinkRow)

        cleanupCloudGroup = cleanupCloudNested.outer
        cleanupDetailContainer.addView(cleanupCloudGroup)

        previewBeforeInjectSwitch = MaterialSwitch(this).apply {
            isChecked = PreviewBeforeInjectToggle.isEnabled(this@CleanupActivity)
            isClickable = false
        }
        val previewBeforeInjectRow = settingsRow(
            "Preview before inserting",
            "Review the cleaned-up text and tap to insert it, instead of inserting automatically",
            previewBeforeInjectSwitch
        ) {
            val newVal = !previewBeforeInjectSwitch.isChecked
            PreviewBeforeInjectToggle.setEnabled(this, newVal)
            previewBeforeInjectSwitch.isChecked = newVal
        }
        cleanupDetailContainer.addView(previewBeforeInjectRow)
        root.addView(cleanupDetailContainer)

        // Outside cleanupDetailContainer, moved here from Recording and text: both only act once
        // cleanup runs, but stay adjustable while it's off so turning it on keeps your choice.
        val optionsHeading = sectionHeader("Cleanup options").also { root.addView(it) }

        perAppPersonaSwitch = MaterialSwitch(this).apply {
            isChecked = PerAppPersonaToggle.isEnabled(this@CleanupActivity)
            isClickable = false
        }
        root.addView(settingsRow(
            "Remember cleanup style per app",
            "Each app keeps the cleanup style you last picked in it",
            perAppPersonaSwitch,
            details = "Instead of always using your global default style",
        ) {
            val newVal = !perAppPersonaSwitch.isChecked
            PerAppPersonaToggle.setEnabled(this, newVal)
            perAppPersonaSwitch.isChecked = newVal
        })

        rawTextRetrySwitch = MaterialSwitch(this).apply {
            isChecked = RawTextRetryToggle.isEnabled(this@CleanupActivity)
            isClickable = false
        }
        root.addView(settingsRow(
            "Offer raw text after cleanup",
            "After cleanup changes your words, a bubble lets you swap back to exactly what you said",
            rawTextRetrySwitch,
            details = "The \u201cTap to use raw text\u201d bubble stays for a few seconds",
        ) {
            val newVal = !rawTextRetrySwitch.isChecked
            RawTextRetryToggle.setEnabled(this, newVal)
            rawTextRetrySwitch.isChecked = newVal
        })

        // Which languages are offered under "Translate to" on the Ramblr keyboard AND in the floating
        // icon's long-press menu. Here, not under Voice keyboard: it is no longer keyboard-only, and
        // translation runs on the cloud provider configured on this screen. Outside
        // cleanupDetailContainer because translating works with cleanup switched off.
        root.addView(sectionHeader(getString(R.string.translation_section_title)))
        val translationLanguagesRow = settingsRow(
            getString(R.string.keyboard_translation_languages_title),
            KeyboardTranslation.summary(this),
            details = getString(R.string.translation_languages_details),
        ) {
            TranslationLanguagesDialog.show(this) { refresh() }
        }
        translationLanguagesRowSub = translationLanguagesRow.findViewWithTag("subtitle")
        root.addView(translationLanguagesRow)

        // #276: read-only "what will actually happen" line, matching TranscriptionActivity's.
        // Placed outside cleanupDetailContainer so it's visible even while cleanup itself is off
        // (in which case it just reads "Cleanup: Off").
        root.addView(sectionHeader("Effective routing"))
        val routingSummaryRow = settingsRow("Cleanup", "", indent = 0)
        routingSummaryRowSub = routingSummaryRow.findViewWithTag("subtitle")
        root.addView(routingSummaryRow)

        setContentView(ScrollView(this).apply {
            setBackgroundColor(attrColor(android.R.attr.colorBackground))
            addView(root)
            if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_SHOW_PER_APP_STYLES, false)) {
                post { scrollTo(0, optionsHeading.top) }
            }
        })

        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
        maybePromptLegacyCloudCleanupConsent()
    }

    override fun onDestroy() {
        val dialog = legacyConsentDialog
        legacyConsentDialog = null
        dialog?.dismiss()
        super.onDestroy()
    }

    private fun maybePromptLegacyCloudCleanupConsent() {
        if (legacyConsentDialog?.isShowing == true || isFinishing || isDestroyed) return
        if (!needsCloudCleanupConsent() || !KeyboardTranslationReadiness.cloudReady(this)) return
        legacyConsentDialog = showLocalCleanupConsentDialog(
            context = this,
            chain = ProviderChainStore.load(this),
            actionQuestion = "Allow cloud cleanup?",
            positiveLabel = "Allow",
            negativeLabel = "Turn off cloud cleanup",
            onConfirm = {
                legacyConsentDialog = null
                prefs().edit().putBoolean(KEY_LOCAL_CLEANUP_CONSENT, true).apply()
                refresh()
            },
            onDecline = {
                legacyConsentDialog = null
                CloudFeatureToggle.setCleanupEnabled(this, false)
                refresh()
            },
        )
    }

    private fun refresh() {
        val usePostProcessing = prefs().getBoolean("use_post_processing", false)
        postProcessSwitch.isChecked = usePostProcessing
        postProcessRowSub.text = cleanupSubtitle()
        val costNote = cleanupCostNote()
        postProcessRowDetails.text = costNote.orEmpty()
        postProcessRowDetails.visibility = if (costNote == null) View.GONE else View.VISIBLE
        perAppPersonaSwitch.isChecked = PerAppPersonaToggle.isEnabled(this)
        rawTextRetrySwitch.isChecked = RawTextRetryToggle.isEnabled(this)
        previewBeforeInjectSwitch.isChecked = PreviewBeforeInjectToggle.isEnabled(this)
        cleanupDetailContainer.visibility = if (usePostProcessing) View.VISIBLE else View.GONE

        cloudLinkRowSub.text = CloudProviderActivity.subtitle(this)
        styleSummaryRowTitle.text = currentPersonaSummary()

        translationLanguagesRowSub.text = KeyboardTranslation.summary(this)

        refreshWaterfallDependentUi()
    }

    private fun refreshWaterfallDependentUi() {
        val cloud = CloudFeatureToggle.cleanupEnabled(this)
        cleanupLocalRadio.isChecked = !cloud
        cleanupCloudRadio.isChecked = cloud
        cleanupCloudGroup.visibility = if (cloud) View.VISIBLE else View.GONE
        routingSummaryRowSub.text = effectiveCleanupRouting()
    }

    /** "Cleanup: ..." routing summary (#276), delegating to the pure [EffectiveRouting]
     *  formatter so this row can never disagree with what the cleanup executor would actually
     *  do. */
    private fun effectiveCleanupRouting(): String = if (
        postProcessSwitch.isChecked && !CloudFeatureToggle.cleanupEnabled(this)
    ) "Cleanup: Raw text" else "Cleanup: " + EffectiveRouting.cleanup(
        chain = ProviderChainStore.load(this),
        postProcessingEnabled = prefs().getBoolean("use_post_processing", false),
        cloudCleanupEnabled = CloudFeatureToggle.cleanupEnabled(this),
        allowLocalFallback = false,
        isConfigured = { ProviderCredentialStore.isConfiguredOrLegacy(this, it) },
    )

    /** Applies a change to the local/cleanup toggles, inserting the one-time consent dialog from
     *  #23 when the change would first combine local transcription with cleanup. */
    private fun applyLocalCleanupChange(useLocal: Boolean, usePostProcessing: Boolean) {
        val hasConsented = prefs().getBoolean(KEY_LOCAL_CLEANUP_CONSENT, false)
        val cleanupIsLocalOnly = !CloudFeatureToggle.cleanupEnabled(this)
        if (!LocalCleanupConsent.shouldPrompt(useLocal, usePostProcessing, hasConsented, cleanupIsLocalOnly)) {
            prefs().edit()
                .putBoolean("use_local", useLocal)
                .putBoolean("use_post_processing", usePostProcessing)
                .apply()
            refresh()
            return
        }

        val declineCleanup = {
            prefs().edit()
                .putBoolean("use_local", useLocal)
                .putBoolean("use_post_processing", false)
                .apply()
            refresh()
        }

        showLocalCleanupConsentDialog(
            context = this,
            chain = ProviderChainStore.load(this),
            actionQuestion = "Enable cleanup anyway?",
            positiveLabel = "Enable cleanup",
            negativeLabel = "Keep cleanup off",
            onConfirm = {
                prefs().edit()
                    .putBoolean("use_local", useLocal)
                    .putBoolean("use_post_processing", true)
                    .putBoolean(KEY_LOCAL_CLEANUP_CONSENT, true)
                    .apply()
                refresh()
            },
            onDecline = declineCleanup,
        )
    }

    /** Subtitle for the cleanup toggle, naming the actual network destination and the real provider
     *  whose key it uses (#23, #4, #6) -- both derived from the live provider chain's first cloud
     *  entry, not a legacy pref that always read OpenAI even when cleanup routed elsewhere (M9). */
    private fun cleanupSubtitle(): String {
        if (!CloudFeatureToggle.cleanupEnabled(this)) {
            return "Choose cloud cleanup below to improve your transcript. Otherwise, J-Talk keeps the raw text."
        }
        val useLocal = prefs().getBoolean("use_local", true)
        val chain = ProviderChainStore.load(this)
        val hosts = CleanupDestination.consentHostsSummary(chain)
        return if (useLocal) "Sends transcript over the network to $hosts, even though transcription stays on-device."
        else "Sends transcript to $hosts to fix grammar and punctuation."
    }

    /** The billing half of the cleanup disclosure, shown as the row's fine print under
     *  [cleanupSubtitle]; null when cleanup stays on-device or no cloud entry is set up yet. */
    private fun cleanupCostNote(): String? {
        if (!CloudFeatureToggle.cleanupEnabled(this)) return null
        val entry = CleanupDestination.firstCloudEntry(ProviderChainStore.load(this)) ?: return null
        return "Uses your ${CleanupDestination.label(entry.kind)} API key and is billed pay-per-use (typically a fraction of a cent per dictation)."
    }

    // --- Style summary (#103) ---

    /** Title text for the Style summary row: the currently active global persona's name,
     *  resolved through [PersonaRegistry] so a custom or seeded-legacy persona shows its real
     *  name instead of falling back to "Formal". Mirrors [WhisperAccessibilityService]'s own
     *  global-persona resolution so the Settings screen and the long-press quick menu never
     *  disagree about what's currently selected. */
    private fun currentPersonaSummary(): String {
        val prompt = PostProcessor.effectiveSavedPrompt(prefs().getString("post_processing_prompt", null), prefs().getString("cleanup_style", null))
        val persona = PersonaRegistry.currentPersona(this, prefs().getString("cleanup_style", null), prompt)
        return "Style: ${persona.title}"
    }

    internal fun onSelectSimpleCleanup(choice: SimpleCleanupChoice) {
        when (choice) {
            SimpleCleanupChoice.LOCAL -> {
                CloudFeatureToggle.setCleanupEnabled(this, false)
                refresh()
            }
            SimpleCleanupChoice.CLOUD -> {
                if (needsCloudCleanupConsent()) {
                    val decline = {
                        refresh()
                        refreshWaterfallDependentUi()
                    }
                    showLocalCleanupConsentDialog(
                        context = this,
                        chain = ProviderChainStore.load(this),
                        actionQuestion = "Enable cloud cleanup anyway?",
                        positiveLabel = "Enable cloud cleanup",
                        negativeLabel = "Cancel",
                        onConfirm = {
                            prefs().edit().putBoolean(KEY_LOCAL_CLEANUP_CONSENT, true).apply()
                            persistCloudCleanupSelection()
                            refresh()
                            refreshWaterfallDependentUi()
                        },
                        onDecline = decline,
                    )
                    return
                }
                persistCloudCleanupSelection()
                refresh()
            }
        }
        refreshWaterfallDependentUi()
    }

    private fun needsCloudCleanupConsent(): Boolean = LocalCleanupConsent.shouldPrompt(
        useLocal = prefs().getBoolean("use_local", true),
        usePostProcessing = PostProcessingToggle.isEnabled(this),
        hasConsented = prefs().getBoolean(KEY_LOCAL_CLEANUP_CONSENT, false),
        cleanupIsLocalOnly = false,
    )

    private fun persistCloudCleanupSelection() {
        // Seed the default only when the user's chain has no cloud-capable entry.
        val chain = ProviderChainStore.load(this)
        if (chain.capableEntriesFor(needsTranscription = false).none { it.kind != ProviderKind.LOCAL }) {
            ProviderChainStore.save(this, ProviderChain(chain.entries + ProviderChainEntry(ProviderKind.OPENAI, PostProcessor.DEFAULT_MODEL)))
        }
        CloudFeatureToggle.setCleanupEnabled(this, true)
    }

    companion object {
        private const val EXTRA_SHOW_PER_APP_STYLES = "show_per_app_styles"

        internal fun perAppStylesIntent(context: android.content.Context) =
            Intent(context, CleanupActivity::class.java).putExtra(EXTRA_SHOW_PER_APP_STYLES, true)

        private const val KEY_LOCAL_CLEANUP_CONSENT = "local_cleanup_consent_seen"

        fun subtitle(context: android.content.Context): String {
            val prefs = context.getSharedPreferences("ramblr", android.content.Context.MODE_PRIVATE)
            if (!prefs.getBoolean("use_post_processing", false)) return "Off"
            return if (!CloudFeatureToggle.cleanupEnabled(context)) {
                "Raw text"
            } else {
                // Derive the provider + model from the live chain's first cloud entry, not the
                // unwritten legacy "cleanup_model" pref that always read "gpt-4o-mini" (M9).
                "Cloud · ${CleanupDestination.cloudSubtitleDetail(ProviderChainStore.load(context))}"
            }
        }
    }
}
