package cl.cuadracasa.app.ui.expense

import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.BankSuggestionRepository
import cl.cuadracasa.app.data.local.RegisterBankSuggestionsBatchOutcome
import cl.cuadracasa.app.data.local.RegisteredSuggestionEntry
import cl.cuadracasa.app.data.local.UndoBankSuggestionsBatchOutcome
import cl.cuadracasa.app.data.local.db.BankSuggestionEntity
import cl.cuadracasa.app.data.remote.MindicadorClient
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow

data class BankSuggestionsBatchUndo(
    val message: String,
    val entries: List<RegisteredSuggestionEntry>
)

sealed interface BankSuggestionsRegisterResult {
    data object Ignored : BankSuggestionsRegisterResult
    data class MissingEmail(val message: String) : BankSuggestionsRegisterResult
    data class ValidationError(val message: String) : BankSuggestionsRegisterResult
    data object Empty : BankSuggestionsRegisterResult
    data class Registered(val undo: BankSuggestionsBatchUndo) : BankSuggestionsRegisterResult
}

private sealed interface BatchPlanCheck {
    data class Abort(val result: BankSuggestionsRegisterResult) : BatchPlanCheck
    data class Ready(val pagadoPor: String, val modoReparto: ModoReparto, val detalleJson: String) :
        BatchPlanCheck
}

