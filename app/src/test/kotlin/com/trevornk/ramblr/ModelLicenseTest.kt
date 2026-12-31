package com.trevornk.ramblr

import org.junit.Assert.*
import org.junit.Test

/**
 * F-Droid inclusion review (fdroiddata!42401): the catalog's licensing invariants.
 *
 * These are pure catalog/policy assertions with no Android dependency -- the consent *storage*
 * needs a Context and is exercised on-device, but the rules that actually decide whether a
 * download is allowed live in [Model.requiresLicenseConsent] and the catalog data itself, and
 * those are the parts a future edit is most likely to silently break.
 */
class ModelLicenseTest {

    @Test fun `free licenses are marked free and non-free ones are not`() {
        assertTrue(CC_BY_4_0.isFree)
        assertTrue(CC_BY_SA_4_0.isFree)
        assertTrue(APACHE_2_0.isFree)
        // Free of charge for most users, but restricts commercial use above a revenue
        // threshold -- that is a field-of-endeavor restriction, so it is not FLOSS.
        assertFalse(LFM_OPEN_LICENSE_1_0.isFree)
        // Permits redistribution and commercial use, but is not DFSG/FSF/OSI-approved (use
        // restrictions such as litigation termination) -- see NVIDIA_OPEN_MODEL_LICENSE's kdoc.
        assertFalse(NVIDIA_OPEN_MODEL_LICENSE.isFree)
    }

    @Test fun `only non-free models require license consent`() {
        assertTrue(LOCAL_CLEANUP_MODEL.requiresLicenseConsent)
        assertFalse(MUMBLE_CLEANUP_Q4_0_MODEL.requiresLicenseConsent)
        for (m in MODEL_CATALOG + STREAMING_MODEL_CATALOG + VAD_MODEL_CATALOG) {
            assertEquals(
                "${m.name}: consent must be required exactly when the license is non-free",
                !m.license.isFree,
                m.requiresLicenseConsent,
            )
        }
    }

    @Test fun `all bundled ASR choices are free and need no license prompt`() {
        assertTrue(MODEL_CATALOG.isNotEmpty())
        for (model in MODEL_CATALOG + STREAMING_MODEL_CATALOG + VAD_MODEL_CATALOG + LOCAL_CLEANUP_MODEL_CATALOG) {
            assertTrue(model.license.isFree)
            assertFalse(model.requiresLicenseConsent)
        }
    }

    @Test fun `every catalog entry names a license with a terms url`() {
        val all = MODEL_CATALOG + STREAMING_MODEL_CATALOG + LOCAL_CLEANUP_MODEL_CATALOG + VAD_MODEL_CATALOG
        for (m in all) {
            assertTrue("${m.name} has no license name", m.license.name.isNotBlank())
            assertTrue(
                "${m.name}'s license url must be a real link the user can open",
                m.license.url.startsWith("https://"),
            )
        }
    }

    /**
     * The consent copy has to state what the restriction actually is. "Non-free" alone doesn't
     * let a user decide, and an empty/placeholder message would defeat the whole gate.
     */
    @Test fun `consent message names the license and links its terms`() {
        val msg = ModelLicenseConsent.consentMessage(LOCAL_CLEANUP_MODEL)
        assertTrue(msg.contains(LOCAL_CLEANUP_MODEL.name))
        assertTrue(msg.contains(LFM_OPEN_LICENSE_1_0.name))
        assertTrue(msg.contains(LFM_OPEN_LICENSE_1_0.url))
        assertTrue("must say plainly that it isn't FOSS", msg.contains("not free/open-source"))
        assertTrue("must say the app works without it", msg.contains("without it"))
    }

    @Test fun `consent message for the non-free ASR entry states its own terms, not the cleanup model's`() {
        // The copy was hardcoded for LFM back when that was the only non-free model; shown in
        // front of the NVIDIA-OML ASR download it would have claimed a revenue cap that isn't in
        // that license and called a transcription model a cleanup model (#197).
        val unified = MODEL_CATALOG.first().copy(license = NVIDIA_OPEN_MODEL_LICENSE)
        val msg = ModelLicenseConsent.consentMessage(unified)
        assertTrue(msg.contains(unified.name))
        assertTrue(msg.contains(NVIDIA_OPEN_MODEL_LICENSE.name))
        assertTrue(msg.contains(NVIDIA_OPEN_MODEL_LICENSE.url))
        assertTrue("must say plainly that it isn't FOSS", msg.contains("not free/open-source"))
        assertTrue("must say the app works without it", msg.contains("without it"))
        assertFalse("must not misstate LFM's revenue-cap restriction", msg.contains("larger companies"))
        assertFalse("must not call a transcription model a cleanup model", msg.contains("cleanup"))
    }
}
