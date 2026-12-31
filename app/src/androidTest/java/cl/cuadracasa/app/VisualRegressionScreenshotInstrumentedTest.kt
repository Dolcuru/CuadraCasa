package cl.cuadracasa.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cl.cuadracasa.app.data.local.AppThemeOption
import cl.cuadracasa.app.data.local.ThemeMode
import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import cl.cuadracasa.app.domain.logic.RecurringExpensePlanner
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.ui.expense.RecurringExpensesSheetContent
import cl.cuadracasa.app.ui.settings.AppearanceAndThemeCard
import cl.cuadracasa.app.ui.theme.CuadraCasaTheme
import cl.cuadracasa.app.ui.theme.PreviewFinancialSnapshotCard
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Pruebas automáticas de regresión visual (screenshot testing) sobre la matriz de 10 paletas ×
 * claro/oscuro × escala de fuente grande (`1.35x` / `2.0x`) × ancho compacto/tablet (`360dp`/`840dp`).
 */
@RunWith(AndroidJUnit4::class)
class VisualRegressionScreenshotInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun allTenPalettes_lightAndDark_renderDistinctNonBlankScreenshots() {
        var activeTheme by mutableStateOf(AppThemeOption.MATERIAL_YOU)
        var darkMode by mutableStateOf(false)

        composeRule.setContent {
            CuadraCasaTheme(
                darkTheme = darkMode,
                themeOption = activeTheme,
                dynamicColor = false
            ) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    PreviewFinancialSnapshotCard(
                        themeName = activeTheme.displayName,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        var baselineLightBitmap: Bitmap? = null
        try {
            for (option in AppThemeOption.entries) {
                activeTheme = option
                darkMode = false
                composeRule.waitForIdle()
                composeRule.onNodeWithText(option.displayName).assertIsDisplayed()
                val lightBitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()

                darkMode = true
                composeRule.waitForIdle()
                composeRule.onNodeWithText(option.displayName).assertIsDisplayed()
                val darkBitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()

                try {
                    assertValidScreenshot(lightBitmap, "${option.storageValue}_light")
                    assertValidScreenshot(darkBitmap, "${option.storageValue}_dark")
                    saveScreenshotArtifact("palette_${option.storageValue}_light.png", lightBitmap)
                    saveScreenshotArtifact("palette_${option.storageValue}_dark.png", darkBitmap)

                    val lightDarkDiff = compareBitmaps(lightBitmap, darkBitmap)
                    assertTrue(
                        "La paleta ${option.displayName} debe diferir entre claro y oscuro " +
                            "(diff=$lightDarkDiff)",
                        lightDarkDiff > 0.15
                    )

                    val baseline = baselineLightBitmap
                    if (option == AppThemeOption.FINTECH_NEOBANK) {
                        baselineLightBitmap = lightBitmap.copy(Bitmap.Config.ARGB_8888, false)
                    } else if (option != AppThemeOption.MATERIAL_YOU && baseline != null) {
                        val paletteDiff = compareBitmaps(baseline, lightBitmap)
                        assertTrue(
                            "La paleta ${option.displayName} debe distinguirse de Fintech " +
                                "Neo-Bank (diff=$paletteDiff)",
                            paletteDiff > 0.01
                        )
                    }
                } finally {
                    lightBitmap.recycle()
                    darkBitmap.recycle()
                }
            }
        } finally {
            baselineLightBitmap?.recycle()
        }
    }

    @Test
    fun largeFontScale_135And200_rendersReadableLayoutAndTouchTargets() {
        var scale by mutableFloatStateOf(1.0f)
        val summary = sampleRecurringSummary()

        composeRule.setContent {
            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density = baseDensity.density, fontScale = scale)
            ) {
                CuadraCasaTheme(
                    darkTheme = false,
                    themeOption = AppThemeOption.FINTECH_NEOBANK,
                    dynamicColor = false
                ) {
                    Surface(color = MaterialTheme.colorScheme.background) {
                        Box(modifier = Modifier.width(360.dp)) {
                            RecurringExpensesSheetContent(
                                summary = summary,
                                expenseCategories = listOf("Arriendo/Dividendo"),
                                integrantes = listOf(Integrante("ana@hogar.cl", "Ana")),
                                defaultPayerEmail = "ana@hogar.cl",
                                onSave = {},
                                onToggleActive = { _, _ -> },
                                onDelete = {},
                                onRegisterNow = {},
                                onRegisterAllDue = {},
                                onEditAndPrefill = {},
                                onSkipMonth = {},
                                onDismiss = {}
                            )
                        }
                    }
                }
            }
        }

