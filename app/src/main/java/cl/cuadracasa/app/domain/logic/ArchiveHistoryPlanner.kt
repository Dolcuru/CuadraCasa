package cl.cuadracasa.app.domain.logic

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.LiquidacionData
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.SaldoIntegrante
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs

enum class ArchiveProgressStep(val stepIndex: Int, val totalSteps: Int, val label: String) {
    PREPARING_SHEET(1, 5, "Preparando pestaña histórica…"),
    COPYING_ROWS(2, 5, "Copiando movimientos históricos…"),
    VERIFYING_ARCHIVE(3, 5, "Verificando filas copiadas…"),
    CLEANING_SOURCE(4, 5, "Limpiando Movimientos activos…"),
    UPDATING_LIQUIDACION(5, 5, "Actualizando Liquidación…")
}

data class ArchiveExecutionResult(
    val targetSheetTitle: String,
    val archivedCount: Int,
    val skippedAlreadyArchivedCount: Int,
    val deletedFromSourceCount: Int,
    val remainingCount: Int
)

data class ArchiveYearSummary(
    val year: Int,
    val count: Int,
    val gastosCount: Int,
    val ingresosCount: Int,
    val transferenciasCount: Int
)

sealed interface ArchiveBlocker {
    data class PendingLocalMovimientos(val count: Int) : ArchiveBlocker

    data object SyncInProgress : ArchiveBlocker

    data class MissingEqualSplitDetails(val count: Int) : ArchiveBlocker

    data class DuplicateUuids(val count: Int) : ArchiveBlocker

    data class UnsettledGlobalBalance(
        val maxAbsBalanceClp: Long,
        val unsettledMembers: List<SaldoIntegrante>
    ) : ArchiveBlocker

    data class CrossYearSettlementBalance(
        val maxAbsBalanceClp: Long,
        val remainingUnsettledMembers: List<SaldoIntegrante>
    ) : ArchiveBlocker

    data object NoArchivableYears : ArchiveBlocker

    data object NoMovimientosInSelection : ArchiveBlocker
}

data class ArchivePlan(
    val totalActiveCount: Int,
    val isRecommended: Boolean,
    val maxEligibleClosedYear: Int,
    val archivableYears: List<ArchiveYearSummary>,
    val selectedCutoffYear: Int?,
    val targetSheetTitle: String?,
    val movimientosToArchive: List<Movimiento>,
    val remainingMovimientos: List<Movimiento>,
    val remainingLiquidacion: LiquidacionData,
    val blockers: List<ArchiveBlocker>,
    val archivedGastosCount: Int,
    val archivedIngresosCount: Int,
    val archivedTransferenciasCount: Int
) {
    val canArchive: Boolean
        get() = blockers.isEmpty() &&
            movimientosToArchive.isNotEmpty() &&
            !targetSheetTitle.isNullOrBlank()
}

/**
 * Planificador puro para archivar movimientos de años cerrados desde `Movimientos`
 * hacia pestañas históricas (`Historico_YYYY` o `Historico_YYYY_YYYY`).
 */
object ArchiveHistoryPlanner {
    val HISTORICO_TITLE_REGEX = Regex("^Historico_\\d{4}(_\\d{4})?$")

    private const val BALANCE_TOLERANCE_CLP = 0L
    private const val MIN_VALID_YEAR = 1990
    private const val MAX_VALID_YEAR = 2150

    private val MES_ANIO_REGEX = Regex("^(\\d{4})[-/](\\d{2})$")

    /**
     * Último año calendario cerrado elegible para archivo.
     * Mantiene intacto el año actual y el año del mes anterior (p. ej. en enero
     * todavía no se permite archivar el año recién terminado).
     */
    fun computeMaxEligibleClosedYear(today: LocalDate = DateTimeUtils.todaySantiago()): Int =
        minOf(today.year, YearMonth.from(today).minusMonths(1).year) - 1

    /**
     * Extrae el año válido (1990..2150) desde `mesAnio`, o en su defecto desde `fecha`.
     * Devuelve `null` para filas sin `idUuid` o con fechas/años inválidos para que nunca
     * sean incluidas en un archivo automático.
     */
    fun resolveYear(movimiento: Movimiento): Int? {
        if (movimiento.idUuid.isBlank()) return null
        parseYearFromMesAnio(movimiento.mesAnio)?.let { return it }
        val derivedMesAnio = runCatching { DateTimeUtils.deriveMesAnio(movimiento.fecha) }
            .getOrNull()
            ?: return null
        return parseYearFromMesAnio(derivedMesAnio)
    }

