package cl.cuadracasa.app.data.remote

import cl.cuadracasa.app.core.Constants
import kotlinx.serialization.json.Json

/**
 * Cliente REST minimalista para los 8 endpoints de Google Sheets v4 usados por CuadraCasa,
 * sin reflexión de Gson ni cliente Java `google-api-services-sheets`.
 */
class GoogleSheetsRestClient(
    private val transport: HttpClientTransport,
    private val json: Json,
    private val accessToken: String,
    private val readTimeoutMs: Int = Constants.HTTP_SHEETS_READ_TIMEOUT_MS
) {
    suspend fun createSpreadsheet(title: String, sheetTitles: List<String>): SpreadsheetDto {
        val payload = SpreadsheetDto(
            properties = SpreadsheetPropertiesDto(title = title),
            sheets = sheetTitles.map { SheetDto(properties = SheetPropertiesDto(title = it)) }
        )
        val response = executeChecked(
            method = "POST",
            url = BASE_URL,
            body = json.encodeToString(payload)
        )
        return json.decodeFromString(response.body)
    }

    suspend fun getSpreadsheet(spreadsheetId: String, fields: String): SpreadsheetDto {
        val encodedId = GoogleRestCodec.encodePathSegment(spreadsheetId)
        val encodedFields = GoogleRestCodec.encodeQueryParam(fields)
        val response = executeChecked(
            method = "GET",
            url = "$BASE_URL/$encodedId?fields=$encodedFields",
            body = null
        )
        return json.decodeFromString(response.body)
    }

    suspend fun batchUpdateSpreadsheet(
        spreadsheetId: String,
        requests: List<SpreadsheetBatchRequestItemDto>
    ) {
        val encodedId = GoogleRestCodec.encodePathSegment(spreadsheetId)
        val payload = BatchUpdateSpreadsheetRequestDto(requests = requests)
        executeChecked(
            method = "POST",
            url = "$BASE_URL/$encodedId:batchUpdate",
            body = json.encodeToString(payload)
        )
    }

    suspend fun getValues(
        spreadsheetId: String,
        range: String,
        valueRenderOption: String? = null
    ): List<List<Any>> {
        val encodedId = GoogleRestCodec.encodePathSegment(spreadsheetId)
        val encodedRange = GoogleRestCodec.encodePathSegment(range)
        val suffix = if (valueRenderOption != null) {
            "?valueRenderOption=${GoogleRestCodec.encodeQueryParam(valueRenderOption)}"
        } else {
            ""
        }
        val response = executeChecked(
            method = "GET",
            url = "$BASE_URL/$encodedId/values/$encodedRange$suffix",
            body = null
        )
        val dto = json.decodeFromString<ValueRangeDto>(response.body)
        return GoogleRestCodec.jsonElementsToRows(dto.values)
    }

    suspend fun updateValues(
        spreadsheetId: String,
        range: String,
        values: List<List<Any>>,
        valueInputOption: String
    ) {
        val encodedId = GoogleRestCodec.encodePathSegment(spreadsheetId)
        val encodedRange = GoogleRestCodec.encodePathSegment(range)
        val encodedOption = GoogleRestCodec.encodeQueryParam(valueInputOption)
        val payload = ValueRangeDto(values = GoogleRestCodec.rowsToJsonElements(values))
        executeChecked(
            method = "PUT",
            url = "$BASE_URL/$encodedId/values/$encodedRange?valueInputOption=$encodedOption",
            body = json.encodeToString(payload)
        )
    }

    suspend fun appendValues(
        spreadsheetId: String,
        range: String,
        values: List<List<Any>>,
        valueInputOption: String
    ) {
        val encodedId = GoogleRestCodec.encodePathSegment(spreadsheetId)
        val encodedRange = GoogleRestCodec.encodePathSegment(range)
        val encodedOption = GoogleRestCodec.encodeQueryParam(valueInputOption)
        val payload = ValueRangeDto(values = GoogleRestCodec.rowsToJsonElements(values))
        executeChecked(
            method = "POST",
            url = "$BASE_URL/$encodedId/values/$encodedRange:append" +
                "?valueInputOption=$encodedOption",
            body = json.encodeToString(payload)
        )
    }

    suspend fun batchUpdateValues(
        spreadsheetId: String,
        valueInputOption: String,
        data: List<Pair<String, List<List<Any>>>>
    ) {
        val encodedId = GoogleRestCodec.encodePathSegment(spreadsheetId)
        val payload = BatchUpdateValuesRequestDto(
            valueInputOption = valueInputOption,
            data = data.map { (range, rows) ->
                ValueRangeDto(
                    range = range,
                    values = GoogleRestCodec.rowsToJsonElements(rows)
                )
            }
        )
        executeChecked(
            method = "POST",
            url = "$BASE_URL/$encodedId/values:batchUpdate",
            body = json.encodeToString(payload)
        )
    }

    suspend fun batchClearValues(spreadsheetId: String, ranges: List<String>) {
        val encodedId = GoogleRestCodec.encodePathSegment(spreadsheetId)
        val payload = BatchClearValuesRequestDto(ranges = ranges)
        executeChecked(
            method = "POST",
            url = "$BASE_URL/$encodedId/values:batchClear",
            body = json.encodeToString(payload)
        )
    }

    private suspend fun executeChecked(method: String, url: String, body: String?): HttpResponse {
        val response = transport.execute(
            HttpRequest(
                method = method,
                url = url,
                headers = mapOf("Authorization" to "Bearer $accessToken"),
                body = body,
                connectTimeoutMs = Constants.HTTP_CONNECT_TIMEOUT_MS,
                readTimeoutMs = readTimeoutMs
            )
        )
        if (response.statusCode !in 200..299) {
            throw HttpStatusException(
                statusCode = response.statusCode,
                responseBody = response.body,
                message = GoogleRestCodec.parseErrorMessage(json, response)
            )
        }
        return response
    }

    companion object {
        internal const val BASE_URL = "https://sheets.googleapis.com/v4/spreadsheets"
    }
}
