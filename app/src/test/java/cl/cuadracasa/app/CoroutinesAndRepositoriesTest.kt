package cl.cuadracasa.app

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.runCatchingCancellable
import cl.cuadracasa.app.core.runCatchingNonFatal
import cl.cuadracasa.app.data.auth.AuthScopeMode
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.local.BankSuggestionRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.RecurringExpenseRepository
import cl.cuadracasa.app.data.local.RegisterAllDueOutcome
import cl.cuadracasa.app.data.local.RegisterBankSuggestionsBatchOutcome
import cl.cuadracasa.app.data.local.RegisterRecurringOutcome
import cl.cuadracasa.app.data.local.SaveRecurringOutcome
import cl.cuadracasa.app.data.local.StatementFileReader
import cl.cuadracasa.app.data.local.SyncStatus
import cl.cuadracasa.app.data.local.SyncStatusRepository
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.data.local.UndoBankSuggestionsBatchOutcome
import cl.cuadracasa.app.data.local.db.BankSuggestionDao
import cl.cuadracasa.app.data.local.db.BankSuggestionEntity
import cl.cuadracasa.app.data.local.db.PendingMovimientoDao
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.local.db.RecurringExpenseDao
import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import cl.cuadracasa.app.data.remote.ApiHttpException
import cl.cuadracasa.app.data.remote.MindicadorClient
import cl.cuadracasa.app.data.remote.RetryableApiException
import cl.cuadracasa.app.data.remote.SheetAccessDeniedException
import cl.cuadracasa.app.data.remote.UnauthorizedException
import cl.cuadracasa.app.domain.logic.EvaluatedRecurringExpense
import cl.cuadracasa.app.domain.logic.RecurringMonthStatus
import cl.cuadracasa.app.domain.model.AppLayoutConfig
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.ui.common.launchWithReauthRetry
import cl.cuadracasa.app.ui.onboarding.AuthResolutionQueue
import cl.cuadracasa.app.ui.settings.ArchiveHistoryCoordinator
import cl.cuadracasa.app.widget.CuadraCasaWidgetPrefsKeys
import cl.cuadracasa.app.widget.CuadraCasaWidgetSnapshot
import cl.cuadracasa.app.widget.WidgetSnapshotDispatcher
import cl.cuadracasa.app.widget.toWidgetSnapshotOrNull
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoroutinesAndRepositoriesTest {

    // --- CoroutineUtils ---

    @Test
    fun runCatchingCancellable_returnsNullOnException_andRethrowsCancellation() = runTest {
        val recovered = runCatchingCancellable {
            error("fallo recuperable")
        }
        assertNull(recovered)

        var cancelled = false
        try {
            runCatchingCancellable {
                throw CancellationException("cancelado")
            }
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    @Test
    fun runCatchingNonFatal_rethrowsUnauthorizedAndCancellation() = runTest {
        var unauthorizedPropagated = false
        try {
            runCatchingNonFatal {
                throw UnauthorizedException("401")
            }
        } catch (_: UnauthorizedException) {
            unauthorizedPropagated = true
        }
        assertTrue(unauthorizedPropagated)

        val nonFatalResult = runCatchingNonFatal {
            throw IllegalStateException("temporal")
        }
        assertNull(nonFatalResult)
    }

    // --- ReauthCoordinator & launchWithReauthRetry ---

    @Test
    fun launchWithReauthRetry_retriesOnceWhenReauthorized_andCallsExpiredOnSecond401() = runTest {
        val coordinator = ReauthCoordinator()
        var attempts = 0
        var beforeRetryCalls = 0
        var expiredCalls = 0

        val responderJob = launch {
            coordinator.requests.collect { request ->
                request.complete(true)
            }
        }

        launchWithReauthRetry(
            reauthCoordinator = coordinator,
            onBeforeRetryOrExpire = { beforeRetryCalls++ },
            onAuthExpired = { expiredCalls++ }
        ) {
            attempts++
            if (attempts == 1) throw UnauthorizedException("primer 401")
        }

        advanceUntilIdle()
        assertEquals(2, attempts)
        assertEquals(1, beforeRetryCalls)
        assertEquals(0, expiredCalls)

        // Segundo caso: incluso tras reautorizar, vuelve a recibir 401 -> dispara onAuthExpired
        var persistentAttempts = 0
        launchWithReauthRetry(
            reauthCoordinator = coordinator,
            onBeforeRetryOrExpire = { beforeRetryCalls++ },
            onAuthExpired = { expiredCalls++ }
        ) {
            persistentAttempts++
            throw UnauthorizedException("401 persistente")
        }

        advanceUntilIdle()
        assertEquals(2, persistentAttempts)
        assertEquals(1, expiredCalls)
        responderJob.cancel()
    }

    @Test
    fun launchWithReauthRetry_invokesAuthExpiredWhenUserCancelsReauth() = runTest {
        val coordinator = ReauthCoordinator()
        var attempts = 0
        var expiredCalls = 0

        val responderJob = launch {
            coordinator.requests.collect { request ->
                request.complete(false)
            }
        }

        launchWithReauthRetry(
            reauthCoordinator = coordinator,
            onAuthExpired = { expiredCalls++ }
        ) {
            attempts++
            throw UnauthorizedException("401")
        }

        advanceUntilIdle()
        assertEquals(1, attempts)
        assertEquals(1, expiredCalls)
        responderJob.cancel()
    }

    // --- PreferencesRepository DataStore hardening ---

    @Test
    fun preferencesRepository_recoversFromIoExceptionWithDefaults() = runTest {
        val failingDataStore = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow {
                throw IOException("Disco no disponible")
            }

            override suspend fun updateData(
                transform: suspend (t: Preferences) -> Preferences
            ): Preferences = emptyPreferences()
        }
        val repo = PreferencesRepository(failingDataStore)

        assertEquals(ThemeMode.SYSTEM, repo.themeModeFlow.first())
        assertTrue(repo.dynamicColorFlow.first())
        assertEquals(AppLayoutConfig.Default, repo.layoutConfigFlow.first())
        assertNull(repo.getUsdRateCache())
    }

    @Test
    fun preferencesRepository_deduplicatesUnrelatedKeyUpdates() = runTest {
        val fakeStore = InMemoryPreferencesDataStore()
        val repo = PreferencesRepository(fakeStore)

        val emittedThemes = mutableListOf<ThemeMode>()
        val collectJob = launch {
            repo.themeModeFlow.toList(emittedThemes)
        }
        advanceUntilIdle()

        // Actualizar claves ajenas al tema no debe re-emitir en themeModeFlow
        fakeStore.updateData { prefs ->
            prefs.toMutablePreferences().apply {
                this[booleanPreferencesKey("dynamic_color")] = false
                this[stringPreferencesKey("user_name")] = "Ana"
            }
        }
        advanceUntilIdle()

        // Cambiar realmente el tema sí debe emitir una vez más
        repo.saveThemeMode(ThemeMode.DARK)
        advanceUntilIdle()

        assertEquals(listOf(ThemeMode.SYSTEM, ThemeMode.DARK), emittedThemes)
        collectJob.cancel()
    }

    @Test
    fun widgetPreferences_distinguishesUninitializedFromClearedSession() {
        val uninitialized = mutablePreferencesOf()
        assertNull(uninitialized.toWidgetSnapshotOrNull())

        val cleared = mutablePreferencesOf(CuadraCasaWidgetPrefsKeys.HAS_DATA to false)
        assertEquals(CuadraCasaWidgetSnapshot(), cleared.toWidgetSnapshotOrNull())
    }

    // --- WidgetSnapshotDispatcher retry safety ---

    @Test
    fun widgetDispatcher_retriesSameSnapshotAfterFailure_andDeduplicatesAfterSuccess() = runTest {
        val dispatcher = WidgetSnapshotDispatcher()
        val snapshot = CuadraCasaWidgetSnapshot(
            userBalanceClp = 15_000L,
            monthlyExpenseClp = 250_000L,
            monthLabel = "Diciembre 2026",
            householdName = "Casa"
        )
        var calls = 0

        val firstAttempt = dispatcher.dispatchIfChanged(snapshot) {
            calls++
            throw IOException("Error temporal de Glance")
        }
        assertFalse(firstAttempt)
        assertEquals(1, calls)

        // El mismo snapshot debe reintentarse porque el intento previo falló
        val secondAttempt = dispatcher.dispatchIfChanged(snapshot) {
            calls++
        }
        assertTrue(secondAttempt)
        assertEquals(2, calls)

        // Tras éxito, el mismo snapshot sí debe deduplicarse
        val thirdAttempt = dispatcher.dispatchIfChanged(snapshot) {
            calls++
        }
        assertFalse(thirdAttempt)
        assertEquals(2, calls)

        // Tras reset() (cierre de sesión / reinicio), el mismo snapshot vuelve a despacharse
        dispatcher.reset()
        val afterReset = dispatcher.dispatchIfChanged(snapshot) {
            calls++
        }
        assertTrue(afterReset)
        assertEquals(3, calls)

        // Si se agrega o reemplaza una instancia de widget (targetKeys distintos), vuelve a despachar
        val withNewWidget = dispatcher.dispatchIfChanged(
            snapshot = snapshot,
            targetKeys = setOf("widget-1", "widget-2")
        ) {
            calls++
        }
        assertTrue(withNewWidget)
        assertEquals(4, calls)

        // Con el mismo snapshot y los mismos targetKeys sí se deduplica
        val duplicateWithSameTargets = dispatcher.dispatchIfChanged(
            snapshot = snapshot,
            targetKeys = setOf("widget-1", "widget-2")
        ) {
            calls++
        }
        assertFalse(duplicateWithSameTargets)
        assertEquals(4, calls)
    }

    // --- MindicadorClient with injected TestDispatcher ---

    @Test
    fun mindicadorClient_returnsFreshCacheWithoutNetworkCall() = runTest {
        val testDispatcher = StandardTestDispatcher(testScheduler)
        val fakeStore = InMemoryPreferencesDataStore()
        val prefsRepo = PreferencesRepository(fakeStore)
        prefsRepo.saveUsdRateCache(rate = 945.5, fetchedAtMillis = System.currentTimeMillis())

        val client = MindicadorClient(
            httpTransport = FakeHttpClientTransport(),
            preferencesRepository = prefsRepo,
            ioDispatcher = testDispatcher
        )

        val result = client.getUsdToClpRate(forceRefresh = false)
        assertEquals(945.5, requireNotNull(result.rate), 0.0001)
        assertTrue(result.fromCache)
        assertFalse(result.isStaleFallback)

        val freshTransport = FakeHttpClientTransport.staticResponse(
            statusCode = 200,
            body = """{"serie":[{"fecha":"2026-12-30","valor":961.25}]}"""
        )
        val liveClient = MindicadorClient(
            httpTransport = freshTransport,
            preferencesRepository = prefsRepo,
            ioDispatcher = testDispatcher
        )
        val live = liveClient.getUsdToClpRate(forceRefresh = true)
        assertEquals(961.25, requireNotNull(live.rate), 0.0001)
        assertFalse(live.fromCache)
        assertFalse(live.isStaleFallback)
        assertEquals(1, freshTransport.recordedRequests.size)
    }

    // --- RecurringExpenseRepository ---

    @Test
    fun recurringExpenseRepository_validatesSavesRegistersUndoesAndSkips() = runTest {
        val fakeStore = InMemoryPreferencesDataStore()
        val prefsRepo = PreferencesRepository(fakeStore)
        prefsRepo.saveSpreadsheetId("sheet-casa-1")
        val recurringDao = FakeRecurringExpenseDao()
        val pendingDao = FakePendingMovimientoDao()
        var syncCalls = 0
        val repo = RecurringExpenseRepository(
            recurringExpenseDao = recurringDao,
            pendingMovimientoDao = pendingDao,
            preferencesRepository = prefsRepo,
            onEnqueueSync = { syncCalls++ }
        )
        val integrantes = listOf(
            Integrante(email = "ana@example.com", nombre = "Ana"),
            Integrante(email = "luis@example.com", nombre = "Luis")
        )
        val today = LocalDate.of(2026, 12, 10)

        // Validaciones de entrada
        val blankError = repo.save(
            existingId = null,
            descripcion = "   ",
            categoria = "Servicios",
            fallbackCategory = "Otros",
            montoClp = 25_000L,
            dayOfMonth = 5,
            modoReparto = ModoReparto.IGUALES,
            pagadoPor = "ana@example.com"
        )
        assertTrue(blankError is SaveRecurringOutcome.ValidationError)

        val zeroAmountError = repo.save(
            existingId = null,
            descripcion = "Internet",
            categoria = "Servicios",
            fallbackCategory = "Otros",
            montoClp = 0L,
            dayOfMonth = 5,
            modoReparto = ModoReparto.IGUALES,
            pagadoPor = "ana@example.com"
        )
        assertTrue(zeroAmountError is SaveRecurringOutcome.ValidationError)

        // Creación válida + sanitización de modoReparto no permitido y día fuera de rango
        val saved = repo.save(
            existingId = null,
            descripcion = "Internet Fibra",
            categoria = "",
            fallbackCategory = "Servicios",
            montoClp = 32_990L,
            dayOfMonth = 99,
            modoReparto = ModoReparto.PORCENTAJE,
            pagadoPor = "ana@example.com"
        )
        assertEquals(
            SaveRecurringOutcome.Saved(descripcion = "Internet Fibra", isUpdate = false),
            saved
        )
        val stored = recurringDao.getByHousehold("sheet-casa-1").single()
        assertEquals("Servicios", stored.categoria)
        assertEquals(31, stored.dayOfMonth)
        assertEquals(ModoReparto.IGUALES.sheetValue, stored.modoReparto)

        // Registro rápido + deshacer
        val summary = repo.observeSummaryForActiveHousehold(todayProvider = { today }).first()
        val evaluated = summary.items.single()
        val regOutcome = repo.registerNow(
            item = evaluated,
            integrantes = integrantes,
            userEmail = "ana@example.com",
            today = today
        )
        assertTrue(regOutcome is RegisterRecurringOutcome.Registered)
        val registered = regOutcome as RegisterRecurringOutcome.Registered
        assertEquals(1, syncCalls)
        assertEquals(1, pendingDao.countPending())
        assertEquals(
            "2026-12",
            recurringDao.getByHousehold("sheet-casa-1").single().lastAppliedMesAnio
        )

        // Doble toque con snapshot desactualizado no debe insertar duplicado
        assertEquals(
            RegisterRecurringOutcome.AlreadyApplied,
            repo.registerNow(
                item = evaluated,
                integrantes = integrantes,
                userEmail = "ana@example.com",
                today = today
            )
        )
        assertEquals(
            RegisterAllDueOutcome.NothingToRegister,
            repo.registerAllDue(
                dueItems = listOf(evaluated),
                integrantes = integrantes,
                userEmail = "ana@example.com",
                today = today
            )
        )
        assertEquals(1, pendingDao.countPending())
        assertEquals(1, syncCalls)

        assertTrue(
            repo.undoRegister(
                entityId = registered.entityId,
                previousAppliedMesAnio = registered.previousAppliedMesAnio,
                pendingUuid = registered.pendingUuid
            )
        )
        assertEquals(0, pendingDao.countPending())
        assertNull(recurringDao.getByHousehold("sheet-casa-1").single().lastAppliedMesAnio)

        // Si el movimiento ya se sincronizó (no está en pendingDao), undoRegister NO revierte lastApplied
        val second = repo.registerNow(
            item = evaluated,
            integrantes = integrantes,
            userEmail = "ana@example.com",
            today = today
        ) as RegisterRecurringOutcome.Registered
        pendingDao.deleteByUuid(second.pendingUuid)
        assertFalse(
            repo.undoRegister(
                entityId = second.entityId,
                previousAppliedMesAnio = second.previousAppliedMesAnio,
                pendingUuid = second.pendingUuid
            )
        )
        assertEquals(
            "2026-12",
            recurringDao.getByHousehold("sheet-casa-1").single().lastAppliedMesAnio
        )
        recurringDao.markApplied(second.entityId, null)

        // Omitir + deshacer omisión
        val skipped = repo.skipForMonth(evaluated, today = today)
        assertEquals(
            "2026-12",
            recurringDao.getByHousehold("sheet-casa-1").single().lastSkippedMesAnio
        )
        repo.undoSkip(skipped.entityId, skipped.previousSkippedMesAnio)
        assertNull(recurringDao.getByHousehold("sheet-casa-1").single().lastSkippedMesAnio)

        // Cuenta en USD requiere confirmación en el formulario
        val usdEntity = stored.copy(id = "usd-1", moneda = Moneda.USD.code, montoOriginal = 15.0)
        val usdEvaluated = EvaluatedRecurringExpense(
            entity = usdEntity,
            dueDate = today,
            status = RecurringMonthStatus.DUE_NOW
        )
        assertEquals(
            RegisterRecurringOutcome.RequiresUsdConfirmation,
            repo.registerNow(usdEvaluated, integrantes, "ana@example.com", today)
        )
        val allDueUsdOnly = repo.registerAllDue(
            dueItems = listOf(usdEvaluated),
            integrantes = integrantes,
            userEmail = "ana@example.com",
            today = today
        )
        assertTrue(allDueUsdOnly is RegisterAllDueOutcome.RequiresUsdConfirmation)
    }

    // --- ArchiveHistoryCoordinator error mapping ---

    @Test
    fun archiveHistoryCoordinator_formatsErrorsDeterministically() {
        val fallback = "Error genérico"

        assertTrue(
            ArchiveHistoryCoordinator.formatArchiveError(
                SheetAccessDeniedException(403),
                fallback
            ).contains("permisos de edición")
        )
        assertTrue(
            ArchiveHistoryCoordinator.formatArchiveError(
                RetryableApiException(503),
                fallback
            ).contains("Revisa tu internet")
        )
        assertTrue(
            ArchiveHistoryCoordinator.formatArchiveError(
                IOException("timeout"),
                fallback
            ).contains("Revisa tu internet")
        )
        assertEquals(
            fallback,
            ArchiveHistoryCoordinator.formatArchiveError(
                ApiHttpException(400, "Bad request"),
                fallback
            )
        )
        assertEquals(
            "Faltó verificar respaldo",
            ArchiveHistoryCoordinator.formatArchiveError(
                IllegalStateException("Faltó verificar respaldo"),
                fallback
            )
        )
        assertEquals(
            fallback,
            ArchiveHistoryCoordinator.formatArchiveError(
                IllegalStateException("   "),
                fallback
            )
        )
    }

    @Test
    fun syncStatusRepository_recoversFromIoExceptionAndClearSessionRemovesSensitivePrefs() =
        runTest {
            val failingStore = object : DataStore<Preferences> {
                override val data: Flow<Preferences> = flow {
                    throw IOException("corrupted prefs")
                }

                override suspend fun updateData(
                    transform: suspend (t: Preferences) -> Preferences
                ): Preferences = emptyPreferences()
            }
            val syncRepo = SyncStatusRepository(failingStore)
            assertEquals(SyncStatus.INACTIVO, syncRepo.syncStatus.first())

            val store = InMemoryPreferencesDataStore()
            val prefsRepo = PreferencesRepository(store)
            prefsRepo.saveSpreadsheetId("sheet-a", householdName = "Casa A")
            prefsRepo.saveCachedMembers(listOf(Integrante("ana@hogar.cl", "Ana")))
            prefsRepo.setBankNotificationEnabled("itau", true)
            prefsRepo.saveBillSplitTransferInfo("Cuenta RUT 12.345.678-9")

            // Cambiar de hogar limpia la caché de integrantes del hogar previo
            prefsRepo.saveSpreadsheetId("sheet-b", householdName = "Casa B")
            assertTrue(prefsRepo.getCachedMembers().isEmpty())

            // Cerrar sesión limpia notificaciones bancarias y datos de transferencia PII
            prefsRepo.clearSession()
            assertTrue(prefsRepo.getEnabledBankNotificationIds().isEmpty())
            assertEquals("", prefsRepo.billSplitTransferInfoFlow.first())
        }

    @Test
    fun preferencesRepository_analyticsOptInLifecycle() = runTest {
        val repo = PreferencesRepository(InMemoryPreferencesDataStore())

        assertFalse(repo.analyticsEnabledFlow.first())

        repo.saveAnalyticsEnabled(true)
        assertTrue(repo.analyticsEnabledFlow.first())

        repo.clearSession()
        assertTrue(repo.analyticsEnabledFlow.first())

        repo.clearAll()
        assertFalse(repo.analyticsEnabledFlow.first())
    }

    @Test
    fun authResolutionQueue_keepsDriveCallbacksPendingAfterBasicSignIn() {
        val queue = AuthResolutionQueue()
        val basicResults = mutableListOf<Boolean>()
        val driveResults = mutableListOf<Boolean>()

        assertTrue(queue.beginIfIdle(AuthScopeMode.BASIC_SIGN_IN) { basicResults += it })
        queue.enqueue(AuthScopeMode.DRIVE_FILE) { driveResults += it }

        val needsFollowUpDrive = queue.consumeForGrantedMode(AuthScopeMode.BASIC_SIGN_IN)
        assertTrue(needsFollowUpDrive)
        assertEquals(listOf(true), basicResults)
        assertTrue(driveResults.isEmpty())

        val remainingAfterDrive = queue.consumeForGrantedMode(AuthScopeMode.DRIVE_FILE)
        assertFalse(remainingAfterDrive)
        assertEquals(listOf(true), driveResults)
    }

    private class InMemoryPreferencesDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow<Preferences>(mutablePreferencesOf())
        override val data: Flow<Preferences> = state

        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences
        ): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }

    private class FakeRecurringExpenseDao : RecurringExpenseDao {
        private val itemsFlow = MutableStateFlow<List<RecurringExpenseEntity>>(emptyList())

        override fun observeByHousehold(spreadsheetId: String): Flow<List<RecurringExpenseEntity>> =
            MutableStateFlow(itemsFlow.value.filter { it.spreadsheetId == spreadsheetId })

        override suspend fun getByHousehold(spreadsheetId: String): List<RecurringExpenseEntity> =
            itemsFlow.value.filter { it.spreadsheetId == spreadsheetId }

        override suspend fun upsert(entity: RecurringExpenseEntity) {
            itemsFlow.value = itemsFlow.value.filterNot { it.id == entity.id } + entity
        }

        override suspend fun setActive(id: String, isActive: Boolean) {
            itemsFlow.value = itemsFlow.value.map {
                if (it.id == id) it.copy(isActive = isActive) else it
            }
        }

        override suspend fun markApplied(id: String, mesAnio: String?) {
            itemsFlow.value = itemsFlow.value.map {
                if (it.id == id) it.copy(lastAppliedMesAnio = mesAnio) else it
            }
        }

        override suspend fun markAppliedBatch(ids: List<String>, mesAnio: String) {
            val idSet = ids.toSet()
            itemsFlow.value = itemsFlow.value.map {
                if (it.id in idSet) it.copy(lastAppliedMesAnio = mesAnio) else it
            }
        }

        override suspend fun markSkipped(id: String, mesAnio: String?) {
            itemsFlow.value = itemsFlow.value.map {
                if (it.id == id) it.copy(lastSkippedMesAnio = mesAnio) else it
            }
        }

        override suspend fun deleteById(id: String) {
            itemsFlow.value = itemsFlow.value.filterNot { it.id == id }
        }

        override suspend fun deleteByHousehold(spreadsheetId: String) {
            itemsFlow.value = itemsFlow.value.filterNot { it.spreadsheetId == spreadsheetId }
        }

        override suspend fun deleteAll() {
            itemsFlow.value = emptyList()
        }
    }

    private class FakePendingMovimientoDao : PendingMovimientoDao {
        private val itemsFlow = MutableStateFlow<List<PendingMovimientoEntity>>(emptyList())

        override suspend fun insert(entity: PendingMovimientoEntity) {
            itemsFlow.value = itemsFlow.value.filterNot { it.idUuid == entity.idUuid } + entity
        }

        override suspend fun insertAll(entities: List<PendingMovimientoEntity>) {
            entities.forEach { insert(it) }
        }

        override suspend fun getPendingBatch(limit: Int): List<PendingMovimientoEntity> =
            itemsFlow.value.filterNot { it.isDeletedPending }.take(limit)

        override suspend fun getSyncBatch(limit: Int): List<PendingMovimientoEntity> =
            itemsFlow.value.take(limit)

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
            itemsFlow.value.firstOrNull { it.idUuid == idUuid }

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
        ): Int {
            val before = itemsFlow.value.size
            itemsFlow.value = itemsFlow.value.filterNot {
                !it.isDeletedPending &&
                    it.idUuid == idUuid &&
                    it.fecha == fecha &&
                    it.mesAnio == mesAnio &&
                    it.pagadoPor == pagadoPor &&
                    it.categoria == categoria &&
                    it.descripcion == descripcion &&
                    it.moneda == moneda &&
                    it.montoOriginal == montoOriginal &&
                    it.tipoCambio == tipoCambio &&
                    it.montoClp == montoClp &&
                    it.modoReparto == modoReparto &&
                    it.detalleRepartoJson == detalleRepartoJson &&
                    it.tipoMovimiento == tipoMovimiento
            }
            return before - itemsFlow.value.size
        }

        override suspend fun getExistingUuids(uuids: List<String>): List<String> {
            val lookup = uuids.toSet()
            return itemsFlow.value
                .filterNot { it.isDeletedPending }
                .map { it.idUuid }
                .filter { it in lookup }
        }

        override suspend fun deleteByUuids(uuids: List<String>): Int {
            val before = itemsFlow.value.size
            val toDelete = uuids.toSet()
            itemsFlow.value = itemsFlow.value.filterNot { it.idUuid in toDelete }
            return before - itemsFlow.value.size
        }

        override suspend fun countPending(): Int = itemsFlow.value.count { !it.isDeletedPending }

        override suspend fun countPendingForSync(): Int = itemsFlow.value.size

        override fun observePendingCount(): Flow<Int> =
            MutableStateFlow(itemsFlow.value.count { !it.isDeletedPending })

        override fun observePending(): Flow<List<PendingMovimientoEntity>> = itemsFlow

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
        ): Int = 0

        override suspend fun markDeletedPending(idUuid: String): Int {
            var updated = 0
            itemsFlow.value = itemsFlow.value.map {
                if (it.idUuid == idUuid && !it.isDeletedPending) {
                    updated++
                    it.copy(isDeletedPending = true)
                } else {
                    it
                }
            }
            return updated
        }

        override suspend fun deleteTombstoneByUuid(idUuid: String): Int {
            val before = itemsFlow.value.size
            itemsFlow.value = itemsFlow.value.filterNot {
                it.idUuid == idUuid && it.isDeletedPending
            }
            return before - itemsFlow.value.size
        }

        override suspend fun deleteByUuid(idUuid: String): Int {
            val before = itemsFlow.value.size
            itemsFlow.value = itemsFlow.value.filterNot { it.idUuid == idUuid }
            return before - itemsFlow.value.size
        }

        override suspend fun deleteAll() {
            itemsFlow.value = emptyList()
        }
    }

    private class FakeBankSuggestionDao : BankSuggestionDao {
        private var nextId = 1L
        private val itemsFlow = MutableStateFlow<List<BankSuggestionEntity>>(emptyList())

        override suspend fun insertIgnore(entity: BankSuggestionEntity): Long {
            if (itemsFlow.value.any { it.dedupKey == entity.dedupKey }) return -1L
            val assignedId = if (entity.id > 0L) entity.id else nextId++
            itemsFlow.value = itemsFlow.value + entity.copy(id = assignedId)
            return assignedId
        }

        override suspend fun insertAllIgnore(entities: List<BankSuggestionEntity>) {
            entities.forEach { insertIgnore(it) }
        }

        override fun observeAll(): Flow<List<BankSuggestionEntity>> = itemsFlow

        override suspend fun deleteById(id: Long) {
            itemsFlow.value = itemsFlow.value.filterNot { it.id == id }
        }

        override suspend fun deleteByIds(ids: List<Long>) {
            val target = ids.toSet()
            itemsFlow.value = itemsFlow.value.filterNot { it.id in target }
        }

        override suspend fun deleteOlderThan(cutoffMillis: Long) {
            itemsFlow.value = itemsFlow.value.filter { it.detectedAt >= cutoffMillis }
        }

        override suspend fun deleteAll() {
            itemsFlow.value = emptyList()
        }
    }

    @Test
    fun bankSuggestionRepository_registersBatchAndUndoesOnlyUnsyncedItems() = runTest {
        val suggestionDao = FakeBankSuggestionDao()
        val pendingDao = FakePendingMovimientoDao()
        var syncCalls = 0
        val repo = BankSuggestionRepository(
            bankSuggestionDao = suggestionDao,
            pendingMovimientoDao = pendingDao,
            onEnqueueSync = { syncCalls++ }
        )

        val s1Id = suggestionDao.insertIgnore(
            BankSuggestionEntity(
                bankId = "google_wallet",
                bankName = "Billetera de Google",
                descripcion = "CAFE CENTRAL",
                moneda = "CLP",
                montoOriginal = 5_980.0,
                fechaIso = "2026-12-28",
                dedupKey = "gw|1",
                detectedAt = 100L
            )
        )
        val s2Id = suggestionDao.insertIgnore(
            BankSuggestionEntity(
                bankId = "itau",
                bankName = "Itaú",
                descripcion = "JUMBO",
                moneda = "CLP",
                montoOriginal = 22_400.0,
                fechaIso = "2026-12-28",
                dedupKey = "itau|2",
                detectedAt = 200L
            )
        )
        val initialSuggestions = repo.observeAll().first()
        assertEquals(listOf(s1Id, s2Id), initialSuggestions.map { it.id })

        val outcome = repo.registerAll(
            suggestions = initialSuggestions,
            pagadoPor = "ana@example.com",
            registradoPor = "ana@example.com",
            modoReparto = ModoReparto.IGUALES,
            detalleRepartoJson = """{"ana@example.com":50.0,"luis@example.com":50.0}""",
            usdRate = 950.0,
            categoryHistory = emptyMap(),
            expenseCategories = Constants.DEFAULT_CATEGORIES
        )
        assertTrue(outcome is RegisterBankSuggestionsBatchOutcome.Registered)
        val registered = outcome as RegisterBankSuggestionsBatchOutcome.Registered
        assertEquals(2, registered.entries.size)
        assertEquals(1, syncCalls)
        assertEquals(2, pendingDao.countPending())
        assertTrue(repo.observeAll().first().isEmpty())

        // Simular que el primer movimiento ya se sincronizó en Google Sheets
        pendingDao.deleteByUuid(registered.entries.first().pendingUuid)
        assertEquals(1, pendingDao.countPending())

        // Deshacer solo debe revertir el movimiento aún pendiente y restaurar únicamente esa sugerencia
        val undoPartial = repo.undoRegisterAll(registered.entries)
        assertEquals(
            UndoBankSuggestionsBatchOutcome.Undone(restoredCount = 1, alreadySyncedCount = 1),
            undoPartial
        )
        assertEquals(0, pendingDao.countPending())
        val restored = repo.observeAll().first()
        assertEquals(1, restored.size)
        assertEquals("JUMBO", restored.single().descripcion)

        // Si ya no queda ningún movimiento pendiente, deshacer no duplica sugerencias
        val undoAlreadySynced = repo.undoRegisterAll(registered.entries)
        assertEquals(UndoBankSuggestionsBatchOutcome.AlreadySynced, undoAlreadySynced)
        assertEquals(1, repo.observeAll().first().size)
    }

    @Test
    fun bankSuggestionRepository_undoWhileSyncingMarksTombstonesAndReenqueuesSync() = runTest {
        val bankDao = FakeBankSuggestionDao()
        val pendingDao = FakePendingMovimientoDao()
        var syncCalls = 0
        val repo = BankSuggestionRepository(
            bankSuggestionDao = bankDao,
            pendingMovimientoDao = pendingDao,
            onEnqueueSync = { syncCalls++ },
            isSyncing = { true },
            defaultDispatcher = StandardTestDispatcher(testScheduler)
        )
        bankDao.insertIgnore(
            BankSuggestionEntity(
                bankId = "itau",
                bankName = "Itaú",
                descripcion = "LIDER",
                moneda = "CLP",
                montoOriginal = 15_000.0,
                fechaIso = "2026-12-20",
                dedupKey = "itau|tomb-1",
                detectedAt = 100L
            )
        )
        val registered = repo.registerAll(
            suggestions = repo.observeAll().first(),
            pagadoPor = "ana@example.com",
            registradoPor = "ana@example.com",
            modoReparto = ModoReparto.IGUALES,
            detalleRepartoJson = """{"ana@example.com":100.0}""",
            usdRate = 950.0,
            categoryHistory = emptyMap(),
            expenseCategories = Constants.DEFAULT_CATEGORIES
        ) as RegisterBankSuggestionsBatchOutcome.Registered
        assertEquals(1, syncCalls)

        val undo = repo.undoRegisterAll(registered.entries)
        assertEquals(
            UndoBankSuggestionsBatchOutcome.Undone(restoredCount = 1, alreadySyncedCount = 0),
            undo
        )
        assertEquals(0, pendingDao.countPending())
        assertEquals(1, pendingDao.countPendingForSync())
        assertEquals(
            true,
            pendingDao.getByUuid(registered.entries.single().pendingUuid)?.isDeletedPending
        )
        assertEquals(2, syncCalls)
    }

    @Test
    fun statementFileReader_detectsPdfMagicHeaderEvenWithoutExtension() {
        assertTrue(StatementFileReader.hasPdfMagicHeader("%PDF-1.7\n...".toByteArray()))
        assertFalse(StatementFileReader.hasPdfMagicHeader("Fecha;Monto\n".toByteArray()))
        assertFalse(StatementFileReader.hasPdfMagicHeader("%PDF".toByteArray()))
    }
}
