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
        var enabledState: Boolean = true
        val loggedEvents = mutableListOf<Pair<String, Map<String, String>>>()

        override fun setCollectionEnabled(enabled: Boolean) {
            enabledState = enabled
        }

        override fun logEvent(name: String, params: Map<String, String>) {
            loggedEvents += name to params
        }
    }

    @Test
    fun `emite exactamente los 7 eventos anonimos permitidos con parametros cerrados`() {
        val backend = FakeAnalyticsBackend()
        val tracker = AnalyticsTracker(backend)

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
                "google_oauth_completed" to emptyMap(),
                "sheets_linked_success" to mapOf("method" to "create"),
                "sheets_linked_success" to mapOf("method" to "link"),
                "csv_guide_opened" to emptyMap(),
                "notifications_optin_enabled" to emptyMap()
            ),
            backend.loggedEvents
        )
    }

    @Test
    fun `respeta opt-out y no emite ningun evento cuando esta desactivado`() {
        val backend = FakeAnalyticsBackend()
        val tracker = AnalyticsTracker(backend)

        tracker.setCollectionEnabled(false)
        assertFalse(tracker.isCollectionEnabled)
        assertFalse(backend.enabledState)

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
}
