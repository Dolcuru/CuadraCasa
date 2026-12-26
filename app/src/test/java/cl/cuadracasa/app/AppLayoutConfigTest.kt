package cl.cuadracasa.app

import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.domain.model.AppLayoutConfig
import cl.cuadracasa.app.domain.model.AppNavTab
import cl.cuadracasa.app.domain.model.BalancePersonalSection
import cl.cuadracasa.app.domain.model.PresupuestoSection
import cl.cuadracasa.app.domain.model.ResumenSection
import cl.cuadracasa.app.domain.model.SaldosSection
import cl.cuadracasa.app.domain.model.SectionLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLayoutConfigTest {

    @Test
    fun defaultConfigHasExpectedTabsAndNoDuplicates() {
        val config = AppLayoutConfig.Default

        assertEquals(AppNavTab.RESUMEN, config.startTab)
        assertEquals(
            listOf(
                AppNavTab.RESUMEN,
                AppNavTab.REGISTRAR,
                AppNavTab.PRESUPUESTO,
                AppNavTab.SALDOS
            ),
            config.barTabs
        )
        assertEquals(
            listOf(
                AppNavTab.BALANCE_PERSONAL,
                AppNavTab.CATEGORIAS,
                AppNavTab.DATOS,
                AppNavTab.IMPORTAR,
                AppNavTab.DIVIDIR_CUENTA,
                AppNavTab.CONFIGURACION
            ),
            config.drawerTabs
        )
        assertEquals(AppNavTab.entries.toSet(), (config.barTabs + config.drawerTabs).toSet())
        assertEquals(AppNavTab.entries.size, config.barTabs.size + config.drawerTabs.size)
    }

    @Test
    fun toggleTabInBarMovesTabToDrawerAndEnforcesMinAndMaxBounds() {
        var config = AppLayoutConfig.Default

        // Quitar Presupuesto y Saldos deja 2 en barra (mínimo permitido)
        config = config.toggleTabInBar(AppNavTab.PRESUPUESTO)
        assertFalse(AppNavTab.PRESUPUESTO in config.barTabs)
        assertTrue(AppNavTab.PRESUPUESTO in config.drawerTabs)

        config = config.toggleTabInBar(AppNavTab.SALDOS)
        assertEquals(AppLayoutConfig.MIN_BAR_TABS, config.barTabs.size)
        assertFalse(config.canToggleTabInBar(AppNavTab.RESUMEN))

        // Intentar quitar una 3ra es ignorado
        val unchanged = config.toggleTabInBar(AppNavTab.RESUMEN)
        assertEquals(config.barTabs, unchanged.barTabs)

        // Agregar hasta llegar al máximo de 5
        config = config
            .toggleTabInBar(AppNavTab.BALANCE_PERSONAL)
            .toggleTabInBar(AppNavTab.DATOS)
            .toggleTabInBar(AppNavTab.CONFIGURACION)
        assertEquals(AppLayoutConfig.MAX_BAR_TABS, config.barTabs.size)
        assertFalse(config.canToggleTabInBar(AppNavTab.CATEGORIAS))

        // Intentar agregar una 6ta es ignorado
        val stillMax = config.toggleTabInBar(AppNavTab.CATEGORIAS)
        assertEquals(AppLayoutConfig.MAX_BAR_TABS, stillMax.barTabs.size)
        assertTrue(AppNavTab.CATEGORIAS in stillMax.drawerTabs)
    }

    @Test
    fun moveTabWithinGroupReordersOnlyTargetGroupAndClampsAtBounds() {
        val default = AppLayoutConfig.Default

        // Subir Registrar al primer lugar de la barra
        val movedBar = default.moveTabWithinGroup(AppNavTab.REGISTRAR, -1)
        assertEquals(
            listOf(
                AppNavTab.REGISTRAR,
                AppNavTab.RESUMEN,
                AppNavTab.PRESUPUESTO,
                AppNavTab.SALDOS
            ),
            movedBar.barTabs
        )
        assertEquals(default.drawerTabs, movedBar.drawerTabs)

        // Subir el primero de la barra no cambia nada
        assertEquals(movedBar, movedBar.moveTabWithinGroup(AppNavTab.REGISTRAR, -1))

        // Subir Ajustes una posición dentro del menú lateral
        val movedDrawer = default.moveTabWithinGroup(AppNavTab.CONFIGURACION, -1)
        assertEquals(
            listOf(
                AppNavTab.BALANCE_PERSONAL,
                AppNavTab.CATEGORIAS,
                AppNavTab.DATOS,
                AppNavTab.IMPORTAR,
                AppNavTab.CONFIGURACION,
                AppNavTab.DIVIDIR_CUENTA
            ),
            movedDrawer.drawerTabs
        )
        assertEquals(default.barTabs, movedDrawer.barTabs)
    }

    @Test
    fun sectionLayoutEnforcesAtLeastOneVisibleAndReordersCleanly() {
        var layout = SectionLayout(PresupuestoSection.entries)

        layout = layout.move(PresupuestoSection.CATEGORIAS, -1)
        assertEquals(
            listOf(PresupuestoSection.CATEGORIAS, PresupuestoSection.RESUMEN_MES),
            layout.order
        )

        // Ocultar RESUMEN_MES deja solo CATEGORIAS visible
        layout = layout.toggleVisibility(PresupuestoSection.RESUMEN_MES)
        assertEquals(listOf(PresupuestoSection.CATEGORIAS), layout.visibleSections)

        // Intentar ocultar la última sección visible es ignorado
        val protected = layout.toggleVisibility(PresupuestoSection.CATEGORIAS)
        assertEquals(listOf(PresupuestoSection.CATEGORIAS), protected.visibleSections)

        // Normalizar cuando todas vienen ocultas rehabilita la primera
        val allHidden = SectionLayout(
            order = listOf(ResumenSection.APORTES, ResumenSection.KPI_MES),
            hidden = ResumenSection.entries.toSet()
        ).normalized(ResumenSection.entries)
        assertEquals(ResumenSection.entries.size, allHidden.order.size)
        assertEquals(listOf(ResumenSection.APORTES), allHidden.visibleSections)
    }

    @Test
    fun preferencesCodecRoundTripsCustomLayoutConfig() {
        val custom = AppLayoutConfig(
            startTab = AppNavTab.REGISTRAR,
            tabOrder = listOf(
                AppNavTab.REGISTRAR,
                AppNavTab.SALDOS,
                AppNavTab.BALANCE_PERSONAL,
                AppNavTab.RESUMEN,
                AppNavTab.PRESUPUESTO,
                AppNavTab.DATOS,
                AppNavTab.CATEGORIAS,
                AppNavTab.IMPORTAR,
                AppNavTab.CONFIGURACION
            ),
            barTabSet = setOf(
                AppNavTab.REGISTRAR,
                AppNavTab.SALDOS,
                AppNavTab.BALANCE_PERSONAL
            ),
            resumenSections = SectionLayout(
                order = listOf(
                    ResumenSection.PRESUPUESTO,
                    ResumenSection.KPI_MES,
                    ResumenSection.APORTES,
                    ResumenSection.HISTORIAL_12M
                ),
                hidden = setOf(ResumenSection.APORTES)
            ),
            saldosSections = SectionLayout(
                order = listOf(
                    SaldosSection.MOVIMIENTOS,
                    SaldosSection.TRANSFERENCIAS,
                    SaldosSection.SALDOS_INTEGRANTES
                ),
                hidden = setOf(SaldosSection.SALDOS_INTEGRANTES)
            ),
            presupuestoSections = SectionLayout(
                order = listOf(
                    PresupuestoSection.CATEGORIAS,
                    PresupuestoSection.RESUMEN_MES
                ),
                hidden = setOf(PresupuestoSection.RESUMEN_MES)
            ),
            balancePersonalSections = SectionLayout(
                order = listOf(
                    BalancePersonalSection.CATEGORIAS,
                    BalancePersonalSection.FLUJO_BANCO,
                    BalancePersonalSection.GASTO_REAL,
                    BalancePersonalSection.HISTORIAL
                ),
                hidden = setOf(BalancePersonalSection.HISTORIAL, BalancePersonalSection.GASTO_REAL)
            )
        ).normalized()

        val json = PreferencesRepository.serializeLayoutConfig(custom)
        val parsed = PreferencesRepository.parseLayoutConfig(json)

        assertEquals(custom, parsed)
    }

    @Test
    fun preferencesCodecRecoversFromMalformedOrDegenerateJson() {
        assertEquals(AppLayoutConfig.Default, PreferencesRepository.parseLayoutConfig(""))
        assertEquals(AppLayoutConfig.Default, PreferencesRepository.parseLayoutConfig("   "))
        assertEquals(AppLayoutConfig.Default, PreferencesRepository.parseLayoutConfig("{not json"))

        // JSON con 0 pestañas en barra y todas las secciones de resumen ocultas
        val degenerate = """
            {
              "startTab": "UNKNOWN_TAB",
              "tabOrder": ["DATOS", "DATOS"],
              "barTabs": [],
              "resumen": {
                "order": ["KPI_MES"],
                "hidden": ["KPI_MES", "HISTORIAL_12M", "PRESUPUESTO", "APORTES"]
              }
            }
        """.trimIndent()
        val recovered = PreferencesRepository.parseLayoutConfig(degenerate)
        assertEquals(AppNavTab.RESUMEN, recovered.startTab)
        assertEquals(AppNavTab.entries.size, recovered.tabOrder.size)
        assertTrue(
            recovered.barTabs.size in AppLayoutConfig.MIN_BAR_TABS..AppLayoutConfig.MAX_BAR_TABS
        )
        assertTrue(recovered.resumenSections.visibleSections.isNotEmpty())
    }
}
