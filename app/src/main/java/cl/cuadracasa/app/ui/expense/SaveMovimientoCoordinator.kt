package cl.cuadracasa.app.ui.expense

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.data.local.BankSuggestionRepository
import cl.cuadracasa.app.data.local.PendingMovimientosRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.RecurringExpenseRepository
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.logic.AmountExpressionEvaluator
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.common.formatUserFacingError
import java.time.YearMonth
import java.util.UUID
import javax.inject.Inject
import kotlin.math.roundToLong
import kotlinx.coroutines.CancellationException

sealed interface SaveMovimientoResult {
    data class MissingEmail(val message: String) : SaveMovimientoResult
    data class ValidationError(val message: String) : SaveMovimientoResult
    data class DuplicateDetected(val warning: DuplicateMovementWarning) : SaveMovimientoResult
    data class SavedExpenseOrIncome(val message: String) : SaveMovimientoResult
    data class SavedTransfer(val message: String) : SaveMovimientoResult
}

private sealed interface ExpenseBuildCheck {
    data class Invalid(val result: SaveMovimientoResult) : ExpenseBuildCheck
    data class Ready(val movimiento: Movimiento) : ExpenseBuildCheck
}

private sealed interface TransferBuildCheck {
    data class Invalid(val result: SaveMovimientoResult) : TransferBuildCheck
    data class Ready(val movimientos: List<Movimiento>) : TransferBuildCheck
}

