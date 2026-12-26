package cl.cuadracasa.app.domain.model

enum class AppNavTab(val route: String, val label: String, val defaultInBar: Boolean) {
    RESUMEN("tab_resumen", "Resumen", true),
    REGISTRAR("tab_registrar", "Registrar", true),
    PRESUPUESTO("tab_presupuesto", "Presupuesto", true),
    SALDOS("tab_saldos", "Saldos", true),
    BALANCE_PERSONAL("tab_balance_personal", "Balance personal", false),
    CATEGORIAS("tab_categorias", "Categorías", false),
    DATOS("tab_datos", "Datos", false),
    IMPORTAR("tab_importar", "Importar", false),
    DIVIDIR_CUENTA("tab_dividir_cuenta", "Dividir cuenta", false),
    CONFIGURACION("tab_configuracion", "Ajustes", false);

    companion object {
        fun fromNameOrRoute(raw: String?): AppNavTab? {
            if (raw.isNullOrBlank()) return null
            val clean = raw.trim()
            return entries.firstOrNull {
                it.name.equals(clean, ignoreCase = true) ||
                    it.route.equals(clean, ignoreCase = true)
            }
        }
    }
}

enum class ResumenSection(val label: String) {
    KPI_MES("Balance e ingresos/gastos del mes"),
    HISTORIAL_12M("Evolución de 12 meses"),
    PRESUPUESTO("Indicadores de presupuesto"),
    APORTES("Aportes por integrante")
}

enum class SaldosSection(val label: String) {
    TRANSFERENCIAS("Transferencias sugeridas"),
    SALDOS_INTEGRANTES("Saldos por integrante"),
    MOVIMIENTOS("Movimientos recientes")
}

enum class PresupuestoSection(val label: String) {
    RESUMEN_MES("Resumen total del mes"),
    CATEGORIAS("Presupuesto por categoría")
}

enum class BalancePersonalSection(val label: String) {
    FLUJO_BANCO("Flujo bancario (entradas y salidas)"),
    GASTO_REAL("Gasto real del hogar"),
    HISTORIAL("Evolución mensual"),
    CATEGORIAS("Gastos por categoría")
}

data class SectionLayout<T : Enum<T>>(val order: List<T>, val hidden: Set<T> = emptySet()) {
    val visibleSections: List<T>
        get() = order.filterNot { it in hidden }

    fun isVisible(section: T): Boolean = section !in hidden

    fun normalized(allEntries: List<T>): SectionLayout<T> {
        val cleanOrder = buildList {
            for (item in order) {
                if (item in allEntries && item !in this) add(item)
            }
            for (item in allEntries) {
                if (item !in this) add(item)
            }
        }
        val cleanHidden = hidden.filterTo(LinkedHashSet()) { it in allEntries }
        // Garantiza al menos una sección visible en cada pantalla.
        if (cleanHidden.size >= cleanOrder.size && cleanOrder.isNotEmpty()) {
            cleanHidden.remove(cleanOrder.first())
        }
        return SectionLayout(order = cleanOrder, hidden = cleanHidden)
    }

    fun move(section: T, delta: Int): SectionLayout<T> {
        val currentIdx = order.indexOf(section)
        if (currentIdx < 0) return this
        val targetIdx = (currentIdx + delta).coerceIn(0, order.lastIndex)
        if (targetIdx == currentIdx) return this
        val mutable = order.toMutableList()
        mutable.removeAt(currentIdx)
        mutable.add(targetIdx, section)
        return copy(order = mutable)
    }

    fun toggleVisibility(section: T): SectionLayout<T> {
        val currentlyHidden = section in hidden
        if (!currentlyHidden && visibleSections.size <= 1) {
            return this
        }
        val updatedHidden = if (currentlyHidden) hidden - section else hidden + section
        return copy(hidden = updatedHidden)
    }
}

data class AppLayoutConfig(
    val startTab: AppNavTab = AppNavTab.RESUMEN,
    val tabOrder: List<AppNavTab> = AppNavTab.entries,
    val barTabSet: Set<AppNavTab> = AppNavTab.entries.filter { it.defaultInBar }.toSet(),
    val resumenSections: SectionLayout<ResumenSection> = SectionLayout(ResumenSection.entries),
    val saldosSections: SectionLayout<SaldosSection> = SectionLayout(SaldosSection.entries),
    val presupuestoSections: SectionLayout<PresupuestoSection> =
        SectionLayout(PresupuestoSection.entries),
    val balancePersonalSections: SectionLayout<BalancePersonalSection> =
        SectionLayout(BalancePersonalSection.entries)
) {
    val barTabs: List<AppNavTab>
        get() = tabOrder.filter { it in barTabSet }

    val drawerTabs: List<AppNavTab>
        get() = tabOrder.filterNot { it in barTabSet }

    fun normalized(): AppLayoutConfig {
        val cleanOrder = buildList {
            for (tab in tabOrder) {
                if (tab !in this) add(tab)
            }
            for (tab in AppNavTab.entries) {
                if (tab !in this) add(tab)
            }
        }

        val cleanBar = LinkedHashSet<AppNavTab>()
        for (tab in cleanOrder) {
            if (tab in barTabSet && cleanBar.size < MAX_BAR_TABS) {
                cleanBar.add(tab)
            }
        }
        if (cleanBar.size < MIN_BAR_TABS) {
            for (tab in AppNavTab.entries.filter { it.defaultInBar }) {
                if (cleanBar.size >= MIN_BAR_TABS) break
                cleanBar.add(tab)
            }
            for (tab in cleanOrder) {
                if (cleanBar.size >= MIN_BAR_TABS) break
                cleanBar.add(tab)
            }
        }

        return copy(
            tabOrder = cleanOrder,
            barTabSet = cleanBar,
            resumenSections = resumenSections.normalized(ResumenSection.entries),
            saldosSections = saldosSections.normalized(SaldosSection.entries),
            presupuestoSections = presupuestoSections.normalized(PresupuestoSection.entries),
            balancePersonalSections =
                balancePersonalSections.normalized(BalancePersonalSection.entries)
        )
    }

    fun canToggleTabInBar(tab: AppNavTab): Boolean {
        val inBar = tab in barTabSet
        return if (inBar) {
            barTabSet.size > MIN_BAR_TABS
        } else {
            barTabSet.size < MAX_BAR_TABS
        }
    }

    fun toggleTabInBar(tab: AppNavTab): AppLayoutConfig {
        if (!canToggleTabInBar(tab)) return this
        val nextSet = if (tab in barTabSet) barTabSet - tab else barTabSet + tab
        return copy(barTabSet = nextSet).normalized()
    }

    fun moveTabWithinGroup(tab: AppNavTab, delta: Int): AppLayoutConfig {
        val inBar = tab in barTabSet
        val groupIndices = tabOrder.indices.filter { (tabOrder[it] in barTabSet) == inBar }
        val groupPos = groupIndices.indexOfFirst { tabOrder[it] == tab }
        if (groupPos < 0) return this
        val targetGroupPos = (groupPos + delta).coerceIn(0, groupIndices.lastIndex)
        if (targetGroupPos == groupPos) return this

        val fromIdx = groupIndices[groupPos]
        val toIdx = groupIndices[targetGroupPos]
        val mutable = tabOrder.toMutableList()
        val temp = mutable[fromIdx]
        mutable[fromIdx] = mutable[toIdx]
        mutable[toIdx] = temp
        return copy(tabOrder = mutable).normalized()
    }

    companion object {
        const val MIN_BAR_TABS = 2
        const val MAX_BAR_TABS = 5
        val Default = AppLayoutConfig().normalized()
    }
}
