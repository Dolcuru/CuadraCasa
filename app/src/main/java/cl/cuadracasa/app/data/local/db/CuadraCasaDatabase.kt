package cl.cuadracasa.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [PendingMovimientoEntity::class],
    version = 3,
    exportSchema = false
)
abstract class CuadraCasaDatabase : RoomDatabase() {
    abstract fun pendingMovimientoDao(): PendingMovimientoDao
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
}
