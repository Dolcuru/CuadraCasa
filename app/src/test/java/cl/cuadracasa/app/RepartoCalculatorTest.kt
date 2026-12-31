package cl.cuadracasa.app

import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import org.junit.Assert.assertEquals
import org.junit.Test

class RepartoCalculatorTest {

    @Test
    fun `iguales con 3 integrantes redondea sumando exactamente 100`() {
        val miembros = listOf(
            Integrante("a@x.cl", "Ana"),
            Integrante("b@x.cl", "Beto"),
            Integrante("c@x.cl", "Cata")
        )
        val detalle = RepartoCalculator.calcularDetalleReparto(
            modo = ModoReparto.IGUALES,
            integrantes = miembros,
            pagadoPorEmail = "a@x.cl"
        )
        assertEquals(33.33, requireNotNull(detalle["a@x.cl"]), 0.0001)
        assertEquals(33.33, requireNotNull(detalle["b@x.cl"]), 0.0001)
        assertEquals(33.34, requireNotNull(detalle["c@x.cl"]), 0.0001)
        assertEquals(100.0, detalle.values.sum(), 0.0001)
    }

    @Test
    fun `cien por ciento comun tiene la misma matematica que iguales`() {
        val miembros = listOf(
            Integrante("a@x.cl", "Ana"),
            Integrante("b@x.cl", "Beto")
        )
        val detalle = RepartoCalculator.calcularDetalleReparto(
            modo = ModoReparto.CIEN_COMUN,
            integrantes = miembros,
            pagadoPorEmail = "a@x.cl"
        )
        assertEquals(50.0, requireNotNull(detalle["a@x.cl"]), 0.0001)
        assertEquals(50.0, requireNotNull(detalle["b@x.cl"]), 0.0001)
    }

    @Test
    fun `personal asigna 100 al pagador`() {
        val miembros = listOf(
            Integrante("a@x.cl", "Ana"),
            Integrante("b@x.cl", "Beto")
        )
        val detalle = RepartoCalculator.calcularDetalleReparto(
            modo = ModoReparto.PERSONAL,
            integrantes = miembros,
            pagadoPorEmail = "b@x.cl"
        )
        assertEquals(mapOf("b@x.cl" to 100.0), detalle)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `porcentaje que no suma 100 lanza excepcion`() {
        val miembros = listOf(
            Integrante("a@x.cl", "Ana"),
            Integrante("b@x.cl", "Beto")
        )
        RepartoCalculator.calcularDetalleReparto(
            modo = ModoReparto.PORCENTAJE,
            integrantes = miembros,
            pagadoPorEmail = "a@x.cl",
            porcentajesManuales = mapOf("a@x.cl" to 60.0, "b@x.cl" to 30.0)
        )
    }

    @Test
    fun `modos seleccionables y compatibilidad de parseo con etiquetas historicas`() {
        assertEquals(
            listOf("Individual", "Partes iguales", "Porcentaje"),
            ModoReparto.selectableModes.map { it.sheetValue }
        )
        assertEquals(ModoReparto.IGUALES, ModoReparto.fromSheetValue("Partes iguales"))
        assertEquals(ModoReparto.IGUALES, ModoReparto.fromSheetValue("Iguales"))
        assertEquals(ModoReparto.PORCENTAJE, ModoReparto.fromSheetValue("Porcentaje"))
        assertEquals(ModoReparto.PERSONAL, ModoReparto.fromSheetValue("Individual"))
        assertEquals(ModoReparto.PERSONAL, ModoReparto.fromSheetValue("Personal"))
        assertEquals(ModoReparto.CIEN_COMUN, ModoReparto.fromSheetValue("100% Común"))
        assertEquals(ModoReparto.INGRESO, ModoReparto.fromSheetValue("Ingreso"))
        assertEquals(ModoReparto.TRANSFERENCIA, ModoReparto.fromSheetValue("Transferencia"))
    }

    @Test
    fun `deduplica correos repetidos para que iguales siempre sume 100`() {
        val miembrosConDuplicado = listOf(
            Integrante("ana@x.cl", "Ana"),
            Integrante(" ANA@x.cl ", "Ana dup"),
            Integrante("beto@x.cl", "Beto")
        )
        val detalle = RepartoCalculator.calcularDetalleReparto(
            modo = ModoReparto.IGUALES,
            integrantes = miembrosConDuplicado,
            pagadoPorEmail = "ana@x.cl"
        )
        assertEquals(2, detalle.size)
        assertEquals(50.0, requireNotNull(detalle["ana@x.cl"]), 0.0001)
        assertEquals(50.0, requireNotNull(detalle["beto@x.cl"]), 0.0001)
        assertEquals(100.0, detalle.values.sum(), 0.0001)
    }

    @Test
    fun `fromJson descarta valores nulos, negativos o no finitos`() {
        val parsed = RepartoCalculator.fromJson(
            """{"ana@x.cl":60.0,"nulo@x.cl":null,"neg@x.cl":-10.0,"inf@x.cl":1e309,"ok@x.cl":40.0}"""
        )
        assertEquals(mapOf("ana@x.cl" to 60.0, "ok@x.cl" to 40.0), parsed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `porcentaje manual rechaza valores extremos mayores a 100 sin desbordar Int`() {
        RepartoCalculator.calcularDetalleReparto(
            modo = ModoReparto.PORCENTAJE,
            integrantes = listOf(Integrante("ana@x.cl", "Ana"), Integrante("beto@x.cl", "Beto")),
            pagadoPorEmail = "ana@x.cl",
            porcentajesManuales = mapOf("ana@x.cl" to 1e9, "beto@x.cl" to 1e9)
        )
    }
}
