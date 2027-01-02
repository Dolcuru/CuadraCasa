package cl.cuadracasa.app

import cl.cuadracasa.app.data.analytics.AnalyticsBackend
import cl.cuadracasa.app.data.analytics.AnalyticsEvent
import cl.cuadracasa.app.data.analytics.AnalyticsTracker
import cl.cuadracasa.app.data.analytics.ConnectSheetsSource
import cl.cuadracasa.app.data.analytics.SheetsLinkMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsTrackerTest {

    private class FakeAnalyticsBackend : AnalyticsBackend {
        var enabledState: Boolean = false
        var setEnabledCallCount: Int = 0
        var resetCount: Int = 0
        val loggedEvents = mutableListOf<Pair<String, Map<String, String>>>()

        override fun setCollectionEnabled(enabled: Boolean) {
            setEnabledCallCount += 1
            enabledState = enabled
        }

        override fun logEvent(name: String, params: Map<String, String>) {
            loggedEvents += name to params
        }

        override fun resetAnalyticsData() {
            resetCount += 1
        }
    }

    @Test
    fun `emite exactamente los 7 eventos anonimos permitidos con parametros cerrados`() {
        val backend = FakeAnalyticsBackend()
        val tracker = AnalyticsTracker(backend)
        tracker.setCollectionEnabled(true)

        tracker.logOnboardingCarouselCompleted()
        tracker.logDemoModeStarted()
        tracker.logConnectSheetsClicked(ConnectSheetsSource.DEMO_BANNER)
        tracker.logConnectSheetsClicked(ConnectSheetsSource.LOGIN_SCREEN)
        tracker.logGoogleOauthCompleted()
        tracker.logSheetsLinkedSuccess(SheetsLinkMethod.CREATE)
        tracker.logSheetsLinkedSuccess(SheetsLinkMethod.LINK)
        tracker.logCsvGuideOpened()
        tracker.logNotificationsOptInEnabled()

        assertEquals(7, AnalyticsEvent.entries.size)
        assertEquals(
            listOf(
                "onboarding_carousel_completed" to emptyMap(),
                "demo_mode_started" to emptyMap(),
                "connect_sheets_clicked" to mapOf("source" to "demo_banner"),
                "connect_sheets_clicked" to mapOf("source" to "login_screen"),
                "oauth_sign_in_completed" to emptyMap(),
                "sheets_linked_success" to mapOf("method" to "create"),
                "sheets_linked_success" to mapOf("method" to "link"),
                "csv_guide_opened" to emptyMap(),
                "notifications_optin_enabled" to emptyMap()
            ),
            backend.loggedEvents
        )
    }

    @Test
    fun `respeta opt-in y purga datos locales solo al pasar de activo a desactivado`() {
        val backend = FakeAnalyticsBackend()
        val tracker = AnalyticsTracker(backend)

        assertFalse(tracker.isCollectionEnabled)
        tracker.setCollectionEnabled(false)
        assertEquals(0, backend.setEnabledCallCount)
        assertEquals(0, backend.resetCount)

        tracker.setCollectionEnabled(true)
        assertTrue(tracker.isCollectionEnabled)
        assertTrue(backend.enabledState)
        assertEquals(0, backend.resetCount)

        tracker.setCollectionEnabled(false)
        assertFalse(tracker.isCollectionEnabled)
        assertFalse(backend.enabledState)
        assertEquals(1, backend.resetCount)

        tracker.logOnboardingCarouselCompleted()
        tracker.logDemoModeStarted()
        tracker.logConnectSheetsClicked(ConnectSheetsSource.DEMO_BANNER)
        tracker.logGoogleOauthCompleted()
        tracker.logSheetsLinkedSuccess(SheetsLinkMethod.CREATE)
        tracker.logCsvGuideOpened()
        tracker.logNotificationsOptInEnabled()

        assertTrue(backend.loggedEvents.isEmpty())

        tracker.setCollectionEnabled(true)
        assertTrue(tracker.isCollectionEnabled)
        assertTrue(backend.enabledState)

        tracker.logCsvGuideOpened()
        assertEquals(listOf("csv_guide_opened" to emptyMap<String, String>()), backend.loggedEvents)
    }

    @Test
    fun `inicia fail-closed por defecto hasta habilitarse explicitamente`() {
        val backend = FakeAnalyticsBackend()
        val tracker = AnalyticsTracker(backend = backend)

        assertFalse(tracker.isCollectionEnabled)
        tracker.logDemoModeStarted()
        assertTrue(backend.loggedEvents.isEmpty())
        assertEquals(0, backend.resetCount)

        tracker.setCollectionEnabled(true)
        assertTrue(tracker.isCollectionEnabled)
        assertTrue(backend.enabledState)
        tracker.logDemoModeStarted()
        assertEquals(
            listOf("demo_mode_started" to emptyMap<String, String>()),
            backend.loggedEvents
        )
    }

    @Test
    fun `ningun evento usa prefijos reservados de Firebase ni excede 40 caracteres`() {
        val reservedPrefixes = listOf("firebase_", "google_", "ga_")
        val validPattern = Regex("^[a-zA-Z][a-zA-Z0-9_]{0,39}$")

        AnalyticsEvent.entries.forEach { event ->
            val name = event.eventName
            assertTrue("Formato inválido en evento: $name", validPattern.matches(name))
            assertTrue(
                "Prefijo reservado por Firebase en evento: $name",
                reservedPrefixes.none { prefix -> name.startsWith(prefix, ignoreCase = true) }
            )
        }
    }
}
