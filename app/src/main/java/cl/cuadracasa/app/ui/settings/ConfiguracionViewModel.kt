package cl.cuadracasa.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.local.AppThemeOption
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.domain.logic.ArchivePlan
import cl.cuadracasa.app.domain.logic.ArchiveProgressStep
import cl.cuadracasa.app.domain.model.AppLayoutConfig
import cl.cuadracasa.app.domain.model.AppNavTab
import cl.cuadracasa.app.domain.model.BalancePersonalSection
import cl.cuadracasa.app.domain.model.HogarOrigen
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.PresupuestoSection
import cl.cuadracasa.app.domain.model.ResumenSection
import cl.cuadracasa.app.domain.model.SaldosSection
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ArchiveHistoryUiState(
    val isOpen: Boolean = false,
    val isAnalyzing: Boolean = false,
    val isArchiving: Boolean = false,
    val progressStep: ArchiveProgressStep? = null,
    val plan: ArchivePlan? = null,
    val errorMessage: String? = null
)

data class ConfiguracionUiState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val appTheme: AppThemeOption = AppThemeOption.Default,
    val analyticsEnabled: Boolean = false,
    val layoutConfig: AppLayoutConfig = AppLayoutConfig.Default,
    val enabledBankIds: Set<String> = emptySet(),
    val currentUserEmail: String = "",
    val currentUserName: String = "",
    val activeSpreadsheetId: String = "",
    val savedHouseholds: List<HogarOrigen> = emptyList(),
    val integrantes: List<Integrante> = emptyList(),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null,
    val archiveState: ArchiveHistoryUiState = ArchiveHistoryUiState()
) {
    val canAddMoreMembers: Boolean
        get() = integrantes.size < Constants.MAX_HOUSEHOLD_MEMBERS

    val canRemoveMembers: Boolean
        get() = integrantes.size > 1
}

sealed interface ConfiguracionEvent {
    data object ResetAllDataCompleted : ConfiguracionEvent
    data object ArchiveHistoryCompleted : ConfiguracionEvent
}

