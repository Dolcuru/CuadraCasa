package cl.cuadracasa.app.data.remote

import java.net.URLEncoder
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

@Serializable
data class GoogleApiErrorEnvelope(val error: GoogleApiErrorBody? = null)

@Serializable
data class GoogleApiErrorBody(
    val code: Int? = null,
    val message: String? = null,
    val status: String? = null
)

@Serializable
data class SpreadsheetPropertiesDto(val title: String? = null, val locale: String? = null)

@Serializable
data class GridPropertiesDto(val rowCount: Int? = null)

@Serializable
data class SheetPropertiesDto(
    val sheetId: Int? = null,
    val title: String? = null,
    val gridProperties: GridPropertiesDto? = null
)

@Serializable
data class SheetDto(val properties: SheetPropertiesDto? = null)

@Serializable
data class SpreadsheetDto(
    val spreadsheetId: String? = null,
    val properties: SpreadsheetPropertiesDto? = null,
    val sheets: List<SheetDto>? = null
)

@Serializable
data class ValueRangeDto(val range: String? = null, val values: List<List<JsonElement>>? = null)

@Serializable
data class BatchUpdateValuesRequestDto(val valueInputOption: String, val data: List<ValueRangeDto>)

@Serializable
data class BatchClearValuesRequestDto(val ranges: List<String>)

@Serializable
data class AddSheetRequestDto(val properties: SheetPropertiesDto)

@Serializable
data class AppendDimensionRequestDto(val sheetId: Int, val dimension: String, val length: Int)

@Serializable
data class DimensionRangeDto(
    val sheetId: Int,
    val dimension: String,
    val startIndex: Int,
    val endIndex: Int
)

@Serializable
data class DeleteDimensionRequestDto(val range: DimensionRangeDto)

@Serializable
data class SpreadsheetBatchRequestItemDto(
    val addSheet: AddSheetRequestDto? = null,
    val appendDimension: AppendDimensionRequestDto? = null,
    val deleteDimension: DeleteDimensionRequestDto? = null
)

@Serializable
data class BatchUpdateSpreadsheetRequestDto(val requests: List<SpreadsheetBatchRequestItemDto>)

@Serializable
data class DrivePermissionRequestDto(val type: String, val role: String, val emailAddress: String)

internal object GoogleRestCodec {
    fun encodePathSegment(segment: String): String =
        URLEncoder.encode(segment, Charsets.UTF_8.name()).replace("+", "%20")

    fun encodeQueryParam(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    fun rowsToJsonElements(rows: List<List<Any>>): List<List<JsonElement>> =
        rows.map { row -> row.map(::anyToJsonElement) }

    fun jsonElementsToRows(rows: List<List<JsonElement>>?): List<List<Any>> =
        rows.orEmpty().map { row -> row.map(::jsonElementToAny) }

    fun anyToJsonElement(value: Any?): JsonElement = when (value) {
        null -> JsonPrimitive("")
        is JsonElement -> value
        is Boolean -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        is String -> JsonPrimitive(value)
        else -> JsonPrimitive(value.toString())
    }

    fun jsonElementToAny(element: JsonElement): Any = when {
        element !is JsonPrimitive || element is JsonNull -> ""

        element.isString -> element.content

        else ->
            element.booleanOrNull
                ?: element.longOrNull
                ?: element.doubleOrNull
                ?: element.content
    }

    fun parseErrorMessage(json: Json, response: HttpResponse): String {
        val parsed = runCatching {
            json.decodeFromString<GoogleApiErrorEnvelope>(response.body)
        }.getOrNull()?.error?.message?.takeIf { it.isNotBlank() }
        return parsed ?: "HTTP ${response.statusCode}"
    }
}
