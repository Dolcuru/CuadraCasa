package cl.cuadracasa.app.core

import java.time.ZoneId

object Constants {
    const val APP_NAME = "CuadraCasa"
    const val SPREADSHEET_TITLE = "CuadraCasa_Gastos_Hogar"

    const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"
    const val SCOPE_OPENID = "openid"
    const val SCOPE_USERINFO_EMAIL = "https://www.googleapis.com/auth/userinfo.email"
    const val SCOPE_USERINFO_PROFILE = "https://www.googleapis.com/auth/userinfo.profile"

    val BASIC_SIGN_IN_SCOPES = listOf(
        SCOPE_OPENID,
        SCOPE_USERINFO_EMAIL,
        SCOPE_USERINFO_PROFILE
    )

    val DRIVE_FILE_SCOPES = listOf(
        SCOPE_DRIVE_FILE
    )

    val REQUIRED_SCOPES = DRIVE_FILE_SCOPES + BASIC_SIGN_IN_SCOPES

    const val USERINFO_URL = "https://www.googleapis.com/oauth2/v3/userinfo"
    const val MINDICADOR_DOLAR_URL = "https://mindicador.cl/api/dolar"
    const val PRIVACY_POLICY_URL = "https://cuadracasa.cl/privacidad.html"

    const val HTTP_CONNECT_TIMEOUT_MS = 10_000
    const val HTTP_READ_TIMEOUT_MS = 10_000
    const val HTTP_SHEETS_READ_TIMEOUT_MS = 30_000
    const val HTTP_SHEETS_ARCHIVE_READ_TIMEOUT_MS = 60_000
    const val USD_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
    const val TAB_AUTO_REFRESH_TTL_MS = 30_000L

    const val SHEET_MOVIMIENTOS = "Movimientos"
    const val SHEET_PRESUPUESTO = "Presupuesto"
    const val SHEET_LIQUIDACION = "Liquidacion"
    const val SHEET_CONFIGURACION = "Configuracion"
    const val SHEET_HISTORICO_PREFIX = "Historico_"

    val MOVIMIENTOS_HEADERS = listOf(
        "ID_UUID",
        "Fecha",
        "Mes_Anio",
        "Pagado_Por",
        "Categoria",
        "Descripcion",
        "Moneda",
        "Monto_Original",
        "Tipo_Cambio",
        "Monto_CLP",
        "Modo_Reparto",
        "Detalle_Reparto",
        "Registrado_Por",
        "Tipo_Movimiento"
    )

    val PRESUPUESTO_HEADERS = listOf(
        "Categoria",
        "Presupuesto_Mensual_CLP",
        "Mes_Referencia",
        "Gastado_Mes_CLP",
        "Disponible_CLP",
        "Porcentaje_Uso",
        "Updated_At"
    )

    val LIQUIDACION_HEADERS = listOf(
        "Integrante",
        "Pagado_CLP",
        "Corresponde_CLP",
        "Saldo_Neto_CLP"
    )

    val CONFIGURACION_HEADERS = listOf(
        "Email",
        "Nombre",
        "Porcentaje_Default"
    )

    val CONFIGURACION_CATEGORIAS_HEADERS = listOf(
        "Categoria_Gasto",
        "Categoria_Ingreso"
    )

    val DEFAULT_CATEGORIES = listOf(
        "Supermercado",
        "Cuentas y Servicios",
        "Arriendo/Dividendo",
        "Transporte/Bencina",
        "Salud/Farmacia",
        "Suscripciones",
        "Ocio/Salidas",
        "Hogar/Mantención"
    )

    val INCOME_CATEGORIES = listOf(
        "Sueldo / Pensión",
        "Honorarios / Boletas",
        "Bono / Aguinaldo",
        "Arriendo / Inversiones",
        "Reembolso / Devolución",
        "Otro Ingreso"
    )

    const val CATEGORY_TRANSFERENCIA = "Transferencia"

    const val SYNC_UNIQUE_WORK_NAME = "sync_gastos"
    const val MAX_HOUSEHOLD_MEMBERS = 11
    const val MAX_ADDITIONAL_MEMBERS = 10

    // Filas 2..12 en Configuracion!A2:C12
    const val CONFIGURACION_LAST_ROW = 1 + MAX_HOUSEHOLD_MEMBERS
    const val MAX_CATEGORIES_PER_TYPE = 50
    const val MAX_SUGGESTED_TRANSFERS = 10

    // Filas 2 a 30 inclusive (11 saldos + sep + header + hasta 10 transferencias)
    const val LIQUIDACION_DATA_ROW_COUNT = 29

    // Archivo histórico de movimientos por años cerrados
    const val ARCHIVE_RECOMMENDED_ROW_THRESHOLD = 8_000
    const val ARCHIVE_APPEND_CHUNK_SIZE = 500
    const val ARCHIVE_DELETE_BATCH_MAX_REQUESTS = 200

    val TIMEZONE_SANTIAGO: ZoneId = ZoneId.of("America/Santiago")
}
