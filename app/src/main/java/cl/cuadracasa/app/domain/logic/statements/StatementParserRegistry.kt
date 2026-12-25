package cl.cuadracasa.app.domain.logic.statements

import cl.cuadracasa.app.core.Constants

/**
 * Registro central de parsers de cartolas y estados de cuenta.
 * Para agregar un nuevo banco (ej. BCI, Santander, Banco de Chile), basta implementar
 * [BankStatementParser] y registrarlo en [parsers] antes de [CsvStatementParser].
 */
object StatementParserRegistry {

    private val parsers: List<BankStatementParser> = listOf(
        BciStatementParser,
        BancoDeChileStatementParser,
        ItauStatementParser,
        CsvStatementParser
    )

    val supportedBanksSummary: String =
        "Banco Itaú, BCI y Banco de Chile (PDF) y otros bancos vía CSV"

    fun parse(
        fileName: String,
        extractedText: String,
        availableExpenseCategories: List<String> = Constants.DEFAULT_CATEGORIES,
        availableIncomeCategories: List<String> = Constants.INCOME_CATEGORIES
    ): StatementParseResult {
        if (extractedText.isBlank()) {
            return StatementParseResult(
                bankName = "Desconocido",
                sourceKind = StatementSourceKind.CSV_GENERICO,
                movements = emptyList(),
                warnings = listOf(
                    "No se pudo leer texto de \"$fileName\" (puede ser un PDF escaneado como " +
                        "imagen o estar vacío)."
                )
            )
        }

        val parser = parsers.firstOrNull { it.supports(fileName, extractedText) }
            ?: return StatementParseResult(
                bankName = "No soportado",
                sourceKind = StatementSourceKind.CUENTA_CORRIENTE,
                movements = emptyList(),
                warnings = listOf(
                    "Formato PDF no reconocido en \"$fileName\". Actualmente soportamos PDF de " +
                        "Banco Itaú, Banco BCI y Banco de Chile; para otros bancos puedes " +
                        "exportar la cartola en CSV e importarla aquí."
                )
            )

        return parser.parse(
            fileName = fileName,
            text = extractedText,
            availableExpenseCategories = availableExpenseCategories,
            availableIncomeCategories = availableIncomeCategories
        )
    }
}
