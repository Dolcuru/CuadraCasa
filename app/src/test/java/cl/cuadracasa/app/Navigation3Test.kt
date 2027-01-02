package cl.cuadracasa.app

import android.view.KeyEvent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.Key
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import cl.cuadracasa.app.ui.navigation.MainKeyboardShortcut
import cl.cuadracasa.app.ui.navigation.MainTabKey
import cl.cuadracasa.app.ui.navigation.NavigationState
import cl.cuadracasa.app.ui.navigation.Navigator
import cl.cuadracasa.app.ui.navigation.RootKey
import cl.cuadracasa.app.ui.navigation.Routes
import cl.cuadracasa.app.ui.navigation.replaceAll
import cl.cuadracasa.app.ui.navigation.resolveAndroidKeyboardShortcut
import cl.cuadracasa.app.ui.navigation.resolveMainKeyboardShortcut
import cl.cuadracasa.app.ui.navigation.shouldCollapseTopBarOnScroll
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Navigation3Test {

    @Test
    fun `MainTabKey fromRoute mapea los 10 tabs y cae a Resumen`() {
        assertEquals(MainTabKey.Resumen, MainTabKey.fromRoute(Routes.TAB_RESUMEN))
        assertEquals(MainTabKey.Registrar, MainTabKey.fromRoute(Routes.TAB_REGISTRAR))
        assertEquals(MainTabKey.Presupuesto, MainTabKey.fromRoute(Routes.TAB_PRESUPUESTO))
        assertEquals(MainTabKey.Saldos, MainTabKey.fromRoute(Routes.TAB_SALDOS))
        assertEquals(MainTabKey.BalancePersonal, MainTabKey.fromRoute(Routes.TAB_BALANCE_PERSONAL))
        assertEquals(MainTabKey.Categorias, MainTabKey.fromRoute(Routes.TAB_CATEGORIAS))
        assertEquals(MainTabKey.Datos, MainTabKey.fromRoute(Routes.TAB_DATOS))
        assertEquals(MainTabKey.Importar, MainTabKey.fromRoute(Routes.TAB_IMPORTAR))
        assertEquals(MainTabKey.DividirCuenta, MainTabKey.fromRoute(Routes.TAB_DIVIDIR_CUENTA))
        assertEquals(MainTabKey.Configuracion, MainTabKey.fromRoute(Routes.TAB_CONFIGURACION))
        assertEquals(MainTabKey.Resumen, MainTabKey.fromRoute("desconocida"))
        assertEquals(10, MainTabKey.allKeys.size)
    }

    @Test
    fun `Navigator navigate y goBack aplican exit through home y preservan subrutas`() {
        val backStacks: Map<NavKey, NavBackStack<NavKey>> = MainTabKey.allKeys.associateWith {
            NavBackStack(it)
        }
        val state = NavigationState(
            startRoute = MainTabKey.Resumen,
            topLevelRoute = mutableStateOf(MainTabKey.Resumen),
            backStacks = backStacks
        )
        val navigator = Navigator(state)

        assertEquals(listOf(MainTabKey.Resumen), state.stacksInUse)

        navigator.navigate(MainTabKey.Presupuesto)
        assertEquals(MainTabKey.Presupuesto, state.topLevelRoute)
        assertEquals(listOf(MainTabKey.Resumen, MainTabKey.Presupuesto), state.stacksInUse)

        // Subruta dentro de Presupuesto: goBack primero desapila la subruta
        navigator.navigate(RootKey.Demo)
        assertEquals(
            listOf(MainTabKey.Presupuesto, RootKey.Demo),
            backStacks[MainTabKey.Presupuesto]?.toList()
        )

        navigator.goBack()
        assertEquals(listOf(MainTabKey.Presupuesto), backStacks[MainTabKey.Presupuesto]?.toList())
        assertEquals(MainTabKey.Presupuesto, state.topLevelRoute)

        // En base de otro tab, goBack vuelve al startRoute
        navigator.goBack()
        assertEquals(MainTabKey.Resumen, state.topLevelRoute)
        assertEquals(listOf(MainTabKey.Resumen), state.stacksInUse)
    }

    @Test
    fun `replaceAll nunca deja el back stack vacio`() {
        val stack = NavBackStack<NavKey>(RootKey.Login, RootKey.Demo)
        stack.replaceAll(RootKey.Main)
        assertEquals(listOf(RootKey.Main), stack.toList())
    }

    @Test
    fun `shouldCollapseTopBarOnScroll respeta accesibilidad, Expanded y tipo de pantalla`() {
        assertTrue(
            shouldCollapseTopBarOnScroll(
                route = Routes.TAB_DATOS,
                isExpanded = false,
                reducedMotion = false,
                touchExplorationEnabled = false
            )
        )
        assertTrue(
            shouldCollapseTopBarOnScroll(
                route = Routes.TAB_IMPORTAR,
                isExpanded = false,
                reducedMotion = false,
                touchExplorationEnabled = false
            )
        )
        // Formularios/steppers mantienen la barra fija
        assertFalse(
            shouldCollapseTopBarOnScroll(
                route = Routes.TAB_REGISTRAR,
                isExpanded = false,
                reducedMotion = false,
                touchExplorationEnabled = false
            )
        )
        assertFalse(
            shouldCollapseTopBarOnScroll(
                route = Routes.TAB_DIVIDIR_CUENTA,
                isExpanded = false,
                reducedMotion = false,
                touchExplorationEnabled = false
            )
        )
        // Bloqueado en pantallas Expanded, movimiento reducido y TalkBack
        assertFalse(
            shouldCollapseTopBarOnScroll(
                route = Routes.TAB_DATOS,
                isExpanded = true,
                reducedMotion = false,
                touchExplorationEnabled = false
            )
        )
        assertFalse(
            shouldCollapseTopBarOnScroll(
                route = Routes.TAB_DATOS,
                isExpanded = false,
                reducedMotion = true,
                touchExplorationEnabled = false
            )
        )
        assertFalse(
            shouldCollapseTopBarOnScroll(
                route = Routes.TAB_DATOS,
                isExpanded = false,
                reducedMotion = false,
                touchExplorationEnabled = true
            )
        )
    }

    @Test
    fun `resolveMainKeyboardShortcut mapea Ctrl+N, Ctrl+F y Ctrl+R e ignora otros modificadores`() {
        assertEquals(
            MainKeyboardShortcut.OPEN_REGISTRAR,
            resolveMainKeyboardShortcut(
                key = Key.N,
                isCtrlPressed = true,
                isAltPressed = false,
                isShiftPressed = false,
                isMetaPressed = false
            )
        )
        assertEquals(
            MainKeyboardShortcut.FOCUS_DATOS_SEARCH,
            resolveMainKeyboardShortcut(
                key = Key.F,
                isCtrlPressed = true,
                isAltPressed = false,
                isShiftPressed = false,
                isMetaPressed = false
            )
        )
        assertEquals(
            MainKeyboardShortcut.SYNC_NOW,
            resolveMainKeyboardShortcut(
                key = Key.R,
                isCtrlPressed = true,
                isAltPressed = false,
                isShiftPressed = false,
                isMetaPressed = false
            )
        )
        assertNull(
            resolveMainKeyboardShortcut(
                key = Key.N,
                isCtrlPressed = false,
                isAltPressed = false,
                isShiftPressed = false,
                isMetaPressed = false
            )
        )
        assertNull(
            resolveMainKeyboardShortcut(
                key = Key.F,
                isCtrlPressed = true,
                isAltPressed = true,
                isShiftPressed = false,
                isMetaPressed = false
            )
        )
        assertNull(
            resolveMainKeyboardShortcut(
                key = Key.R,
                isCtrlPressed = true,
                isAltPressed = false,
                isShiftPressed = true,
                isMetaPressed = false
            )
        )
        assertNull(
            resolveMainKeyboardShortcut(
                key = Key.S,
                isCtrlPressed = true,
                isAltPressed = false,
                isShiftPressed = false,
                isMetaPressed = false
            )
        )
    }

    @Test
    fun `resolveAndroidKeyboardShortcut mapea KeyEvent Ctrl+N, Ctrl+F y Ctrl+R`() {
        assertEquals(
            MainKeyboardShortcut.OPEN_REGISTRAR,
            resolveAndroidKeyboardShortcut(
                keyCode = KeyEvent.KEYCODE_N,
                isCtrlPressed = true,
                isAltPressed = false,
                isShiftPressed = false,
                isMetaPressed = false
            )
        )
        assertEquals(
            MainKeyboardShortcut.FOCUS_DATOS_SEARCH,
            resolveAndroidKeyboardShortcut(
                keyCode = KeyEvent.KEYCODE_F,
                isCtrlPressed = true,
                isAltPressed = false,
                isShiftPressed = false,
                isMetaPressed = false
            )
        )
        assertEquals(
            MainKeyboardShortcut.SYNC_NOW,
            resolveAndroidKeyboardShortcut(
                keyCode = KeyEvent.KEYCODE_R,
                isCtrlPressed = true,
                isAltPressed = false,
                isShiftPressed = false,
                isMetaPressed = false
            )
        )
        assertNull(
            resolveAndroidKeyboardShortcut(
                keyCode = KeyEvent.KEYCODE_N,
                isCtrlPressed = false,
                isAltPressed = false,
                isShiftPressed = false,
                isMetaPressed = false
            )
        )
        assertNull(
            resolveAndroidKeyboardShortcut(
                keyCode = KeyEvent.KEYCODE_F,
                isCtrlPressed = true,
                isAltPressed = true,
                isShiftPressed = false,
                isMetaPressed = false
            )
        )
        assertNull(
            resolveAndroidKeyboardShortcut(
                keyCode = KeyEvent.KEYCODE_ESCAPE,
                isCtrlPressed = true,
                isAltPressed = false,
                isShiftPressed = false,
                isMetaPressed = false
            )
        )
    }
}
