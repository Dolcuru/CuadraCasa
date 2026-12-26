package cl.cuadracasa.app.ui.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

object Routes {
    const val LOGIN = "login"
    const val DEMO = "demo"
    const val CREATE_SPREADSHEET = "create_spreadsheet"
    const val LINK_SPREADSHEET = "link_spreadsheet"
    const val MAIN = "main"

    // Main navigation tabs
    const val TAB_RESUMEN = "tab_resumen"
    const val TAB_REGISTRAR = "tab_registrar"
    const val TAB_PRESUPUESTO = "tab_presupuesto"
    const val TAB_SALDOS = "tab_saldos"
    const val TAB_BALANCE_PERSONAL = "tab_balance_personal"
    const val TAB_CATEGORIAS = "tab_categorias"
    const val TAB_DATOS = "tab_datos"
    const val TAB_IMPORTAR = "tab_importar"
    const val TAB_DIVIDIR_CUENTA = "tab_dividir_cuenta"
    const val TAB_CONFIGURACION = "tab_configuracion"
}

@Serializable
sealed interface RootKey : NavKey {
    @Serializable
    data object Login : RootKey

    @Serializable
    data object Demo : RootKey

    @Serializable
    data object CreateSpreadsheet : RootKey

    @Serializable
    data object LinkSpreadsheet : RootKey

    @Serializable
    data object Main : RootKey
}

@Serializable
sealed interface MainTabKey : NavKey {
    val route: String

    @Serializable
    data object Resumen : MainTabKey {
        override val route: String = Routes.TAB_RESUMEN
    }

    @Serializable
    data object Registrar : MainTabKey {
        override val route: String = Routes.TAB_REGISTRAR
    }

    @Serializable
    data object Presupuesto : MainTabKey {
        override val route: String = Routes.TAB_PRESUPUESTO
    }

    @Serializable
    data object Saldos : MainTabKey {
        override val route: String = Routes.TAB_SALDOS
    }

    @Serializable
    data object BalancePersonal : MainTabKey {
        override val route: String = Routes.TAB_BALANCE_PERSONAL
    }

    @Serializable
    data object Categorias : MainTabKey {
        override val route: String = Routes.TAB_CATEGORIAS
    }

    @Serializable
    data object Datos : MainTabKey {
        override val route: String = Routes.TAB_DATOS
    }

    @Serializable
    data object Importar : MainTabKey {
        override val route: String = Routes.TAB_IMPORTAR
    }

    @Serializable
    data object DividirCuenta : MainTabKey {
        override val route: String = Routes.TAB_DIVIDIR_CUENTA
    }

    @Serializable
    data object Configuracion : MainTabKey {
        override val route: String = Routes.TAB_CONFIGURACION
    }

    companion object {
        val allKeys: Set<MainTabKey> = setOf(
            Resumen,
            Registrar,
            Presupuesto,
            Saldos,
            BalancePersonal,
            Categorias,
            Datos,
            Importar,
            DividirCuenta,
            Configuracion
        )

        fun fromRoute(route: String): MainTabKey = when (route) {
            Routes.TAB_RESUMEN -> Resumen
            Routes.TAB_REGISTRAR -> Registrar
            Routes.TAB_PRESUPUESTO -> Presupuesto
            Routes.TAB_SALDOS -> Saldos
            Routes.TAB_BALANCE_PERSONAL -> BalancePersonal
            Routes.TAB_CATEGORIAS -> Categorias
            Routes.TAB_DATOS -> Datos
            Routes.TAB_IMPORTAR -> Importar
            Routes.TAB_DIVIDIR_CUENTA -> DividirCuenta
            Routes.TAB_CONFIGURACION -> Configuracion
            else -> Resumen
        }
    }
}
