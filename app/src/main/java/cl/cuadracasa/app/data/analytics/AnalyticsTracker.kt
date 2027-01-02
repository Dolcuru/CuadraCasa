package cl.cuadracasa.app.data.analytics

import android.content.Context
import android.os.Bundle
import com.google.firebase.analytics.FirebaseAnalytics

/**
 * Catálogo cerrado de eventos anónimos de embudo y adopción.
 * Nunca incluye PII (correos, nombres), montos, comercios ni IDs de planilla.
 */
enum class AnalyticsEvent(val eventName: String) {
    ONBOARDING_CAROUSEL_COMPLETED("onboarding_carousel_completed"),
    DEMO_MODE_STARTED("demo_mode_started"),
    CONNECT_SHEETS_CLICKED("connect_sheets_clicked"),
    GOOGLE_OAUTH_COMPLETED("oauth_sign_in_completed"),
    SHEETS_LINKED_SUCCESS("sheets_linked_success"),
    CSV_GUIDE_OPENED("csv_guide_opened"),
    NOTIFICATIONS_OPTIN_ENABLED("notifications_optin_enabled")
}

enum class ConnectSheetsSource(val paramValue: String) {
    DEMO_BANNER("demo_banner"),
    LOGIN_SCREEN("login_screen")
}

enum class SheetsLinkMethod(val paramValue: String) {
    CREATE("create"),
    LINK("link")
}

interface AnalyticsBackend {
    fun setCollectionEnabled(enabled: Boolean)
    fun logEvent(name: String, params: Map<String, String>)
    fun resetAnalyticsData() {}
}

class FirebaseAnalyticsBackend(context: Context) : AnalyticsBackend {
    private val appContext: Context = context.applicationContext
    private val firebaseAnalytics: FirebaseAnalytics by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        FirebaseAnalytics.getInstance(appContext)
    }

    override fun setCollectionEnabled(enabled: Boolean) {
        val analyticsStatus = if (enabled) {
            FirebaseAnalytics.ConsentStatus.GRANTED
        } else {
            FirebaseAnalytics.ConsentStatus.DENIED
        }
        firebaseAnalytics.setConsent(
            mapOf(
                FirebaseAnalytics.ConsentType.ANALYTICS_STORAGE to analyticsStatus,
                FirebaseAnalytics.ConsentType.AD_STORAGE to
                    FirebaseAnalytics.ConsentStatus.DENIED,
                FirebaseAnalytics.ConsentType.AD_USER_DATA to
                    FirebaseAnalytics.ConsentStatus.DENIED,
                FirebaseAnalytics.ConsentType.AD_PERSONALIZATION to
                    FirebaseAnalytics.ConsentStatus.DENIED
            )
        )
        firebaseAnalytics.setAnalyticsCollectionEnabled(enabled)
    }

    override fun logEvent(name: String, params: Map<String, String>) {
        val bundle = if (params.isEmpty()) {
            null
        } else {
            Bundle(params.size).apply {
                params.forEach { (key, value) -> putString(key, value) }
            }
        }
        firebaseAnalytics.logEvent(name, bundle)
    }

    override fun resetAnalyticsData() {
        firebaseAnalytics.resetAnalyticsData()
    }
}

/**
 * Emisor único de eventos anónimos de navegación.
 * Funciona en modo opt-in (desactivado por defecto) respetando el consentimiento en
 * bienvenida/Ajustes, purga los datos locales al desactivarse y restringe los parámetros
 * a valores cerrados (enums) para impedir cualquier fuga accidental de datos sensibles.
 */
class AnalyticsTracker(
    private val backend: AnalyticsBackend,
    initialCollectionEnabled: Boolean = false
) {

    @Volatile
    var isCollectionEnabled: Boolean = initialCollectionEnabled
        private set

    fun setCollectionEnabled(enabled: Boolean) {
        val wasEnabled = isCollectionEnabled
        isCollectionEnabled = enabled
        if (!wasEnabled && !enabled) return
        backend.setCollectionEnabled(enabled)
        if (wasEnabled && !enabled) {
            backend.resetAnalyticsData()
        }
    }

    fun logOnboardingCarouselCompleted() {
        log(AnalyticsEvent.ONBOARDING_CAROUSEL_COMPLETED)
    }

    fun logDemoModeStarted() {
        log(AnalyticsEvent.DEMO_MODE_STARTED)
    }

    fun logConnectSheetsClicked(source: ConnectSheetsSource) {
        log(
            event = AnalyticsEvent.CONNECT_SHEETS_CLICKED,
            params = mapOf(PARAM_SOURCE to source.paramValue)
        )
    }

    fun logGoogleOauthCompleted() {
        log(AnalyticsEvent.GOOGLE_OAUTH_COMPLETED)
    }

    fun logSheetsLinkedSuccess(method: SheetsLinkMethod) {
        log(
            event = AnalyticsEvent.SHEETS_LINKED_SUCCESS,
            params = mapOf(PARAM_METHOD to method.paramValue)
        )
    }

    fun logCsvGuideOpened() {
        log(AnalyticsEvent.CSV_GUIDE_OPENED)
    }

    fun logNotificationsOptInEnabled() {
        log(AnalyticsEvent.NOTIFICATIONS_OPTIN_ENABLED)
    }

    private fun log(event: AnalyticsEvent, params: Map<String, String> = emptyMap()) {
        if (!isCollectionEnabled) return
        backend.logEvent(event.eventName, params)
    }

    companion object {
        const val PARAM_SOURCE = "source"
        const val PARAM_METHOD = "method"
    }
}
