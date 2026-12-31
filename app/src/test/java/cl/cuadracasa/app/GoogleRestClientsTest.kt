package cl.cuadracasa.app

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.remote.AddSheetRequestDto
import cl.cuadracasa.app.data.remote.AppendDimensionRequestDto
import cl.cuadracasa.app.data.remote.DeleteDimensionRequestDto
import cl.cuadracasa.app.data.remote.DimensionRangeDto
import cl.cuadracasa.app.data.remote.GoogleDriveRestClient
import cl.cuadracasa.app.data.remote.GoogleSheetsRestClient
import cl.cuadracasa.app.data.remote.HttpResponse
import cl.cuadracasa.app.data.remote.HttpStatusException
import cl.cuadracasa.app.data.remote.SheetPropertiesDto
import cl.cuadracasa.app.data.remote.SpreadsheetBatchRequestItemDto
import cl.cuadracasa.app.data.remote.UrlConnectionHttpTransport
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleRestClientsTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
    }

    @Test
    fun `GoogleSheetsRestClient cubre create, get, batchUpdate y values CRUD con URL-encoding`() =
        runTest {
            val transport = FakeHttpClientTransport { req ->
                when {
                    req.method == "POST" && req.url == GoogleSheetsRestClient.BASE_URL ->
                        HttpResponse(
                            200,
                            """{"spreadsheetId":"sheet-123","properties":{"locale":"es_CL"}}"""
                        )

                    req.method == "GET" && req.url.contains("?fields=") ->
                        HttpResponse(
                            200,
                            """{"spreadsheetId":"sheet-123","properties":{"locale":"es_CL"},""" +
                                """"sheets":[{"properties":{"sheetId":7,"title":"Movimientos",""" +
                                """"gridProperties":{"rowCount":50}}}]}"""
                        )

                    req.method == "GET" && req.url.contains("/values/") ->
                        HttpResponse(
                            200,
                            """{"range":"Mi Hoja!A1:D2","values":[["texto",15000,950.5,true,null]]}"""
                        )

                    else -> HttpResponse(200, "{}")
                }
            }
            val client = GoogleSheetsRestClient(
                transport = transport,
                json = json,
                accessToken = "tok-abc",
                readTimeoutMs = Constants.HTTP_SHEETS_ARCHIVE_READ_TIMEOUT_MS
            )

            // 1. createSpreadsheet
            val created = client.createSpreadsheet("Casa", listOf("Movimientos", "Configuracion"))
            assertEquals("sheet-123", created.spreadsheetId)
            assertEquals("es_CL", created.properties?.locale)
            val createReq = transport.recordedRequests.last()
            assertEquals("Bearer tok-abc", createReq.headers["Authorization"])
            assertEquals(Constants.HTTP_SHEETS_ARCHIVE_READ_TIMEOUT_MS, createReq.readTimeoutMs)
            assertTrue(createReq.body.orEmpty().contains("Movimientos"))

            // 2. getSpreadsheet
            val meta = client.getSpreadsheet("sheet-123", "sheets.properties(sheetId,title)")
            assertEquals(7, meta.sheets?.firstOrNull()?.properties?.sheetId)
            assertEquals(50, meta.sheets?.firstOrNull()?.properties?.gridProperties?.rowCount)

            // 3. batchUpdateSpreadsheet
            client.batchUpdateSpreadsheet(
                spreadsheetId = "sheet-123",
                requests = listOf(
                    SpreadsheetBatchRequestItemDto(
                        addSheet = AddSheetRequestDto(SheetPropertiesDto(title = "Historico_2025"))
                    ),
                    SpreadsheetBatchRequestItemDto(
                        appendDimension = AppendDimensionRequestDto(7, "ROWS", 1)
                    ),
                    SpreadsheetBatchRequestItemDto(
                        deleteDimension = DeleteDimensionRequestDto(
                            DimensionRangeDto(7, "ROWS", 1, 3)
                        )
                    )
                )
            )
            val batchMetaReq = transport.recordedRequests.last()
            assertTrue(batchMetaReq.url.endsWith("/sheet-123:batchUpdate"))
            assertTrue(batchMetaReq.body.orEmpty().contains("Historico_2025"))
            assertTrue(batchMetaReq.body.orEmpty().contains("deleteDimension"))

            // 4. getValues (incluye espacios, ! y : en el rango y tipos mixtos)
            val rows = client.getValues(
                spreadsheetId = "sheet-123",
                range = "Mi Hoja!A1:D2",
                valueRenderOption = "UNFORMATTED_VALUE"
            )
            val getValReq = transport.recordedRequests.last()
            assertTrue(getValReq.url.contains("Mi%20Hoja%21A1%3AD2"))
            assertTrue(getValReq.url.contains("valueRenderOption=UNFORMATTED_VALUE"))
            assertEquals(listOf<Any>("texto", 15_000L, 950.5, true, ""), rows.first())

            // 5. updateValues
            client.updateValues(
                spreadsheetId = "sheet-123",
                range = "Movimientos!A2:B2",
                values = listOf(listOf("uuid-1", 12_500L)),
                valueInputOption = "RAW"
            )
            val updateReq = transport.recordedRequests.last()
            assertEquals("PUT", updateReq.method)
            assertTrue(updateReq.url.contains("valueInputOption=RAW"))
            assertTrue(updateReq.body.orEmpty().contains("12500"))

            // 6. appendValues
            client.appendValues(
                spreadsheetId = "sheet-123",
                range = "Presupuesto",
                values = listOf(listOf("Supermercado", "=SUMPRODUCT(A:A;B:B)")),
                valueInputOption = "USER_ENTERED"
            )
            val appendReq = transport.recordedRequests.last()
            assertEquals("POST", appendReq.method)
            assertTrue(
                appendReq.url.contains("/values/Presupuesto:append?valueInputOption=USER_ENTERED")
            )

            // 7. batchUpdateValues
            client.batchUpdateValues(
                spreadsheetId = "sheet-123",
                valueInputOption = "RAW",
                data = listOf("Presupuesto!B2" to listOf(listOf(80_000L)))
            )
            val batchValReq = transport.recordedRequests.last()
            assertTrue(batchValReq.url.endsWith("/sheet-123/values:batchUpdate"))
            assertTrue(batchValReq.body.orEmpty().contains("80000"))

            // 8. batchClearValues
            client.batchClearValues("sheet-123", listOf("Movimientos!A2:N"))
            val clearReq = transport.recordedRequests.last()
            assertTrue(clearReq.url.endsWith("/sheet-123/values:batchClear"))
            assertTrue(clearReq.body.orEmpty().contains("Movimientos!A2:N"))
        }

    @Test
    fun `GoogleDriveRestClient cubre deleteFile y createPermission`() = runTest {
        val transport = FakeHttpClientTransport.staticResponse(200, "{}")
        val drive = GoogleDriveRestClient(
            transport = transport,
            json = json,
            accessToken = "tok-drive"
        )

        drive.deleteFile("file-abc")
        val delReq = transport.recordedRequests[0]
        assertEquals("DELETE", delReq.method)
        assertEquals("${GoogleDriveRestClient.BASE_URL}/file-abc", delReq.url)
        assertEquals("Bearer tok-drive", delReq.headers["Authorization"])

        drive.createPermission(fileId = "file-abc", emailAddress = "ana@hogar.cl")
        val permReq = transport.recordedRequests[1]
        assertEquals("POST", permReq.method)
        assertEquals("${GoogleDriveRestClient.BASE_URL}/file-abc/permissions", permReq.url)
        assertTrue(permReq.body.orEmpty().contains("ana@hogar.cl"))
        assertTrue(permReq.body.orEmpty().contains("writer"))
    }

    @Test
    fun `clientes REST lanzan HttpStatusException con mensaje de GoogleApiErrorEnvelope`() =
        runTest {
            val codes = listOf(401, 403, 404, 429, 500, 503)
            for (code in codes) {
                val transport = FakeHttpClientTransport.staticResponse(
                    statusCode = code,
                    body = """{"error":{"code":$code,"message":"Detalle error $code",""" +
                        """"status":"ERR"}}"""
                )
                val sheets = GoogleSheetsRestClient(transport, json, "tok")
                val thrown = runCatching { sheets.getValues("s1", "A1:A2") }.exceptionOrNull()
                assertTrue("Expected HttpStatusException for $code", thrown is HttpStatusException)
                val httpEx = thrown as HttpStatusException
                assertEquals(code, httpEx.statusCode)
                assertEquals("Detalle error $code", httpEx.message)
            }
        }

    @Test
    fun `readResponseStream decodifica gzip y cierra stream ante error`() {
        assertEquals("", UrlConnectionHttpTransport.readResponseStream(null, null))
        assertEquals(
            "hola",
            UrlConnectionHttpTransport.readResponseStream(
                ByteArrayInputStream("hola".toByteArray(Charsets.UTF_8)),
                null
            )
        )

        val payloadBytes = """{"ok":true}""".toByteArray(Charsets.UTF_8)
        val gzipBytes = ByteArrayOutputStream().use { out ->
            GZIPOutputStream(out).use { gz -> gz.write(payloadBytes) }
            out.toByteArray()
        }
        assertEquals(
            """{"ok":true}""",
            UrlConnectionHttpTransport.readResponseStream(ByteArrayInputStream(gzipBytes), "gzip")
        )

        var closed = false
        val corruptStream = object : ByteArrayInputStream("not-gzip".toByteArray()) {
            override fun close() {
                closed = true
                super.close()
            }
        }
        val err = runCatching {
            UrlConnectionHttpTransport.readResponseStream(corruptStream, "gzip")
        }.exceptionOrNull()
        assertTrue(err != null)
        assertTrue("El InputStream subyacente debe cerrarse si GZIPInputStream falla", closed)
    }
}
