package cl.cuadracasa.app

import androidx.compose.runtime.mutableStateOf
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import cl.cuadracasa.app.ui.navigation.MainTabKey
import cl.cuadracasa.app.ui.navigation.NavigationState
import cl.cuadracasa.app.ui.navigation.Navigator
import cl.cuadracasa.app.ui.navigation.RootKey
import cl.cuadracasa.app.ui.navigation.Routes
import cl.cuadracasa.app.ui.navigation.replaceAll
import org.junit.Assert.assertEquals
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
}
