package cl.cuadracasa.app.domain.logic.statements

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.util.Locale

/**
 * Clasificador y filtro compartido entre bancos para categorizar movimientos de cartolas
 * y excluir pagos duplicados de tarjeta o traspasos internos.
 */
object StatementCategorizer {

    private val FOOTER_GARBAGE_REGEX = Regex("""\(600\)\s*686\s*0888.*""")
    private val PAGE_MARKER_REGEX = Regex("P[áa]gina\\s*\\d+", RegexOption.IGNORE_CASE)
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val BONO_WORD_REGEX = Regex("\\bBONO\\b")

    fun cleanDescription(raw: String): String = raw
        .replace(FOOTER_GARBAGE_REGEX, "")
        .replace(PAGE_MARKER_REGEX, "")
        .replace(MULTI_SPACE_REGEX, " ")
        .trim(' ', '-', '|')

    /**
     * Devuelve el motivo de exclusión si la línea corresponde a un pago de tarjeta ya detallado
     * en el estado de TC, un movimiento de línea de crédito, DAP o traspaso propio del titular.
     */
    fun exclusionReasonForCartola(
        description: String,
        holderNameTokens: List<String> = emptyList()
    ): String? {
        val normalized = normalizeUpper(description)
        val isUsdCardPayment = "US$" in normalized ||
            "USD" in normalized ||
            "DOLAR" in normalized ||
            "INTERNACIONAL" in normalized
        return when {
            !isUsdCardPayment && (
                "PAGO AUTOMAT. TARJETA CREDITO" in normalized ||
                    "PAGO AUTOMATICO TARJETA DE CREDITO" in normalized ||
                    "PAGO AUTOMATICO TARJETA CREDITO" in normalized ||
                    "PAGO TARJETA CREDITO" in normalized ||
                    "PAGO TARJETA DE CREDITO" in normalized ||
                    "PAGO DEUDA TARJETA DE CREDITO" in normalized ||
                    "PAGO DEUDA TARJETA CREDITO" in normalized ||
                    "CARGO POR PAGO TC" in normalized
                ) ->
                "Pago de tarjeta de crédito (evita duplicar compras del estado TC)"

            "ABONO DESDE LINEA DE CREDITO" in normalized ||
                "TRANSFERENCIA DESDE LINEA DE CREDI" in normalized ||
                "CARGO LC POR FALTA DE FONDOS" in normalized ||
                "PAGO LINEA DE CREDITO" in normalized ||
                "PAGO LINEA DE CRED" in normalized ||
                "AMORTIZACION A LINEA DE CREDITO" in normalized ||
                "AMORTIZACION LINEA DE CREDITO" in normalized ||
                "TRASPASO DESDE LINEA SOBREGIRO" in normalized ||
                "TRASPASO DESDE LINEA DE SOBREGIRO" in normalized ||
                "AMORTIZACION LINEA DE SOBREGIRO" in normalized ||
                "AMORTIZACION LINEA SOBREGIRO" in normalized ||
                "PAGO AUTO SOBREGIRO" in normalized ||
                "PAGO LINEA DE SOBREGIRO" in normalized ||
                "PAGO LINEA SOBREGIRO" in normalized ->
                "Movimiento interno de línea de crédito"

            "INVERSION DAP" in normalized || "PAGO DAP" in normalized ->
                "Operación de depósito a plazo (DAP)"

            isSelfTransfer(normalized, holderNameTokens) ->
                "Traspaso entre cuentas propias del titular"

            else -> null
        }
    }

    private val NON_LETTERS_REGEX = Regex("[^A-Z]+")

    /**
     * Extrae nombre y primer apellido del titular para detectar traspasos propios automáticamente.
     */
    fun extractHolderTokens(holderFullName: String?): List<String> {
        if (holderFullName.isNullOrBlank()) return emptyList()
        return normalizeUpper(holderFullName)
            .split(NON_LETTERS_REGEX)
            .filter { it.length >= 4 }
            .distinct()
    }

    private fun isSelfTransfer(normalizedDesc: String, holderTokens: List<String>): Boolean {
        if (holderTokens.size < 2) return false
        val isTransfer = normalizedDesc.contains("TRANSFERENCIA A ") ||
            normalizedDesc.contains("TRANSFERENCIA DE ") ||
            normalizedDesc.contains("TRANSF. A ") ||
            normalizedDesc.contains("TRANSF. DE ") ||
            normalizedDesc.contains("TRANSFER A ") ||
            normalizedDesc.contains("TRANSFER DE ") ||
            normalizedDesc.contains("TRASPASO A:") ||
            normalizedDesc.contains("TRASPASO DE:") ||
            normalizedDesc.contains("TRASPASO A ") ||
            normalizedDesc.contains("TRASPASO DE ")
        if (!isTransfer) return false
        val firstName = holderTokens.first()
        if (!normalizedDesc.contains(firstName)) return false
        val otherTokens = holderTokens.drop(1)
        return otherTokens.any { token ->
            val prefix = token.take(5)
            (prefix.length >= 4 && normalizedDesc.contains(prefix)) ||
                (token.length >= 4 && normalizedDesc.endsWith(token.take(4)))
        }
    }

