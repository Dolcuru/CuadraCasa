package cl.cuadracasa.app.ui.settings

import cl.cuadracasa.app.data.analytics.AnalyticsTracker
import cl.cuadracasa.app.data.local.AppThemeOption
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.domain.model.AppLayoutConfig
import cl.cuadracasa.app.domain.model.HogarOrigen
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Coordina la observación y persistencia de preferencias locales de Configuración
 * (tema, layout personalizable, notificaciones bancarias y analítica opt-in).
 */
class SettingsPreferencesCoordinator @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    private val analyticsTracker: AnalyticsTracker
) {
    fun observePreferences(
        scope: CoroutineScope,
        updateState: ((ConfiguracionUiState) -> ConfiguracionUiState) -> Unit
    ) {
        scope.launch {
            val prefsFlow = combine(
                preferencesRepository.themeModeFlow,
                preferencesRepository.appThemeFlow,
                preferencesRepository.userEmailFlow,
                preferencesRepository.userNameFlow,
                preferencesRepository.enabledBankNotificationIdsFlow
            ) { themeMode, appTheme, email, name, enabledBankIds ->
                LocalSettingsSnapshot(
                    themeMode = themeMode,
                    appTheme = appTheme,
                    email = email.orEmpty(),
                    name = name.orEmpty(),
                    enabledBankIds = enabledBankIds
                )
            }
            combine(
                prefsFlow,
                preferencesRepository.spreadsheetIdFlow,
                preferencesRepository.savedHouseholdsFlow,
                preferencesRepository.layoutConfigFlow,
                preferencesRepository.analyticsEnabledFlow
            ) { snapshot, activeSpreadsheetId, savedHouseholds, layoutConfig, analyticsEnabled ->
                SettingsCombinedSnapshot(
                    local = snapshot,
                    activeSpreadsheetId = activeSpreadsheetId.orEmpty(),
                    savedHouseholds = savedHouseholds,
                    layoutConfig = layoutConfig,
                    analyticsEnabled = analyticsEnabled
                )
            }.collect { combined ->
                updateState {
                    it.copy(
                        themeMode = combined.local.themeMode,
                        appTheme = combined.local.appTheme,
                        analyticsEnabled = combined.analyticsEnabled,
                        layoutConfig = combined.layoutConfig,
                        currentUserEmail = combined.local.email,
                        currentUserName = combined.local.name,
                        enabledBankIds = combined.local.enabledBankIds,
                        activeSpreadsheetId = combined.activeSpreadsheetId,
                        savedHouseholds = combined.savedHouseholds
                    )
                }
            }
        }
    }

    fun saveThemeMode(scope: CoroutineScope, mode: ThemeMode) {
        scope.launch {
            preferencesRepository.saveThemeMode(mode)
        }
    }

    fun saveAppTheme(scope: CoroutineScope, option: AppThemeOption) {
        scope.launch {
            preferencesRepository.saveAppTheme(option)
        }
    }

    fun updateLayoutConfig(scope: CoroutineScope, transform: (AppLayoutConfig) -> AppLayoutConfig) {
        scope.launch {
            preferencesRepository.updateLayoutConfig(transform)
        }
    }

    fun resetLayoutConfig(scope: CoroutineScope, emitSnackbar: (String) -> Unit) {
        scope.launch {
            preferencesRepository.resetLayoutConfig()
            emitSnackbar("Personalización restaurada al orden predeterminado.")
        }
    }

    fun toggleBankNotification(scope: CoroutineScope, bankId: String, currentlyEnabled: Boolean) {
        scope.launch {
            preferencesRepository.setBankNotificationEnabled(
                bankId = bankId,
                enabled = !currentlyEnabled
            )
        }
    }

    fun logNotificationsOptInEnabled() {
        analyticsTracker.logNotificationsOptInEnabled()
    }

    fun setAnalyticsEnabled(scope: CoroutineScope, enabled: Boolean) {
        analyticsTracker.setCollectionEnabled(enabled)
        scope.launch {
            preferencesRepository.saveAnalyticsEnabled(enabled)
        }
    }

    private data class LocalSettingsSnapshot(
        val themeMode: ThemeMode,
        val appTheme: AppThemeOption,
        val email: String,
        val name: String,
        val enabledBankIds: Set<String>
    )

    private data class SettingsCombinedSnapshot(
        val local: LocalSettingsSnapshot,
        val activeSpreadsheetId: String,
        val savedHouseholds: List<HogarOrigen>,
        val layoutConfig: AppLayoutConfig,
        val analyticsEnabled: Boolean
    )
}