@HiltViewModel
class ConfiguracionViewModel @Inject constructor(
    private val preferencesCoordinator: SettingsPreferencesCoordinator,
    private val householdCoordinator: SettingsHouseholdCoordinator,
    private val membersCoordinator: SettingsMembersCoordinator,
    private val archiveHistoryCoordinator: ArchiveHistoryCoordinator
) : ViewModel() {

    private val _uiState = MutableStateFlow(ConfiguracionUiState())
    val uiState: StateFlow<ConfiguracionUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = Channel<String>(capacity = Channel.BUFFERED)
    val snackbarMessages: Flow<String> = _snackbarMessages.receiveAsFlow()

    private val _events = Channel<ConfiguracionEvent>(capacity = Channel.BUFFERED)
    val events: Flow<ConfiguracionEvent> = _events.receiveAsFlow()

    private val householdCallbacks = HouseholdActionCallbacks(
        updateState = _uiState::update,
        emitSnackbar = ::emitSnackbar,
        onResetArchive = archiveHistoryCoordinator::reset,
        onMembersLoaded = membersCoordinator::markLoaded
    )

    private val membersCallbacks = MembersActionCallbacks(
        updateState = _uiState::update,
        emitSnackbar = ::emitSnackbar
    )

    init {
        viewModelScope.launch {
            archiveHistoryCoordinator.state.collect { archiveState ->
                _uiState.update { it.copy(archiveState = archiveState) }
            }
        }
        preferencesCoordinator.observePreferences(
            scope = viewModelScope,
            updateState = _uiState::update
        )
    }

    fun switchHousehold(target: HogarOrigen) {
        householdCoordinator.switchHousehold(
            scope = viewModelScope,
            state = _uiState.value,
            target = target,
            callbacks = householdCallbacks
        )
    }

    fun linkNewHousehold(name: String, spreadsheetId: String) {
        householdCoordinator.linkNewHousehold(
            scope = viewModelScope,
            state = _uiState.value,
            name = name,
            spreadsheetId = spreadsheetId,
            callbacks = householdCallbacks
        )
    }

    fun createNewHousehold(name: String) {
        householdCoordinator.createNewHousehold(
            scope = viewModelScope,
            state = _uiState.value,
            name = name,
            callbacks = householdCallbacks
        )
    }

    fun renameHousehold(spreadsheetId: String, newName: String) {
        householdCoordinator.renameHousehold(
            scope = viewModelScope,
            spreadsheetId = spreadsheetId,
            newName = newName,
            emitSnackbar = ::emitSnackbar
        )
    }

    fun removeSavedHousehold(spreadsheetId: String) {
        householdCoordinator.removeSavedHousehold(
            scope = viewModelScope,
            activeSpreadsheetId = _uiState.value.activeSpreadsheetId,
            spreadsheetId = spreadsheetId,
            emitSnackbar = ::emitSnackbar
        )
    }

    fun onThemeModeSelected(mode: ThemeMode) {
        preferencesCoordinator.saveThemeMode(viewModelScope, mode)
    }

    fun onAppThemeSelected(option: AppThemeOption) {
        preferencesCoordinator.saveAppTheme(viewModelScope, option)
    }

    fun onStartTabSelected(tab: AppNavTab) {
        preferencesCoordinator.updateLayoutConfig(viewModelScope) { it.copy(startTab = tab) }
    }

    fun onToggleTabInBar(tab: AppNavTab) {
        preferencesCoordinator.updateLayoutConfig(viewModelScope) { it.toggleTabInBar(tab) }
    }

    fun onMoveTab(tab: AppNavTab, delta: Int) {
        preferencesCoordinator.updateLayoutConfig(viewModelScope) {
            it.moveTabWithinGroup(tab, delta)
        }
    }

    fun onMoveResumenSection(section: ResumenSection, delta: Int) {
        preferencesCoordinator.updateLayoutConfig(viewModelScope) {
            it.copy(resumenSections = it.resumenSections.move(section, delta))
        }
    }

    fun onToggleResumenSection(section: ResumenSection) {
        preferencesCoordinator.updateLayoutConfig(viewModelScope) {
            it.copy(resumenSections = it.resumenSections.toggleVisibility(section))
        }
    }

    fun onMoveSaldosSection(section: SaldosSection, delta: Int) {
        preferencesCoordinator.updateLayoutConfig(viewModelScope) {
            it.copy(saldosSections = it.saldosSections.move(section, delta))
        }
    }

    fun onToggleSaldosSection(section: SaldosSection) {
        preferencesCoordinator.updateLayoutConfig(viewModelScope) {
            it.copy(saldosSections = it.saldosSections.toggleVisibility(section))
        }
    }

    fun onMovePresupuestoSection(section: PresupuestoSection, delta: Int) {
        preferencesCoordinator.updateLayoutConfig(viewModelScope) {
            it.copy(presupuestoSections = it.presupuestoSections.move(section, delta))
        }
    }

    fun onTogglePresupuestoSection(section: PresupuestoSection) {
        preferencesCoordinator.updateLayoutConfig(viewModelScope) {
            it.copy(presupuestoSections = it.presupuestoSections.toggleVisibility(section))
        }
    }

    fun onMoveBalancePersonalSection(section: BalancePersonalSection, delta: Int) {
        preferencesCoordinator.updateLayoutConfig(viewModelScope) {
            it.copy(
                balancePersonalSections = it.balancePersonalSections.move(section, delta)
            )
        }
    }

    fun onToggleBalancePersonalSection(section: BalancePersonalSection) {
        preferencesCoordinator.updateLayoutConfig(viewModelScope) {
            it.copy(
                balancePersonalSections = it.balancePersonalSections.toggleVisibility(section)
            )
        }
    }

    fun onResetLayoutConfig() {
        preferencesCoordinator.resetLayoutConfig(viewModelScope, ::emitSnackbar)
    }

    fun onBankNotificationToggled(bankId: String) {
        preferencesCoordinator.toggleBankNotification(
            scope = viewModelScope,
            bankId = bankId,
            currentlyEnabled = bankId in _uiState.value.enabledBankIds
        )
    }

    fun onNotificationsOptInEnabled() {
        preferencesCoordinator.logNotificationsOptInEnabled()
    }

    fun onAnalyticsEnabledChanged(enabled: Boolean) {
        preferencesCoordinator.setAnalyticsEnabled(viewModelScope, enabled)
    }

    fun loadMembers(force: Boolean = true) {
        membersCoordinator.loadMembers(
            scope = viewModelScope,
            force = force,
            updateState = _uiState::update
        )
    }

    fun addMember(email: String, nombre: String) {
        membersCoordinator.addMember(
            scope = viewModelScope,
            state = _uiState.value,
            email = email,
            nombre = nombre,
            callbacks = membersCallbacks
        )
    }

    fun updateMember(originalEmail: String, newEmail: String, newNombre: String) {
        membersCoordinator.updateMember(
            scope = viewModelScope,
            state = _uiState.value,
            request = MemberUpdateRequest(
                originalEmail = originalEmail,
                newEmail = newEmail,
                newNombre = newNombre
            ),
            callbacks = membersCallbacks
        )
    }

    fun removeMember(email: String) {
        membersCoordinator.removeMember(
            scope = viewModelScope,
            state = _uiState.value,
            email = email,
            callbacks = membersCallbacks
        )
    }

    fun resetAllData() {
        householdCoordinator.resetAllData(
            scope = viewModelScope,
            isSaving = _uiState.value.isSaving,
            callbacks = householdCallbacks,
            onCompleted = { _events.trySend(ConfiguracionEvent.ResetAllDataCompleted) }
        )
    }

    fun openArchiveHistory() {
        archiveHistoryCoordinator.open(
            scope = viewModelScope,
            emitSnackbar = ::emitSnackbar
        )
    }

    fun onSelectArchiveCutoffYear(year: Int) {
        archiveHistoryCoordinator.selectCutoffYear(
            scope = viewModelScope,
            year = year
        )
    }

    fun confirmArchiveHistory() {
        archiveHistoryCoordinator.confirmArchive(
            scope = viewModelScope,
            emitSnackbar = ::emitSnackbar,
            onCompleted = { _events.trySend(ConfiguracionEvent.ArchiveHistoryCompleted) }
        )
    }

    fun dismissArchiveHistory() {
        archiveHistoryCoordinator.dismiss()
    }

    private fun emitSnackbar(message: String) {
        _snackbarMessages.trySend(message)
    }

    companion object {
        internal fun validateHouseholdSwitchAllowed(pendingCount: Int): String? =
            SettingsHouseholdCoordinator.validateHouseholdSwitchAllowed(pendingCount)

        internal fun validateMemberMutationAllowed(
            pendingCount: Int,
            saldoNetoClp: Long?,
            memberLabel: String
        ): String? = MemberSettlementValidator.validateMemberMutationAllowed(
            pendingCount = pendingCount,
            saldoNetoClp = saldoNetoClp,
            memberLabel = memberLabel
        )

        internal val SPREADSHEET_ID_REGEX: Regex
            get() = SettingsHouseholdCoordinator.SPREADSHEET_ID_REGEX
    }
}