    fun categorize(
        description: String,
        tipo: TipoMovimiento,
        availableExpenseCategories: List<String> = Constants.DEFAULT_CATEGORIES,
        availableIncomeCategories: List<String> = Constants.INCOME_CATEGORIES
    ): String {
        val u = normalizeUpper(description)
        if (tipo == TipoMovimiento.INGRESO) {
            val preferred = when {
                containsAny(u, "REMUNERACION", "PAGO RECIBIDO REM", "SUELDO", "PENSION") ->
                    "Sueldo / Pensión"

                containsAny(u, "HONORARIO", "BOLETA", "PROVEEDOR") -> "Honorarios / Boletas"

                BONO_WORD_REGEX.containsMatchIn(u) || "AGUINALDO" in u -> "Bono / Aguinaldo"

                containsAny(u, "FFMM", "FONDO MUTUO", "DIVIDENDO", "ARRIENDO", "INTERES") ->
                    "Arriendo / Inversiones"

                containsAny(
                    u,
                    "DEVOLUCION",
                    "REEMBOLSO",
                    "CASHBACK",
                    "BCIPLUS",
                    "CANJE OPENSKY",
                    "REVERSA",
                    "DCTO",
                    "DESCUENTO",
                    "COPEC ZERVO",
                    "ANULACION"
                ) -> "Reembolso / Devolución"

                else -> "Otro Ingreso"
            }
            return resolveAvailableCategory(preferred, availableIncomeCategories, "Otro Ingreso")
        }

        val preferred = when {
            containsAny(u, "HIPOTECARIO", "ARRIENDO", "DIVIDENDO") -> "Arriendo/Dividendo"

            containsAny(
                u,
                "UNIMARC",
                "JUMBO",
                "LIDER",
                "TOTTUS",
                "SANTA ISABEL",
                "ACUENTA",
                "SPID",
                "OK MARKET",
                "MASQUEPAN",
                "MASQMIGA",
                "BAKERY",
                "PANADERIA",
                "LA CABANA",
                "VERDULERIA",
                "CARNICERIA",
                "ALMACEN",
                "MINIMARKET",
                "OXXO",
                "PRONTO",
                "LA BICICLETA"
            ) -> "Supermercado"

            containsAny(
                u,
                "GASVALPO",
                "ESVAL",
                "CHILQUIN",
                "GTDMANQU",
                "ENTEL",
                "WOM",
                "MOVISTAR",
                "VTR",
                "CLARO",
                "STARLINK",
                "ENEL",
                "CGE",
                "AGUAS ANDINAS",
                "METROGAS",
                "LIPIGAS",
                "GASCO",
                "ABASTIBLE",
                "COMUNIDAD EDIF",
                "PREVIRED",
                "TESORERIA",
                "MUNICIPAL",
                "CONSORCIO",
                "SEGUR.",
                "SEG. ",
                "SEGURO",
                "COMISION ADMINISTRACION",
                "COBRO ADM MENSUAL",
                "IMPUESTO DECRETO LEY",
                "IMPUESTO LINEA",
                "INTERES LINEA",
                "INTERESES LINEA",
                "INTERESES ROTATIVOS",
                "PAGO CUENTAS VIA INTERNET",
                "PAC ITAU",
                "ADMINIST",
                "SII TASA"
            ) || u.startsWith("SII ") || u == "TGR" || u.startsWith("TGR ") -> "Cuentas y Servicios"

            containsAny(
                u,
                "SHELL",
                "COPEC",
                "PETROBRAS",
                "ARAMCO",
                "ENEX",
                "AUTOPASE",
                "VESPUCIO",
                "AUTOPISTACENT",
                "COSTANER",
                "AVOAUTOP",
                "PARKING",
                "ESTACIONA",
                "SABA ",
                "UBER TRIP",
                "CABIFY",
                "DIDI",
                "METRO ",
                "BIP",
                "PEAJE",
                "MI MOTO",
                "TALLER",
                "NEUMAT",
                "PERMISO CIRC",
                "COMBUSTIBLE",
                "UBER LAS CONDES",
                "SERVICIO AUTOM",
                "HMOTORES"
            ) -> "Transporte/Bencina"

            containsAny(
                u,
                "FARM.",
                "FARMACIA",
                "AHUMADA",
                "CRUZ VERDE",
                "CRUZVERDE",
                "C. VERDE",
                "SALCOBRAND",
                "DR SIMI",
                "DOCTOR",
                "CLINICA",
                "INTEGRAMEDICA",
                "MEDS",
                "DENTAL",
                "OPTICA",
                "ISAPRE",
                "FONASA",
                "LABORATORIO",
                "HOSPITAL",
                "KINESIO",
                "CONSULTA MED",
                "SALUD"
            ) -> "Salud/Farmacia"

            containsAny(
                u,
                "GOOGLE PLAY",
                "YOUTUBE",
                "NETFLIX",
                "SPOTIFY",
                "APPLE.COM",
                "ICLOUD",
                "AMAZON PRIME",
                "PRIME VIDEO",
                "DISNEY",
                "OPENAI",
                "CHATGPT",
                "CLAUDE",
                "MICROSOFT",
                "ADOBE",
                "PLAYSTATION",
                "STEAM",
                "NINTENDO",
                "CLUB DEPORTIVO",
                "SMARTFIT",
                "SPORTLIFE",
                "SUSCRIP"
            ) -> "Suscripciones"

            containsAny(
                u,
                "UBER EATS",
                "PEDIDOSYA",
                "RAPPI",
                "NIU ",
                "SUSHI",
                "BURGER",
                "MC DONALDS",
                "MCDONALD",
                "ARCOS DORADOS",
                "JOHNNY ROCKETS",
                "STARBUCKS",
                "JUAN VALDES",
                "CAFE ",
                "RESTAURAN",
                "GASTRONO",
                "PIZZA",
                "CREPERIA",
                "HELAD",
                "YOGEN",
                "CINEMARK",
                "CINEPOLIS",
                "HOYTS",
                "MUSEO",
                "DECATHLON",
                "LICORERIA",
                "BANQUETER",
                "FOOD",
                "C.NAVAL",
                "BE FUN",
                "ENTRETEN",
                "HOTEL",
                "AIRBNB",
                "LATAM",
                "SKY AIRLINE",
                "JETSMART",
                "TEATRO"
            ) -> "Ocio/Salidas"

            else -> "Hogar/Mantención"
        }
        return resolveAvailableCategory(preferred, availableExpenseCategories, "Hogar/Mantención")
    }

