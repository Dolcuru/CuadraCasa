package cl.cuadracasa.app.domain.logic.statements

import cl.cuadracasa.app.domain.model.TipoMovimiento
import java.nio.charset.StandardCharsets
import java.util.UUID

enum class StatementSourceKind(val label: String) {
    TARJETA_CREDITO("Tarjeta de crédito"),
    CUENTA_CORRIENTE("Cuenta corriente"),
    CSV_CUADRACASA("CSV CuadraCasa"),
    CSV_GENERICO("CSV bancario")
}

data class ParsedStatementMovement(
    val idUuid: String,
    val fechaIso: String,
    val descripcion: String,
    val montoClp: Long,
    val tipoMovimiento: TipoMovimiento,
    val categoria: String,
    val sourceLabel: String,
    val sourceFileName: String,
    val selected: Boolean = true,
    val alreadyInSheet: Boolean = false
) {
    val mesAnio: String
        get() = fechaIso.take(7)
}

data class SkippedStatementLine(val fileName: String, val detail: String, val reason: String)

data class StatementParseResult(
    val bankName: String,
    val sourceKind: StatementSourceKind,
    val movements: List<ParsedStatementMovement>,
    val skipped: List<SkippedStatementLine> = emptyList(),
    val warnings: List<String> = emptyList()
)

/**
 * Contrato extensible para agregar nuevos bancos chilenos o internacionales sin modificar la UI.
 */
interface BankStatementParser {
    val bankName: String

    fun supports(fileName: String, text: String): Boolean

    fun parse(
        fileName: String,
        text: String,
        availableExpenseCategories: List<String>,
        availableIncomeCategories: List<String>
    ): StatementParseResult
}

internal object StatementIdGenerator {
    /**
     * Genera un UUID determinista por operación para evitar duplicados al reimportar el mismo PDF.
     */
    fun deterministicUuid(seed: String): String =
        UUID.nameUUIDFromBytes(seed.toByteArray(StandardCharsets.UTF_8)).toString()

    /**
     * Variante con contador por archivo: la 1.ª ocurrencia mantiene el seed original (compatible
     * con movimientos ya importados) y las compras idénticas del mismo día reciben `#2`, `#3`, …
     */
    fun nextDeterministicUuid(baseSeed: String, seenCounts: MutableMap<String, Int>): String {
        val count = (seenCounts[baseSeed] ?: 0) + 1
        seenCounts[baseSeed] = count
        val effectiveSeed = if (count == 1) baseSeed else "$baseSeed#$count"
        return deterministicUuid(effectiveSeed)
    }
}