class BankSuggestionsCoordinator internal constructor(
    private val bankSuggestionRepository: BankSuggestionRepository,
    private val fetchUsdRate: suspend () -> Double?
) {
    @Inject
    constructor(
        bankSuggestionRepository: BankSuggestionRepository,
        mindicadorClient: MindicadorClient
    ) : this(
        bankSuggestionRepository = bankSuggestionRepository,
        fetchUsdRate = { mindicadorClient.getUsdToClpRate().rate }
    )
    fun observeAll(): Flow<List<BankSuggestionEntity>> = bankSuggestionRepository.observeAll()

    fun buildAppliedState(
        state: NuevoGastoUiState,
        suggestion: BankSuggestionEntity,
        categoryHistory: Map<String, String>
    ): Pair<NuevoGastoUiState, Moneda> {
        val targetMoneda = Moneda.fromCode(suggestion.moneda)
        val formattedAmount = NuevoGastoFormHelpers.formatAmountForInput(
            moneda = targetMoneda,
            amount = suggestion.montoOriginal
        )
        val expenseCategory = NuevoGastoFormHelpers.resolveExpenseCategory(
            description = suggestion.descripcion,
            history = categoryHistory,
            state = state
        )
        val updated = state.copy(
            tipoMovimiento = TipoMovimiento.GASTO,
            categoria = expenseCategory,
            fechaIso = suggestion.fechaIso,
            descripcion = suggestion.descripcion,
            montoInput = formattedAmount,
            appliedSuggestionId = suggestion.id,
            validationError = null
        )
        return updated to targetMoneda
    }

    suspend fun dismiss(suggestionId: Long) {
        bankSuggestionRepository.dismiss(suggestionId)
    }

    suspend fun restore(suggestion: BankSuggestionEntity) {
        bankSuggestionRepository.restore(suggestion)
    }

    suspend fun registerAll(
        state: NuevoGastoUiState,
        categoryHistory: Map<String, String>
    ): BankSuggestionsRegisterResult {
        val plan = when (val check = validateBatchPlan(state)) {
            is BatchPlanCheck.Abort -> return check.result
            is BatchPlanCheck.Ready -> check
        }

        return try {
            val suggestions = state.bankSuggestions
            val usdRate = resolveBatchUsdRate(suggestions, state.tipoCambioInput)
                ?: return BankSuggestionsRegisterResult.ValidationError(
                    "No se pudo obtener el tipo de cambio USD para registrar compras en dólares."
                )

            when (
                val outcome = bankSuggestionRepository.registerAll(
                    suggestions = suggestions,
                    pagadoPor = plan.pagadoPor,
                    registradoPor = state.userEmail.trim(),
                    modoReparto = plan.modoReparto,
                    detalleRepartoJson = plan.detalleJson,
                    usdRate = usdRate,
                    categoryHistory = categoryHistory,
                    expenseCategories = state.expenseCategories
                )
            ) {
                RegisterBankSuggestionsBatchOutcome.Empty -> BankSuggestionsRegisterResult.Empty

                is RegisterBankSuggestionsBatchOutcome.Registered ->
                    BankSuggestionsRegisterResult.Registered(
                        BankSuggestionsBatchUndo(
                            message = "${outcome.entries.size} compras registradas. " +
                                "Sincronización encolada.",
                            entries = outcome.entries
                        )
                    )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            BankSuggestionsRegisterResult.ValidationError(
                e.message ?: "Error al registrar las notificaciones."
            )
        }
    }

    suspend fun undoRegisterAll(action: BankSuggestionsBatchUndo): String =
        when (val outcome = bankSuggestionRepository.undoRegisterAll(action.entries)) {
            UndoBankSuggestionsBatchOutcome.AlreadySynced ->
                "Los movimientos ya se sincronizaron en Google Sheets."

            is UndoBankSuggestionsBatchOutcome.Undone -> if (outcome.alreadySyncedCount > 0) {
                "Se deshicieron ${outcome.restoredCount} pendientes " +
                    "(${outcome.alreadySyncedCount} ya sincronizados en Sheets)."
            } else {
                "Registro masivo deshecho."
            }
        }

    private fun validateBatchPlan(state: NuevoGastoUiState): BatchPlanCheck {
        if (state.isSaving || state.bankSuggestions.size < 2) {
            return BatchPlanCheck.Abort(BankSuggestionsRegisterResult.Ignored)
        }
        if (state.userEmail.isBlank()) {
            return BatchPlanCheck.Abort(
                BankSuggestionsRegisterResult.MissingEmail(
                    "Necesitas un correo configurado para registrar movimientos."
                )
            )
        }
        val pagadoPor = state.pagadoPorEmail.ifBlank { state.userEmail }.trim()
        val modoReparto = if (state.integrantes.isEmpty()) {
            ModoReparto.PERSONAL
        } else {
            state.modoReparto.takeIf { it in ModoReparto.selectableModes } ?: ModoReparto.IGUALES
        }
        val porcentajesManuales = if (modoReparto == ModoReparto.PORCENTAJE) {
            state.integrantes.associate { member ->
                val raw = state.porcentajesInput[member.email].orEmpty()
                member.email to (ValidationUtils.parseNumber(raw) ?: 0.0)
            }
        } else {
            emptyMap()
        }
        val detalleReparto = try {
            RepartoCalculator.calcularDetalleReparto(
                modo = modoReparto,
                integrantes = state.integrantes,
                pagadoPorEmail = pagadoPor,
                porcentajesManuales = porcentajesManuales
            )
        } catch (e: IllegalArgumentException) {
            return BatchPlanCheck.Abort(
                BankSuggestionsRegisterResult.ValidationError(
                    e.message ?: "Revisa el reparto antes de registrar."
                )
            )
        }
        return BatchPlanCheck.Ready(
            pagadoPor = pagadoPor,
            modoReparto = modoReparto,
            detalleJson = RepartoCalculator.toJson(detalleReparto)
        )
    }

    private suspend fun resolveBatchUsdRate(
        suggestions: List<BankSuggestionEntity>,
        tipoCambioInput: String
    ): Double? {
        val hasUsd = suggestions.any { Moneda.fromCode(it.moneda) == Moneda.USD }
        if (!hasUsd) return 1.0
        val currentRate = ValidationUtils.parseNumber(tipoCambioInput)
        val resolved = if (currentRate != null && currentRate > 1.0) {
            currentRate
        } else {
            fetchUsdRate()
        }
        return resolved?.takeIf { it > 0.0 }
    }
}
