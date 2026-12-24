package cl.cuadracasa.app

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import androidx.test.ext.junit.runners.AndroidJUnit4
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.local.db.RecurringExpenseEntity
import cl.cuadracasa.app.domain.logic.RecurringExpensePlanner
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.ui.components.ManualEmailDialog
import cl.cuadracasa.app.ui.expense.RecurringExpensesSheetContent
import cl.cuadracasa.app.ui.navigation.MainTabKey
import cl.cuadracasa.app.ui.navigation.Navigator
import cl.cuadracasa.app.ui.navigation.rememberNavigationState
import cl.cuadracasa.app.ui.navigation.toEntries
import cl.cuadracasa.app.ui.onboarding.DemoModeScreen
import cl.cuadracasa.app.ui.onboarding.MissingScopesDialog
import cl.cuadracasa.app.ui.theme.CuadraCasaTheme
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationAndUiInstrumentedTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun navigation3_preservesStateAndRestoresSelectedTab() {
        val restorationTester = StateRestorationTester(composeRule)
        lateinit var navigatorRef: Navigator

        restorationTester.setContent {
            val navigationState = rememberNavigationState(
                startRoute = MainTabKey.Resumen,
                topLevelRoutes = setOf(MainTabKey.Resumen, MainTabKey.Saldos)
            )
            val navigator = remember(navigationState) { Navigator(navigationState) }
            navigatorRef = navigator
            val entries = entryProvider<NavKey> {
                entry<MainTabKey.Resumen> {
                    var count by rememberSaveable { mutableIntStateOf(0) }
                    Column {
                        Text("Resumen:$count")
                        Button(onClick = { count++ }) { Text("Sumar") }
                        Button(onClick = { navigator.navigate(MainTabKey.Saldos) }) {
                            Text("Ir a Saldos")
                        }
                    }
                }
                entry<MainTabKey.Saldos> {
                    Column {
                        Text("Pantalla Saldos")
                        Button(onClick = { navigator.goBack() }) { Text("Volver") }
                    }
                }
            }
            CuadraCasaTheme(dynamicColor = false) {
                NavDisplay(
                    entries = navigationState.toEntries(entries),
                    onBack = { navigator.goBack() }
                )
            }
        }

        composeRule.onNodeWithText("Resumen:0").assertIsDisplayed()
        composeRule.onNodeWithText("Sumar").performClick()
        composeRule.onNodeWithText("Resumen:1").assertIsDisplayed()

        composeRule.onNodeWithText("Ir a Saldos").performClick()
        composeRule.onNodeWithText("Pantalla Saldos").assertIsDisplayed()

        restorationTester.emulateSavedInstanceStateRestore()
        composeRule.onNodeWithText("Pantalla Saldos").assertIsDisplayed()

        composeRule.runOnIdle { navigatorRef.goBack() }
        composeRule.onNodeWithText("Resumen:1").assertIsDisplayed()
    }

    @Test
    fun demoModeScreen_navigatesTabsAndTriggersConnectCallback() {
        var connectClicked = false
        composeRule.setContent {
            CuadraCasaTheme(dynamicColor = false) {
                DemoModeScreen(
                    onBackToWelcome = {},
                    onConnectGoogleSheets = { connectClicked = true }
                )
            }
        }

        composeRule.onNodeWithText("Modo ejemplo").assertIsDisplayed()
        composeRule.onNodeWithText("Saldos").performClick()
        composeRule.onNodeWithText("Presupuesto").performClick()
        composeRule.onNodeWithText("Datos").performClick()
        composeRule.onNodeWithText("Conectar mi Google Sheets").performClick()
        assertTrue(connectClicked)
    }

    @Test
    fun recurringExpensesSheetContent_handlesRegisterSkipAndCreate() {
        var registeredId: String? = null
        var skippedId: String? = null
        var savedDesc: String? = null
        var savedMonto = 0L

        val summary = RecurringExpensePlanner.evaluateForMonth(
            items = listOf(
                RecurringExpenseEntity(
                    id = "due-1",
                    spreadsheetId = "s-1",
                    descripcion = "Arriendo",
                    categoria = "Arriendo/Dividendo",
                    montoOriginal = 500_000.0,
                    dayOfMonth = 5,
                    modoReparto = ModoReparto.IGUALES.sheetValue
                ),
                RecurringExpenseEntity(
                    id = "up-1",
                    spreadsheetId = "s-1",
                    descripcion = "Internet",
                    categoria = "Cuentas y Servicios",
                    montoOriginal = 24_990.0,
                    dayOfMonth = 25,
                    modoReparto = ModoReparto.IGUALES.sheetValue
                )
            ),
            today = LocalDate.of(2026, 12, 10)
        )

        composeRule.setContent {
            CuadraCasaTheme(dynamicColor = false) {
                RecurringExpensesSheetContent(
                    summary = summary,
                    expenseCategories = listOf("Arriendo/Dividendo", "Cuentas y Servicios"),
                    integrantes = listOf(Integrante("ana@hogar.cl", "Ana")),
                    defaultPayerEmail = "ana@hogar.cl",
                    onSave = { _, desc, _, monto, _, _, _ ->
                        savedDesc = desc
                        savedMonto = monto
                    },
                    onToggleActive = { _, _ -> },
                    onDelete = {},
                    onRegisterNow = { registeredId = it.entity.id },
                    onRegisterAllDue = {},
                    onEditAndPrefill = {},
                    onSkipMonth = { skippedId = it.entity.id },
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("Arriendo").assertIsDisplayed()
        composeRule.onNodeWithText("Internet").assertIsDisplayed()
        composeRule.onNodeWithText("Omitir").performClick()
        assertEquals("due-1", skippedId)

        composeRule.onNodeWithText("Nueva").performClick()
        composeRule.onNodeWithText("Descripción").performTextInput("Agua")
        composeRule.onNodeWithText("Monto mensual (CLP)").performTextInput("18500")
        composeRule.onNodeWithText("Guardar").performClick()
        assertEquals("Agua", savedDesc)
        assertEquals(18_500L, savedMonto)
        assertEquals(null, registeredId)
    }

    @Test
    fun manualEmailDialog_validatesEmailAndSubmitsCleanValues() {
        var submittedEmail: String? = null
        var submittedName: String? = null

        composeRule.setContent {
            CuadraCasaTheme(dynamicColor = false) {
                ManualEmailDialog(
                    message = "Ingresa tu correo de prueba.",
                    onDismiss = {},
                    onConfirm = { email, name ->
                        submittedEmail = email
                        submittedName = name
                    }
                )
            }
        }

        composeRule.onNodeWithText("Correo electrónico").performTextInput("correo-invalido")
        composeRule.onNodeWithText("Guardar").performClick()
        composeRule.onNodeWithText("Ingresa un correo electrónico válido.").assertIsDisplayed()
        assertEquals(null, submittedEmail)

        composeRule.onNodeWithText("correo-invalido").performTextInput("@hogar.cl")
        composeRule.onNodeWithText("Nombre para mostrar (opcional)").performTextInput(" Ana ")
        composeRule.onNodeWithText("Guardar").performClick()
        assertEquals("correo-invalido@hogar.cl", submittedEmail)
        assertEquals("Ana", submittedName)
    }

    @Test
    fun missingScopesDialog_rendersHumanReadableScopesAndTriggersRetry() {
        var retried = false
        var dismissed = false

        composeRule.setContent {
            CuadraCasaTheme {
                MissingScopesDialog(
                    missingScopes = listOf(
                        Constants.SCOPE_DRIVE_FILE,
                        Constants.SCOPE_USERINFO_EMAIL
                    ),
                    onRetry = { retried = true },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithText("Permisos incompletos").assertIsDisplayed()
        composeRule.onNodeWithText("Reintentar autorización").performClick()
        assertTrue(dismissed)
        assertTrue(retried)
    }
}