        val captures = mutableMapOf<Float, Bitmap>()
        try {
            for (targetScale in listOf(1.0f, 1.35f, 2.0f)) {
                scale = targetScale
                composeRule.waitForIdle()
                composeRule.onNodeWithText("Arriendo").assertIsDisplayed()
                composeRule.onAllNodesWithText("$550.000").onFirst().assertIsDisplayed()
                composeRule.onNodeWithText("Nueva").assertHeightIsAtLeast(48.dp)
                val bmp = composeRule.onRoot().captureToImage().asAndroidBitmap()
                assertValidScreenshot(bmp, "fontScale_$targetScale")
                saveScreenshotArtifact(
                    "fontscale_${(targetScale * 100).toInt()}.png",
                    bmp
                )
                captures[targetScale] = bmp
            }

            val diff100vs200 = compareBitmaps(
                captures.getValue(1.0f),
                captures.getValue(2.0f)
            )
            assertTrue(
                "Escala de fuente 2.0x debe reflejar cambio visual real (diff=$diff100vs200)",
                diff100vs200 > 0.05
            )
        } finally {
            captures.values.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    @Test
    fun compactVsTabletWidth_adaptsLayoutAndCapsSheetFooterButtons() {
        var containerWidthDp by mutableStateOf(360.dp)
        val summary = sampleRecurringSummary()

        composeRule.setContent {
            CuadraCasaTheme(
                darkTheme = false,
                themeOption = AppThemeOption.PACIFIC_OCEAN,
                dynamicColor = false
            ) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Box(modifier = Modifier.width(containerWidthDp)) {
                        Column {
                            AppearanceAndThemeCard(
                                themeMode = ThemeMode.LIGHT,
                                selectedTheme = AppThemeOption.PACIFIC_OCEAN,
                                onThemeModeSelected = {},
                                onThemeSelected = {}
                            )
                            RecurringExpensesSheetContent(
                                summary = summary,
                                expenseCategories = listOf("Arriendo/Dividendo"),
                                integrantes = listOf(Integrante("ana@hogar.cl", "Ana")),
                                defaultPayerEmail = "ana@hogar.cl",
                                onSave = {},
                                onToggleActive = { _, _ -> },
                                onDelete = {},
                                onRegisterNow = {},
                                onRegisterAllDue = {},
                                onEditAndPrefill = {},
                                onSkipMonth = {},
                                onDismiss = {}
                            )
                        }
                    }
                }
            }
        }

        val compactBitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        var tabletBitmap: Bitmap? = null
        try {
            assertValidScreenshot(compactBitmap, "compact_360dp")
            saveScreenshotArtifact("layout_compact_360dp.png", compactBitmap)

            containerWidthDp = 840.dp
            composeRule.waitForIdle()
            val closeButtonBounds = composeRule.onNodeWithText("Cerrar")
                .getUnclippedBoundsInRoot()
            assertTrue(
                "El botón de pie en tablet debe respetar el máximo recomendado de 320dp " +
                    "(actual=${closeButtonBounds.width})",
                closeButtonBounds.width <= 321.dp
            )

            tabletBitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
            assertValidScreenshot(tabletBitmap, "tablet_840dp")
            saveScreenshotArtifact("layout_tablet_840dp.png", tabletBitmap)
        } finally {
            compactBitmap.recycle()
            tabletBitmap?.recycle()
        }
    }

    @Test
    fun screenshotDiffHarness_isDeterministicAndDetectsVisualRegressions() {
        var darkMode by mutableStateOf(false)
        composeRule.setContent {
            CuadraCasaTheme(
                darkTheme = darkMode,
                themeOption = AppThemeOption.BOTANICAL_SAGE,
                dynamicColor = false
            ) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    PreviewFinancialSnapshotCard(
                        themeName = "Determinismo visual",
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        val first = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val second = composeRule.onRoot().captureToImage().asAndroidBitmap()
        darkMode = true
        composeRule.waitForIdle()
        val dark = composeRule.onRoot().captureToImage().asAndroidBitmap()

        try {
            assertEquals(0.0, compareBitmaps(first, second), 0.0001)
            assertTrue(compareBitmaps(first, dark) > 0.25)
        } finally {
            first.recycle()
            second.recycle()
            dark.recycle()
        }
    }

    private fun sampleRecurringSummary() = RecurringExpensePlanner.evaluateForMonth(
        listOf(
            RecurringExpenseEntity(
                id = "vr-1",
                spreadsheetId = "s-vr",
                descripcion = "Arriendo",
                categoria = "Arriendo/Dividendo",
                montoOriginal = 550_000.0,
                dayOfMonth = 5,
                modoReparto = ModoReparto.IGUALES.sheetValue
            )
        ),
        LocalDate.of(2026, 12, 10)
    )

    private fun assertValidScreenshot(bitmap: Bitmap, tag: String) {
        assertTrue("$tag width must be > 0", bitmap.width > 0)
        assertTrue("$tag height must be > 0", bitmap.height > 0)
        val distinct = HashSet<Int>(16)
        val stepX = (bitmap.width / 24).coerceAtLeast(1)
        val stepY = (bitmap.height / 24).coerceAtLeast(1)
        var y = 0
        while (y < bitmap.height && distinct.size < 4) {
            var x = 0
            while (x < bitmap.width && distinct.size < 4) {
                distinct.add(bitmap.getPixel(x, y))
                x += stepX
            }
            y += stepY
        }
        assertTrue(
            "$tag parece monocromática o vacía (colores distintos=${distinct.size})",
            distinct.size >= 4
        )
    }

    private fun compareBitmaps(a: Bitmap, b: Bitmap, channelTolerance: Int = 2): Double {
        if (a.width != b.width || a.height != b.height) return 1.0
        val stepX = (a.width / 80).coerceAtLeast(1)
        val stepY = (a.height / 80).coerceAtLeast(1)
        var total = 0
        var diffCount = 0
        var y = 0
        while (y < a.height) {
            var x = 0
            while (x < a.width) {
                val p1 = a.getPixel(x, y)
                val p2 = b.getPixel(x, y)
                val differs = abs(Color.red(p1) - Color.red(p2)) > channelTolerance ||
                    abs(Color.green(p1) - Color.green(p2)) > channelTolerance ||
                    abs(Color.blue(p1) - Color.blue(p2)) > channelTolerance ||
                    abs(Color.alpha(p1) - Color.alpha(p2)) > channelTolerance
                if (differs) diffCount++
                total++
                x += stepX
            }
            y += stepY
        }
        return if (total == 0) 0.0 else diffCount.toDouble() / total.toDouble()
    }

    private fun saveScreenshotArtifact(fileName: String, bitmap: Bitmap) {
        val targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = targetContext.getExternalFilesDir("visual_regression") ?: return
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
        }
    }
}
