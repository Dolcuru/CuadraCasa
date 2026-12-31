package cl.cuadracasa.app

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.room.withTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cl.cuadracasa.app.data.local.db.BankSuggestionEntity
import cl.cuadracasa.app.data.local.db.BillSplitEntity
import cl.cuadracasa.app.data.local.db.CuadraCasaDatabase
import cl.cuadracasa.app.data.local.db.CuadraCasaMigrations
import cl.cuadracasa.app.data.local.db.PendingMovimientoEntity
import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CuadraCasaDatabaseInstrumentedTest {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        CuadraCasaDatabase::class.java
    )

    private lateinit var db: CuadraCasaDatabase

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, CuadraCasaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun pendingMovimientoDao_crudRenameAndDedup() = runBlocking {
        val dao = db.pendingMovimientoDao()
        val m1 = PendingMovimientoEntity(
            idUuid = "u-1",
            fecha = "2026-12-10",
            mesAnio = "2026-12",
            pagadoPor = "ana@hogar.cl",
            categoria = "Supermercado",
            descripcion = "Lider",
            moneda = "CLP",
            montoOriginal = 25000.0,
            tipoCambio = 1.0,
            montoClp = 25000L,
            modoReparto = "Partes iguales",
            detalleRepartoJson = """{"ana@hogar.cl":50.0,"beto@hogar.cl":50.0}""",
            registradoPor = "ana@hogar.cl",
            tipoMovimiento = "GASTO",
            createdAt = 100L
        )
        dao.insert(m1)

        assertEquals(1, dao.countPending())
        assertEquals(
            1,
            dao.countMatchingRecent("2026-12-10", 25000L, "  lider  ", "gasto")
        )

        val updated = dao.updatePendingIfUnsynced(
            idUuid = "u-1",
            fecha = "2026-12-11",
            mesAnio = "2026-12",
            pagadoPor = "ana@hogar.cl",
            categoria = "Supermercado",
            descripcion = "Jumbo",
            moneda = "CLP",
            montoOriginal = 30000.0,
            tipoCambio = 1.0,
            montoClp = 30000L,
            modoReparto = "Partes iguales",
            detalleRepartoJson = m1.detalleRepartoJson,
            tipoMovimiento = "GASTO"
        )
        assertEquals(1, updated)

        val renamed = dao.renameCategory("supermercado", "Alimentos", "gasto")
        assertEquals(1, renamed)

        val batch = dao.getPendingBatch(10)
        assertEquals("Jumbo", batch.single().descripcion)
        assertEquals("Alimentos", batch.single().categoria)

        dao.deleteByUuids(listOf("u-1"))
        assertEquals(0, dao.countPending())
    }

    @Test
    fun bankSuggestionDao_deduplicatesAndPurgesOld() = runBlocking {
        val dao = db.bankSuggestionDao()
        val oldItem = BankSuggestionEntity(
            bankId = "itau",
            bankName = "Banco Itaú",
            descripcion = "Cafe",
            moneda = "CLP",
            montoOriginal = 4500.0,
            fechaIso = "2026-11-01",
            dedupKey = "dup-1",
            detectedAt = 1000L
        )
        val duplicate = oldItem.copy(detectedAt = 2000L)
        val recent = oldItem.copy(dedupKey = "dup-2", detectedAt = 50000L)

        dao.insertIgnore(oldItem)
        dao.insertIgnore(duplicate)
        dao.insertIgnore(recent)
        assertEquals(2, dao.observeAll().first().size)

        dao.deleteOlderThan(10000L)
        val remaining = dao.observeAll().first()
        assertEquals(1, remaining.size)
        assertEquals("dup-2", remaining.single().dedupKey)
    }

    @Test
    fun recurringExpenseDao_isolatesHouseholdsAndUpdatesState() = runBlocking {
        val dao = db.recurringExpenseDao()
        val r1 = RecurringExpenseEntity(
            id = "r-1",
            spreadsheetId = "casa-a",
            descripcion = "Arriendo",
            categoria = "Arriendo/Dividendo",
            montoOriginal = 550000.0,
            dayOfMonth = 5
        )
        val r2 = RecurringExpenseEntity(
            id = "r-2",
            spreadsheetId = "casa-b",
            descripcion = "Luz",
            categoria = "Cuentas y Servicios",
            montoOriginal = 35000.0,
            dayOfMonth = 15
        )
        dao.upsert(r1)
        dao.upsert(r2)

        assertEquals(listOf("r-1"), dao.getByHousehold("casa-a").map { it.id })
        assertEquals(listOf("r-2"), dao.getByHousehold("casa-b").map { it.id })

        dao.markApplied("r-1", "2026-12")
        dao.markSkipped("r-1", "2026-11")
        dao.setActive("r-1", false)

        val loaded = dao.observeByHousehold("casa-a").first().single()
        assertEquals("2026-12", loaded.lastAppliedMesAnio)
        assertEquals("2026-11", loaded.lastSkippedMesAnio)
        assertEquals(false, loaded.isActive)

        dao.deleteByHousehold("casa-a")
        assertTrue(dao.getByHousehold("casa-a").isEmpty())
        assertEquals(1, dao.getByHousehold("casa-b").size)
    }

    @Test
    fun migrate4To5_preservesExistingDataAndCreatesRecurringTable() = runBlocking {
        val dbName = "migration-4-5-test.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(dbName)

        migrationHelper.createDatabase(dbName, 4).apply {
            insert(
                "pending_movimientos",
                SQLiteDatabase.CONFLICT_ABORT,
                ContentValues().apply {
                    put("idUuid", "mig-u1")
                    put("fecha", "2026-12-01")
                    put("mesAnio", "2026-12")
                    put("pagadoPor", "ana@hogar.cl")
                    put("categoria", "Supermercado")
                    put("descripcion", "Compra previa")
                    put("moneda", "CLP")
                    put("montoOriginal", 12000.0)
                    put("tipoCambio", 1.0)
                    put("montoClp", 12000L)
                    put("modoReparto", "Partes iguales")
                    put("detalleRepartoJson", """{"ana@hogar.cl":100.0}""")
                    put("registradoPor", "ana@hogar.cl")
                    put("tipoMovimiento", "GASTO")
                    put("createdAt", 1234L)
                }
            )
            insert(
                "bank_suggestions",
                SQLiteDatabase.CONFLICT_ABORT,
                ContentValues().apply {
                    put("bankId", "itau")
                    put("bankName", "Banco Itaú")
                    put("descripcion", "Farmacia")
                    put("moneda", "CLP")
                    put("montoOriginal", 8500.0)
                    put("fechaIso", "2026-12-01")
                    put("dedupKey", "mig-dup")
                    put("detectedAt", 5678L)
                }
            )
            close()
        }

        val migrated = migrationHelper.runMigrationsAndValidate(
            dbName,
            5,
            true,
            CuadraCasaMigrations.MIGRATION_4_5
        )
        migrated.close()

        val roomDb = Room.databaseBuilder(context, CuadraCasaDatabase::class.java, dbName)
            .addMigrations(
                CuadraCasaMigrations.MIGRATION_4_5,
                CuadraCasaMigrations.MIGRATION_5_6
            )
            .build()
        try {
            assertEquals(
                "mig-u1",
                roomDb.pendingMovimientoDao().getPendingBatch(10).single().idUuid
            )
            assertEquals(
                "mig-dup",
                roomDb.bankSuggestionDao().observeAll().first().single().dedupKey
            )

            roomDb.recurringExpenseDao().upsert(
                RecurringExpenseEntity(
                    id = "post-mig",
                    spreadsheetId = "sheet-1",
                    descripcion = "Internet",
                    categoria = "Cuentas y Servicios",
                    montoOriginal = 24990.0,
                    dayOfMonth = 10
                )
            )
            assertEquals(1, roomDb.recurringExpenseDao().getByHousehold("sheet-1").size)
        } finally {
            roomDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun billSplitDao_crudAndOrdering() = runBlocking {
        val dao = db.billSplitDao()
        val older = BillSplitEntity(
            id = "s-1",
            titulo = "Cena",
            fechaIso = "2026-12-20",
            totalClp = 24_000L,
            mode = "POR_ITEM",
            payloadJson = """{"id":"s-1"}""",
            allPaid = false,
            createdAt = 100L,
            updatedAt = 100L
        )
        val newer = older.copy(
            id = "s-2",
            titulo = "Pizza",
            totalClp = 18_000L,
            allPaid = true,
            updatedAt = 200L
        )
        dao.upsert(older)
        dao.upsert(newer)

        val ordered = dao.observeAll().first()
        assertEquals(listOf("s-2", "s-1"), ordered.map { it.id })
        assertEquals("Pizza", dao.getById("s-2")?.titulo)

        dao.deleteById("s-1")
        assertEquals(listOf("s-2"), dao.observeAll().first().map { it.id })

        dao.deleteAll()
        assertTrue(dao.observeAll().first().isEmpty())
    }

    @Test
    fun migrate5To6_preservesRecurringAndCreatesBillSplitsTable() = runBlocking {
        val dbName = "migration-5-6-test.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(dbName)

        migrationHelper.createDatabase(dbName, 5).apply {
            insert(
                "recurring_expenses",
                SQLiteDatabase.CONFLICT_ABORT,
                ContentValues().apply {
                    put("id", "rec-v5")
                    put("spreadsheetId", "sheet-v5")
                    put("descripcion", "Agua")
                    put("categoria", "Cuentas y Servicios")
                    put("moneda", "CLP")
                    put("montoOriginal", 18000.0)
                    put("modoReparto", "Partes iguales")
                    put("dayOfMonth", 12)
                    put("pagadoPor", "ana@hogar.cl")
                    put("isActive", 1)
                    put("createdAt", 999L)
                }
            )
            close()
        }

        val migrated = migrationHelper.runMigrationsAndValidate(
            dbName,
            6,
            true,
            CuadraCasaMigrations.MIGRATION_5_6
        )
        migrated.close()

        val roomDb = Room.databaseBuilder(context, CuadraCasaDatabase::class.java, dbName)
            .addMigrations(CuadraCasaMigrations.MIGRATION_5_6)
            .build()
        try {
            assertEquals(
                listOf("rec-v5"),
                roomDb.recurringExpenseDao().getByHousehold("sheet-v5").map { it.id }
            )
            roomDb.billSplitDao().upsert(
                BillSplitEntity(
                    id = "post-v6",
                    titulo = "Almuerzo",
                    fechaIso = "2026-12-26",
                    totalClp = 15_000L,
                    mode = "IGUALES",
                    payloadJson = """{"id":"post-v6"}""",
                    allPaid = false,
                    createdAt = 1000L,
                    updatedAt = 1000L
                )
            )
            assertEquals(1, roomDb.billSplitDao().observeAll().first().size)
        } finally {
            roomDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun migrate4To6_chainedMigrationPreservesAllTablesAndData() = runBlocking {
        val dbName = "migration-4-6-chain-test.db"
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.deleteDatabase(dbName)

        migrationHelper.createDatabase(dbName, 4).apply {
            insert(
                "pending_movimientos",
                SQLiteDatabase.CONFLICT_ABORT,
                ContentValues().apply {
                    put("idUuid", "chain-u1")
                    put("fecha", "2026-12-02")
                    put("mesAnio", "2026-12")
                    put("pagadoPor", "ana@hogar.cl")
                    put("categoria", "Supermercado")
                    put("descripcion", "Compra v4")
                    put("moneda", "CLP")
                    put("montoOriginal", 19990.0)
                    put("tipoCambio", 1.0)
                    put("montoClp", 19990L)
                    put("modoReparto", "Partes iguales")
                    put("detalleRepartoJson", """{"ana@hogar.cl":100.0}""")
                    put("registradoPor", "ana@hogar.cl")
                    put("tipoMovimiento", "GASTO")
                    put("createdAt", 2000L)
                }
            )
            insert(
                "bank_suggestions",
                SQLiteDatabase.CONFLICT_ABORT,
                ContentValues().apply {
                    put("bankId", "bci")
                    put("bankName", "Banco BCI")
                    put("descripcion", "Panadería")
                    put("moneda", "CLP")
                    put("montoOriginal", 4200.0)
                    put("fechaIso", "2026-12-02")
                    put("dedupKey", "chain-dup-1")
                    put("detectedAt", 3000L)
                }
            )
            close()
        }

        val migrated = migrationHelper.runMigrationsAndValidate(
            dbName,
            6,
            true,
            CuadraCasaMigrations.MIGRATION_4_5,
            CuadraCasaMigrations.MIGRATION_5_6
        )
        migrated.close()

        val roomDb = Room.databaseBuilder(context, CuadraCasaDatabase::class.java, dbName)
            .addMigrations(
                CuadraCasaMigrations.MIGRATION_4_5,
                CuadraCasaMigrations.MIGRATION_5_6
            )
            .build()
        try {
            assertEquals("chain-u1", roomDb.pendingMovimientoDao().getByUuid("chain-u1")?.idUuid)
            assertEquals(
                "chain-dup-1",
                roomDb.bankSuggestionDao().observeAll().first().single().dedupKey
            )
            roomDb.recurringExpenseDao().upsert(
                RecurringExpenseEntity(
                    id = "chain-rec-1",
                    spreadsheetId = "sheet-chain",
                    descripcion = "Arriendo",
                    categoria = "Arriendo/Dividendo",
                    montoOriginal = 500_000.0,
                    dayOfMonth = 5
                )
            )
            roomDb.billSplitDao().upsert(
                BillSplitEntity(
                    id = "chain-split-1",
                    titulo = "Asado",
                    fechaIso = "2026-12-28",
                    totalClp = 45_000L,
                    mode = "IGUALES",
                    payloadJson = """{"id":"chain-split-1"}""",
                    allPaid = false,
                    createdAt = 4000L,
                    updatedAt = 4000L
                )
            )
            assertEquals(1, roomDb.recurringExpenseDao().getByHousehold("sheet-chain").size)
            assertEquals(1, roomDb.billSplitDao().observeAll().first().size)
        } finally {
            roomDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun pendingMovimientoDao_inFlightEditProtectsAgainstStaleDelete() = runBlocking {
        val dao = db.pendingMovimientoDao()
        val original = PendingMovimientoEntity(
            idUuid = "inflight-1",
            fecha = "2026-12-15",
            mesAnio = "2026-12",
            pagadoPor = "ana@hogar.cl",
            categoria = "Supermercado",
            descripcion = "Compra original",
            moneda = "CLP",
            montoOriginal = 10_000.0,
            tipoCambio = 1.0,
            montoClp = 10_000L,
            modoReparto = "Partes iguales",
            detalleRepartoJson = """{"ana@hogar.cl":100.0}""",
            registradoPor = "ana@hogar.cl",
            tipoMovimiento = "GASTO",
            createdAt = 100L
        )
        dao.insert(original)

        // Usuario edita el monto mientras SyncMovimientosWorker aún está enviando el snapshot previo
        val updatedRows = dao.updatePendingIfUnsynced(
            idUuid = original.idUuid,
            fecha = original.fecha,
            mesAnio = original.mesAnio,
            pagadoPor = original.pagadoPor,
            categoria = original.categoria,
            descripcion = "Compra editada en vuelo",
            moneda = original.moneda,
            montoOriginal = 18_500.0,
            tipoCambio = original.tipoCambio,
            montoClp = 18_500L,
            modoReparto = original.modoReparto,
            detalleRepartoJson = original.detalleRepartoJson,
            tipoMovimiento = original.tipoMovimiento
        )
        assertEquals(1, updatedRows)

        // deleteIfUnchanged con snapshot obsoleto NO borra la fila editada
        val staleDeleted = dao.deleteIfUnchanged(
            idUuid = original.idUuid,
            fecha = original.fecha,
            mesAnio = original.mesAnio,
            pagadoPor = original.pagadoPor,
            categoria = original.categoria,
            descripcion = original.descripcion,
            moneda = original.moneda,
            montoOriginal = original.montoOriginal,
            tipoCambio = original.tipoCambio,
            montoClp = original.montoClp,
            modoReparto = original.modoReparto,
            detalleRepartoJson = original.detalleRepartoJson,
            tipoMovimiento = original.tipoMovimiento
        )
        assertEquals(0, staleDeleted)
        assertEquals(18_500L, dao.getByUuid(original.idUuid)?.montoClp)

        // deleteIfUnchanged con el payload actualizado sí limpia la fila
        val freshDeleted = dao.deleteIfUnchanged(
            idUuid = original.idUuid,
            fecha = original.fecha,
            mesAnio = original.mesAnio,
            pagadoPor = original.pagadoPor,
            categoria = original.categoria,
            descripcion = "Compra editada en vuelo",
            moneda = original.moneda,
            montoOriginal = 18_500.0,
            tipoCambio = original.tipoCambio,
            montoClp = 18_500L,
            modoReparto = original.modoReparto,
            detalleRepartoJson = original.detalleRepartoJson,
            tipoMovimiento = original.tipoMovimiento
        )
        assertEquals(1, freshDeleted)
        assertEquals(0, dao.countPending())
    }

    @Test
    fun databaseWithTransaction_rollsBackAllTablesAtomicallyOnFailure() = runBlocking {
        val recurringDao = db.recurringExpenseDao()
        val pendingDao = db.pendingMovimientoDao()
        val recurring = RecurringExpenseEntity(
            id = "tx-rec-1",
            spreadsheetId = "sheet-tx",
            descripcion = "Luz",
            categoria = "Cuentas y Servicios",
            montoOriginal = 32_000.0,
            dayOfMonth = 10
        )
        recurringDao.upsert(recurring)

        val err = runCatching {
            db.withTransaction {
                pendingDao.insert(
                    PendingMovimientoEntity(
                        idUuid = "tx-mov-1",
                        fecha = "2026-12-10",
                        mesAnio = "2026-12",
                        pagadoPor = "ana@hogar.cl",
                        categoria = "Cuentas y Servicios",
                        descripcion = "Luz",
                        moneda = "CLP",
                        montoOriginal = 32_000.0,
                        tipoCambio = 1.0,
                        montoClp = 32_000L,
                        modoReparto = "Partes iguales",
                        detalleRepartoJson = """{"ana@hogar.cl":100.0}""",
                        registradoPor = "ana@hogar.cl",
                        tipoMovimiento = "GASTO",
                        createdAt = 500L
                    )
                )
                recurringDao.markApplied("tx-rec-1", "2026-12")
                throw IllegalStateException("Fallo atómico simulado")
            }
        }.exceptionOrNull()

        assertTrue(err is IllegalStateException)
        assertEquals(0, pendingDao.countPending())
        assertEquals(null, recurringDao.getByHousehold("sheet-tx").single().lastAppliedMesAnio)
    }
}