    /**
     * Construye el título de pestaña histórica para una lista de años válidos.
     */
    fun buildTargetSheetTitle(years: List<Int>): String? {
        val validYears = years.filter { it in MIN_VALID_YEAR..MAX_VALID_YEAR }
        if (validYears.isEmpty()) return null
        val minYear = validYears.min()
        val maxYear = validYears.max()
        return if (minYear == maxYear) {
            "${Constants.SHEET_HISTORICO_PREFIX}$minYear"
        } else {
            "${Constants.SHEET_HISTORICO_PREFIX}${minYear}_$maxYear"
        }
    }

    fun hasArchivableClosedYears(
        movimientos: List<Movimiento>,
        today: LocalDate = DateTimeUtils.todaySantiago()
    ): Boolean {
        val maxEligibleYear = computeMaxEligibleClosedYear(today)
        return movimientos.any { mov ->
            val year = resolveYear(mov)
            year != null && year in MIN_VALID_YEAR..maxEligibleYear
        }
    }

    /**
     * Sugiere el año de corte más reciente cuyos movimientos restantes queden saldados
     * (saldoNetoClp == 0 CLP). Si ninguno cumple, devuelve el mayor año elegible para
     * que la interfaz muestre el bloqueo real.
     */
    fun suggestDefaultCutoffYear(
        allMovimientos: List<Movimiento>,
        integrantes: List<Integrante>,
        today: LocalDate = DateTimeUtils.todaySantiago()
    ): Int? {
        val maxEligibleYear = computeMaxEligibleClosedYear(today)
        val yearsByMov = allMovimientos.map { it to resolveYear(it) }
        val candidateYearsDesc = yearsByMov
            .mapNotNull { (_, year) -> year?.takeIf { it <= maxEligibleYear } }
            .distinct()
            .sortedDescending()
        return findDefaultCutoffYear(yearsByMov, integrantes, candidateYearsDesc)
    }

