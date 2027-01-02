package cl.cuadracasa.app

import cl.cuadracasa.app.data.analytics.AnalyticsBackend
import cl.cuadracasa.app.data.analytics.AnalyticsTracker
import cl.cuadracasa.app.data.auth.ReauthCoordinator
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.data.local.AppThemeOption
import cl.cuadracasa.app.data.local.CrossTabNavigationRepository
import cl.cuadracasa.app.data.local.PendingMovimientosRepository
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.RecurringExpenseRepository
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.local.db.RecurringExpenseDao
import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import cl.cuadracasa.app.data.remote.GoogleApiProvider
import cl.cuadracasa.app.data.remote.HouseholdConfigRepository
import cl.cuadracasa.app.data.remote.HttpResponse
import cl.cuadracasa.app.data.remote.SheetsApiExecutor
import cl.cuadracasa.app.data.remote.SheetsRepository
import cl.cuadracasa.app.data.sync.SyncScheduler
import cl.cuadracasa.app.domain.model.AppNavTab
import cl.cuadracasa.app.domain.model.HogarOrigen
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.ui.navigation.TopBarStateRepository
import cl.cuadracasa.app.ui.settings.ConfiguracionUiState
import cl.cuadracasa.app.ui.settings.HouseholdActionCallbacks
import cl.cuadracasa.app.ui.settings.MemberSettlementValidator
import cl.cuadracasa.app.ui.settings.MemberUpdateRequest
import cl.cuadracasa.app.ui.settings.MembersActionCallbacks
import cl.cuadracasa.app.ui.settings.SettingsHouseholdCoordinator
import cl.cuadracasa.app.ui.settings.SettingsHouseholdLocalCleaner
import cl.cuadracasa.app.ui.settings.SettingsMembersCoordinator
import cl.cuadracasa.app.ui.settings.SettingsPreferencesCoordinator
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsCoordinatorsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    private fun runCoordTest(block: suspend TestScope.(TestDispatcher) -> Unit) {
        val dispatcher = StandardTestDispatcher()
        Dispatchers.setMain(dispatcher)
        try {
            runTest(dispatcher) {
                block(dispatcher)
            }
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun buildExecutor(
        transport: FakeHttpClientTransport,
        dispatcher: CoroutineDispatcher
    ): SheetsApiExecutor {
        val tokenRepo = TokenRepository().apply {
            setAccessToken("settings-test-token", hasDriveAccess = true)
        }
        return SheetsApiExecutor(
            googleApiProvider = GoogleApiProvider(transport, json),
            tokenRepository = tokenRepo,
            ioDispatcher = dispatcher
        )
    }

    @Test
    fun `SettingsPreferencesCoordinator observa y persiste tema, layout, bancos y analitica`() =
        runCoordTest { dispatcher ->
            val prefs = PreferencesRepository(VmTestDataStore(), dispatcher)
            val backend = RecordingAnalyticsBackend()
            val coordinator = SettingsPreferencesCoordinator(
                preferencesRepository = prefs,
                analyticsTracker = AnalyticsTracker(backend)
            )
            val uiState = MutableStateFlow(ConfiguracionUiState())
            val snackbars = mutableListOf<String>()

            val observeJob = launch {
                coordinator.observePreferences(this, uiState::update)
            }
            advanceUntilIdle()

            coordinator.saveThemeMode(this, ThemeMode.DARK)
            advanceUntilIdle()
            coordinator.saveAppTheme(this, AppThemeOption.BOTANICAL_SAGE)
            advanceUntilIdle()
            coordinator.updateLayoutConfig(this) { it.copy(startTab = AppNavTab.DATOS) }
            advanceUntilIdle()
            coordinator.toggleBankNotification(this, bankId = "itau", currentlyEnabled = false)
            advanceUntilIdle()
            coordinator.setAnalyticsEnabled(this, enabled = true)
            coordinator.logNotificationsOptInEnabled()
            advanceUntilIdle()

            assertEquals(ThemeMode.DARK, uiState.value.themeMode)
            assertEquals(AppThemeOption.BOTANICAL_SAGE, uiState.value.appTheme)
            assertEquals(AppNavTab.DATOS, uiState.value.layoutConfig.startTab)
            assertEquals(setOf("itau"), uiState.value.enabledBankIds)
            assertTrue(uiState.value.analyticsEnabled)
            assertTrue(backend.enabled)
            assertTrue(backend.events.any { it == "notifications_optin_enabled" })

            coordinator.resetLayoutConfig(this) { snackbars += it }
            advanceUntilIdle()
            assertEquals(AppNavTab.RESUMEN, uiState.value.layoutConfig.startTab)
            assertTrue(snackbars.last().contains("restaurada", ignoreCase = true))
            observeJob.cancel()
        }

    @Test
    fun `SettingsHouseholdCoordinator bloquea cambio con pendientes, vincula, limpia y resetea`() =
        runCoordTest { dispatcher ->
            val transport = FakeHttpClientTransport { req ->
                when {
                    req.method == "GET" && req.url.contains("Configuracion%21A1") -> HttpResponse(
                        200,
                        """{"values":[["Email","Nombre","Saldo"],""" +
                            """["ana@hogar.cl","Ana",0],["beto@hogar.cl","Beto",0]]}"""
                    )

                    req.method == "GET" && req.url.contains("Configuracion%21A2") -> HttpResponse(
                        200,
                        """{"values":[["ana@hogar.cl","Ana",0],["beto@hogar.cl","Beto",0]]}"""
                    )

                    else -> HttpResponse(200, """{"values":[]}""")
                }
            }
            val executor = buildExecutor(transport, dispatcher)
            val prefs = PreferencesRepository(VmTestDataStore(), dispatcher)
            prefs.saveSpreadsheetId("sheet-a", "Casa A")
            prefs.saveSpreadsheetId("sheet-b", "Casa B")
            prefs.saveSpreadsheetId("sheet-a", "Casa A")
            prefs.saveUserProfile("ana@hogar.cl", "Ana")

            val sheetsRepo = SheetsRepository(executor, dispatcher)
            val householdRepo = HouseholdConfigRepository(executor, prefs, sheetsRepo, dispatcher)
            val pendingDao = VmFakePendingMovimientoDao()
            val pendingRepo = PendingMovimientosRepository(pendingDao)
            val recurringDao = SettingsFakeRecurringDao()
            recurringDao.upsert(
                RecurringExpenseEntity(
                    id = "rec-b",
                    spreadsheetId = "sheet-b",
                    descripcion = "Internet",
                    categoria = "Servicios",
                    montoOriginal = 25_000.0,
                    pagadoPor = "ana@hogar.cl",
                    dayOfMonth = 5
                )
            )
            val recurringRepo = RecurringExpenseRepository(
                recurringExpenseDao = recurringDao,
                pendingMovimientoDao = pendingDao,
                preferencesRepository = prefs,
                onEnqueueSync = {},
                defaultDispatcher = dispatcher
            )
            val localCleaner = SettingsHouseholdLocalCleaner(
                syncScheduler = SyncScheduler(),
                topBarStateRepository = TopBarStateRepository(),
                crossTabNavigationRepository = CrossTabNavigationRepository(),
                recurringExpenseRepository = recurringRepo
            )
            val coordinator = SettingsHouseholdCoordinator(
                householdConfigRepository = householdRepo,
                sheetsRepository = sheetsRepo,
                preferencesRepository = prefs,
                pendingMovimientosRepository = pendingRepo,
                localCleaner = localCleaner,
                reauthCoordinator = ReauthCoordinator()
            )

            val uiState = MutableStateFlow(
                ConfiguracionUiState(
                    currentUserEmail = "ana@hogar.cl",
                    currentUserName = "Ana",
                    activeSpreadsheetId = "sheet-a"
                )
            )
            val snackbars = mutableListOf<String>()
            var archiveResets = 0
            var membersLoadedCount = 0
            val callbacks = HouseholdActionCallbacks(
                updateState = uiState::update,
                emitSnackbar = { snackbars += it },
                onResetArchive = { archiveResets++ },
                onMembersLoaded = { membersLoadedCount++ }
            )

            // Con 1 movimiento pendiente, switchHousehold queda bloqueado
            pendingDao.insert(
                PendingMovimientoEntity(
                    idUuid = "p-1",
                    fecha = "2026-12-01",
                    mesAnio = "2026-12",
                    pagadoPor = "ana@hogar.cl",
                    categoria = "Supermercado",
                    descripcion = "Pan",
                    moneda = "CLP",
                    montoOriginal = 2_000.0,
                    tipoCambio = 1.0,
                    montoClp = 2_000L,
                    modoReparto = "PARTES_IGUALES",
                    detalleRepartoJson = "{}",
                    registradoPor = "ana@hogar.cl"
                )
            )
            coordinator.switchHousehold(
                scope = this,
                state = uiState.value,
                target = HogarOrigen("sheet-b", "Casa B"),
                callbacks = callbacks
            )
            advanceUntilIdle()
            assertTrue(snackbars.last().contains("pendiente", ignoreCase = true))
            assertEquals(0, membersLoadedCount)

            // Con solo un tombstone (borrado en vuelo), switchHousehold también queda bloqueado
            pendingDao.markDeletedPending("p-1")
            assertEquals(0, pendingDao.countPending())
            assertEquals(1, pendingDao.countPendingForSync())
            snackbars.clear()
            coordinator.switchHousehold(
                scope = this,
                state = uiState.value,
                target = HogarOrigen("sheet-b", "Casa B"),
                callbacks = callbacks
            )
            advanceUntilIdle()
            assertTrue(snackbars.last().contains("pendiente", ignoreCase = true))
            assertEquals(0, membersLoadedCount)

            // Sin pendientes, cambia de casa y recarga integrantes
            pendingDao.deleteAll()
            coordinator.switchHousehold(
                scope = this,
                state = uiState.value,
                target = HogarOrigen("sheet-b", "Casa B"),
                callbacks = callbacks
            )
            advanceUntilIdle()
            assertEquals(2, uiState.value.integrantes.size)
            assertEquals(1, archiveResets)
            assertEquals(1, membersLoadedCount)
            assertTrue(snackbars.last().contains("Casa B"))

            // Quitar casa inactiva limpia también sus gastos recurrentes
            uiState.update { it.copy(activeSpreadsheetId = "sheet-a") }
            coordinator.removeSavedHousehold(
                scope = this,
                activeSpreadsheetId = "sheet-a",
                spreadsheetId = "sheet-b",
                emitSnackbar = { snackbars += it }
            )
            advanceUntilIdle()
            assertTrue(recurringDao.getByHousehold("sheet-b").isEmpty())

            // Reset completo de planilla emite onCompleted
            var resetCompleted = false
            coordinator.resetAllData(
                scope = this,
                isSaving = false,
                callbacks = callbacks,
                onCompleted = { resetCompleted = true }
            )
            advanceUntilIdle()
            assertTrue(resetCompleted)
            assertEquals(2, archiveResets)
        }

    @Test
    fun `SettingsMembersCoordinator valida saldo abierto antes de mutar integrante`() =
        runCoordTest { dispatcher ->
            var members = listOf(
                Integrante("ana@hogar.cl", "Ana"),
                Integrante("beto@hogar.cl", "Beto")
            )
            val movimientosJson =
                """["u1","2026-12-01","2026-12","ana@hogar.cl","Supermercado","Compra",""" +
                    """"CLP","10000","1","10000","Partes iguales",""" +
                    """"{\"ana@hogar.cl\":50.0,\"beto@hogar.cl\":50.0}",""" +
                    """"ana@hogar.cl","GASTO"]"""
            val transport = FakeHttpClientTransport { req ->
                when {
                    req.method == "GET" && req.url.contains("Configuracion%21A") -> {
                        val rows = members.joinToString(",") {
                            """["${it.email}","${it.nombre}",0]"""
                        }
                        HttpResponse(200, """{"values":[$rows]}""")
                    }

                    req.method == "GET" && req.url.contains("Movimientos") ->
                        HttpResponse(200, """{"values":[$movimientosJson]}""")

                    req.method == "PUT" && req.url.contains("Configuracion%21A") -> {
                        HttpResponse(200, "{}")
                    }

                    else -> HttpResponse(200, """{"values":[]}""")
                }
            }
            val executor = buildExecutor(transport, dispatcher)
            val prefs = PreferencesRepository(VmTestDataStore(), dispatcher)
            prefs.saveSpreadsheetId("sheet-m", "Casa M")
            prefs.saveUserProfile("ana@hogar.cl", "Ana")
            val sheetsRepo = SheetsRepository(executor, dispatcher)
            val householdRepo = HouseholdConfigRepository(executor, prefs, sheetsRepo, dispatcher)
            val validator = MemberSettlementValidator(
                pendingMovimientosRepository = PendingMovimientosRepository(
                    VmFakePendingMovimientoDao()
                ),
                sheetsRepository = sheetsRepo,
                defaultDispatcher = dispatcher
            )
            val coordinator = SettingsMembersCoordinator(
                householdConfigRepository = householdRepo,
                preferencesRepository = prefs,
                settlementValidator = validator,
                syncScheduler = SyncScheduler(),
                reauthCoordinator = ReauthCoordinator()
            )

            val uiState = MutableStateFlow(
                ConfiguracionUiState(
                    currentUserEmail = "ana@hogar.cl",
                    currentUserName = "Ana"
                )
            )
            val snackbars = mutableListOf<String>()
            val callbacks = MembersActionCallbacks(
                updateState = uiState::update,
                emitSnackbar = { snackbars += it }
            )

            coordinator.loadMembers(scope = this, force = true, updateState = uiState::update)
            advanceUntilIdle()
            assertEquals(2, uiState.value.integrantes.size)

            // Con saldo pendiente ($5.000), bloquear eliminación de Beto
            coordinator.removeMember(
                scope = this,
                state = uiState.value,
                email = "beto@hogar.cl",
                callbacks = callbacks
            )
            advanceUntilIdle()
            assertTrue(snackbars.last().contains("saldo pendiente", ignoreCase = true))

            // Cambiar solo el nombre del usuario actual no exige saldo 0 y actualiza perfil local
            members = listOf(
                Integrante("ana@hogar.cl", "Ana María"),
                Integrante("beto@hogar.cl", "Beto")
            )
            coordinator.updateMember(
                scope = this,
                state = uiState.value,
                request = MemberUpdateRequest(
                    originalEmail = "ana@hogar.cl",
                    newEmail = "ana@hogar.cl",
                    newNombre = "Ana María"
                ),
                callbacks = callbacks
            )
            advanceUntilIdle()
            assertEquals("Ana María", prefs.userNameFlow.first())
            assertTrue(snackbars.last().contains("actualizado", ignoreCase = true))

            // Con movimientos vacíos (saldo $0), permite eliminar a Beto
            var zeroMembers = listOf(
                Integrante("ana@hogar.cl", "Ana María"),
                Integrante("beto@hogar.cl", "Beto")
            )
            val zeroTransport = FakeHttpClientTransport { req ->
                when {
                    req.method == "GET" && req.url.contains("Configuracion%21A") -> {
                        val rows = zeroMembers.joinToString(",") {
                            """["${it.email}","${it.nombre}",0]"""
                        }
                        HttpResponse(200, """{"values":[$rows]}""")
                    }

                    req.method == "PUT" && req.url.contains("Configuracion%21A") -> {
                        zeroMembers = listOf(Integrante("ana@hogar.cl", "Ana María"))
                        HttpResponse(200, "{}")
                    }

                    else -> HttpResponse(200, """{"values":[]}""")
                }
            }
            val zeroExecutor = buildExecutor(zeroTransport, dispatcher)
            val zeroSheetsRepo = SheetsRepository(zeroExecutor, dispatcher)
            val zeroCoordinator = SettingsMembersCoordinator(
                householdConfigRepository = HouseholdConfigRepository(
                    zeroExecutor,
                    prefs,
                    zeroSheetsRepo,
                    dispatcher
                ),
                preferencesRepository = prefs,
                settlementValidator = MemberSettlementValidator(
                    pendingMovimientosRepository = PendingMovimientosRepository(
                        VmFakePendingMovimientoDao()
                    ),
                    sheetsRepository = zeroSheetsRepo,
                    defaultDispatcher = dispatcher
                ),
                syncScheduler = SyncScheduler(),
                reauthCoordinator = ReauthCoordinator()
            )
            zeroCoordinator.removeMember(
                scope = this,
                state = uiState.value,
                email = "beto@hogar.cl",
                callbacks = callbacks
            )
            advanceUntilIdle()
            assertEquals(1, uiState.value.integrantes.size)
            assertFalse(uiState.value.canRemoveMembers)
            assertTrue(snackbars.last().contains("eliminado", ignoreCase = true))
        }
}

private class RecordingAnalyticsBackend : AnalyticsBackend {
    var enabled: Boolean = false
    val events = mutableListOf<String>()

    override fun setCollectionEnabled(enabled: Boolean) {
        this.enabled = enabled
    }

    override fun logEvent(name: String, params: Map<String, String>) {
        events += name
    }

    override fun resetAnalyticsData() = Unit
}

private class SettingsFakeRecurringDao : RecurringExpenseDao {
    private val items = MutableStateFlow<List<RecurringExpenseEntity>>(emptyList())

    override fun observeByHousehold(spreadsheetId: String): Flow<List<RecurringExpenseEntity>> =
        items.map { list -> list.filter { it.spreadsheetId == spreadsheetId } }

    override suspend fun getByHousehold(spreadsheetId: String): List<RecurringExpenseEntity> =
        items.value.filter { it.spreadsheetId == spreadsheetId }

    override suspend fun upsert(entity: RecurringExpenseEntity) {
        items.value = items.value.filterNot { it.id == entity.id } + entity
    }

    override suspend fun setActive(id: String, isActive: Boolean) = Unit
    override suspend fun markApplied(id: String, mesAnio: String?) = Unit
    override suspend fun markAppliedBatch(ids: List<String>, mesAnio: String) = Unit
    override suspend fun markSkipped(id: String, mesAnio: String?) = Unit
    override suspend fun deleteById(id: String) = Unit

    override suspend fun deleteByHousehold(spreadsheetId: String) {
        items.value = items.value.filterNot { it.spreadsheetId == spreadsheetId }
    }

    override suspend fun deleteAll() {
        items.value = emptyList()
    }
}
