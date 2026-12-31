package cl.cuadracasa.app.data.remote

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.auth.TokenRepository
import cl.cuadracasa.app.di.IoDispatcher
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Helper compartido para construir clientes autenticados de Google Sheets/Drive,
 * ejecutar llamadas en [ioDispatcher] y mapear errores HTTP de forma consistente.
 */
@Singleton
class SheetsApiExecutor @Inject constructor(
    private val googleApiProvider: GoogleApiProvider,
    private val tokenRepository: TokenRepository,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    fun requireToken(): String {
        if (!tokenRepository.hasDriveAccess.value) {
            throw UnauthorizedException("Aún no se ha autorizado acceso a Google Drive.")
        }
        return tokenRepository.accessToken
            ?: throw UnauthorizedException("No hay accessToken en memoria.")
    }

    fun sheets(readTimeoutMs: Int = Constants.HTTP_SHEETS_READ_TIMEOUT_MS): GoogleSheetsRestClient =
        googleApiProvider.sheets(requireToken(), readTimeoutMs)

    fun drive(): GoogleDriveRestClient = googleApiProvider.drive(requireToken())

    suspend fun <T> executeApi(block: suspend () -> T): T = withContext(ioDispatcher) {
        try {
            block()
        } catch (e: UnauthorizedException) {
            throw e
        } catch (e: SheetAccessDeniedException) {
            throw e
        } catch (e: RetryableApiException) {
            throw e
        } catch (e: HouseholdFullException) {
            throw e
        } catch (e: MissingEmailException) {
            throw e
        } catch (e: HttpStatusException) {
            throw mapHttpException(e.statusCode, e.message, e)
        } catch (e: IOException) {
            throw RetryableApiException(
                statusCode = 0,
                message = e.message ?: "Error de red al comunicarse con Google Sheets.",
                cause = e
            )
        }
    }

    /**
     * Elimina filas 1-based de [sheetTitle] agrupando rangos contiguos en orden descendente
     * para minimizar requests y evitar desplazar índices.
     */
    suspend fun deleteRows(
        sheets: GoogleSheetsRestClient,
        spreadsheetId: String,
        sheetTitle: String,
        rowNumbers1Based: List<Int>
    ) {
        val rangesDesc = coalesceRowRangesDescending(rowNumbers1Based)
        if (rangesDesc.isEmpty()) return

        val spreadsheet = sheets.getSpreadsheet(
            spreadsheetId = spreadsheetId,
            fields = "sheets.properties(sheetId,title,gridProperties.rowCount)"
        )
        val sheetProps = spreadsheet.sheets
            ?.firstOrNull { it.properties?.title == sheetTitle }
            ?.properties
        val sheetId = sheetProps?.sheetId
            ?: error("No se encontró la hoja $sheetTitle.")
        val currentRowCount = sheetProps.gridProperties?.rowCount
        val deletedRowCount = rangesDesc.sumOf { it.last - it.first + 1 }
        val needsEmptyDataRow = currentRowCount != null &&
            currentRowCount - deletedRowCount <= 1

        val requests = buildList {
            if (needsEmptyDataRow) {
                add(
                    SpreadsheetBatchRequestItemDto(
                        appendDimension = AppendDimensionRequestDto(
                            sheetId = sheetId,
                            dimension = "ROWS",
                            length = 1
                        )
                    )
                )
            }
            rangesDesc.forEach { range ->
                add(
                    SpreadsheetBatchRequestItemDto(
                        deleteDimension = DeleteDimensionRequestDto(
                            range = DimensionRangeDto(
                                sheetId = sheetId,
                                dimension = "ROWS",
                                startIndex = range.first - 1,
                                endIndex = range.last
                            )
                        )
                    )
                )
            }
        }
        requests.chunked(Constants.ARCHIVE_DELETE_BATCH_MAX_REQUESTS).forEach { chunk ->
            sheets.batchUpdateSpreadsheet(spreadsheetId = spreadsheetId, requests = chunk)
        }
    }

    /**
     * Garantiza que la pestaña [sheetTitle] exista con los encabezados [expectedHeaders] en la
     * fila 1. Es idempotente si la pestaña ya existe vacía o con los mismos encabezados.
     */
    suspend fun ensureSheetWithHeaders(
        sheets: GoogleSheetsRestClient,
        spreadsheetId: String,
        sheetTitle: String,
        expectedHeaders: List<String>
    ) {
        require(expectedHeaders.isNotEmpty()) {
            "Los encabezados esperados no pueden estar vacíos."
        }
        val spreadsheet = sheets.getSpreadsheet(
            spreadsheetId = spreadsheetId,
            fields = "sheets.properties(sheetId,title)"
        )
        val sheetExists = spreadsheet.sheets
            ?.any { it.properties?.title == sheetTitle } == true

        val lastCol = columnLabel(expectedHeaders.size)
        val headerRange = "$sheetTitle!A1:${lastCol}1"

        if (!sheetExists) {
            sheets.batchUpdateSpreadsheet(
                spreadsheetId = spreadsheetId,
                requests = listOf(
                    SpreadsheetBatchRequestItemDto(
                        addSheet = AddSheetRequestDto(
                            properties = SheetPropertiesDto(title = sheetTitle)
                        )
                    )
                )
            )
            writeHeaders(sheets, spreadsheetId, headerRange, expectedHeaders)
            return
        }

        val existingRow = sheets.getValues(spreadsheetId, "$sheetTitle!1:1")
            .firstOrNull()
            .orEmpty()
        if (existingRow.all { it.toString().isBlank() }) {
            writeHeaders(sheets, spreadsheetId, headerRange, expectedHeaders)
        } else if (!headersMatch(existingRow, expectedHeaders)) {
            error(
                "La pestaña $sheetTitle ya existe con columnas distintas. " +
                    "Renómbrala en Google Sheets e intenta nuevamente."
            )
        }
    }

    private suspend fun writeHeaders(
        sheets: GoogleSheetsRestClient,
        spreadsheetId: String,
        headerRange: String,
        expectedHeaders: List<String>
    ) {
        sheets.updateValues(
            spreadsheetId = spreadsheetId,
            range = headerRange,
            values = listOf(expectedHeaders),
            valueInputOption = "RAW"
        )
    }

    companion object {
        internal fun coalesceRowRangesDescending(rowNumbers1Based: List<Int>): List<IntRange> {
            val sorted = rowNumbers1Based.asSequence()
                .filter { it >= 1 }
                .distinct()
                .sorted()
                .toList()
            if (sorted.isEmpty()) return emptyList()

            val ranges = mutableListOf<IntRange>()
            var start = sorted[0]
            var end = sorted[0]
            for (idx in 1 until sorted.size) {
                val value = sorted[idx]
                if (value == end + 1) {
                    end = value
                } else {
                    ranges.add(start..end)
                    start = value
                    end = value
                }
            }
            ranges.add(start..end)
            return ranges.asReversed()
        }

        internal fun headersMatch(existingRow: List<Any>, expectedHeaders: List<String>): Boolean {
            if (expectedHeaders.isEmpty()) {
                return existingRow.all { it.toString().isBlank() }
            }
            for (idx in expectedHeaders.indices) {
                val actual = existingRow.getOrNull(idx)?.toString()?.trim().orEmpty()
                if (!actual.equals(expectedHeaders[idx].trim(), ignoreCase = true)) {
                    return false
                }
            }
            return existingRow.drop(expectedHeaders.size).none { it.toString().isNotBlank() }
        }

        internal fun columnLabel(oneBasedIndex: Int): String {
            require(oneBasedIndex >= 1) { "Índice de columna inválido: $oneBasedIndex" }
            var current = oneBasedIndex
            val sb = StringBuilder()
            while (current > 0) {
                val rem = (current - 1) % 26
                sb.append(('A'.code + rem).toChar())
                current = (current - 1) / 26
            }
            return sb.reverse().toString()
        }
    }

    internal fun mapHttpException(statusCode: Int, message: String?, cause: Throwable): Exception {
        val msg = message ?: "Error HTTP $statusCode"
        return when (statusCode) {
            401 -> UnauthorizedException(msg, cause)

            403 -> SheetAccessDeniedException(
                statusCode = statusCode,
                message = "No tienes permisos de Editor en esta planilla de Google Sheets. " +
                    "Pide al propietario que te comparta con permiso de Editor.",
                cause = cause
            )

            404 -> SheetAccessDeniedException(
                statusCode = statusCode,
                message = "No se encontró la planilla en Google Drive o no tienes acceso a ella.",
                cause = cause
            )

            429, 500, 502, 503, 504 -> RetryableApiException(statusCode, msg, cause)

            else -> ApiHttpException(statusCode, msg, cause)
        }
    }
}
