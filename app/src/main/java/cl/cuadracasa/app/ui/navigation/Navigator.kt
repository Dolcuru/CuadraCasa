package cl.cuadracasa.app.ui.navigation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey

/**
 * Modifica [NavigationState] en respuesta a eventos de navegación y retroceso.
 */
class Navigator(val state: NavigationState) {
    fun navigate(route: NavKey) {
        if (route in state.backStacks.keys) {
            state.topLevelRoute = route
        } else {
            state.backStacks[state.topLevelRoute]?.add(route)
        }
    }

    fun goBack() {
        val currentStack = state.backStacks[state.topLevelRoute]
            ?: error("Stack for ${state.topLevelRoute} not found")
        val currentRoute = currentStack.last()

        if (currentRoute == state.topLevelRoute) {
            state.topLevelRoute = state.startRoute
        } else {
            currentStack.removeLastOrNull()
        }
    }
}

/**
 * Reemplaza el contenido del back stack sin dejarlo nunca vacío (evita crash en NavDisplay).
 */
internal fun NavBackStack<NavKey>.replaceAll(destination: NavKey) {
    add(destination)
    while (size > 1) {
        removeAt(0)
    }
}