    fun plan(
        allMovimientos: List<Movimiento>,
        integrantes: List<Integrante>,
        pendingCount: Int,
        isSyncInProgress: Boolean,
        selectedCutoffYear: Int? = null,
        today: LocalDate = DateTimeUtils.todaySantiago()
    ): ArchivePlan {
        val maxEligibleYear = computeMaxEligibleClosedYear(today)
        val yearsByMov = allMovimientos.map { it to resolveYear(it) }

        val archivableByYear = LinkedHashMap<Int, MutableList<Movimiento>>()
        for ((mov, year) in yearsByMov) {
            if (year != null && year <= maxEligibleYear) {
                archivableByYear.getOrPut(year) { mutableListOf() }.add(mov)
            }
        }

        val archivableYears = archivableByYear.keys
            .sorted()
            .map { year ->
                val list = archivableByYear.getValue(year)
                ArchiveYearSummary(
                    year = year,
                    count = list.size,
                    gastosCount = list.count { it.tipoMovimiento == TipoMovimiento.GASTO },
                    ingresosCount = list.count { it.tipoMovimiento == TipoMovimiento.INGRESO },
                    transferenciasCount = list.count {
                        it.tipoMovimiento == TipoMovimiento.TRANSFERENCIA
                    }
                )
            }

        val effectiveCutoffYear = when {
            archivableYears.isEmpty() -> null

            selectedCutoffYear != null && archivableYears.any { it.year == selectedCutoffYear } ->
                selectedCutoffYear

            else -> findDefaultCutoffYear(
                yearsByMov = yearsByMov,
                integrantes = integrantes,
                candidateYearsDesc = archivableYears.map { it.year }.sortedDescending()
            )
        }

        val movimientosToArchive = ArrayList<Movimiento>()
        val remainingMovimientos = ArrayList<Movimiento>(allMovimientos.size)
        val archivedYearsSet = sortedSetOf<Int>()

        for ((mov, year) in yearsByMov) {
            val shouldArchive = year != null &&
                effectiveCutoffYear != null &&
                year <= effectiveCutoffYear &&
                year <= maxEligibleYear
            if (shouldArchive) {
                movimientosToArchive.add(mov)
                archivedYearsSet.add(year)
            } else {
                remainingMovimientos.add(mov)
            }
        }

        val targetSheetTitle = buildTargetSheetTitle(archivedYearsSet.toList())
        val globalLiquidacion = LiquidacionCalculator.calcular(integrantes, allMovimientos)
        val remainingLiquidacion = LiquidacionCalculator.calcular(integrantes, remainingMovimientos)

        val blockers = buildList {
            if (pendingCount > 0) {
                add(ArchiveBlocker.PendingLocalMovimientos(pendingCount))
            }
            if (isSyncInProgress) {
                add(ArchiveBlocker.SyncInProgress)
            }
            val missingEqualSplit = LiquidacionCalculator
                .findMissingEqualSplitMovimientos(allMovimientos)
            if (missingEqualSplit.isNotEmpty()) {
                add(ArchiveBlocker.MissingEqualSplitDetails(missingEqualSplit.size))
            }
            val uuidCounts = HashMap<String, Int>(allMovimientos.size)
            for (mov in allMovimientos) {
                val normalized = mov.idUuid.trim().lowercase(Locale.ROOT)
                if (normalized.isNotBlank()) {
                    uuidCounts[normalized] = (uuidCounts[normalized] ?: 0) + 1
                }
            }
            val duplicateArchiveUuids = movimientosToArchive
                .asSequence()
                .map { it.idUuid.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotBlank() && (uuidCounts[it] ?: 0) > 1 }
                .distinct()
                .count()
            if (duplicateArchiveUuids > 0) {
                add(ArchiveBlocker.DuplicateUuids(duplicateArchiveUuids))
            }
            val globalUnsettled = globalLiquidacion.saldos.filter {
                abs(it.saldoNetoClp) > BALANCE_TOLERANCE_CLP
            }
            if (globalUnsettled.isNotEmpty()) {
                add(
                    ArchiveBlocker.UnsettledGlobalBalance(
                        maxAbsBalanceClp = globalUnsettled.maxOf { abs(it.saldoNetoClp) },
                        unsettledMembers = globalUnsettled
                    )
                )
            }
            val remainingUnsettled = remainingLiquidacion.saldos.filter {
                abs(it.saldoNetoClp) > BALANCE_TOLERANCE_CLP
            }
            // Solo reportar descuadre entre años cuando el saldo global ya está en $0
            // para evitar dos bloqueos contradictorios al usuario.
            if (
                movimientosToArchive.isNotEmpty() &&
                globalUnsettled.isEmpty() &&
                remainingUnsettled.isNotEmpty()
            ) {
                add(
                    ArchiveBlocker.CrossYearSettlementBalance(
                        maxAbsBalanceClp = remainingUnsettled.maxOf { abs(it.saldoNetoClp) },
                        remainingUnsettledMembers = remainingUnsettled
                    )
                )
            }
            if (archivableYears.isEmpty()) {
                add(ArchiveBlocker.NoArchivableYears)
            } else if (movimientosToArchive.isEmpty()) {
                add(ArchiveBlocker.NoMovimientosInSelection)
            }
        }

        return ArchivePlan(
            totalActiveCount = allMovimientos.size,
            isRecommended = allMovimientos.size >= Constants.ARCHIVE_RECOMMENDED_ROW_THRESHOLD,
            maxEligibleClosedYear = maxEligibleYear,
            archivableYears = archivableYears,
            selectedCutoffYear = effectiveCutoffYear,
            targetSheetTitle = targetSheetTitle,
            movimientosToArchive = movimientosToArchive,
            remainingMovimientos = remainingMovimientos,
            remainingLiquidacion = remainingLiquidacion,
            blockers = blockers,
            archivedGastosCount = movimientosToArchive.count {
                it.tipoMovimiento == TipoMovimiento.GASTO
            },
            archivedIngresosCount = movimientosToArchive.count {
                it.tipoMovimiento == TipoMovimiento.INGRESO
            },
            archivedTransferenciasCount = movimientosToArchive.count {
                it.tipoMovimiento == TipoMovimiento.TRANSFERENCIA
            }
        )
    }

