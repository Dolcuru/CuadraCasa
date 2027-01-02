package cl.cuadracasa.app

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import cl.cuadracasa.app.data.local.AppThemeOption
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.ui.theme.FintechDarkColorScheme
import cl.cuadracasa.app.ui.theme.FintechLightColorScheme
import cl.cuadracasa.app.ui.theme.paletteFor
import cl.cuadracasa.app.ui.theme.resolveEffectiveThemeOption
import cl.cuadracasa.app.ui.theme.resolvePreviewSwatch
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThemePaletteTest {

    @Test
    fun `catalogo contiene exactamente 10 paletas con storageValue unico`() {
        assertEquals(10, AppThemeOption.entries.size)
        assertEquals(AppThemeOption.MATERIAL_YOU, AppThemeOption.Default)
        assertEquals(AppThemeOption.FINTECH_NEOBANK, AppThemeOption.Fallback)

        val storageValues = AppThemeOption.entries.map { it.storageValue }
        assertEquals(storageValues.size, storageValues.distinct().size)

        AppThemeOption.entries.forEach { option ->
            assertEquals(option, AppThemeOption.fromStorageValue(option.storageValue))
            assertEquals(option, AppThemeOption.fromStorageValue(option.storageValue.uppercase()))
        }
        assertEquals(AppThemeOption.MATERIAL_YOU, AppThemeOption.fromStorageValue(null))
        assertEquals(AppThemeOption.MATERIAL_YOU, AppThemeOption.fromStorageValue("desconocido"))
    }

    @Test
    fun `resolveEffectiveThemeOption cae a Fintech Neo-Bank cuando dynamicColor es false`() {
        assertEquals(
            AppThemeOption.FINTECH_NEOBANK,
            resolveEffectiveThemeOption(AppThemeOption.MATERIAL_YOU, dynamicColor = false)
        )
        assertEquals(
            AppThemeOption.MATERIAL_YOU,
            resolveEffectiveThemeOption(AppThemeOption.MATERIAL_YOU, dynamicColor = true)
        )
        assertEquals(
            AppThemeOption.CYBER_CLEAN,
            resolveEffectiveThemeOption(AppThemeOption.CYBER_CLEAN, dynamicColor = false)
        )
    }

    @Test
    fun `resolvePreviewSwatch usa dynamicColorScheme para Material You cuando esta disponible`() {
        val dynamicLight = resolvePreviewSwatch(
            option = AppThemeOption.MATERIAL_YOU,
            darkTheme = false,
            dynamicColorScheme = FintechLightColorScheme
        )
        assertEquals(FintechLightColorScheme.background, dynamicLight.background)
        assertEquals(FintechLightColorScheme.primary, dynamicLight.primary)
        assertEquals(FintechLightColorScheme.secondary, dynamicLight.secondary)

        val fallbackDark = resolvePreviewSwatch(
            option = AppThemeOption.MATERIAL_YOU,
            darkTheme = true,
            dynamicColorScheme = null
        )
        assertEquals(FintechDarkColorScheme.background, fallbackDark.background)
    }

    @Test
    fun `preferencesRepository persiste AppThemeOption y migra legacy dynamic_color=false`() =
        runTest {
            val store = FakePreferencesDataStore()
            val repo = PreferencesRepository(store)

            assertEquals(AppThemeOption.MATERIAL_YOU, repo.appThemeFlow.first())
            assertTrue(repo.dynamicColorFlow.first())

            // Simula usuario existente que había desactivado Colores dinámicos antes de app_theme
            store.updateData { prefs ->
                prefs.toMutablePreferences().apply {
                    this[booleanPreferencesKey("dynamic_color")] = false
                }
            }
            assertEquals(AppThemeOption.FINTECH_NEOBANK, repo.appThemeFlow.first())
            assertFalse(repo.dynamicColorFlow.first())

            // Elegir un tema manual persiste ambos valores de forma coherente
            repo.saveAppTheme(AppThemeOption.GRAPHITE_GOLD)
            assertEquals(AppThemeOption.GRAPHITE_GOLD, repo.appThemeFlow.first())
            assertFalse(repo.dynamicColorFlow.first())

            // Volver a Material You sincroniza dynamicColorFlow = true
            repo.saveAppTheme(AppThemeOption.MATERIAL_YOU)
            assertEquals(AppThemeOption.MATERIAL_YOU, repo.appThemeFlow.first())
            assertTrue(repo.dynamicColorFlow.first())
        }

    @Test
    fun `appThemeFlow no re-emite cuando cambian claves ajenas al tema`() = runTest {
        val store = FakePreferencesDataStore()
        val repo = PreferencesRepository(store)

        val emitted = mutableListOf<AppThemeOption>()
        val job = launch { repo.appThemeFlow.toList(emitted) }
        advanceUntilIdle()

        store.updateData { prefs ->
            prefs.toMutablePreferences().apply {
                this[stringPreferencesKey("user_name")] = "Camila"
            }
        }
        advanceUntilIdle()

        repo.saveAppTheme(AppThemeOption.BOTANICAL_SAGE)
        advanceUntilIdle()

        assertEquals(
            listOf(AppThemeOption.MATERIAL_YOU, AppThemeOption.BOTANICAL_SAGE),
            emitted
        )
        job.cancel()
    }

    @Test
    fun `todas las paletas cumplen contraste WCAG AA en modo claro y oscuro`() {
        val minAaContrast = 4.5

        AppThemeOption.entries.forEach { option ->
            val palette = paletteFor(option)
            listOf(
                "Light" to (palette.lightColorScheme to palette.lightFinancialColors),
                "Dark" to (palette.darkColorScheme to palette.darkFinancialColors)
            ).forEach { (mode, pair) ->
                val (scheme, financial) = pair
                val tag = "${option.name} ($mode)"

                assertContrast(
                    tag,
                    "onPrimary/primary",
                    scheme.onPrimary,
                    scheme.primary,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onPrimaryContainer/primaryContainer",
                    scheme.onPrimaryContainer,
                    scheme.primaryContainer,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onSecondary/secondary",
                    scheme.onSecondary,
                    scheme.secondary,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onSecondaryContainer/secondaryContainer",
                    scheme.onSecondaryContainer,
                    scheme.secondaryContainer,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onTertiary/tertiary",
                    scheme.onTertiary,
                    scheme.tertiary,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onTertiaryContainer/tertiaryContainer",
                    scheme.onTertiaryContainer,
                    scheme.tertiaryContainer,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onBackground/background",
                    scheme.onBackground,
                    scheme.background,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onSurface/surface",
                    scheme.onSurface,
                    scheme.surface,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onSurface/surfaceContainerLow",
                    scheme.onSurface,
                    scheme.surfaceContainerLow,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onSurfaceVariant/background",
                    scheme.onSurfaceVariant,
                    scheme.background,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onSurfaceVariant/surfaceContainerLow",
                    scheme.onSurfaceVariant,
                    scheme.surfaceContainerLow,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onSurfaceVariant/surfaceContainer",
                    scheme.onSurfaceVariant,
                    scheme.surfaceContainer,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onSurfaceVariant/surfaceContainerHigh",
                    scheme.onSurfaceVariant,
                    scheme.surfaceContainerHigh,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "primary/background",
                    scheme.primary,
                    scheme.background,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "primary/surface",
                    scheme.primary,
                    scheme.surface,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "primary/surfaceContainerLow",
                    scheme.primary,
                    scheme.surfaceContainerLow,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "primary/surfaceContainer",
                    scheme.primary,
                    scheme.surfaceContainer,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onError/error",
                    scheme.onError,
                    scheme.error,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onErrorContainer/errorContainer",
                    scheme.onErrorContainer,
                    scheme.errorContainer,
                    minAaContrast
                )

                // Colores semánticos financieros
                assertContrast(
                    tag,
                    "income/surfaceContainerLow",
                    financial.income,
                    scheme.surfaceContainerLow,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "income/surfaceContainer",
                    financial.income,
                    scheme.surfaceContainer,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onIncomeContainer/incomeContainer",
                    financial.onIncomeContainer,
                    financial.incomeContainer,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "expense/surfaceContainerLow",
                    financial.expense,
                    scheme.surfaceContainerLow,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "expense/surfaceContainer",
                    financial.expense,
                    scheme.surfaceContainer,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onExpenseContainer/expenseContainer",
                    financial.onExpenseContainer,
                    financial.expenseContainer,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "warning/surfaceContainerLow",
                    financial.warning,
                    scheme.surfaceContainerLow,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "warning/surfaceContainer",
                    financial.warning,
                    scheme.surfaceContainer,
                    minAaContrast
                )
                assertContrast(
                    tag,
                    "onWarningContainer/warningContainer",
                    financial.onWarningContainer,
                    financial.warningContainer,
                    minAaContrast
                )

                // Semántica universal: verde=ingreso, rojo/coral=gasto, ámbar/naranja=alerta
                assertTrue(
                    "$tag: income debe mantener predominio verde",
                    financial.income.green > financial.income.red
                )
                assertTrue(
                    "$tag: expense debe mantener predominio rojo/coral",
                    financial.expense.red > financial.expense.green &&
                        financial.expense.red > financial.expense.blue
                )
                assertTrue(
                    "$tag: warning debe mantener matiz cálido ámbar/naranja",
                    financial.warning.red > financial.warning.blue &&
                        financial.warning.green > financial.warning.blue
                )
            }
        }
    }

    private fun assertContrast(
        tag: String,
        pairName: String,
        fg: Color,
        bg: Color,
        minRatio: Double
    ) {
        val ratio = contrastRatio(fg, bg)
        assertTrue(
            "$tag [$pairName] contraste insuficiente: ${"%.2f".format(ratio)} < $minRatio",
            ratio >= minRatio
        )
    }

    private fun contrastRatio(c1: Color, c2: Color): Double {
        val l1 = c1.luminance().toDouble()
        val l2 = c2.luminance().toDouble()
        val lighter = max(l1, l2)
        val darker = min(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private class FakePreferencesDataStore(initial: Preferences = emptyPreferences()) :
        DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        override val data: Flow<Preferences> = state
        override suspend fun updateData(
            transform: suspend (t: Preferences) -> Preferences
        ): Preferences {
            val updated = transform(state.value)
            state.value = updated
            return updated
        }
    }
}
