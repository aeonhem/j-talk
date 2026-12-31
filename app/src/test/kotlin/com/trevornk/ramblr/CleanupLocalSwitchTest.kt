package com.trevornk.ramblr

import android.app.AlertDialog
import android.app.Application
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.google.android.material.radiobutton.MaterialRadioButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CleanupLocalSwitchTest {

    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val model = MUMBLE_CLEANUP_Q4_0_MODEL

    @Before fun setUp() {
        if (!androidx.work.WorkManager.isInitialized()) {
            androidx.work.WorkManager.initialize(app, androidx.work.Configuration.Builder().build())
        }
        // Start from a Cloud cleanup user with the model not installed.
        CloudFeatureToggle.setCleanupEnabled(app, true)
        ModelDownloader.modelDir(app, model).deleteRecursively()
    }

    private fun launch(): CleanupActivity =
        Robolectric.buildActivity(CleanupActivity::class.java, Intent(app, CleanupActivity::class.java))
            .setup().get()

    @Test fun `local mode keeps speech on device without downloading cleanup weights`() {
        val activity = launch()
        activity.onSelectSimpleCleanup(SimpleCleanupChoice.LOCAL)
        assertFalse(CloudFeatureToggle.cleanupEnabled(app))
        assertTrue(LOCAL_CLEANUP_MODEL_CATALOG.isEmpty())
        assertFalse(ModelDownloader.isInstalled(app, model))
    }

    private fun CleanupActivity.radioFor(label: String): MaterialRadioButton {
        val matches = arrayListOf<View>()
        window.decorView.findViewsWithText(matches, label, View.FIND_VIEWS_WITH_TEXT)
        val title = matches.single { (it as? TextView)?.text == label }
        val row = title.parent.parent as ViewGroup
        return row.getChildAt(1) as MaterialRadioButton
    }

    @Test fun `selecting Cloud from local speech and AI cleanup on declines cleanly without seeding OpenAI`() {
        val prefs = app.getSharedPreferences("ramblr", 0)
        prefs.edit()
            .putBoolean("use_local", true)
            .putBoolean("use_post_processing", true)
            .putBoolean("local_cleanup_consent_seen", false)
            .apply()
        CloudFeatureToggle.setCleanupEnabled(app, false)
        val localOnly = ProviderChain(listOf(ProviderChainEntry(ProviderKind.LOCAL, model.archive)))
        ProviderChainStore.save(app, localOnly)
        val activity = launch()

        activity.onSelectSimpleCleanup(SimpleCleanupChoice.CLOUD)

        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull("consent dialog must be shown", dialog)
        val message = dialog.findViewById<TextView>(android.R.id.message).text.toString()
        assertTrue("must name default OpenAI host: $message", message.contains("api.openai.com"))
        // Not mutated before user answers.
        assertFalse(CloudFeatureToggle.cleanupEnabled(app))
        assertEquals(localOnly, ProviderChainStore.load(app))

        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        ShadowLooper.idleMainLooper()

        assertFalse(CloudFeatureToggle.cleanupEnabled(app))
        assertFalse(prefs.getBoolean("local_cleanup_consent_seen", false))
        assertEquals("must not seed OpenAI on decline", localOnly, ProviderChainStore.load(app))
        assertTrue(activity.radioFor("Raw text").isChecked)
        assertFalse(activity.radioFor("Cloud").isChecked)
    }

    @Test fun `selecting Cloud confirms consent, lists all failover hosts, seeds OpenAI only when missing, and enables cloud`() {
        val prefs = app.getSharedPreferences("ramblr", 0)
        prefs.edit()
            .putBoolean("use_local", true)
            .putBoolean("use_post_processing", true)
            .putBoolean("local_cleanup_consent_seen", false)
            .apply()
        CloudFeatureToggle.setCleanupEnabled(app, false)
        val multiChain = ProviderChain(
            listOf(
                ProviderChainEntry(ProviderKind.GEMINI, "gemini-2.5-flash"),
                ProviderChainEntry(ProviderKind.ANTHROPIC, "claude-haiku-4-5"),
                ProviderChainEntry(ProviderKind.LOCAL, model.archive),
            )
        )
        ProviderChainStore.save(app, multiChain)
        val activity = launch()

        activity.onSelectSimpleCleanup(SimpleCleanupChoice.CLOUD)

        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull("consent dialog must be shown", dialog)
        val message = dialog.findViewById<TextView>(android.R.id.message).text.toString()
        assertTrue(
            "must name all failover hosts: $message",
            message.contains("generativelanguage.googleapis.com, api.anthropic.com"),
        )

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper()

        assertTrue(CloudFeatureToggle.cleanupEnabled(app))
        assertTrue(prefs.getBoolean("local_cleanup_consent_seen", false))
        assertEquals(multiChain, ProviderChainStore.load(app))
        assertTrue(activity.radioFor("Cloud").isChecked)
        assertFalse(activity.radioFor("Raw text").isChecked)
    }

    @Test fun `selecting Cloud when chain is local-only seeds OpenAI only after consent`() {
        val prefs = app.getSharedPreferences("ramblr", 0)
        prefs.edit()
            .putBoolean("use_local", true)
            .putBoolean("use_post_processing", true)
            .putBoolean("local_cleanup_consent_seen", false)
            .apply()
        CloudFeatureToggle.setCleanupEnabled(app, false)
        val localOnly = ProviderChain(listOf(ProviderChainEntry(ProviderKind.LOCAL, model.archive)))
        ProviderChainStore.save(app, localOnly)
        val activity = launch()

        activity.onSelectSimpleCleanup(SimpleCleanupChoice.CLOUD)
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(dialog)
        assertEquals(localOnly, ProviderChainStore.load(app))

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper()

        assertTrue(CloudFeatureToggle.cleanupEnabled(app))
        assertTrue(prefs.getBoolean("local_cleanup_consent_seen", false))
        assertTrue(ProviderChainStore.load(app).entries.any { it.kind == ProviderKind.OPENAI })
    }

    @Test fun `legacy state prompts on open and allow records consent without turning off cloud cleanup`() {
        val openai = ProviderChainEntry(ProviderKind.OPENAI, "gpt-5.4-mini", id = "legacy-o1")
        val anthropic = ProviderChainEntry(ProviderKind.ANTHROPIC, "claude-haiku-4-5", id = "legacy-a1")
        ProviderChainStore.save(app, ProviderChain(listOf(openai, anthropic, ProviderChainEntry(ProviderKind.LOCAL, model.archive))))
        ProviderCredentialStore.set(app, openai, "sk-test")
        CloudFeatureToggle.setCleanupEnabled(app, true)
        val prefs = app.getSharedPreferences("ramblr", 0)
        prefs.edit()
            .putBoolean("use_local", true)
            .putBoolean("use_post_processing", true)
            .putBoolean("local_cleanup_consent_seen", false)
            .apply()

        launch()

        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull("legacy consent dialog must be shown on open", dialog)
        val message = dialog.findViewById<TextView>(android.R.id.message).text.toString()
        assertTrue("must name all cloud hosts: $message", message.contains("api.openai.com, api.anthropic.com"))

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        ShadowLooper.idleMainLooper()

        assertTrue(prefs.getBoolean("local_cleanup_consent_seen", false))
        assertTrue(CloudFeatureToggle.cleanupEnabled(app))
        assertTrue(prefs.getBoolean("use_post_processing", false))
    }

    @Test fun `legacy state decline turns off cloud cleanup, keeps local and AI cleanup on, and does not nag again`() {
        val openai = ProviderChainEntry(ProviderKind.OPENAI, "gpt-5.4-mini", id = "legacy-o2")
        val localEntry = ProviderChainEntry(ProviderKind.LOCAL, model.archive)
        ProviderChainStore.save(app, ProviderChain(listOf(openai, localEntry)))
        ProviderCredentialStore.set(app, openai, "sk-test")
        CloudFeatureToggle.setCleanupEnabled(app, true)
        val prefs = app.getSharedPreferences("ramblr", 0)
        prefs.edit()
            .putBoolean("use_local", true)
            .putBoolean("use_post_processing", true)
            .putBoolean("local_cleanup_consent_seen", false)
            .apply()

        launch()

        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(dialog)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        ShadowLooper.idleMainLooper()

        assertFalse(CloudFeatureToggle.cleanupEnabled(app))
        assertTrue("AI cleanup switch stays on", prefs.getBoolean("use_post_processing", false))
        assertFalse(prefs.getBoolean("local_cleanup_consent_seen", false))
        assertTrue("LOCAL entry stays in chain", ProviderChainStore.load(app).entries.contains(localEntry))

        ShadowAlertDialog.reset()
        launch()
        assertEquals(null, ShadowAlertDialog.getLatestAlertDialog())
    }

    @Test fun `legacy state cancel turns off cloud cleanup and does not show dialog twice at once`() {
        val openai = ProviderChainEntry(ProviderKind.OPENAI, "gpt-5.4-mini", id = "legacy-o3")
        ProviderChainStore.save(app, ProviderChain(listOf(openai, ProviderChainEntry(ProviderKind.LOCAL, model.archive))))
        ProviderCredentialStore.set(app, openai, "sk-test")
        CloudFeatureToggle.setCleanupEnabled(app, true)
        val prefs = app.getSharedPreferences("ramblr", 0)
        prefs.edit()
            .putBoolean("use_local", true)
            .putBoolean("use_post_processing", true)
            .putBoolean("local_cleanup_consent_seen", false)
            .apply()

        val controller = Robolectric.buildActivity(CleanupActivity::class.java, Intent(app, CleanupActivity::class.java))
            .setup()
        val first = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(first)
        assertTrue(first.isShowing)

        // Triggering onResume again while showing must not replace/duplicate the dialog.
        controller.pause().resume()
        assertEquals(first, ShadowAlertDialog.getLatestAlertDialog())
        assertEquals(1, ShadowAlertDialog.getShownDialogs().count { it.isShowing })

        first.cancel()
        ShadowLooper.idleMainLooper()

        assertFalse(CloudFeatureToggle.cleanupEnabled(app))
        assertTrue(prefs.getBoolean("use_post_processing", false))
        assertFalse(prefs.getBoolean("local_cleanup_consent_seen", false))
    }

    @Test fun `legacy state without a configured cloud cleanup key does not prompt on open`() {
        val openai = ProviderChainEntry(ProviderKind.OPENAI, "gpt-5.4-mini", id = "legacy-nokey")
        ProviderChainStore.save(app, ProviderChain(listOf(openai)))
        CloudFeatureToggle.setCleanupEnabled(app, true)
        app.getSharedPreferences("ramblr", 0).edit()
            .putBoolean("use_local", true)
            .putBoolean("use_post_processing", true)
            .putBoolean("local_cleanup_consent_seen", false)
            .apply()

        ShadowAlertDialog.reset()
        launch()

        assertEquals(null, ShadowAlertDialog.getLatestAlertDialog())
    }
}