    private fun findDefaultCutoffYear(
        yearsByMov: List<Pair<Movimiento, Int?>>,
        integrantes: List<Integrante>,
        candidateYearsDesc: List<Int>
    ): Int? {
        if (candidateYearsDesc.isEmpty()) return null
        val activeMembers = integrantes
            .filter { it.email.isNotBlank() }
            .distinctBy { it.email.trim().lowercase(Locale.ROOT) }
            .take(Constants.MAX_HOUSEHOLD_MEMBERS)
        if (activeMembers.isEmpty()) return candidateYearsDesc.first()

        val emailKeyToIndex = activeMembers.withIndex().associate { (index, member) ->
            member.email.trim().lowercase(Locale.ROOT) to index
        }
        val memberCount = activeMembers.size

        // Acumula pagado y corresponde por año en una sola pasada O(N) para evitar
        // re-parsear JSON de 8.000+ movimientos por cada año candidato.
        val pagadoByYear = HashMap<Int?, LongArray>()
        val correspondeByYear = HashMap<Int?, LongArray>()
        yearsByMov.forEach { (mov, year) ->
            accumulateArchiveYearMovement(
                mov = mov,
                year = year,
                activeMembers = activeMembers,
                emailKeyToIndex = emailKeyToIndex,
                pagadoByYear = pagadoByYear,
                correspondeByYear = correspondeByYear
            )
        }

        val allYearsKeys = (pagadoByYear.keys + correspondeByYear.keys).toSet()
        return candidateYearsDesc.firstOrNull { candidate ->
            isRemainingBalancedForCutoff(
                candidate = candidate,
                memberCount = memberCount,
                allYearsKeys = allYearsKeys,
                pagadoByYear = pagadoByYear,
                correspondeByYear = correspondeByYear
            )
        } ?: candidateYearsDesc.first()
    }

    private fun accumulateArchiveYearMovement(
        mov: Movimiento,
        year: Int?,
        activeMembers: List<Integrante>,
        emailKeyToIndex: Map<String, Int>,
        pagadoByYear: MutableMap<Int?, LongArray>,
        correspondeByYear: MutableMap<Int?, LongArray>
    ) {
        if (mov.tipoMovimiento != TipoMovimiento.GASTO &&
            mov.tipoMovimiento != TipoMovimiento.TRANSFERENCIA
        ) {
            return
        }
        val payerIndex = emailKeyToIndex[mov.pagadoPor.trim().lowercase(Locale.ROOT)]
        val parsedDetalle = RepartoCalculator.fromJson(mov.detalleRepartoJson)
        val effectiveDetalle = when {
            parsedDetalle.isNotEmpty() -> parsedDetalle

            mov.tipoMovimiento == TipoMovimiento.GASTO &&
                mov.modoReparto == cl.cuadracasa.app.domain.model.ModoReparto.PERSONAL &&
                payerIndex != null -> mapOf(activeMembers[payerIndex].email.trim() to 100.0)

            else -> return
        }

        val memberCount = activeMembers.size
        val pagadoArr = pagadoByYear.getOrPut(year) { LongArray(memberCount) }
        val correspondeArr = correspondeByYear.getOrPut(year) { LongArray(memberCount) }
        if (payerIndex != null) {
            pagadoArr[payerIndex] += mov.montoClp
        }
        RepartoCalculator.distribuirMovimientoClp(mov, effectiveDetalle)
            .forEach { (emailLower, shareClp) ->
                emailKeyToIndex[emailLower]?.let { memberIdx ->
                    correspondeArr[memberIdx] += shareClp
                }
            }
    }

    private fun isRemainingBalancedForCutoff(
        candidate: Int,
        memberCount: Int,
        allYearsKeys: Set<Int?>,
        pagadoByYear: Map<Int?, LongArray>,
        correspondeByYear: Map<Int?, LongArray>
    ): Boolean {
        val remPagado = LongArray(memberCount)
        val remCorresponde = LongArray(memberCount)
        allYearsKeys
            .filter { yearKey -> yearKey == null || yearKey > candidate }
            .forEach { yearKey ->
                pagadoByYear[yearKey]?.let { arr ->
                    for (i in 0 until memberCount) remPagado[i] += arr[i]
                }
                correspondeByYear[yearKey]?.let { arr ->
                    for (i in 0 until memberCount) remCorresponde[i] += arr[i]
                }
            }
        return (0 until memberCount).all { i ->
            abs(remPagado[i] - remCorresponde[i]) <= BALANCE_TOLERANCE_CLP
        }
    }

    private fun parseYearFromMesAnio(rawMesAnio: String): Int? {
        val match = MES_ANIO_REGEX.matchEntire(rawMesAnio.trim()) ?: return null
        val year = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        if (month !in 1..12) return null
        return year.takeIf { it in MIN_VALID_YEAR..MAX_VALID_YEAR }
    }
}
