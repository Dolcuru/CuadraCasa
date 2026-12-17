package cl.cuadracasa.app.data.remote

import cl.cuadracasa.app.data.auth.TokenRepository
import com.google.api.client.googleapis.json.GoogleJsonResponseException
import com.google.api.client.http.HttpResponseException
import com.google.api.services.drive.Drive
import com.google.api.services.sheets.v4.Sheets
import com.google.api.services.sheets.v4.model.BatchUpdateSpreadsheetRequest
import com.google.api.services.sheets.v4.model.DeleteDimensionRequest
import com.google.api.services.sheets.v4.model.DimensionRange
import com.google.api.services.sheets.v4.model.Request
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Helper compartido para construir clientes autenticados de Google Sheets/Drive,
 * ejecutar llamadas en [Dispatchers.IO] y mapear errores HTTP de forma consistente.
 */
@Singleton
class SheetsApiExecutor @Inject constructor(
    private val googleApiProvider: GoogleApiProvider,
    private val tokenRepository: TokenRepository
) {
    fun requireToken(): String {
        if (!tokenRepository.hasDriveAccess.value) {
            throw UnauthorizedException("Aún no se ha autorizado acceso a Google Drive.")
        }
        return tokenRepository.accessToken
            ?: throw UnauthorizedException("No hay accessToken en memoria.")
    }

    fun sheets(): Sheets = googleApiProvider.sheets(requireToken())

    fun drive(): Drive = googleApiProvider.drive(requireToken())

    suspend fun <T> executeApi(block: () -> T): T = withContext(Dispatchers.IO) {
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
        } catch (e: GoogleJsonResponseException) {
            throw mapHttpException(e.statusCode, e.details?.message ?: e.message, e)
        } catch (e: HttpResponseException) {
            throw mapHttpException(e.statusCode, e.statusMessage ?: e.message, e)
        } catch (e: IOException) {
            throw RetryableApiException(
                statusCode = 0,
                message = e.message ?: "Error de red al comunicarse con Google Sheets.",
                cause = e
            )
        }
    }

    /**
     * Elimina filas 1-based de [sheetTitle] en orden descendente para no desplazar índices.
     */
    fun deleteRows(
        sheets: Sheets,
        spreadsheetId: String,
        sheetTitle: String,
        rowNumbers1Based: List<Int>
    ) {
        val sortedDesc = rowNumbers1Based.distinct().sortedDescending()
        if (sortedDesc.isEmpty()) return

        val spreadsheet = sheets.spreadsheets()
            .get(spreadsheetId)
            .setFields("sheets.properties(sheetId,title)")
            .execute()
        val sheetId = spreadsheet.sheets
            ?.firstOrNull { it.properties?.title == sheetTitle }
            ?.properties?.sheetId
            ?: throw IllegalStateException("No se encontró la hoja $sheetTitle.")

        val requests = sortedDesc.map { rowNumber ->
            Request().setDeleteDimension(
                DeleteDimensionRequest().setRange(
                    DimensionRange()
                        .setSheetId(sheetId)
                        .setDimension("ROWS")
                        .setStartIndex(rowNumber - 1)
                        .setEndIndex(rowNumber)
                )
            )
        }
        val batch = BatchUpdateSpreadsheetRequest().setRequests(requests)
        sheets.spreadsheets().batchUpdate(spreadsheetId, batch).execute()
    }

    internal fun mapHttpException(statusCode: Int, message: String?, cause: Throwable): Exception {
        val msg = message ?: "Error HTTP $statusCode"
        return when (statusCode) {
            401 -> UnauthorizedException(msg, cause)
            403, 404 -> SheetAccessDeniedException(statusCode, msg, cause)
            429, 500, 502, 503 -> RetryableApiException(statusCode, msg, cause)
            else -> ApiHttpException(statusCode, msg, cause)
        }
    }
}
