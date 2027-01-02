package cl.cuadracasa.app

import cl.cuadracasa.app.data.receipt.MAX_STRUCTURED_INPUT_TOKENS
import cl.cuadracasa.app.data.receipt.StructuredDetailedReceipt
import cl.cuadracasa.app.data.receipt.StructuredReceiptItem
import cl.cuadracasa.app.data.receipt.StructuredSimpleReceipt
import cl.cuadracasa.app.data.receipt.isStructuredTokenCountWithinLimit
import cl.cuadracasa.app.data.receipt.toParsedReceipt
import cl.cuadracasa.app.data.receipt.toParsedReceiptDetailed
import cl.cuadracasa.app.domain.logic.ReceiptEngine
import cl.cuadracasa.app.domain.model.Moneda
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptStructuredOutputTest {

    @Test
    fun `StructuredSimpleReceipt mapea CLP, USD, fecha ISO y categoria disponible`() {
        val categories = listOf("Supermercado", "Restaurantes", "Otros")

        val clp = StructuredSimpleReceipt(
            comercio = "  Jumbo\nBilbao  ",
            monto = 24_990.4,
            moneda = "clp",
            fecha = "2026-12-18",
            categoria = "supermercado"
        ).toParsedReceipt(categories)

        assertNotNull(clp)
        assertEquals(24_990.0, clp!!.montoOriginal, 0.001)
        assertEquals(Moneda.CLP, clp.moneda)
        assertEquals("Jumbo Bilbao", clp.descripcion)
        assertEquals("2026-12-18", clp.fechaIso)
        assertEquals("Supermercado", clp.suggestedCategory)
        assertEquals(ReceiptEngine.GEMINI_NANO, clp.engine)

        val usd = StructuredSimpleReceipt(
            comercio = "Amazon",
            monto = 19.95,
            moneda = "USD",
            fecha = "18/12/2026",
            categoria = "Inexistente"
        ).toParsedReceipt(categories)

        assertNotNull(usd)
        assertEquals(19.95, usd!!.montoOriginal, 0.001)
        assertEquals(Moneda.USD, usd.moneda)
        assertNull(usd.fechaIso)
        assertNull(usd.suggestedCategory)
    }

    @Test
    fun `StructuredSimpleReceipt rechaza montos nulos, cero o no finitos`() {
        val cats = listOf("Supermercado")
        assertNull(StructuredSimpleReceipt(monto = null).toParsedReceipt(cats))
        assertNull(StructuredSimpleReceipt(monto = 0.0).toParsedReceipt(cats))
        assertNull(StructuredSimpleReceipt(monto = -500.0).toParsedReceipt(cats))
        assertNull(StructuredSimpleReceipt(monto = Double.NaN).toParsedReceipt(cats))
    }

    @Test
    fun `StructuredDetailedReceipt filtra items invalidos, acota cantidades y preserva totales`() {
        val detailed = StructuredDetailedReceipt(
            comercio = "Pizzería Italia",
            fecha = "2026-12-20",
            items = listOf(
                StructuredReceiptItem(
                    nombre = "Pizza Margarita",
                    cantidad = 2,
                    precioTotal = 18_000L,
                    descuento = 1_000L
                ),
                StructuredReceiptItem(
                    nombre = "   ",
                    cantidad = 1,
                    precioTotal = 5_000L
                ),
                StructuredReceiptItem(
                    nombre = "Bebida",
                    cantidad = 150,
                    precioTotal = 3_000L,
                    descuento = -200L
                ),
                StructuredReceiptItem(
                    nombre = "Gratis",
                    cantidad = 1,
                    precioTotal = 0L
                )
            ),
            subtotal = 21_000L,
            propina = 2_100L,
            descuento = 0L,
            total = 23_100L
        ).toParsedReceiptDetailed()

        assertNotNull(detailed)
        assertEquals("Pizzería Italia", detailed!!.comercio)
        assertEquals("2026-12-20", detailed.fechaIso)
        assertEquals(2, detailed.items.size)
        assertEquals(2, detailed.items[0].cantidad)
        assertEquals(1_000L, detailed.items[0].descuentoAplicadoClp)
        assertEquals(99, detailed.items[1].cantidad)
        assertEquals(0L, detailed.items[1].descuentoAplicadoClp)
        assertEquals(21_000L, detailed.subtotalClp)
        assertEquals(2_100L, detailed.propinaClp)
        assertNull(detailed.descuentoClp)
        assertEquals(23_100L, detailed.totalClp)
        assertEquals(ReceiptEngine.GEMINI_NANO, detailed.engine)

        assertNull(
            StructuredDetailedReceipt(
                items = emptyList(),
                total = null
            ).toParsedReceiptDetailed()
        )
    }

    @Test
    fun `isStructuredTokenCountWithinLimit valida presupuesto de tokens`() {
        assertTrue(isStructuredTokenCountWithinLimit(null))
        assertTrue(isStructuredTokenCountWithinLimit(1))
        assertTrue(isStructuredTokenCountWithinLimit(MAX_STRUCTURED_INPUT_TOKENS))
        assertFalse(isStructuredTokenCountWithinLimit(0))
        assertFalse(isStructuredTokenCountWithinLimit(-5))
        assertFalse(isStructuredTokenCountWithinLimit(MAX_STRUCTURED_INPUT_TOKENS + 1))
    }
}
