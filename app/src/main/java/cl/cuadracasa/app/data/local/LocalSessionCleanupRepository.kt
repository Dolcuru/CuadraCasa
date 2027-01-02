package cl.cuadracasa.app.data.local

import androidx.room.withTransaction
import cl.cuadracasa.app.core.DateTimeUtils
import cl.cuadracasa.app.data.local.db.CuadraCasaDatabase
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.receipt.ReceiptImageAnalyzer
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.widget.CuadraCasaWidgetUpdater
import javax.inject.Inject
import javax.inject.Singleton

data class BenchmarkSeedConfig(
    val spreadsheetId: String,
    val householdName: String,
    val userEmail: String,
    val partnerEmail: String,
    val userName: String
)

internal data class LocalSessionCleanupOps(
    val countPendingMovimientos: suspend () -> Int,
    val clearDatabase: suspend (clearRecurringExpenses: Boolean) -> Unit,
    val clearPreferences: suspend (clearAllPreferences: Boolean) -> Unit,
    val clearWidgetSnapshot: suspend () -> Unit,
    val clearTempCaches: suspend () -> Unit,
    val seedBenchmark: suspend (BenchmarkSeedConfig, List<PendingMovimientoEntity>) -> Unit
)

/**
 * Encapsula la frontera de limpieza y mantenimiento local (Room, DataStore, widget Glance y
 * cachés temporales) al cerrar sesión, restablecer la app o preparar sesiones locales de benchmark.
 */
@Singleton
class LocalSessionCleanupRepository internal constructor(private val ops: LocalSessionCleanupOps) {
    @Inject
    constructor(
        database: CuadraCasaDatabase,
        preferencesRepository: PreferencesRepository,
        widgetUpdater: CuadraCasaWidgetUpdater,
        csvExportRepository: CsvExportRepository,
        receiptImageAnalyzer: ReceiptImageAnalyzer,
        statementFileReader: StatementFileReader
    ) : this(
        LocalSessionCleanupOps(
            countPendingMovimientos = { database.pendingMovimientoDao().countPendingForSync() },
            clearDatabase = { clearRecurring ->
                database.withTransaction {
                    database.pendingMovimientoDao().deleteAll()
                    database.bankSuggestionDao().deleteAll()
                    database.billSplitDao().deleteAll()
                    if (clearRecurring) {
                        database.recurringExpenseDao().deleteAll()
                    }
                }
            },
            clearPreferences = { clearAll ->
                if (clearAll) {
                    preferencesRepository.clearAll()
                } else {
                    preferencesRepository.clearSession()
                }
            },
            clearWidgetSnapshot = { widgetUpdater.clearSnapshot() },
            clearTempCaches = {
                csvExportRepository.clearExportsCache()
                receiptImageAnalyzer.clearReceiptsCache()
                statementFileReader.clearStatementsCache()
            },
            seedBenchmark = { config, sampleMovimientos ->
                preferencesRepository.saveUserProfile(config.userEmail, config.userName)
                preferencesRepository.saveSpreadsheetId(
                    spreadsheetId = config.spreadsheetId,
                    householdName = config.householdName
                )
                database.pendingMovimientoDao().insertAll(sampleMovimientos)
            }
        )
    )

    suspend fun hasPendingMovimientos(): Boolean = ops.countPendingMovimientos() > 0

    suspend fun clearLocalSession(clearAllPreferences: Boolean) {
        ops.clearDatabase(clearAllPreferences)
        ops.clearPreferences(clearAllPreferences)
        ops.clearWidgetSnapshot()
        ops.clearTempCaches()
    }

    suspend fun seedBenchmarkOfflineData(config: BenchmarkSeedConfig) {
        ops.seedBenchmark(config, buildBenchmarkSampleMovimientos(config))
    }

    internal companion object {
        fun buildBenchmarkSampleMovimientos(
            config: BenchmarkSeedConfig
        ): List<PendingMovimientoEntity> {
            val todayIso = DateTimeUtils.todaySantiago().toString()
            val mesAnio = DateTimeUtils.currentMonthSantiago()
            val equalSplitJson =
                """{"${config.userEmail}":50.0,"${config.partnerEmail}":50.0}"""
            return listOf(
                PendingMovimientoEntity(
                    idUuid = "bench-mov-1",
                    fecha = todayIso,
                    mesAnio = mesAnio,
                    pagadoPor = config.userEmail,
                    categoria = "Supermercado",
                    descripcion = "Compra semanal benchmark",
                    moneda = Moneda.CLP.code,
                    montoOriginal = 64_900.0,
                    tipoCambio = 1.0,
                    montoClp = 64_900L,
                    modoReparto = ModoReparto.IGUALES.sheetValue,
                    detalleRepartoJson = equalSplitJson,
                    registradoPor = config.userEmail,
                    tipoMovimiento = TipoMovimiento.GASTO.sheetValue
                ),
                PendingMovimientoEntity(
                    idUuid = "bench-mov-2",
                    fecha = todayIso,
                    mesAnio = mesAnio,
                    pagadoPor = config.partnerEmail,
                    categoria = "Cuentas básicas",
                    descripcion = "Cuenta luz benchmark",
                    moneda = Moneda.CLP.code,
                    montoOriginal = 38_500.0,
                    tipoCambio = 1.0,
                    montoClp = 38_500L,
                    modoReparto = ModoReparto.IGUALES.sheetValue,
                    detalleRepartoJson = equalSplitJson,
                    registradoPor = config.userEmail,
                    tipoMovimiento = TipoMovimiento.GASTO.sheetValue
                ),
                PendingMovimientoEntity(
                    idUuid = "bench-mov-3",
                    fecha = todayIso,
                    mesAnio = mesAnio,
                    pagadoPor = config.userEmail,
                    categoria = "Sueldo",
                    descripcion = "Ingreso mensual benchmark",
                    moneda = Moneda.CLP.code,
                    montoOriginal = 1_450_000.0,
                    tipoCambio = 1.0,
                    montoClp = 1_450_000L,
                    modoReparto = ModoReparto.INGRESO.sheetValue,
                    detalleRepartoJson = "",
                    registradoPor = config.userEmail,
                    tipoMovimiento = TipoMovimiento.INGRESO.sheetValue
                )
            )
        }
    }
}
