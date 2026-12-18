package app.own.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class EssentialDefaultsTest {
    private val morning = setOf(PHONE, "sms", "camera", "com.globe.gcash.android")
    private val session = morning + "com.strava"

    @Test
    fun `fresh lists use separate mode defaults`() {
        val initialized = initializeMissingAppSelections(OwnSettings(), morning, session)
        assertEquals(morning, initialized.morningApps)
        assertEquals(session, initialized.sessionApps)
    }

    @Test
    fun `upgrade keeps existing choices including intentionally empty selection`() {
        val existing = OwnSettings(onboarded = true, morningApps = emptySet(), sessionApps = setOf(PHONE, "my.bank"))
        assertEquals(existing, initializeMissingAppSelections(existing, morning, session))
    }

    @Test
    fun `only the never configured list is initialized and repeat does not add removed apps`() {
        val existing = OwnSettings(onboarded = true, morningApps = setOf(PHONE), sessionApps = null)
        val initialized = initializeMissingAppSelections(existing, morning, session)
        assertEquals(setOf(PHONE), initialized.morningApps)
        assertEquals(session, initialized.sessionApps)
        assertEquals(initialized, initializeMissingAppSelections(initialized, morning + "new", session + "new"))
    }

    @Test
    fun `defaults include only supported installed apps with separate focus selection`() {
        val installed = setOf("sms", "music", "camera", "com.globe.gcash.android", "com.strava", "bank.app")
        val basic = recommendedAppKeys(installed, "sms", "music", "camera", "dialer", false)
        assertEquals(setOf(PHONE, "sms", "music", "camera", "com.globe.gcash.android"), basic)
        assertFalse("bank.app" in basic)
        assertEquals(basic + "com.strava", recommendedAppKeys(installed, "sms", "music", "camera", "dialer", true))
    }

    @Test
    fun `unavailable and dialer packages are not inserted as separate apps`() {
        assertEquals(setOf(PHONE), recommendedAppKeys(setOf("dialer"), "dialer", "music", "camera", "dialer", false))
    }
}
