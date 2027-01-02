package cl.cuadracasa.app

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.data.analytics.AnalyticsTracker
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.auth.ReauthRequest
import cl.cuadracasa.app.data.local.AppShortcutAction
import cl.cuadracasa.app.data.local.AppThemeOption
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.PendingMovimientosRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.SharedPurchaseImageRepository
import cl.cuadracasa.app.data.local.SharedPurchaseTextRepository
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.data.sync.SyncScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MainAppUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val appTheme: AppThemeOption = AppThemeOption.Default,
    val syncStatus: SyncStatus = SyncStatus.INACTIVO,
    val pendingCount: Int = 0
)

/**
 * ViewModel raíz de [MainActivity] que encapsula preferencias visuales, estado de sincronización,
 * ingesta de Intents compartidos y solicitudes de reautorización de los ViewModels de pestaña.
 */
@HiltViewModel
class MainViewModel @Inject constructor(
    private val preferencesRepository: PreferencesRepository,
    syncStatusRepository: SyncStatusRepository,
    pendingMovimientosRepository: PendingMovimientosRepository,
    private val syncScheduler: SyncScheduler,
    private val sharedPurchaseTextRepository: SharedPurchaseTextRepository,
    private val sharedPurchaseImageRepository: SharedPurchaseImageRepository,
    private val receiptImageAnalyzer: ReceiptImageAnalyzer,
    private val crossTabNavigationRepository: CrossTabNavigationRepository,
    private val analyticsTracker: AnalyticsTracker,
    reauthCoordinator: ReauthCoordinator
) : ViewModel() {

    val uiState: StateFlow<MainAppUiState> = combine(
        preferencesRepository.themeModeFlow,
        preferencesRepository.appThemeFlow,
        syncStatusRepository.syncStatus,
        pendingMovimientosRepository.observePendingCount()
    ) { themeMode, appTheme, syncStatus, pendingCount ->
        MainAppUiState(
            themeMode = themeMode,
            appTheme = appTheme,
            syncStatus = syncStatus,
            pendingCount = pendingCount
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainAppUiState()
    )

    val sharedPurchaseTextFlow: StateFlow<String?> = sharedPurchaseTextRepository.pendingText
    val sharedPurchaseImageFlow: StateFlow<Uri?> = sharedPurchaseImageRepository.pendingImageUri
    val reauthRequests: Flow<ReauthRequest> = reauthCoordinator.requests

    init {
        viewModelScope.launch {
            preferencesRepository.analyticsEnabledFlow.collect { enabled ->
                analyticsTracker.setCollectionEnabled(enabled)
            }
        }
    }

    fun retryManualSync() {
        syncScheduler.enqueueSync()
    }

    fun onShortcutAction(target: AppShortcutAction) {
        crossTabNavigationRepository.requestShortcutAction(target)
    }

    fun onSharedText(combinedText: String) {
        sharedPurchaseTextRepository.submitSharedText(combinedText)
        crossTabNavigationRepository.requestShortcutAction(AppShortcutAction.REGISTRAR)
    }

    fun onSharedMediaUri(sharedUri: Uri) {
        viewModelScope.launch {
            val tempCopy = receiptImageAnalyzer.copySharedImageToTempFile(sharedUri)
            if (tempCopy != null) {
                val replaced = sharedPurchaseImageRepository.submitSharedImage(tempCopy)
                if (replaced != null) {
                    receiptImageAnalyzer.deleteShareableImageAsync(replaced.toString())
                }
                crossTabNavigationRepository.requestShortcutAction(AppShortcutAction.REGISTRAR)
            }
        }
    }
}
