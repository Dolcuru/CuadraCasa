package cl.cuadracasa.app.ui.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.PendingMovimientosRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.remote.CategoriesConfig
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.common.RefreshGate
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CategoriasUiState(
    val selectedTipo: TipoMovimiento = TipoMovimiento.GASTO,
    val gastos: List<String> = Constants.DEFAULT_CATEGORIES,
    val ingresos: List<String> = Constants.INCOME_CATEGORIES,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val errorMessage: String? = null
) {
    val activeCategories: List<String>
        get() = if (selectedTipo == TipoMovimiento.INGRESO) ingresos else gastos

    val canAddMore: Boolean
        get() = activeCategories.size < Constants.MAX_CATEGORIES_PER_TYPE

    val canRemove: Boolean
        get() = activeCategories.size > 1
}

@HiltViewModel
class CategoriasViewModel @Inject constructor(
    private val householdConfigRepository: HouseholdConfigRepository,
    private val sheetsRepository: SheetsRepository,
    private val preferencesRepository: PreferencesRepository,
    private val pendingMovimientosRepository: PendingMovimientosRepository,
    private val reauthCoordinator: ReauthCoordinator
) : ViewModel() {

    private val _uiState = MutableStateFlow(CategoriasUiState())
    val uiState: StateFlow<CategoriasUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = Channel<String>(capacity = Channel.BUFFERED)
    val snackbarMessages: Flow<String> = _snackbarMessages.receiveAsFlow()

    private val refreshGate = RefreshGate()

    init {
        viewModelScope.launch {
            preferencesRepository.spreadsheetIdFlow
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    refreshGate.invalidate()
                    _uiState.update { state ->
                        state.copy(
                            gastos = Constants.DEFAULT_CATEGORIES,
                            ingresos = Constants.INCOME_CATEGORIES,
                            errorMessage = null
                        )
                    }
                }
        }
    }

    fun onTipoSelected(tipo: TipoMovimiento) {
        _uiState.update { it.copy(selectedTipo = tipo) }
    }

    fun loadCategories(force: Boolean = true) {
        if (!force && refreshGate.isFresh(householdConfigRepository.configVersion)) {
            return
        }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isLoading = false) } },
            onAuthExpired = {
                _uiState.update {
                    it.copy(errorMessage = "Sesión expirada. Reautoriza para ver las categorías.")
                }
            }
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val config = householdConfigRepository.getCategories(spreadsheetId)
                refreshGate.markLoaded(householdConfigRepository.configVersion)
                _uiState.update {
                    it.copy(
                        gastos = config.gastos,
                        ingresos = config.ingresos,
                        isLoading = false,
                        errorMessage = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = formatUserFacingError(
                            error = e,
                            fallback = "No se pudieron cargar las categorías."
                        )
                    )
                }
            }
        }
    }

    fun addCategory(name: String) {
        val state = _uiState.value
        if (state.isSaving) return
        val clean = validateNewCategoryName(name, state.activeCategories) ?: return
        val isIngreso = state.selectedTipo == TipoMovimiento.INGRESO
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                emitSnackbar("Sesión expirada. Reautoriza para guardar categorías.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isSaving = false) }
                return@launchWithReauthRetry
            }
            persistAddedCategory(spreadsheetId, clean, isIngreso)
        }
    }

    private fun validateNewCategoryName(name: String, currentList: List<String>): String? {
        val clean = name.trim()
        val error = when {
            clean.isBlank() -> "Ingresa un nombre de categoría válido."

            currentList.size >= Constants.MAX_CATEGORIES_PER_TYPE ->
                "Se alcanzó el límite de ${Constants.MAX_CATEGORIES_PER_TYPE} categorías."

            currentList.any { it.equals(clean, ignoreCase = true) } ->
                "Ya existe una categoría con ese nombre."

            else -> null
        }
        if (error != null) {
            emitSnackbar(error)
            return null
        }
        return clean
    }

    private suspend fun persistAddedCategory(
        spreadsheetId: String,
        cleanName: String,
        isIngreso: Boolean
    ) {
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        try {
            val result = householdConfigRepository.addCategoryAndSync(
                spreadsheetId = spreadsheetId,
                name = cleanName,
                isIngreso = isIngreso
            )
            refreshGate.markLoaded(householdConfigRepository.configVersion)
            _uiState.update {
                it.copy(
                    gastos = result.config.gastos,
                    ingresos = result.config.ingresos,
                    isSaving = false,
                    errorMessage = null
                )
            }
            emitSnackbar(result.presupuestoSyncWarning ?: "Categoría agregada correctamente.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnauthorizedException) {
            throw e
        } catch (e: Exception) {
            _uiState.update { it.copy(isSaving = false) }
            emitSnackbar(formatUserFacingError(e, "No se pudieron guardar las categorías."))
        }
    }

    fun renameCategory(originalName: String, newName: String) {
        val state = _uiState.value
        if (state.isSaving) return
        val cleanNew = validateRenamedCategory(originalName, newName, state.activeCategories)
            ?: return

        val selectedTipo = state.selectedTipo
        val isExpense = selectedTipo == TipoMovimiento.GASTO
        saveCategoriesMutation(
            onAfterSave = { spreadsheetId ->
                propagateCategoryRename(
                    spreadsheetId = spreadsheetId,
                    originalName = originalName,
                    newName = cleanNew,
                    selectedTipo = selectedTipo
                )
            },
            successMessage = "Categoría actualizada correctamente."
        ) { live ->
            val target = if (isExpense) live.gastos else live.ingresos
            val duplicateLive = target.any {
                !it.equals(originalName, ignoreCase = true) &&
                    it.equals(cleanNew, ignoreCase = true)
            }
            require(!duplicateLive) { "Ya existe otra categoría con ese nombre." }
            val updated = target.map {
                if (it.equals(originalName, ignoreCase = true)) cleanNew else it
            }
            if (isExpense) live.copy(gastos = updated) else live.copy(ingresos = updated)
        }
    }

    private fun validateRenamedCategory(
        originalName: String,
        newName: String,
        currentList: List<String>
    ): String? {
        val cleanNew = newName.trim()
        val error = when {
            cleanNew.isBlank() -> "Ingresa un nombre de categoría válido."

            originalName == cleanNew -> ""

            currentList.any {
                !it.equals(originalName, ignoreCase = true) &&
                    it.equals(cleanNew, ignoreCase = true)
            } -> "Ya existe otra categoría con ese nombre."

            else -> null
        }
        if (error != null) {
            if (error.isNotEmpty()) emitSnackbar(error)
            return null
        }
        return cleanNew
    }

    private suspend fun propagateCategoryRename(
        spreadsheetId: String,
        originalName: String,
        newName: String,
        selectedTipo: TipoMovimiento
    ): String? {
        pendingMovimientosRepository.renameCategory(
            oldName = originalName,
            newName = newName,
            tipoMovimiento = selectedTipo
        )
        return try {
            if (selectedTipo == TipoMovimiento.GASTO) {
                sheetsRepository.syncCurrentMonthPresupuestoForCategoryChange(
                    spreadsheetId = spreadsheetId,
                    renamedFrom = originalName,
                    renamedTo = newName
                )
            } else {
                sheetsRepository.renameCategoryInMovimientos(
                    spreadsheetId = spreadsheetId,
                    oldName = originalName,
                    newName = newName,
                    tipoMovimiento = TipoMovimiento.INGRESO
                )
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnauthorizedException) {
            throw e
        } catch (_: Exception) {
            "Categoría renombrada, pero no se pudieron actualizar todas las hojas en " +
                "Google Sheets. Refresca para verificar."
        }
    }

    fun deleteCategory(name: String) {
        val state = _uiState.value
        if (state.isSaving) return
        if (state.activeCategories.size <= 1) {
            emitSnackbar("Debe quedar al menos una categoría.")
            return
        }

        val isExpense = state.selectedTipo == TipoMovimiento.GASTO
        saveCategoriesMutation(
            onAfterSave = { null },
            successMessage = "Categoría eliminada correctamente."
        ) { live ->
            val target = if (isExpense) live.gastos else live.ingresos
            require(target.size > 1) { "Debe quedar al menos una categoría." }
            val updated = target.filterNot { it.equals(name, ignoreCase = true) }
            if (isExpense) live.copy(gastos = updated) else live.copy(ingresos = updated)
        }
    }

    private fun saveCategoriesMutation(
        onAfterSave: suspend (spreadsheetId: String) -> String?,
        successMessage: String,
        transform: (CategoriesConfig) -> CategoriesConfig
    ) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                emitSnackbar("Sesión expirada. Reautoriza para guardar categorías.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isSaving = false) }
                return@launchWithReauthRetry
            }
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                val reloaded = householdConfigRepository.updateCategoriesLive(
                    spreadsheetId = spreadsheetId,
                    transform = transform
                )
                val warning = onAfterSave(spreadsheetId)
                refreshGate.markLoaded(householdConfigRepository.configVersion)
                _uiState.update {
                    it.copy(
                        gastos = reloaded.gastos,
                        ingresos = reloaded.ingresos,
                        isSaving = false,
                        errorMessage = null
                    )
                }
                emitSnackbar(warning ?: successMessage)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                emitSnackbar(
                    formatUserFacingError(e, "No se pudieron guardar las categorías.")
                )
            }
        }
    }

    private fun emitSnackbar(message: String) {
        _snackbarMessages.trySend(message)
    }
}
