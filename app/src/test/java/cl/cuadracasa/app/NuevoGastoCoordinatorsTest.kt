package cl.cuadracasa.app

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.local.BankSuggestionRepository
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.PendingMovimientosRepository
import cl.cuadracasa.app.data.local.SharedPurchaseImageRepository
import cl.cuadracasa.app.data.local.SharedPurchaseTextRepository
import cl.cuadracasa.app.data.local.db.BankSuggestionDao
import cl.cuadracasa.app.data.local.db.BankSuggestionEntity
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import cl.cuadracasa.app.domain.logic.EvaluatedRecurringExpense
import cl.cuadracasa.app.domain.logic.ParsedReceipt
import cl.cuadracasa.app.domain.logic.ReceiptEngine
import cl.cuadracasa.app.domain.logic.RecurringMonthStatus
import cl.cuadracasa.app.domain.model.BillSplitExpensePrefill
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.domain.model.TipoMovimiento
import cl.cuadracasa.app.ui.expense.BankSuggestionsCoordinator
import cl.cuadracasa.app.ui.expense.BankSuggestionsRegisterResult
import cl.cuadracasa.app.ui.expense.ExpenseIntakeCoordinator
import cl.cuadracasa.app.ui.expense.IntakeApplyResult
import cl.cuadracasa.app.ui.expense.NuevoGastoFormHelpers
import cl.cuadracasa.app.ui.expense.NuevoGastoUiState
import cl.cuadracasa.app.ui.expense.SaveMovimientoCoordinator
import cl.cuadracasa.app.ui.expense.SaveMovimientoResult
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NuevoGastoCoordinatorsTest {

    private val ana = Integrante("ana@hogar.cl", "Ana")
    private val beto = Integrante("beto@hogar.cl", "Beto")
    private val carla = Integrante("carla@hogar.cl", "Carla")

    @Test
    fun `form helpers resuelven receptores, sanitizan montos y construyen fingerprint`() {
        assertEquals(
            setOf("beto@hogar.cl"),
            NuevoGastoFormHelpers.resolveTransferRecipients(
                members = listOf(ana, beto),
                payerEmail = "ANA@HOGAR.CL",
                currentRecipients = emptySet(),
                autoSelectSingle = true
            )
        )
        assertEquals(
            setOf("carla@hogar.cl"),
            NuevoGastoFormHelpers.resolveTransferRecipients(
                members = listOf(ana, beto, carla),
                payerEmail = "ana@hogar.cl",
                currentRecipients = setOf("ana@hogar.cl", "CARLA@HOGAR.CL"),
                autoSelectSingle = true
            )
        )
        assertEquals(
            "12500+3000",
            NuevoGastoFormHelpers.sanitizeAmountInput("12.500 + 3.000", Moneda.CLP)
        )
        assertEquals("12.50", NuevoGastoFormHelpers.sanitizeAmountInput("12.50", Moneda.USD))
        assertEquals(
            "2026-12-20|15000|supermercado|GASTO",
            NuevoGastoFormHelpers.buildMovementFingerprint(
                fecha = " 2026-12-20 ",
                montoClp = 15_000L,
                descripcion = " SuperMercado ",
                tipoMovimiento = "gasto"
            )
        )
        assertEquals("950.50", NuevoGastoFormHelpers.resolveUsdTipoCambioInput(950.5, "1.0"))
        assertEquals("", NuevoGastoFormHelpers.resolveUsdTipoCambioInput(null, "1.0"))
        assertEquals("940", NuevoGastoFormHelpers.resolveUsdTipoCambioInput(null, "940"))
        assertEquals("15500", NuevoGastoFormHelpers.convertAmountInputToClp("15500.2"))
        assertEquals("15500", NuevoGastoFormHelpers.convertAmountInputToUsd("10000+5500"))
    }

    @Test
    fun `SaveMovimientoCoordinator guarda gasto, descarta sugerencia y detecta duplicado`() =
        runTest {
            val pendingDao = FakePendingMovimientoDao()
            var txCount = 0
            val pendingRepo = PendingMovimientosRepository(
                pendingMovimientoDao = pendingDao,
                transactionRunner = { block ->
                    txCount++
                    block()
                }
            )
            val dismissedSuggestions = mutableListOf<Long>()
            val appliedRecurring = mutableListOf<Pair<String, String>>()
            val recordedCategories = mutableListOf<Pair<String, String>>()
            var syncCount = 0

            val coordinator = SaveMovimientoCoordinator(
                pendingMovimientosRepository = pendingRepo,
                dismissSuggestion = { dismissedSuggestions += it },
                markRecurringApplied = { id, ym -> appliedRecurring += id to ym },
                recordCategoryForDescription = { d, c -> recordedCategories += d to c },
                enqueueSync = { syncCount++ }
            )

            val state = NuevoGastoUiState(
                tipoMovimiento = TipoMovimiento.GASTO,
                fechaIso = "2026-12-20",
                integrantes = listOf(ana, beto),
                pagadoPorEmail = ana.email,
                categoria = "Supermercado",
                descripcion = "Lider Express",
                montoInput = "20000+5000",
                moneda = Moneda.CLP,
                modoReparto = ModoReparto.IGUALES,
                userEmail = ana.email,
                userName = ana.nombre,
                appliedSuggestionId = 42L,
                appliedRecurringExpenseId = "rec-1"
            )

            val first = coordinator.saveExpenseOrIncome(state, bypassDuplicateCheck = false)
            assertTrue(first is SaveMovimientoResult.SavedExpenseOrIncome)
            assertEquals(1, pendingDao.items.size)
            assertEquals(25_000L, pendingDao.items.first().montoClp)
            assertEquals(listOf(42L), dismissedSuggestions)
            assertEquals(1, appliedRecurring.size)
            assertEquals("rec-1", appliedRecurring.first().first)
            assertEquals(listOf("Lider Express" to "Supermercado"), recordedCategories)
            assertEquals(1, syncCount)
            assertEquals(1, txCount)

            val duplicate = coordinator.saveExpenseOrIncome(state, bypassDuplicateCheck = false)
            assertTrue(duplicate is SaveMovimientoResult.DuplicateDetected)
            assertEquals(1, pendingDao.items.size)

            val forced = coordinator.saveExpenseOrIncome(state, bypassDuplicateCheck = true)
            assertTrue(forced is SaveMovimientoResult.SavedExpenseOrIncome)
            assertEquals(2, pendingDao.items.size)
            assertEquals(2, syncCount)
            assertEquals(2, txCount)
        }

    @Test
    fun `SaveMovimientoCoordinator guarda transferencias multiples y valida montos por receptor`() =
        runTest {
            val pendingDao = FakePendingMovimientoDao()
            var syncCount = 0
            val coordinator = SaveMovimientoCoordinator(
                pendingMovimientosRepository = PendingMovimientosRepository(pendingDao),
                dismissSuggestion = {},
                markRecurringApplied = { _, _ -> },
                recordCategoryForDescription = { _, _ -> },
                enqueueSync = { syncCount++ }
            )

            val baseState = NuevoGastoUiState(
                tipoMovimiento = TipoMovimiento.TRANSFERENCIA,
                fechaIso = "2026-12-21",
                integrantes = listOf(ana, beto, carla),
                pagadoPorEmail = ana.email,
                transferRecipientEmails = setOf(beto.email, carla.email),
                transferRecipientAmounts = mapOf(beto.email to "15000", carla.email to ""),
                categoria = Constants.CATEGORY_TRANSFERENCIA,
                moneda = Moneda.CLP,
                userEmail = ana.email
            )

            val invalid = coordinator.saveTransfer(baseState)
            assertTrue(invalid is SaveMovimientoResult.ValidationError)
            assertTrue((invalid as SaveMovimientoResult.ValidationError).message.contains("Carla"))
            assertEquals(0, pendingDao.items.size)

            val validState = baseState.copy(
                transferRecipientAmounts = mapOf(beto.email to "15000", carla.email to "20000")
            )
            val saved = coordinator.saveTransfer(validState)
            assertTrue(saved is SaveMovimientoResult.SavedTransfer)
            assertEquals(2, pendingDao.items.size)
            assertEquals(listOf(15_000L, 20_000L), pendingDao.items.map { it.montoClp })
            assertEquals(
                listOf("Transferencia a Beto", "Transferencia a Carla"),
                pendingDao.items.map { it.descripcion }
            )
            assertEquals(1, syncCount)
        }

    @Test
    fun `BankSuggestionsCoordinator registra lote USD y permite deshacer pendientes`() = runTest {
        val pendingDao = FakePendingMovimientoDao()
        val suggestionDao = FakeBankSuggestionDao()
        var syncCount = 0
        val repo = BankSuggestionRepository(
            bankSuggestionDao = suggestionDao,
            pendingMovimientoDao = pendingDao,
            onEnqueueSync = { syncCount++ }
        )
        val coordinator = BankSuggestionsCoordinator(
            bankSuggestionRepository = repo,
            fetchUsdRate = { 950.0 }
        )

        val s1 = BankSuggestionEntity(
            id = 1L,
            bankId = "itau",
            bankName = "Itau",
            descripcion = "Jumbo",
            moneda = "CLP",
            montoOriginal = 30_000.0,
            fechaIso = "2026-12-20",
            dedupKey = "itau-1"
        )
        val s2 = BankSuggestionEntity(
            id = 2L,
            bankId = "google_wallet",
            bankName = "Google Wallet",
            descripcion = "Spotify",
            moneda = "USD",
            montoOriginal = 10.0,
            fechaIso = "2026-12-20",
            dedupKey = "gw-2"
        )
        suggestionDao.insertAllIgnore(listOf(s1, s2))

        val state = NuevoGastoUiState(
            integrantes = listOf(ana, beto),
            pagadoPorEmail = ana.email,
            userEmail = ana.email,
            modoReparto = ModoReparto.IGUALES,
            bankSuggestions = listOf(s1, s2)
        )

        val result = coordinator.registerAll(
            state,
            categoryHistory = mapOf("jumbo" to "Supermercado")
        )
        assertTrue(result is BankSuggestionsRegisterResult.Registered)
        assertEquals(2, pendingDao.items.size)
        assertEquals(9_500L, pendingDao.items.last().montoClp)
        assertEquals(0, suggestionDao.items.size)
        assertEquals(1, syncCount)

        val undoMsg = coordinator.undoRegisterAll(
            (result as BankSuggestionsRegisterResult.Registered).undo
        )
        assertEquals("Registro masivo deshecho.", undoMsg)
        assertEquals(0, pendingDao.items.size)
        assertEquals(2, suggestionDao.items.size)
    }

    @Test
    fun `BankSuggestionsCoordinator interpreta TC USD con separador de miles`() = runTest {
        val pendingDao = FakePendingMovimientoDao()
        val suggestionDao = FakeBankSuggestionDao()
        val repo = BankSuggestionRepository(
            bankSuggestionDao = suggestionDao,
            pendingMovimientoDao = pendingDao,
            onEnqueueSync = {}
        )
        val coordinator = BankSuggestionsCoordinator(
            bankSuggestionRepository = repo,
            fetchUsdRate = { 950.0 }
        )
        val clpSuggestion = BankSuggestionEntity(
            id = 9L,
            bankId = "itau",
            bankName = "Itau",
            descripcion = "Café",
            moneda = "CLP",
            montoOriginal = 3_500.0,
            fechaIso = "2026-12-20",
            dedupKey = "itau-clp-9"
        )
        val usdSuggestion = BankSuggestionEntity(
            id = 10L,
            bankId = "itau",
            bankName = "Itau",
            descripcion = "AWS Cloud",
            moneda = "USD",
            montoOriginal = 50.0,
            fechaIso = "2026-12-20",
            dedupKey = "itau-usd-10"
        )
        suggestionDao.insertAllIgnore(listOf(clpSuggestion, usdSuggestion))

        val state = NuevoGastoUiState(
            integrantes = listOf(ana, beto),
            pagadoPorEmail = ana.email,
            userEmail = ana.email,
            modoReparto = ModoReparto.IGUALES,
            tipoCambioInput = "1.020",
            bankSuggestions = listOf(clpSuggestion, usdSuggestion)
        )

        val result = coordinator.registerAll(state, categoryHistory = emptyMap())
        assertTrue(result is BankSuggestionsRegisterResult.Registered)
        assertEquals(2, pendingDao.items.size)
        assertEquals(51_000L, pendingDao.items.last().montoClp)
    }

    @Test
    fun `ExpenseIntakeCoordinator applyParsedReceipt preserva integrantes y correo`() {
        val coordinator = ExpenseIntakeCoordinator(
            sharedPurchaseTextRepository = SharedPurchaseTextRepository(),
            sharedPurchaseImageRepository = SharedPurchaseImageRepository(),
            crossTabNavigationRepository = CrossTabNavigationRepository(),
            analyzeReceipt = { _, _ -> null }
        )
        val latestLoadedState = NuevoGastoUiState(
            integrantes = listOf(ana, beto),
            pagadoPorEmail = ana.email,
            userEmail = ana.email,
            expenseCategories = listOf("Supermercado", "Salud"),
            isScanningReceipt = true
        )
        val parsed = ParsedReceipt(
            descripcion = "Jumbo Bilbao",
            montoOriginal = 34_990.0,
            moneda = Moneda.CLP,
            fechaIso = "2026-12-24",
            suggestedCategory = "Supermercado",
            engine = ReceiptEngine.LOCAL_OCR
        )

        val applied = coordinator.applyParsedReceipt(
            parsed = parsed,
            state = latestLoadedState,
            categoryHistory = emptyMap()
        )
        assertEquals(ana.email, applied.updatedState.userEmail)
        assertEquals(listOf(ana, beto), applied.updatedState.integrantes)
        assertEquals("34990", applied.updatedState.montoInput)
        assertEquals("Jumbo Bilbao", applied.updatedState.descripcion)
        assertEquals(false, applied.updatedState.isScanningReceipt)
    }

    @Test
    fun `ExpenseIntakeCoordinator importa texto, duplica movimiento y aplica prefill de boleta`() {
        val coordinator = ExpenseIntakeCoordinator(
            sharedPurchaseTextRepository = SharedPurchaseTextRepository(),
            sharedPurchaseImageRepository = SharedPurchaseImageRepository(),
            crossTabNavigationRepository = CrossTabNavigationRepository(),
            analyzeReceipt = { _, _ -> null }
        )
        val baseState = NuevoGastoUiState(
            integrantes = listOf(ana, beto),
            pagadoPorEmail = ana.email,
            userEmail = ana.email
        )

        val emptyRes = coordinator.parsePurchaseText("   ", baseState, emptyMap())
        assertTrue(emptyRes is IntakeApplyResult.Error)

        val parsedRes = coordinator.parsePurchaseText(
            rawText = "Compra con tarjeta por $18.990 en Jumbo Costanera",
            state = baseState,
            categoryHistory = mapOf("jumbo costanera" to "Supermercado")
        )
        assertTrue(parsedRes is IntakeApplyResult.Applied)
        val appliedPurchase = parsedRes as IntakeApplyResult.Applied
        assertEquals("18990", appliedPurchase.updatedState.montoInput)
        assertEquals("Supermercado", appliedPurchase.updatedState.categoria)

        val duplicated = coordinator.applyDuplicateMovimiento(
            mov = Movimiento(
                idUuid = "u-1",
                fecha = "2026-11-01",
                mesAnio = "2026-11",
                pagadoPor = beto.email,
                categoria = "Supermercado",
                descripcion = "Compra semanal",
                moneda = Moneda.CLP,
                montoOriginal = 45_000.0,
                tipoCambio = 1.0,
                montoClp = 45_000L,
                modoReparto = ModoReparto.CIEN_COMUN,
                detalleRepartoJson = """{"ana@hogar.cl":50.0,"beto@hogar.cl":50.0}""",
                registradoPor = ana.email,
                tipoMovimiento = TipoMovimiento.GASTO
            ),
            state = baseState
        ) as IntakeApplyResult.Applied
        assertEquals(ModoReparto.IGUALES, duplicated.updatedState.modoReparto)
        assertEquals("45000", duplicated.updatedState.montoInput)
        assertEquals(beto.email, duplicated.updatedState.pagadoPorEmail)

        val prefillRes = coordinator.applyBillSplitPrefill(
            prefill = BillSplitExpensePrefill(
                descripcion = "Cena",
                montoClp = 60_000L,
                fechaIso = "2026-12-22",
                pagadoPorEmail = ana.email,
                modoReparto = ModoReparto.PORCENTAJE,
                porcentajesPorEmail = mapOf(ana.email to 60.0, beto.email to 40.0)
            ),
            state = baseState,
            categoryHistory = emptyMap()
        ) as IntakeApplyResult.Applied
        assertEquals("60000", prefillRes.updatedState.montoInput)
        assertEquals("60.00", prefillRes.updatedState.porcentajesInput[ana.email])
        assertEquals("40.00", prefillRes.updatedState.porcentajesInput[beto.email])
    }

    @Test
    fun `EvaluatedRecurringExpense prefill mantiene categoria y moneda`() {
        val entity = RecurringExpenseEntity(
            id = "rec-9",
            spreadsheetId = "sheet-1",
            descripcion = "Netflix",
            categoria = "Suscripciones",
            moneda = "USD",
            montoOriginal = 12.5,
            modoReparto = ModoReparto.IGUALES.sheetValue,
            dayOfMonth = 15,
            pagadoPor = beto.email
        )
        val item = EvaluatedRecurringExpense(
            entity = entity,
            dueDate = LocalDate.of(2026, 12, 15),
            status = RecurringMonthStatus.DUE_NOW
        )
        assertEquals("2026-12-15", item.dueDate.toString())
        assertEquals(
            "12.50",
            NuevoGastoFormHelpers.formatAmountForInput(Moneda.USD, entity.montoOriginal)
        )
    }

    private class FakePendingMovimientoDao : PendingMovimientoDao {
        val items = mutableListOf<PendingMovimientoEntity>()
        private val flow = MutableStateFlow<List<PendingMovimientoEntity>>(emptyList())

        override suspend fun insert(entity: PendingMovimientoEntity) {
            items.removeAll { it.idUuid == entity.idUuid }
            items.add(entity)
            flow.value = items.toList()
        }

        override suspend fun insertAll(entities: List<PendingMovimientoEntity>) {
            entities.forEach { insert(it) }
        }

        override suspend fun getPendingBatch(limit: Int): List<PendingMovimientoEntity> =
            items.filterNot { it.isDeletedPending }.take(limit)

        override suspend fun getSyncBatch(limit: Int): List<PendingMovimientoEntity> =
            items.take(limit)

        override suspend fun updatePendingIfUnsynced(
            idUuid: String,
            fecha: String,
            mesAnio: String,
            pagadoPor: String,
            categoria: String,
            descripcion: String,
            moneda: String,
            montoOriginal: Double,
            tipoCambio: Double,
            montoClp: Long,
            modoReparto: String,
            detalleRepartoJson: String,
            tipoMovimiento: String
        ): Int = 0

        override suspend fun getByUuid(idUuid: String): PendingMovimientoEntity? =
            items.firstOrNull { it.idUuid == idUuid }

        override suspend fun deleteIfUnchanged(
            idUuid: String,
            fecha: String,
            mesAnio: String,
            pagadoPor: String,
            categoria: String,
            descripcion: String,
            moneda: String,
            montoOriginal: Double,
            tipoCambio: Double,
            montoClp: Long,
            modoReparto: String,
            detalleRepartoJson: String,
            tipoMovimiento: String
        ): Int = 0

        override suspend fun getExistingUuids(uuids: List<String>): List<String> =
            items.filterNot { it.isDeletedPending }.map { it.idUuid }.filter { it in uuids }

        override suspend fun deleteByUuids(uuids: List<String>): Int {
            val before = items.size
            items.removeAll { it.idUuid in uuids }
            flow.value = items.filterNot { it.isDeletedPending }
            return before - items.size
        }

        override suspend fun countPending(): Int = items.count { !it.isDeletedPending }

        override suspend fun countPendingForSync(): Int = items.size

        override fun observePendingCount(): Flow<Int> = flow.map { it.size }

        override fun observePending(): Flow<List<PendingMovimientoEntity>> = flow

        override suspend fun renameCategory(
            oldName: String,
            newName: String,
            tipoMovimiento: String
        ): Int = 0

        override suspend fun countMatchingRecent(
            fecha: String,
            montoClp: Long,
            descripcion: String,
            tipoMovimiento: String
        ): Int = items.count {
            !it.isDeletedPending &&
                it.fecha == fecha &&
                it.montoClp == montoClp &&
                it.descripcion.trim().equals(descripcion.trim(), ignoreCase = true) &&
                it.tipoMovimiento.equals(tipoMovimiento, ignoreCase = true)
        }

        override suspend fun markDeletedPending(idUuid: String): Int {
            val idx = items.indexOfFirst { it.idUuid == idUuid && !it.isDeletedPending }
            if (idx < 0) return 0
            items[idx] = items[idx].copy(isDeletedPending = true)
            flow.value = items.filterNot { it.isDeletedPending }
            return 1
        }

        override suspend fun deleteTombstoneByUuid(idUuid: String): Int {
            val removed = items.removeAll { it.idUuid == idUuid && it.isDeletedPending }
            flow.value = items.filterNot { it.isDeletedPending }
            return if (removed) 1 else 0
        }

        override suspend fun deleteByUuid(idUuid: String): Int {
            val removed = items.removeAll { it.idUuid == idUuid }
            flow.value = items.filterNot { it.isDeletedPending }
            return if (removed) 1 else 0
        }

        override suspend fun deleteAll() {
            items.clear()
            flow.value = emptyList()
        }
    }

    private class FakeBankSuggestionDao : BankSuggestionDao {
        val items = mutableListOf<BankSuggestionEntity>()
        private val flow = MutableStateFlow<List<BankSuggestionEntity>>(emptyList())
        private var nextId = 1L

        override suspend fun insertIgnore(entity: BankSuggestionEntity): Long {
            val id = if (entity.id == 0L) nextId++ else entity.id
            items.add(entity.copy(id = id))
            flow.value = items.toList()
            return id
        }

        override suspend fun insertAllIgnore(entities: List<BankSuggestionEntity>) {
            entities.forEach { insertIgnore(it) }
        }

        override fun observeAll(): Flow<List<BankSuggestionEntity>> = flow

        override suspend fun deleteById(id: Long) {
            items.removeAll { it.id == id }
            flow.value = items.toList()
        }

        override suspend fun deleteByIds(ids: List<Long>) {
            items.removeAll { it.id in ids }
            flow.value = items.toList()
        }

        override suspend fun deleteOlderThan(cutoffMillis: Long) {
            items.removeAll { it.detectedAt < cutoffMillis }
            flow.value = items.toList()
        }

        override suspend fun deleteAll() {
            items.clear()
            flow.value = emptyList()
        }
    }
}
