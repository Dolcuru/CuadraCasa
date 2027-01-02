package cl.cuadracasa.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        PendingMovimientoEntity::class,
        BankSuggestionEntity::class,
        RecurringExpenseEntity::class,
        BillSplitEntity::class
    ],
    version = 7,
    exportSchema = true
)
abstract class CuadraCasaDatabase : RoomDatabase() {
    abstract fun pendingMovimientoDao(): PendingMovimientoDao
    abstract fun bankSuggestionDao(): BankSuggestionDao
    abstract fun recurringExpenseDao(): RecurringExpenseDao
    abstract fun billSplitDao(): BillSplitDao
}

object CuadraCasaMigrations {
    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE pending_movimientos ADD COLUMN tipoMovimiento TEXT NOT NULL DEFAULT 'GASTO'"
            )
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE pending_movimientos_new (
                    idUuid TEXT NOT NULL PRIMARY KEY,
                    fecha TEXT NOT NULL,
                    mesAnio TEXT NOT NULL,
                    pagadoPor TEXT NOT NULL,
                    categoria TEXT NOT NULL,
                    descripcion TEXT NOT NULL,
                    moneda TEXT NOT NULL,
                    montoOriginal REAL NOT NULL,
                    tipoCambio REAL NOT NULL,
                    montoClp INTEGER NOT NULL,
                    modoReparto TEXT NOT NULL,
                    detalleRepartoJson TEXT NOT NULL,
                    registradoPor TEXT NOT NULL,
                    tipoMovimiento TEXT NOT NULL,
                    createdAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO pending_movimientos_new (
                    idUuid, fecha, mesAnio, pagadoPor, categoria, descripcion, moneda,
                    montoOriginal, tipoCambio, montoClp, modoReparto, detalleRepartoJson,
                    registradoPor, tipoMovimiento, createdAt
                )
                SELECT
                    idUuid, fecha, mesAnio, pagadoPor, categoria, descripcion, moneda,
                    montoOriginal, tipoCambio, montoClp, modoReparto, detalleRepartoJson,
                    registradoPor, tipoMovimiento, createdAt
                FROM pending_movimientos
                WHERE isSynced = 0
                """.trimIndent()
            )
            db.execSQL("DROP TABLE pending_movimientos")
            db.execSQL("ALTER TABLE pending_movimientos_new RENAME TO pending_movimientos")
        }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS bank_suggestions (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    bankId TEXT NOT NULL,
                    bankName TEXT NOT NULL,
                    descripcion TEXT NOT NULL,
                    moneda TEXT NOT NULL,
                    montoOriginal REAL NOT NULL,
                    fechaIso TEXT NOT NULL,
                    dedupKey TEXT NOT NULL,
                    detectedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE UNIQUE INDEX IF NOT EXISTS index_bank_suggestions_dedupKey
                ON bank_suggestions (dedupKey)
                """.trimIndent()
            )
        }
    }

    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS recurring_expenses (
                    id TEXT NOT NULL PRIMARY KEY,
                    spreadsheetId TEXT NOT NULL,
                    descripcion TEXT NOT NULL,
                    categoria TEXT NOT NULL,
                    moneda TEXT NOT NULL,
                    montoOriginal REAL NOT NULL,
                    modoReparto TEXT NOT NULL,
                    dayOfMonth INTEGER NOT NULL,
                    pagadoPor TEXT NOT NULL,
                    lastAppliedMesAnio TEXT,
                    lastSkippedMesAnio TEXT,
                    isActive INTEGER NOT NULL,
                    createdAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS
                index_recurring_expenses_spreadsheetId_isActive_dayOfMonth
                ON recurring_expenses (spreadsheetId, isActive, dayOfMonth)
                """.trimIndent()
            )
        }
    }

    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS bill_splits (
                    id TEXT NOT NULL PRIMARY KEY,
                    titulo TEXT NOT NULL,
                    fechaIso TEXT NOT NULL,
                    totalClp INTEGER NOT NULL,
                    mode TEXT NOT NULL,
                    payloadJson TEXT NOT NULL,
                    allPaid INTEGER NOT NULL,
                    createdAt INTEGER NOT NULL,
                    updatedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS index_bill_splits_updatedAt
                ON bill_splits (updatedAt)
                """.trimIndent()
            )
        }
    }

    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE pending_movimientos ADD COLUMN isDeletedPending INTEGER NOT NULL DEFAULT 0"
            )
        }
    }
}