class SaveMovimientoCoordinator internal constructor(
    private val pendingMovimientosRepository: PendingMovimientosRepository,
    private val dismissSuggestion: suspend (Long) -> Unit,
    private val markRecurringApplied: suspend (String, String) -> Unit,
    private val recordCategoryForDescription: suspend (String, String) -> Unit,
    private val enqueueSync: () -> Unit
) {
    @Inject
    constructor(
        pendingMovimientosRepository: PendingMovimientosRepository,
        bankSuggestionRepository: BankSuggestionRepository,
        recurringExpenseRepository: RecurringExpenseRepository,
        preferencesRepository: PreferencesRepository,
        syncScheduler: SyncScheduler
    ) : this(
        pendingMovimientosRepository = pendingMovimientosRepository,
        dismissSuggestion = bankSuggestionRepository::dismiss,
        markRecurringApplied = { id, mesAnio ->
            recurringExpenseRepository.markApplied(id = id, mesAnio = mesAnio)
        },
        recordCategoryForDescription = { description, category ->
            preferencesRepository.recordCategoryForDescription(
                description = description,
                category = category
            )
        },
        enqueueSync = syncScheduler::enqueueSync
    )

    private val recentSavedFingerprints = LinkedHashSet<String>()

    fun clearRecentFingerprints() {
        recentSavedFingerprints.clear()
    }

    suspend fun saveExpenseOrIncome(
        state: NuevoGastoUiState,
        bypassDuplicateCheck: Boolean
    ): SaveMovimientoResult {
        val movimiento = when (val check = buildExpenseOrIncome(state)) {
            is ExpenseBuildCheck.Invalid -> return check.result
            is ExpenseBuildCheck.Ready -> check.movimiento
        }
        val fingerprint = NuevoGastoFormHelpers.buildMovementFingerprint(
            fecha = movimiento.fecha,
            montoClp = movimiento.montoClp,
            descripcion = movimiento.descripcion,
            tipoMovimiento = movimiento.tipoMovimiento.sheetValue
        )
        return try {
            if (!bypassDuplicateCheck && isDuplicateMovement(movimiento, fingerprint)) {
                return SaveMovimientoResult.DuplicateDetected(
                    DuplicateMovementWarning(
                        descripcion = movimiento.descripcion,
                        montoClp = movimiento.montoClp,
                        fechaIso = movimiento.fecha
                    )
                )
            }
            persistExpenseOrIncome(
                movimiento = movimiento,
                appliedSuggestionId = state.appliedSuggestionId,
                appliedRecurringExpenseId = state.appliedRecurringExpenseId
            )
            rememberFingerprint(fingerprint)
            recordCategoryForDescription(movimiento.descripcion, movimiento.categoria)
            enqueueSync()
            val message = if (state.tipoMovimiento == TipoMovimiento.INGRESO) {
                "Ingreso guardado. Sincronización encolada."
            } else {
                "Gasto guardado. Sincronización encolada."
            }
            SaveMovimientoResult.SavedExpenseOrIncome(message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SaveMovimientoResult.ValidationError(
                formatUserFacingError(
                    error = e,
                    fallback = "No se pudo guardar el movimiento localmente."
                )
            )
        }
    }

    suspend fun saveTransfer(state: NuevoGastoUiState): SaveMovimientoResult {
        val movimientos = when (val check = buildTransferMovimientos(state)) {
            is TransferBuildCheck.Invalid -> return check.result
            is TransferBuildCheck.Ready -> check.movimientos
        }
        return try {
            pendingMovimientosRepository.insertAll(movimientos)
            enqueueSync()
            val message = if (movimientos.size == 1) {
                "Transferencia guardada. Sincronización encolada."
            } else {
                "${movimientos.size} transferencias guardadas. Sincronización encolada."
            }
            SaveMovimientoResult.SavedTransfer(message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SaveMovimientoResult.ValidationError(
                formatUserFacingError(
                    error = e,
                    fallback = "No se pudo guardar el movimiento localmente."
                )
            )
        }
    }

    private suspend fun isDuplicateMovement(movimiento: Movimiento, fingerprint: String): Boolean {
        if (fingerprint in recentSavedFingerprints) return true
        return pendingMovimientosRepository.hasMatchingRecent(
            fecha = movimiento.fecha,
            montoClp = movimiento.montoClp,
            descripcion = movimiento.descripcion,
            tipoMovimiento = movimiento.tipoMovimiento
        )
    }

    private suspend fun persistExpenseOrIncome(
        movimiento: Movimiento,
        appliedSuggestionId: Long?,
        appliedRecurringExpenseId: String?
    ) {
        pendingMovimientosRepository.insert(movimiento) {
            if (appliedSuggestionId != null) {
                dismissSuggestion(appliedSuggestionId)
            }
            if (appliedRecurringExpenseId != null) {
                markRecurringApplied(
                    appliedRecurringExpenseId,
                    YearMonth.from(DateTimeUtils.todaySantiago()).toString()
                )
            }
        }
    }

    private fun rememberFingerprint(fingerprint: String) {
        recentSavedFingerprints.add(fingerprint)
        if (recentSavedFingerprints.size > NuevoGastoFormHelpers.MAX_RECENT_FINGERPRINTS) {
            val iter = recentSavedFingerprints.iterator()
            if (iter.hasNext()) {
                iter.next()
                iter.remove()
            }
        }
    }

    private fun buildExpenseOrIncome(state: NuevoGastoUiState): ExpenseBuildCheck {
        val isIngreso = state.tipoMovimiento == TipoMovimiento.INGRESO
        val basicError = validateBasicExpenseFields(state, isIngreso)
        if (basicError != null) return ExpenseBuildCheck.Invalid(basicError)

        val pagadoPor = state.pagadoPorEmail.trim()
        val effectiveModoReparto = if (isIngreso) ModoReparto.INGRESO else state.modoReparto
        val integrantes = state.integrantes.ifEmpty {
            listOf(Integrante(state.userEmail, state.userName))
        }
        val detalleReparto = try {
            val manualPercentages = state.porcentajesInput.mapValues { (_, str) ->
                ValidationUtils.parseNumber(str) ?: 0.0
            }
            RepartoCalculator.calcularDetalleReparto(
                modo = effectiveModoReparto,
                integrantes = integrantes,
                pagadoPorEmail = pagadoPor,
                porcentajesManuales = manualPercentages
            )
        } catch (e: IllegalArgumentException) {
            return ExpenseBuildCheck.Invalid(
                SaveMovimientoResult.ValidationError(e.message ?: "Revisa el reparto.")
            )
        }

        val montoOriginal = state.montoOriginalParsed
        val tipoCambio = state.tipoCambioEffective
        val montoClp = resolveValidClpAmount(montoOriginal, tipoCambio)
            ?: return ExpenseBuildCheck.Invalid(
                SaveMovimientoResult.ValidationError(
                    resolveClpAmountError(montoOriginal, tipoCambio)
                )
            )

        return ExpenseBuildCheck.Ready(
            Movimiento(
                idUuid = UUID.randomUUID().toString(),
                fecha = state.fechaIso,
                mesAnio = DateTimeUtils.deriveMesAnio(state.fechaIso),
                pagadoPor = pagadoPor,
                categoria = state.categoria,
                descripcion = state.descripcion.trim(),
                moneda = state.moneda,
                montoOriginal = montoOriginal,
                tipoCambio = tipoCambio,
                montoClp = montoClp,
                modoReparto = effectiveModoReparto,
                detalleRepartoJson = RepartoCalculator.toJson(detalleReparto),
                registradoPor = state.userEmail.trim(),
                tipoMovimiento = state.tipoMovimiento
            )
        )
    }

    private fun validateBasicExpenseFields(
        state: NuevoGastoUiState,
        isIngreso: Boolean
    ): SaveMovimientoResult? = when {
        state.userEmail.isBlank() -> SaveMovimientoResult.MissingEmail(
            "Necesitas un correo configurado para registrar movimientos."
        )

        state.montoOriginalParsed <= 0.0 -> SaveMovimientoResult.ValidationError(
            "Ingresa un monto válido mayor a 0."
        )

        state.tipoCambioEffective <= 0.0 -> SaveMovimientoResult.ValidationError(
            "Ingresa un tipo de cambio válido mayor a 0."
        )

        state.pagadoPorEmail.trim().isBlank() -> SaveMovimientoResult.ValidationError(
            if (isIngreso) {
                "Selecciona quién recibió o aportó el ingreso."
            } else {
                "Selecciona quién pagó el gasto."
            }
        )

        state.descripcion.isBlank() -> SaveMovimientoResult.ValidationError(
            if (isIngreso) {
                "Ingresa una descripción del ingreso."
            } else {
                "Ingresa una descripción del gasto."
            }
        )

        else -> null
    }

    private fun buildTransferMovimientos(state: NuevoGastoUiState): TransferBuildCheck {
        val headerError = validateTransferHeader(state)
        if (headerError != null) return TransferBuildCheck.Invalid(headerError)

        val remitente = state.pagadoPorEmail.trim()
        val recipients = state.selectedTransferRecipients
        val tipoCambio = state.tipoCambioEffective
        val mesAnio = DateTimeUtils.deriveMesAnio(state.fechaIso)
        val isMulti = recipients.size >= 2
        val movimientos = mutableListOf<Movimiento>()

        for (recipient in recipients) {
            val rawInput = if (isMulti) {
                state.transferRecipientAmounts[recipient.email].orEmpty()
            } else {
                state.montoInput
            }
            val montoOriginal = parseRawAmount(rawInput, state.moneda)
            if (montoOriginal <= 0.0) {
                val msg = if (isMulti) {
                    "Ingresa un monto válido mayor a 0 para ${recipient.displayName}."
                } else {
                    "Ingresa un monto válido mayor a 0."
                }
                return TransferBuildCheck.Invalid(SaveMovimientoResult.ValidationError(msg))
            }
            val montoClp = resolveValidClpAmount(montoOriginal, tipoCambio)
                ?: return TransferBuildCheck.Invalid(
                    SaveMovimientoResult.ValidationError(
                        resolveClpAmountError(montoOriginal, tipoCambio)
                    )
                )
            val descripcion = state.descripcion.trim()
                .ifBlank { "Transferencia a ${recipient.displayName}" }
            movimientos.add(
                Movimiento(
                    idUuid = UUID.randomUUID().toString(),
                    fecha = state.fechaIso,
                    mesAnio = mesAnio,
                    pagadoPor = remitente,
                    categoria = Constants.CATEGORY_TRANSFERENCIA,
                    descripcion = descripcion,
                    moneda = state.moneda,
                    montoOriginal = montoOriginal,
                    tipoCambio = tipoCambio,
                    montoClp = montoClp,
                    modoReparto = ModoReparto.TRANSFERENCIA,
                    detalleRepartoJson = RepartoCalculator.toJson(
                        linkedMapOf(recipient.email.trim() to 100.0)
                    ),
                    registradoPor = state.userEmail.trim(),
                    tipoMovimiento = TipoMovimiento.TRANSFERENCIA
                )
            )
        }
        return TransferBuildCheck.Ready(movimientos)
    }

    private fun validateTransferHeader(state: NuevoGastoUiState): SaveMovimientoResult? = when {
        state.userEmail.isBlank() -> SaveMovimientoResult.MissingEmail(
            "Necesitas un correo configurado para registrar movimientos."
        )

        state.pagadoPorEmail.trim().isBlank() -> SaveMovimientoResult.ValidationError(
            "Selecciona el remitente (quien paga)."
        )

        state.selectedTransferRecipients.isEmpty() -> SaveMovimientoResult.ValidationError(
            "Selecciona al menos un receptor (quien recibe)."
        )

        state.tipoCambioEffective <= 0.0 -> SaveMovimientoResult.ValidationError(
            "Ingresa un tipo de cambio válido mayor a 0."
        )

        else -> null
    }

    private fun parseRawAmount(rawInput: String, moneda: Moneda): Double =
        if (moneda == Moneda.CLP) {
            AmountExpressionEvaluator.evaluateClpExpression(rawInput)?.toDouble() ?: 0.0
        } else {
            ValidationUtils.parseNumber(rawInput) ?: 0.0
        }

    private fun resolveValidClpAmount(montoOriginal: Double, tipoCambio: Double): Long? {
        val raw = montoOriginal * tipoCambio
        if (!raw.isFinite() || raw > Long.MAX_VALUE.toDouble()) return null
        val clp = raw.roundToLong()
        return clp.takeIf { it > 0L }
    }

    private fun resolveClpAmountError(montoOriginal: Double, tipoCambio: Double): String {
        val raw = montoOriginal * tipoCambio
        return if (!raw.isFinite() || raw > Long.MAX_VALUE.toDouble()) {
            "El monto equivalente en CLP es demasiado grande."
        } else {
            "El monto equivalente en CLP debe ser mayor a \$0."
        }
    }
}