    private fun resolveAvailableCategory(
        preferred: String,
        available: List<String>,
        fallback: String
    ): String {
        if (available.isEmpty()) return preferred
        available.firstOrNull { it.equals(preferred, ignoreCase = true) }?.let { return it }
        available.firstOrNull { it.equals(fallback, ignoreCase = true) }?.let { return it }
        return available.last()
    }

    private fun containsAny(text: String, vararg keywords: String): Boolean =
        keywords.any { it in text }

    internal fun isTextTableFileName(fileName: String): Boolean {
        val upper = fileName.uppercase(Locale.ROOT)
        return upper.endsWith(".CSV") || upper.endsWith(".TSV") || upper.endsWith(".TXT")
    }

    internal fun inferCartolaTipo(description: String): TipoMovimiento {
        val u = normalizeUpper(description)
        val looksLikeIncome = containsAny(
            u,
            "TRANSFER DE ",
            "TRANSFERENCIA DE ",
            "TRANSF. DE ",
            "ABONO",
            "PAGO RECIBIDO",
            "REMUNERACION",
            "DEVOLUCION",
            "DEPOSITO",
            "PAGO PROVEEDORES"
        )
        return if (looksLikeIncome) TipoMovimiento.INGRESO else TipoMovimiento.GASTO
    }

    internal fun appendCartolaMovement(
        movements: MutableList<ParsedStatementMovement>,
        skipped: MutableList<SkippedStatementLine>,
        seenSeeds: MutableMap<String, Int>,
        uuidPrefix: String,
        sourceLabel: String,
        fileName: String,
        fechaIso: String,
        operationId: String,
        description: String,
        amountClp: Long,
        tipo: TipoMovimiento,
        holderTokens: List<String>,
        expenseCategories: List<String>,
        incomeCategories: List<String>
    ) {
        if (amountClp <= 0L || description.isBlank()) return
        val exclusion = exclusionReasonForCartola(description, holderTokens)
        if (exclusion != null) {
            skipped.add(
                SkippedStatementLine(
                    fileName = fileName,
                    detail = "$fechaIso · $description ($amountClp)",
                    reason = exclusion
                )
            )
            return
        }

        val category = categorize(
            description = description,
            tipo = tipo,
            availableExpenseCategories = expenseCategories,
            availableIncomeCategories = incomeCategories
        )
        val uuid = StatementIdGenerator.nextDeterministicUuid(
            "$uuidPrefix|$fechaIso|$operationId|${tipo.sheetValue}|$amountClp|" +
                description.take(30),
            seenSeeds
        )
        movements.add(
            ParsedStatementMovement(
                idUuid = uuid,
                fechaIso = fechaIso,
                descripcion = description,
                montoClp = amountClp,
                tipoMovimiento = tipo,
                categoria = category,
                sourceLabel = sourceLabel,
                sourceFileName = fileName
            )
        )
    }

    internal fun normalizeUpper(text: String): String = ValidationUtils.normalizeUpper(text)
}
