package cl.cuadracasa.app.ui.expense

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.core.runCatchingNonFatal
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.remote.AddCategoryResult
import cl.cuadracasa.app.data.remote.CategoriesConfig
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.MindicadorClient
import cl.cuadracasa.app.data.remote.SaveMembersResult
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.model.GastoPlantilla
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.common.RefreshGate
import cl.cuadracasa.app.ui.common.formatUserFacingError
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

class ExpenseHouseholdCoordinator @Inject constructor(
    private val householdConfigRepository: HouseholdConfigRepository,
    private val preferencesRepository: PreferencesRepository,
    private val mindicadorClient: MindicadorClient,
    private val syncScheduler: SyncScheduler,
    private val reauthCoordinator: ReauthCoordinator
) {
    private val refreshGate = RefreshGate()

    fun observeHouseholdFlows(
        scope: CoroutineScope,
        updateState: ((NuevoGastoUiState) -> NuevoGastoUiState) -> Unit,
        onCategoryHistoryChanged: (Map<String, String>) -> Unit,
        onHouseholdSwitched: () -> Unit
    ) {
        scope.launch {
            val cachedMembers = preferencesRepository.getCachedMembers()
            if (cachedMembers.isNotEmpty()) {
                updateState { state -> applyCachedMembers(state, cachedMembers) }
            }
        }
        scope.launch {
            combine(
                preferencesRepository.userEmailFlow,
                preferencesRepository.userNameFlow
            ) { email, name -> email.orEmpty() to name.orEmpty() }
                .collect { (email, name) ->
                    updateState { state ->
                        state.copy(
                            userEmail = email,
                            userName = name,
                            pagadoPorEmail = state.pagadoPorEmail.ifBlank { email }
                        )
                    }
                }
        }
        scope.launch {
            val savedModo = preferencesRepository.getLastModoReparto()
            updateState { state ->
                if (state.modoReparto == savedModo) state else state.copy(modoReparto = savedModo)
            }
        }
        scope.launch {
            preferencesRepository.expenseTemplatesFlow.collect { templates ->
                updateState { it.copy(expenseTemplates = templates) }
            }
        }
        scope.launch {
            preferencesRepository.categoryHistoryFlow.collect(onCategoryHistoryChanged)
        }
        scope.launch {
            preferencesRepository.spreadsheetIdFlow
                .distinctUntilChanged()
                .drop(1)
                .collect {
                    refreshGate.invalidate()
                    onHouseholdSwitched()
                    val cached = preferencesRepository.getCachedMembers()
                    updateState { state -> resetForSwitchedHousehold(state, cached) }
                }
        }
    }

    fun selectMoneda(
        scope: CoroutineScope,
        moneda: Moneda,
        updateState: ((NuevoGastoUiState) -> NuevoGastoUiState) -> Unit
    ) {
        if (moneda == Moneda.CLP) {
            updateState { state ->
                state.copy(
                    moneda = Moneda.CLP,
                    montoInput = NuevoGastoFormHelpers.convertAmountInputToClp(state.montoInput),
                    transferRecipientAmounts = state.transferRecipientAmounts
                        .mapValues { (_, raw) ->
                            NuevoGastoFormHelpers.convertAmountInputToClp(raw)
                        },
                    tipoCambioInput = "1.0",
                    isLoadingUsdRate = false,
                    usdRateStatusText = null,
                    validationError = null
                )
            }
            return
        }
        updateState { state ->
            val cleanedTipoCambio = state.tipoCambioInput.takeIf {
                (ValidationUtils.parseNumber(it) ?: 0.0) > 1.0
            }.orEmpty()
            state.copy(
                moneda = Moneda.USD,
                montoInput = NuevoGastoFormHelpers.convertAmountInputToUsd(state.montoInput),
                transferRecipientAmounts = state.transferRecipientAmounts.mapValues { (_, raw) ->
                    NuevoGastoFormHelpers.convertAmountInputToUsd(raw)
                },
                tipoCambioInput = cleanedTipoCambio,
                isLoadingUsdRate = true,
                usdRateStatusText = "Consultando dólar en mindicador.cl…",
                validationError = null
            )
        }
        scope.launch {
            val result = mindicadorClient.getUsdToClpRate()
            updateState { state ->
                if (state.moneda != Moneda.USD) return@updateState state
                val statusMsg = when {
                    result.rate == null ->
                        "No se pudo obtener el tipo de cambio. Ingrésalo manualmente."

                    result.isStaleFallback ->
                        "Sin conexión: usando último tipo de cambio guardado (editable)."

                    result.fromCache -> "Tipo de cambio desde caché (24h, editable)."

                    else -> "Tipo de cambio actualizado desde mindicador.cl (editable)."
                }
                state.copy(
                    tipoCambioInput = NuevoGastoFormHelpers.resolveUsdTipoCambioInput(
                        fetchedRate = result.rate,
                        currentInput = state.tipoCambioInput
                    ),
                    isLoadingUsdRate = false,
                    usdRateStatusText = statusMsg
                )
            }
        }
    }

    suspend fun saveLastModoReparto(modo: ModoReparto) {
        preferencesRepository.saveLastModoReparto(modo)
    }

    suspend fun saveUserProfile(email: String, name: String) {
        preferencesRepository.saveUserProfile(email = email, name = name)
    }

    suspend fun saveExpenseTemplate(plantilla: GastoPlantilla) {
        preferencesRepository.saveExpenseTemplate(plantilla)
    }

    suspend fun deleteExpenseTemplate(templateId: String) {
        preferencesRepository.deleteExpenseTemplate(templateId)
    }

    fun launchLoadMembers(
        scope: CoroutineScope,
        force: Boolean,
        updateState: ((NuevoGastoUiState) -> NuevoGastoUiState) -> Unit
    ) {
        if (!force && refreshGate.isFresh(householdConfigRepository.configVersion)) return
        scope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { updateState { it.copy(isLoadingMembers = false) } },
            onAuthExpired = {
                updateState { it.copy(membersError = "Sesión expirada al cargar integrantes.") }
            }
        ) {
            val spreadsheetId =
                preferencesRepository.getSpreadsheetId() ?: return@launchWithReauthRetry
            updateState { it.copy(isLoadingMembers = true, membersError = null) }
            try {
                val (members, categories) = fetchMembersAndCategories(spreadsheetId)
                refreshGate.markLoaded(householdConfigRepository.configVersion)
                updateState { state -> applyLoadedMembers(state, members, categories) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnauthorizedException) {
                throw e
            } catch (e: Exception) {
                updateState { state -> applyMembersLoadFailure(state, e) }
            }
        }
    }

    fun launchAddCategory(
        scope: CoroutineScope,
        state: NuevoGastoUiState,
        name: String,
        updateState: ((NuevoGastoUiState) -> NuevoGastoUiState) -> Unit,
        emitSnackbar: (String) -> Unit
    ) {
        val clean = name.trim()
        val validationMessage = validateNewCategory(clean, state.availableCategories)
        if (validationMessage != null) {
            emitSnackbar(validationMessage)
            return
        }
        val isIngreso = state.tipoMovimiento == TipoMovimiento.INGRESO
        updateState { it.copy(isSavingCategory = true, validationError = null) }
        scope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { updateState { it.copy(isSavingCategory = false) } },
            onAuthExpired = {
                emitSnackbar("Sesión expirada. Reautoriza para guardar la categoría.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                updateState { it.copy(isSavingCategory = false) }
                return@launchWithReauthRetry
            }
            updateState { it.copy(isSavingCategory = true, validationError = null) }
            executeAddCategory(spreadsheetId, clean, isIngreso, updateState, emitSnackbar)
        }
    }

    fun launchAddMember(
        scope: CoroutineScope,
        state: NuevoGastoUiState,
        newMember: Integrante,
        updateState: ((NuevoGastoUiState) -> NuevoGastoUiState) -> Unit,
        emitSnackbar: (String) -> Unit
    ) {
        val cleanEmail = newMember.email.trim()
        val validationMessage = validateNewMember(cleanEmail, state.integrantes)
        if (validationMessage != null) {
            emitSnackbar(validationMessage)
            return
        }
        updateState { it.copy(isSavingMember = true, validationError = null) }
        scope.launchWithReauthRetry(
            reauthCoordinator = reauthCoordinator,
            onBeforeRetryOrExpire = { updateState { it.copy(isSavingMember = false) } },
            onAuthExpired = {
                emitSnackbar("Sesión expirada. Reautoriza para agregar la persona.")
            }
        ) {
            val spreadsheetId = preferencesRepository.getSpreadsheetId()
            if (spreadsheetId == null) {
                updateState { it.copy(isSavingMember = false) }
                return@launchWithReauthRetry
            }
            updateState { it.copy(isSavingMember = true, validationError = null) }
            executeAddMember(
                spreadsheetId = spreadsheetId,
                newMember = Integrante(email = cleanEmail, nombre = newMember.nombre),
                updateState = updateState,
                emitSnackbar = emitSnackbar
            )
        }
    }

    private fun applyCachedMembers(
        state: NuevoGastoUiState,
        cachedMembers: List<Integrante>
    ): NuevoGastoUiState {
        if (state.integrantes.isNotEmpty()) return state
        val defaultPayer = NuevoGastoFormHelpers.resolveDefaultPayer(
            members = cachedMembers,
            currentPayerEmail = state.pagadoPorEmail,
            userEmail = state.userEmail
        )
        val defaultPercentages = if (state.porcentajesInput.isEmpty()) {
            equalPorcentajesInput(cachedMembers, defaultPayer)
        } else {
            state.porcentajesInput
        }
        return state.copy(
            integrantes = cachedMembers,
            pagadoPorEmail = defaultPayer,
            porcentajesInput = defaultPercentages
        )
    }

    private fun resetForSwitchedHousehold(
        state: NuevoGastoUiState,
        cached: List<Integrante>
    ): NuevoGastoUiState {
        val defaultPayer = cached.firstOrNull {
            it.email.equals(state.userEmail, ignoreCase = true)
        }?.email ?: state.userEmail.ifBlank { cached.firstOrNull()?.email.orEmpty() }
        return state.copy(
            integrantes = cached,
            pagadoPorEmail = defaultPayer,
            transferRecipientEmails = emptySet(),
            transferRecipientAmounts = emptyMap(),
            porcentajesInput = emptyMap(),
            expenseCategories = Constants.DEFAULT_CATEGORIES,
            incomeCategories = Constants.INCOME_CATEGORIES,
            membersError = null
        )
    }

    private suspend fun fetchMembersAndCategories(
        spreadsheetId: String
    ): Pair<List<Integrante>, CategoriesConfig?> = coroutineScope {
        val membersDeferred = async { householdConfigRepository.getConfiguracion(spreadsheetId) }
        val categoriesDeferred = async {
            runCatchingNonFatal { householdConfigRepository.getCategories(spreadsheetId) }
        }
        membersDeferred.await() to categoriesDeferred.await()
    }

    private fun applyLoadedMembers(
        state: NuevoGastoUiState,
        members: List<Integrante>,
        categories: CategoriesConfig?
    ): NuevoGastoUiState {
        val defaultPayer = NuevoGastoFormHelpers.resolveDefaultPayer(
            members = members,
            currentPayerEmail = state.pagadoPorEmail,
            userEmail = state.userEmail
        )
        val memberEmails = members.map { it.email }.toSet()
        val shouldResetPct = members.isNotEmpty() &&
            (state.porcentajesInput.isEmpty() || state.porcentajesInput.keys != memberEmails)
        val defaultPercentages = if (shouldResetPct) {
            equalPorcentajesInput(members, defaultPayer)
        } else {
            state.porcentajesInput
        }
        val nextExpenseCats = categories?.gastos ?: state.expenseCategories
        val nextIncomeCats = categories?.ingresos ?: state.incomeCategories
        val nextCategoria = resolveActiveCategory(state, nextExpenseCats, nextIncomeCats)
        val validRecipients = NuevoGastoFormHelpers.resolveTransferRecipients(
            members = members,
            payerEmail = defaultPayer,
            currentRecipients = state.transferRecipientEmails,
            autoSelectSingle = state.tipoMovimiento == TipoMovimiento.TRANSFERENCIA
        )
        return state.copy(
            integrantes = members,
            expenseCategories = nextExpenseCats,
            incomeCategories = nextIncomeCats,
            categoria = nextCategoria,
            isLoadingMembers = false,
            membersError = null,
            pagadoPorEmail = defaultPayer,
            transferRecipientEmails = validRecipients,
            porcentajesInput = defaultPercentages
        )
    }

    private fun resolveActiveCategory(
        state: NuevoGastoUiState,
        expenseCats: List<String>,
        incomeCats: List<String>
    ): String {
        if (state.tipoMovimiento == TipoMovimiento.TRANSFERENCIA) {
            return Constants.CATEGORY_TRANSFERENCIA
        }
        val activeCats = if (state.tipoMovimiento == TipoMovimiento.INGRESO) {
            incomeCats
        } else {
            expenseCats
        }
        return activeCats.firstOrNull { it.equals(state.categoria, ignoreCase = true) }
            ?: activeCats.firstOrNull().orEmpty()
    }

    private fun applyMembersLoadFailure(
        state: NuevoGastoUiState,
        error: Exception
    ): NuevoGastoUiState {
        val fallbackMembers = if (state.integrantes.isEmpty() && state.userEmail.isNotBlank()) {
            listOf(Integrante(state.userEmail, state.userName))
        } else {
            state.integrantes
        }
        return state.copy(
            integrantes = fallbackMembers,
            isLoadingMembers = false,
            membersError = formatUserFacingError(
                error = error,
                fallback = "No se pudo actualizar la lista de integrantes desde Sheets."
            )
        )
    }

    private fun validateNewCategory(clean: String, currentList: List<String>): String? = when {
        clean.isBlank() -> "Ingresa un nombre de categoría válido."

        currentList.size >= Constants.MAX_CATEGORIES_PER_TYPE ->
            "Se alcanzó el límite de ${Constants.MAX_CATEGORIES_PER_TYPE} categorías."

        currentList.any { it.equals(clean, ignoreCase = true) } ->
            "Ya existe una categoría con ese nombre."

        else -> null
    }

    private suspend fun executeAddCategory(
        spreadsheetId: String,
        clean: String,
        isIngreso: Boolean,
        updateState: ((NuevoGastoUiState) -> NuevoGastoUiState) -> Unit,
        emitSnackbar: (String) -> Unit
    ) {
        try {
            val result = householdConfigRepository.addCategoryAndSync(
                spreadsheetId = spreadsheetId,
                name = clean,
                isIngreso = isIngreso
            )
            refreshGate.markLoaded(householdConfigRepository.configVersion)
            updateState { applyAddedCategory(it, result, clean, isIngreso) }
            emitSnackbar(result.presupuestoSyncWarning ?: "Categoría \"$clean\" agregada.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnauthorizedException) {
            throw e
        } catch (e: Exception) {
            updateState { it.copy(isSavingCategory = false) }
            emitSnackbar(formatUserFacingError(e, "No se pudo guardar la categoría."))
        }
    }

    private fun applyAddedCategory(
        current: NuevoGastoUiState,
        result: AddCategoryResult,
        clean: String,
        isIngreso: Boolean
    ): NuevoGastoUiState {
        val reloaded = result.config
        val targetList = if (isIngreso) reloaded.ingresos else reloaded.gastos
        val selected = targetList.firstOrNull { it.equals(clean, ignoreCase = true) } ?: clean
        val shouldSelect = (current.tipoMovimiento == TipoMovimiento.INGRESO) == isIngreso
        return current.copy(
            expenseCategories = reloaded.gastos,
            incomeCategories = reloaded.ingresos,
            categoria = if (shouldSelect) selected else current.categoria,
            isSavingCategory = false
        )
    }

    private fun validateNewMember(cleanEmail: String, currentMembers: List<Integrante>): String? =
        when {
            !ValidationUtils.isValidEmail(cleanEmail) ->
                "Ingresa un correo electrónico válido."

            currentMembers.size >= Constants.MAX_HOUSEHOLD_MEMBERS ->
                "El hogar ya tiene el máximo de ${Constants.MAX_HOUSEHOLD_MEMBERS} integrantes."

            currentMembers.any { it.email.equals(cleanEmail, ignoreCase = true) } ->
                "Ese correo ya está registrado como integrante."

            else -> null
        }

    private suspend fun executeAddMember(
        spreadsheetId: String,
        newMember: Integrante,
        updateState: ((NuevoGastoUiState) -> NuevoGastoUiState) -> Unit,
        emitSnackbar: (String) -> Unit
    ) {
        try {
            val result = householdConfigRepository.addMemberAndShare(
                spreadsheetId = spreadsheetId,
                email = newMember.email,
                nombre = newMember.nombre
            )
            refreshGate.markLoaded(householdConfigRepository.configVersion)
            syncScheduler.enqueueSync()
            updateState { applyAddedMember(it, result, newMember.email) }
            val message = if (result.unsharedEmails.isNotEmpty()) {
                "Persona agregada. Comparte el enlace de la planilla con " +
                    "${result.unsharedEmails.joinToString()}."
            } else {
                "Persona agregada correctamente."
            }
            emitSnackbar(message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: UnauthorizedException) {
            throw e
        } catch (e: Exception) {
            updateState { it.copy(isSavingMember = false) }
            emitSnackbar(formatUserFacingError(e, "No se pudo agregar la persona."))
        }
    }

    private fun applyAddedMember(
        state: NuevoGastoUiState,
        result: SaveMembersResult,
        cleanEmail: String
    ): NuevoGastoUiState {
        val reloaded = result.integrantes
        val addedEmail = reloaded.firstOrNull {
            it.email.equals(cleanEmail, ignoreCase = true)
        }?.email ?: cleanEmail
        val keepExistingPayer = state.tipoMovimiento == TipoMovimiento.TRANSFERENCIA &&
            state.pagadoPorEmail.isNotBlank()
        val nextPayer = if (keepExistingPayer) state.pagadoPorEmail else addedEmail
        val nextRecipients = if (keepExistingPayer) {
            state.transferRecipientEmails + addedEmail
        } else {
            state.transferRecipientEmails
        }
        val equalPercentages = if (reloaded.isNotEmpty()) {
            equalPorcentajesInput(reloaded, nextPayer)
        } else {
            state.porcentajesInput
        }
        return state.copy(
            integrantes = reloaded,
            pagadoPorEmail = nextPayer,
            transferRecipientEmails = nextRecipients,
            porcentajesInput = equalPercentages,
            isSavingMember = false,
            membersError = null
        )
    }
}
