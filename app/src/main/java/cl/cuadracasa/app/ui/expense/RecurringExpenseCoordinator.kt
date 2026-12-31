package cl.cuadracasa.app.ui.expense

import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.data.local.RecurringExpenseRepository
import cl.cuadracasa.app.data.local.RegisterAllDueOutcome
import cl.cuadracasa.app.data.local.RegisterRecurringOutcome
import cl.cuadracasa.app.data.local.SaveRecurringOutcome
import cl.cuadracasa.app.domain.logic.EvaluatedRecurringExpense
import cl.cuadracasa.app.domain.logic.RecurringMonthSummary
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

data class RecurringExpenseInput(
    val existingId: String?,
    val descripcion: String,
    val categoria: String,
    val montoClp: Long,
    val dayOfMonth: Int,
    val modoReparto: ModoReparto,
    val pagadoPor: String
)

sealed interface RecurringUndoAction {
    val message: String

    data class UndoRegister(
        override val message: String,
        val entityId: String,
        val previousAppliedMesAnio: String?,
        val pendingUuid: String
    ) : RecurringUndoAction

    data class UndoSkip(
        override val message: String,
        val entityId: String,
        val previousSkippedMesAnio: String?
    ) : RecurringUndoAction
}

sealed interface RecurringRegisterSingleResult {
    data object Ignored : RecurringRegisterSingleResult
    data class MissingEmail(val message: String) : RecurringRegisterSingleResult
    data class RequiresUsdConfirmation(val item: EvaluatedRecurringExpense, val message: String) :
        RecurringRegisterSingleResult

    data class ValidationError(val message: String) : RecurringRegisterSingleResult
    data class Registered(val undoAction: RecurringUndoAction.UndoRegister) :
        RecurringRegisterSingleResult
}

sealed interface RecurringRegisterAllResult {
    data object Ignored : RecurringRegisterAllResult
    data class MissingEmail(val message: String) : RecurringRegisterAllResult
    data class RequiresUsdConfirmation(
        val firstItem: EvaluatedRecurringExpense,
        val message: String
    ) : RecurringRegisterAllResult

    data class Registered(val message: String) : RecurringRegisterAllResult
}

