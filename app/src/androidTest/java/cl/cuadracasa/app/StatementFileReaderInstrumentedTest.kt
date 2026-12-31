package cl.cuadracasa.app

import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cl.cuadracasa.app.data.local.StatementFileReader
import cl.cuadracasa.app.domain.logic.statements.StatementParserRegistry
import cl.cuadracasa.app.domain.logic.statements.StatementSourceKind
import cl.cuadracasa.app.domain.model.TipoMovimiento
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import java.io.File
import java.nio.charset.Charset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StatementFileReaderInstrumentedTest {

    @Test
    fun pdfStatement_extractsWithPdfBoxAndParsesDeterministically() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context.applicationContext)

        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val pdfFile = File(exportsDir, "tc_itau_2025_06_test.pdf")
        try {
            val lines = listOf(
                "Estado de cuenta nacional 06/12/2026 14:31:10",
                "Fecha de estado de cuenta: 26/06/2025",
                "2. Periodo actual",
                "17/04/2025 2025041710627190 Mp Mercado Libre Tasa Int. 0,00% $ 156.990 " +
                    "$ 156.990 03/3 $ 52.330",
                "11/06/2025 2025061100000010 Monto Cancelado $ -149.568 $ -149.568 " +
                    "01/1 $ -149.568",
                "Vina Del Ma 02/06/2025 2025060210643801 Shell F077 Vina Del Mar " +
                    "$ 19.745 $ 19.745 01/1 $ 19.745",
                "24/06/2025 2025062401927810 Cashback Com Jun25 $ -11.777 $ -11.777 " +
                    "01/1 $ -11.777"
            )
            PDDocument().use { doc ->
                val page = PDPage()
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA, 9f)
                    cs.setLeading(14f)
                    cs.newLineAtOffset(24f, 740f)
                    lines.forEach { line ->
                        cs.showText(line)
                        cs.newLine()
                    }
                    cs.endText()
                }
                doc.save(pdfFile)
            }

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                pdfFile
            )
            val reader = StatementFileReader(context)
            val readFirst = reader.read(uri)
            val readSecond = reader.read(uri)

            assertTrue(readFirst.fileName.endsWith(".pdf"))
            assertTrue(readFirst.text.contains("Shell F077"))

            val parsedFirst = StatementParserRegistry.parse(readFirst.fileName, readFirst.text)
            val parsedSecond = StatementParserRegistry.parse(readSecond.fileName, readSecond.text)

            assertEquals(StatementSourceKind.TARJETA_CREDITO, parsedFirst.sourceKind)
            assertEquals(3, parsedFirst.movements.size)
            assertEquals(52_330L, parsedFirst.movements[0].montoClp)
            assertEquals(19_745L, parsedFirst.movements[1].montoClp)
            assertEquals("Transporte/Bencina", parsedFirst.movements[1].categoria)
            assertEquals(TipoMovimiento.INGRESO, parsedFirst.movements[2].tipoMovimiento)
            assertEquals(11_777L, parsedFirst.movements[2].montoClp)
            val firstUuids = parsedFirst.movements.map { it.idUuid }
            val secondUuids = parsedSecond.movements.map { it.idUuid }
            assertEquals(3, firstUuids.toSet().size)
            assertTrue(firstUuids.all { it.isNotBlank() })
            assertEquals(firstUuids, secondUuids)
        } finally {
            pdfFile.delete()
        }
    }

    @Test
    fun csvStatement_decodesWindows1252ThroughFileProvider() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val csvFile = File(exportsDir, "cartola_win1252_test.csv")
        try {
            val content = "Fecha;Descripción;Cargo;Abono\n" +
                "10/12/2026;Panadería Ñuñoa Crédito;8.500;\n"
            csvFile.writeBytes(content.toByteArray(Charset.forName("windows-1252")))

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                csvFile
            )
            val result = StatementFileReader(context).read(uri)

            assertTrue(result.text.contains("Panadería Ñuñoa Crédito"))
        } finally {
            csvFile.delete()
        }
    }

    @Test
    fun pdfStatementWithoutExtension_streamsViaMagicHeaderAndCleansTempFile() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        PDFBoxResourceLoader.init(context.applicationContext)

        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val pdfFile = File(exportsDir, "cartola_sin_extension")
        try {
            PDDocument().use { doc ->
                val page = PDPage()
                doc.addPage(page)
                PDPageContentStream(doc, page).use { cs ->
                    cs.beginText()
                    cs.setFont(PDType1Font.HELVETICA, 10f)
                    cs.newLineAtOffset(24f, 740f)
                    cs.showText("Cartola stream magic header test")
                    cs.endText()
                }
                doc.save(pdfFile)
            }

            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                pdfFile
            )
            val result = StatementFileReader(context).read(uri)

            assertTrue(result.text.contains("Cartola stream magic header test"))
            val statementsDir = File(context.cacheDir, StatementFileReader.STATEMENTS_CACHE_DIR)
            val leftover = statementsDir.listFiles { file ->
                file.name.startsWith("statement_") && file.name.endsWith(".pdf")
            }.orEmpty()
            assertEquals(0, leftover.size)

            // Verifica que clearStatementsCache elimine temporales huérfanos
            statementsDir.mkdirs()
            val orphan = File(statementsDir, "orphan.pdf").apply { writeText("stale") }
            StatementFileReader.clearStatementsCache(context)
            assertEquals(false, orphan.exists())
        } finally {
            pdfFile.delete()
        }
    }

    @Test
    fun csvStatement_over5MbLimit_throwsCleanError() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val bigCsv = File(exportsDir, "huge_statement.csv")
        try {
            bigCsv.outputStream().use { out ->
                val chunk = ByteArray(64 * 1024) { 'a'.code.toByte() }
                repeat(82) { out.write(chunk) } // ~5.1 MB > 5 MB limit
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                bigCsv
            )
            var thrownMessage: String? = null
            try {
                StatementFileReader(context).read(uri)
            } catch (e: IllegalStateException) {
                thrownMessage = e.message
            }
            assertTrue(thrownMessage?.contains("5 MB") == true)
        } finally {
            bigCsv.delete()
        }
    }
}
