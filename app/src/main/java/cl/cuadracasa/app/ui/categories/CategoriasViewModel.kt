package cl.cuadracasa.app.ui.categories

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.remote.CategoriesConfig
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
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
    private val pendingMovimientoDao: PendingMovimientoDao
) : ViewModel() {

    private val _uiState = MutableStateFlow(CategoriasUiState())
    val uiState: StateFlow<CategoriasUiState> = _uiState.asStateFlow()

    private val _snackbarMessages = MutableSharedFlow<String>()
    val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

    private var lastLoadedAtMillis: Long = 0L
    private var lastConfigVersion: Long = -1L

    init {
        viewModelScope.launch {
            preferencesRepository.spreadsheetIdFlow
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    lastLoadedAtMillis = 0L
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

    fun loadCategories(onRequireReauth: (onAuthorized: () -> Unit) -> Unit, force: Boolean = true) {
        val now = System.currentTimeMillis()
        if (!force &&
            lastLoadedAtMillis > 0L &&
            lastConfigVersion == householdConfigRepository.configVersion &&
            now - lastLoadedAtMillis < Constants.TAB_AUTO_REFRESH_TTL_MS
        ) {
            return
        }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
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
                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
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
                        errorMessage = e.message ?: "No se pudieron cargar las categorías."
                    )
                }
            }
        }
    }

    fun addCategory(name: String, onRequireReauth: (onAuthorized: () -> Unit) -> Unit) {
        val state = _uiState.value
        if (state.isSaving) return
        val clean = name.trim()
        val currentList = state.activeCategories

        if (clean.isBlank()) {
            emitSnackbar("Ingresa un nombre de categoría válido.")
            return
        }
        if (currentList.size >= Constants.MAX_CATEGORIES_PER_TYPE) {
            emitSnackbar("Se alcanzó el límite de ${Constants.MAX_CATEGORIES_PER_TYPE} categorías.")
            return
        }
        if (currentList.any { it.equals(clean, ignoreCase = true) }) {
            emitSnackbar("Ya existe una categoría con ese nombre.")
            return
        }

        val isIngreso = state.selectedTipo == TipoMovimiento.INGRESO
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.emit("Sesión expirada. Reautoriza para guardar categorías.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                _uiState.update { it.copy(isSaving = false) }
                return@launchWithReauthRetry
            }
            _uiState.update { it.copy(isSaving = true, errorMessage = null) }
            try {
                val result = householdConfigRepository.addCategoryAndSync(
                    spreadsheetId = spreadsheetId,
                    name = clean,
                    isIngreso = isIngreso
                )
                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
                _uiState.update {
                    it.copy(
                        gastos = result.config.gastos,
                        ingresos = result.config.ingresos,
                        isSaving = false,
                        errorMessage = null
                    )
                }
                _snackbarMessages.emit(
                    result.presupuestoSyncWarning ?: "Categoría agregada correctamente."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.emit("No se pudieron guardar las categorías: ${e.message}")
            }
        }
    }

    fun renameCategory(
        originalName: String,
        newName: String,
        onRequireReauth: (onAuthorized: () -> Unit) -> Unit
    ) {
        val state = _uiState.value
        if (state.isSaving) return
        val cleanNew = newName.trim()
        val currentList = state.activeCategories

        if (cleanNew.isBlank()) {
            emitSnackbar("Ingresa un nombre de categoría válido.")
            return
        }
        if (originalName == cleanNew) return
        val duplicate = currentList.any {
            !it.equals(originalName, ignoreCase = true) && it.equals(cleanNew, ignoreCase = true)
        }
        if (duplicate) {
            emitSnackbar("Ya existe otra categoría con ese nombre.")
            return
        }

        val selectedTipo = state.selectedTipo
        val isExpense = selectedTipo == TipoMovimiento.GASTO
        saveCategoriesMutation(
            onAfterSave = { spreadsheetId ->
                pendingMovimientoDao.renameCategory(
                    oldName = originalName,
                    newName = cleanNew,
                    tipoMovimiento = selectedTipo.sheetValue
                )
                try {
                    if (isExpense) {
                        sheetsRepository.syncCurrentMonthPresupuestoForCategoryChange(
                            spreadsheetId = spreadsheetId,
                            renamedFrom = originalName,
                            renamedTo = cleanNew
                        )
                    } else {
                        sheetsRepository.renameCategoryInMovimientos(
                            spreadsheetId = spreadsheetId,
                            oldName = originalName,
                            newName = cleanNew,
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
            },
            successMessage = "Categoría actualizada correctamente.",
            onRequireReauth = onRequireReauth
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

    fun deleteCategory(name: String, onRequireReauth: (onAuthorized: () -> Unit) -> Unit) {
        val state = _uiState.value
        if (state.isSaving) return
        if (state.activeCategories.size <= 1) {
            emitSnackbar("Debe quedar al menos una categoría.")
            return
        }

        val isExpense = state.selectedTipo == TipoMovimiento.GASTO
        saveCategoriesMutation(
            onAfterSave = { null },
            successMessage = "Categoría eliminada correctamente.",
            onRequireReauth = onRequireReauth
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
        onRequireReauth: (onAuthorized: () -> Unit) -> Unit,
        transform: (CategoriesConfig) -> CategoriesConfig
    ) {
        if (_uiState.value.isSaving) return
        _uiState.update { it.copy(isSaving = true, errorMessage = null) }
        viewModelScope.launchWithReauthRetry(
            onRequireReauth = onRequireReauth,
            onBeforeRetryOrExpire = { _uiState.update { it.copy(isSaving = false) } },
            onAuthExpired = {
                _snackbarMessages.emit("Sesión expirada. Reautoriza para guardar categorías.")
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
                lastLoadedAtMillis = System.currentTimeMillis()
                lastConfigVersion = householdConfigRepository.configVersion
                _uiState.update {
                    it.copy(
                        gastos = reloaded.gastos,
                        ingresos = reloaded.ingresos,
                        isSaving = false,
                        errorMessage = null
                    )
                }
                _snackbarMessages.emit(warning ?: successMessage)
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(isSaving = false) }
                _snackbarMessages.emit("No se pudieron guardar las categorías: ${e.message}")
            }
        }
    }

    private fun emitSnackbar(message: String) {
        viewModelScope.launch {
            _snackbarMessages.emit(message)
        }
    }
}