class RecurringExpenseCoordinator @Inject constructor(
    private val recurringExpenseRepository: RecurringExpenseRepository
) {
    private val registeringRecurringIds = mutableSetOf<String>()
    private var isRegisteringAllRecurring = false

    fun observeSummary(): Flow<RecurringMonthSummary> =
        recurringExpenseRepository.observeSummaryForActiveHousehold()

    suspend fun save(input: RecurringExpenseInput, fallbackCategory: String): String = when (
        val outcome = recurringExpenseRepository.save(
            existingId = input.existingId,
            descripcion = input.descripcion,
            categoria = input.categoria,
            fallbackCategory = fallbackCategory,
            montoClp = input.montoClp,
            dayOfMonth = input.dayOfMonth,
            modoReparto = input.modoReparto,
            pagadoPor = input.pagadoPor
        )
    ) {
        is SaveRecurringOutcome.ValidationError -> outcome.message

        is SaveRecurringOutcome.Saved -> {
            val verb = if (outcome.isUpdate) "actualizada" else "guardada"
            "Cuenta fija \"${outcome.descripcion}\" $verb."
        }
    }

    suspend fun toggleActive(id: String, active: Boolean) {
        recurringExpenseRepository.setActive(id, active)
    }

    suspend fun delete(id: String): String {
        recurringExpenseRepository.delete(id)
        return "Cuenta fija eliminada."
    }

    suspend fun registerNow(
        item: EvaluatedRecurringExpense,
        state: NuevoGastoUiState
    ): RecurringRegisterSingleResult {
        if (state.userEmail.isBlank()) {
            return RecurringRegisterSingleResult.MissingEmail(
                "Necesitas un correo configurado para registrar cuentas fijas."
            )
        }
        val entityId = item.entity.id
        if (isRegisteringAllRecurring || !registeringRecurringIds.add(entityId)) {
            return RecurringRegisterSingleResult.Ignored
        }
        return try {
            when (
                val outcome = recurringExpenseRepository.registerNow(
                    item = item,
                    integrantes = state.integrantes,
                    userEmail = state.userEmail
                )
            ) {
                RegisterRecurringOutcome.AlreadyApplied -> RecurringRegisterSingleResult.Ignored

                RegisterRecurringOutcome.RequiresUsdConfirmation ->
                    RecurringRegisterSingleResult.RequiresUsdConfirmation(
                        item = item,
                        message = "Confirma el tipo de cambio antes de guardar esta " +
                            "cuenta fija en USD."
                    )

                is RegisterRecurringOutcome.ValidationError ->
                    RecurringRegisterSingleResult.ValidationError(outcome.message)

                is RegisterRecurringOutcome.Registered ->
                    RecurringRegisterSingleResult.Registered(
                        RecurringUndoAction.UndoRegister(
                            message = "\"${outcome.descripcion}\" registrada. " +
                                "Sincronización encolada.",
                            entityId = outcome.entityId,
                            previousAppliedMesAnio = outcome.previousAppliedMesAnio,
                            pendingUuid = outcome.pendingUuid
                        )
                    )
            }
        } finally {
            registeringRecurringIds.remove(entityId)
        }
    }

    suspend fun undoRegister(action: RecurringUndoAction.UndoRegister): String {
        val undone = recurringExpenseRepository.undoRegister(
            entityId = action.entityId,
            previousAppliedMesAnio = action.previousAppliedMesAnio,
            pendingUuid = action.pendingUuid
        )
        return if (undone) {
            "Registro de cuenta fija deshecho."
        } else {
            "Esta cuenta fija ya se sincronizó con Google Sheets. Puedes eliminarla desde Datos."
        }
    }

    suspend fun registerAllDue(state: NuevoGastoUiState): RecurringRegisterAllResult {
        if (isRegisteringAllRecurring || registeringRecurringIds.isNotEmpty()) {
            return RecurringRegisterAllResult.Ignored
        }
        val dueItems = state.recurringSummary?.dueNow.orEmpty()
        if (dueItems.isEmpty()) return RecurringRegisterAllResult.Ignored
        if (state.userEmail.isBlank()) {
            return RecurringRegisterAllResult.MissingEmail(
                "Necesitas un correo configurado para registrar cuentas fijas."
            )
        }
        isRegisteringAllRecurring = true
        return try {
            when (
                val outcome = recurringExpenseRepository.registerAllDue(
                    dueItems = dueItems,
                    integrantes = state.integrantes,
                    userEmail = state.userEmail
                )
            ) {
                RegisterAllDueOutcome.NothingToRegister -> RecurringRegisterAllResult.Ignored

                is RegisterAllDueOutcome.RequiresUsdConfirmation ->
                    RecurringRegisterAllResult.RequiresUsdConfirmation(
                        firstItem = outcome.firstItem,
                        message = "Confirma el tipo de cambio antes de guardar cuentas en USD."
                    )

                is RegisterAllDueOutcome.Registered -> {
                    val label = if (outcome.count == 1) {
                        "Se registró 1 cuenta fija pendiente."
                    } else {
                        "Se registraron ${outcome.count} cuentas fijas pendientes."
                    }
                    RecurringRegisterAllResult.Registered(label)
                }
            }
        } finally {
            isRegisteringAllRecurring = false
        }
    }

    fun buildPrefillState(
        state: NuevoGastoUiState,
        item: EvaluatedRecurringExpense
    ): NuevoGastoUiState {
        val entity = item.entity
        val moneda = Moneda.fromCode(entity.moneda)
        val rawModo = ModoReparto.fromSheetValue(entity.modoReparto)
        val safeModo = when (rawModo) {
            ModoReparto.IGUALES, ModoReparto.CIEN_COMUN, ModoReparto.PERSONAL -> rawModo
            else -> ModoReparto.IGUALES
        }
        val amountText = NuevoGastoFormHelpers.formatAmountForInput(moneda, entity.montoOriginal)
        val resolvedCategory = state.expenseCategories
            .firstOrNull { it.equals(entity.categoria, ignoreCase = true) }
            ?: entity.categoria
        val resolvedPayer = entity.pagadoPor.trim()
            .takeIf { candidate ->
                candidate.isNotBlank() &&
                    (
                        state.integrantes.isEmpty() ||
                            state.integrantes.any {
                                it.email.equals(candidate, ignoreCase = true)
                            }
                        )
            }
            ?: state.pagadoPorEmail
        return state.copy(
            tipoMovimiento = TipoMovimiento.GASTO,
            fechaIso = DateTimeUtils.formatLocalDate(item.dueDate),
            descripcion = entity.descripcion,
            categoria = resolvedCategory,
            moneda = moneda,
            montoInput = amountText,
            modoReparto = safeModo,
            pagadoPorEmail = resolvedPayer,
            appliedRecurringExpenseId = entity.id,
            validationError = null
        )
    }

    suspend fun skipForMonth(item: EvaluatedRecurringExpense): RecurringUndoAction.UndoSkip {
        val outcome = recurringExpenseRepository.skipForMonth(item)
        return RecurringUndoAction.UndoSkip(
            message = "\"${outcome.descripcion}\" omitida este mes.",
            entityId = outcome.entityId,
            previousSkippedMesAnio = outcome.previousSkippedMesAnio
        )
    }

    suspend fun undoSkip(action: RecurringUndoAction.UndoSkip) {
        recurringExpenseRepository.undoSkip(
            entityId = action.entityId,
            previousSkippedMesAnio = action.previousSkippedMesAnio
        )
    }
}
