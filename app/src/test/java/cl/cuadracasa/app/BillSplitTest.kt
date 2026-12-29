package cl.cuadracasa.app

import cl.cuadracasa.app.data.local.BillSplitRepository
import cl.cuadracasa.app.domain.logic.BillSplitCalculator
import cl.cuadracasa.app.domain.logic.BillSplitShareFormatter
import cl.cuadracasa.app.domain.logic.ReceiptEngine
import cl.cuadracasa.app.domain.logic.ReceiptItemsParser
import cl.cuadracasa.app.domain.logic.RepartoCalculator
import cl.cuadracasa.app.domain.model.BillSplitDraft
import cl.cuadracasa.app.domain.model.BillSplitItem
import cl.cuadracasa.app.domain.model.BillSplitMode
import cl.cuadracasa.app.domain.model.BillSplitParticipant
import cl.cuadracasa.app.domain.model.BillSplitPrefillScope
import cl.cuadracasa.app.domain.model.ExtraDistributionMode
import cl.cuadracasa.app.domain.model.Integrante
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.ParsedReceiptDetailed
import cl.cuadracasa.app.domain.model.ParsedReceiptItem
import cl.cuadracasa.app.ui.split.DividirCuentaStep
import cl.cuadracasa.app.ui.split.DividirCuentaUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BillSplitTest {

    @Test
    fun equalModeDistributesRemainderRandomlyReproduciblyAndMatchesTotal() {
        val p1 = BillSplitParticipant(id = "p1", nombre = "Ana")
        val p2 = BillSplitParticipant(id = "p2", nombre = "Beto")
        val p3 = BillSplitParticipant(id = "p3", nombre = "Carla")
        val draft = BillSplitDraft(
            id = "fixed-draft-id",
            titulo = "Pizza",
            mode = BillSplitMode.IGUALES,
            manualTotalClp = 10_000L,
            participants = listOf(p1, p2, p3),
            payerId = p1.id,
            tipPercent = 0
        )

        val calc = BillSplitCalculator.calculate(draft)
        val recalc = BillSplitCalculator.calculate(draft)
        assertEquals(calc, recalc)
        assertEquals(10_000L, calc.finalTotalClp)
        assertEquals(10_000L, calc.shares.sumOf { it.totalClp })
        assertEquals(
            listOf(3334L, 3333L, 3333L),
            calc.shares.map { it.totalClp }.sortedDescending()
        )
        assertEquals(2, calc.transfers.size)
        val payerShare = calc.shares.first { it.participant.id == p1.id }.totalClp
        assertEquals(10_000L - payerShare, calc.pendingReceiveClp)
        assertEquals(0L, calc.paidReceiveClp)

        // En distintas cuentas divididas el peso sobrante se reparte aleatoriamente entre todos.
        val luckyRecipients = (1..60).map { idx ->
            val d = draft.copy(id = "draft-$idx")
            BillSplitCalculator.calculate(d).shares.first { it.totalClp == 3334L }.participant.id
        }.toSet()
        assertEquals(setOf("p1", "p2", "p3"), luckyRecipients)
    }

    @Test
    fun byItemModeHandlesIndividualSharedProportionalTipAndDiscount() {
        val p1 = BillSplitParticipant(id = "p1", nombre = "Ana", isPagado = false)
        val p2 = BillSplitParticipant(id = "p2", nombre = "Beto", isPagado = true)
        val items = listOf(
            BillSplitItem(
                id = "i1",
                nombre = "Lomo a lo pobre",
                precioTotalClp = 12_000L,
                asignadosIds = setOf(p1.id)
            ),
            BillSplitItem(
                id = "i2",
                nombre = "Ensalada",
                precioTotalClp = 6_000L,
                asignadosIds = setOf(p2.id)
            ),
            BillSplitItem(
                id = "i3",
                nombre = "Papas bravas",
                precioTotalClp = 6_000L,
                asignadosIds = setOf(p1.id, p2.id)
            )
        )
        val draft = BillSplitDraft(
            titulo = "Restaurante",
            mode = BillSplitMode.POR_ITEM,
            items = items,
            participants = listOf(p1, p2),
            payerId = p1.id,
            tipPercent = 10,
            adjustmentClp = -2_400L,
            extraDistributionMode = ExtraDistributionMode.PROPORCIONAL
        )

        val calc = BillSplitCalculator.calculate(draft)
        // Subtotal 24.000 + propina 10% (2.400) - descuento 2.400 = 24.000
        assertEquals(24_000L, calc.itemsSubtotalClp)
        assertEquals(2_400L, calc.tipClp)
        assertEquals(-2_400L, calc.adjustmentClp)
        assertEquals(24_000L, calc.finalTotalClp)
        assertEquals(0, calc.unassignedItemsCount)

        // Ana consumió 12.000 + 3.000 = 15.000; Beto consumió 6.000 + 3.000 = 9.000
        val ana = calc.shares.first { it.participant.id == p1.id }
        val beto = calc.shares.first { it.participant.id == p2.id }
        assertEquals(15_000L, ana.baseClp)
        assertEquals(1_500L, ana.tipClp)
        assertEquals(-1_500L, ana.adjustmentClp)
        assertEquals(15_000L, ana.totalClp)

        assertEquals(9_000L, beto.baseClp)
        assertEquals(900L, beto.tipClp)
        assertEquals(-900L, beto.adjustmentClp)
        assertEquals(9_000L, beto.totalClp)

        assertEquals(0L, calc.pendingReceiveClp)
        assertEquals(9_000L, calc.paidReceiveClp)
        assertTrue(calc.allTransfersPaid)
    }

    @Test
    fun discountNeverProducesNegativeParticipantShare() {
        val p1 = BillSplitParticipant(id = "p1", nombre = "Ana")
        val p2 = BillSplitParticipant(id = "p2", nombre = "Beto")
        val draft = BillSplitDraft(
            mode = BillSplitMode.POR_ITEM,
            items = listOf(
                BillSplitItem(
                    id = "i1",
                    nombre = "Plato",
                    precioTotalClp = 10_000L,
                    asignadosIds = setOf(p1.id)
                )
            ),
            participants = listOf(p1, p2),
            payerId = p1.id,
            tipPercent = 0,
            adjustmentClp = -4_000L,
            extraDistributionMode = ExtraDistributionMode.IGUALES
        )

        val calc = BillSplitCalculator.calculate(draft)
        val ana = calc.shares.first { it.participant.id == p1.id }
        val beto = calc.shares.first { it.participant.id == p2.id }
        assertEquals(6_000L, ana.totalClp)
        assertEquals(0L, beto.totalClp)
        assertEquals(6_000L, calc.finalTotalClp)
    }

    @Test
    fun splitItemIntoUnitsPreservesExactSum() {
        val item = BillSplitItem(
            id = "beer",
            nombre = "Cerveza",
            cantidad = 3,
            precioTotalClp = 10_000L
        )
        val units = BillSplitCalculator.splitItemIntoUnits(item)
        assertEquals(3, units.size)
        assertTrue(units.all { it.cantidad == 1 })
        assertEquals(10_000L, units.sumOf { it.precioTotalClp })
        assertEquals(listOf(3334L, 3333L, 3333L), units.map { it.precioTotalClp })
    }

    @Test
    fun buildRegistrarPrefillProducesValidPercentagesForHousehold() {
        val integrantes = listOf(
            Integrante(email = "ana@hogar.cl", nombre = "Ana"),
            Integrante(email = "beto@hogar.cl", nombre = "Beto"),
            Integrante(email = "carla@hogar.cl", nombre = "Carla")
        )
        val pAna = BillSplitParticipant(id = "p1", nombre = "Ana", householdEmail = "ana@hogar.cl")
        val pBeto = BillSplitParticipant(
            id = "p2",
            nombre = "Beto",
            householdEmail = "beto@hogar.cl"
        )
        val pAmigo = BillSplitParticipant(id = "p3", nombre = "Amigo")

        val draft = BillSplitDraft(
            titulo = "Cena amigos",
            fechaIso = "2026-12-26",
            mode = BillSplitMode.POR_ITEM,
            items = listOf(
                BillSplitItem(
                    nombre = "Plato Ana",
                    precioTotalClp = 15_000L,
                    asignadosIds = setOf(pAna.id)
                ),
                BillSplitItem(
                    nombre = "Plato Beto",
                    precioTotalClp = 9_000L,
                    asignadosIds = setOf(pBeto.id)
                ),
                BillSplitItem(
                    nombre = "Plato Amigo",
                    precioTotalClp = 10_000L,
                    asignadosIds = setOf(pAmigo.id)
                )
            ),
            participants = listOf(pAna, pBeto, pAmigo),
            payerId = pAna.id,
            tipPercent = 0
        )
        val calc = BillSplitCalculator.calculate(draft)

        val myPrefill = BillSplitCalculator.buildRegistrarPrefill(
            draft = draft,
            calculation = calc,
            householdMembers = integrantes,
            currentUserEmail = "ana@hogar.cl",
            scope = BillSplitPrefillScope.MY_SHARE
        )
        assertNotNull(myPrefill)
        assertEquals(15_000L, myPrefill?.montoClp)
        assertEquals(ModoReparto.PERSONAL, myPrefill?.modoReparto)

        val householdPrefill = BillSplitCalculator.buildRegistrarPrefill(
            draft = draft,
            calculation = calc,
            householdMembers = integrantes,
            currentUserEmail = "ana@hogar.cl",
            scope = BillSplitPrefillScope.HOUSEHOLD_SHARE
        )
        assertNotNull(householdPrefill)
        assertEquals(24_000L, householdPrefill?.montoClp)
        assertEquals(ModoReparto.PORCENTAJE, householdPrefill?.modoReparto)

        // Valida que el mapa de porcentajes pasa exactamente RepartoCalculator sin excepción
        val detalle = RepartoCalculator.calcularDetalleReparto(
            modo = ModoReparto.PORCENTAJE,
            integrantes = integrantes,
            pagadoPorEmail = householdPrefill!!.pagadoPorEmail,
            porcentajesManuales = householdPrefill.porcentajesPorEmail
        )
        assertEquals(62.5, detalle["ana@hogar.cl"] ?: -1.0, 0.01)
        assertEquals(37.5, detalle["beto@hogar.cl"] ?: -1.0, 0.01)
        assertEquals(0.0, detalle["carla@hogar.cl"] ?: -1.0, 0.01)
    }

    @Test
    fun receiptItemsParserExtractsChileanRestaurantOcrAndGeminiJson() {
        val ocrSample = """
            RESTAURANT EL BUEN SABOR SPA
            RUT: 76.123.456-7
            BOLETA ELECTRONICA FOLIO 12345
            Fecha: 26/12/2026 21:15
            2 x Pisco Sour $11.980
            1 Lomo a lo Pobre $14.900
            Papas Bravas $6.500
            SUBTOTAL $33.380
            PROPINA SUGERIDA 10% $3.338
            TOTAL A PAGAR $36.718
            IVA $5.329
            GRACIAS POR SU COMPRA
        """.trimIndent()

        val ocrParsed = ReceiptItemsParser.parseOcrItemsText(ocrSample)
        assertNotNull(ocrParsed)
        assertEquals(ReceiptEngine.LOCAL_OCR, ocrParsed?.engine)
        assertEquals("2026-12-26", ocrParsed?.fechaIso)
        assertEquals(3, ocrParsed?.items?.size)
        assertEquals(2, ocrParsed?.items?.get(0)?.cantidad)
        assertEquals(11_980L, ocrParsed?.items?.get(0)?.precioTotalClp)
        assertEquals(14_900L, ocrParsed?.items?.get(1)?.precioTotalClp)
        assertEquals(6_500L, ocrParsed?.items?.get(2)?.precioTotalClp)
        assertEquals(3_338L, ocrParsed?.propinaClp)
        assertEquals(36_718L, ocrParsed?.totalClp)

        val geminiJson = """
            ```json
            {
              "comercio": "Pizzería Central",
              "fecha": "2026-12-26",
              "items": [
                {"nombre": "Pizza Margarita", "cantidad": 1, "precio": 12990},
                {"nombre": "Bebida Lata", "cantidad": 2, "precio": 3800}
              ],
              "subtotal": 16790,
              "propina": 1679,
              "descuento": 1000,
              "total": 17469
            }
            ```
        """.trimIndent()

        val geminiParsed = ReceiptItemsParser.parseGeminiItemsJson(geminiJson)
        assertNotNull(geminiParsed)
        assertEquals(ReceiptEngine.GEMINI_NANO, geminiParsed?.engine)
        assertEquals("Pizzería Central", geminiParsed?.comercio)
        assertEquals(2, geminiParsed?.items?.size)
        assertEquals(1_679L, geminiParsed?.propinaClp)
        assertEquals(1_000L, geminiParsed?.descuentoClp)
        assertEquals(17_469L, geminiParsed?.totalClp)
    }

    @Test
    fun shareFormatterIncludesBreakdownPaidBadgeAndTransferInfo() {
        val p1 = BillSplitParticipant(id = "p1", nombre = "Ana")
        val p2 = BillSplitParticipant(id = "p2", nombre = "Beto", isPagado = true)
        val draft = BillSplitDraft(
            titulo = "Asado",
            fechaIso = "2026-12-26",
            mode = BillSplitMode.POR_ITEM,
            items = listOf(
                BillSplitItem(
                    nombre = "Carne",
                    precioTotalClp = 20_000L,
                    asignadosIds = setOf(p1.id, p2.id)
                )
            ),
            participants = listOf(p1, p2),
            payerId = p1.id,
            tipPercent = 0
        )
        val calc = BillSplitCalculator.calculate(draft)
        val msg = BillSplitShareFormatter.formatForSharing(
            draft = draft,
            calculation = calc,
            includeItemBreakdown = true,
            transferInfo = "Banco Estado · CuentaRUT 12345678"
        )
        assertTrue(msg.contains("*Asado*"))
        assertTrue(msg.contains("Pagó: Ana"))
        assertTrue(msg.contains("Beto: $10.000 (Pagado ✓)"))
        assertTrue(msg.contains("- Carne · $10.000 (1/2)"))
        assertTrue(msg.contains("CuentaRUT 12345678"))
    }

    @Test
    fun supermarketOcrStripsBarcodesAppliesPerItemDiscountsAndDetectsBanner() {
        val sample = """
            ImpPt
            ABARROTES ECONOMICOS S.A.
            RUT: 76.000.000-0
            Bol. Electronica: 000012345 Caja: 0001
            Fecha: 26/12/2026 Hora: 18:20:00
            2106330000005 V HUACHALOMO $ 10.000
            x 1.200 KG
            2X2.500 CT PAN HAMBURGUESA$ 5.000
            4X700 MOUSSE MANJAR $ 2.800
            RF Lleve N x $ -600
            2X3.500 HELADO SABOR VAINI$ 7.000
            RF Precio Antes Ahora -1.200
            7802351 002572 PEPINILLO $ 1.200
            ág 7805000322007 QUIX 1.2LT $ 3.000
            SUBTOTAL 27.200
            TOTAL IVA(19.0%)$ 4.343
            TOTAL $ 27.200
            ######## SUPER BODEGA ACUENTA ########
        """.trimIndent()

        val parsed = ReceiptItemsParser.parseOcrItemsText(sample)
        assertNotNull(parsed)
        assertEquals("Super Bodega Acuenta", parsed?.comercio)
        assertEquals(6, parsed?.items?.size)
        assertEquals(null, parsed?.descuentoClp)
        assertEquals(27_200L, parsed?.totalClp)
        assertEquals(27_200L, parsed?.items?.sumOf { it.precioTotalClp })

        assertEquals("Huachalomo (1,20 kg)", parsed?.items?.get(0)?.nombre)
        assertEquals("Ct pan hamburguesa", parsed?.items?.get(1)?.nombre)
        assertEquals(2, parsed?.items?.get(1)?.cantidad)

        val mousse = parsed?.items?.get(2)
        assertEquals("Mousse manjar", mousse?.nombre)
        assertEquals(2_200L, mousse?.precioTotalClp)
        assertEquals(600L, mousse?.descuentoAplicadoClp)

        val helado = parsed?.items?.get(3)
        assertEquals("Helado sabor vaini", helado?.nombre)
        assertEquals(5_800L, helado?.precioTotalClp)
        assertEquals(1_200L, helado?.descuentoAplicadoClp)

        assertEquals("Pepinillo", parsed?.items?.get(4)?.nombre)
        assertEquals("Quix 1.2lt", parsed?.items?.get(5)?.nombre)
        assertTrue(ReceiptItemsParser.isReconciledWithTotal(parsed!!))
    }

    @Test
    fun cencosudJumboOcrHandlesWeightMultipliersOffersAndSummaryDiscountWithoutDoubling() {
        val sample = """
            JUMBO.CL
            NUMERO OP: 100000001
            RUT 81.000.000-0
            BOLETA ELECTRONICA N°10000001
            SII VALPARAISO
            CENCOSUD RETAIL S.A.
            CALLE EJEMPLO 2901, LOC 4039
            1,188 KG X $2.090
            2401582024831 TOMATE LARGA VIDA 2.483
            2 X $3. 290
            7801620001643 BEBIDA SODA 3L 6.580
            TMP OFERTA 2X4590 --1.990
            0,190 KG X $5.990
            2482894010439 AJI VERDE GRANEL 1.138
            7803946001192 PEREJIL PAQUETE 1 790
            0,914 KG X $1.990
            2404029018196 CEBOLLAS GRANEL 1.819
            2 X $15.890
            7804671160086 COCTEL 1LT 24 S 31.780
            TMP OFERTA 2X23990 -7.790
            1,920 KG X $2.390
            2493950045890 MARRAQUETA GDE KG 4.589
            2 X $9.490
            7801610993200 BEBIDA TRIPACK 3L 18.980
            TMP OFERTA 6740 - C-5.500
            2 X $7.990
            8421328900216 LONGANIZA BRATWUR 15.980
            7803946000942 CILANTRO BANDEJA 1.790
            SUB TOTAL $ 85.929
            DESCUENTOS $ 15.280
            TOTAL $ 70.649
            NETO $ 59.367
            TOTAL IVA 19,00% $ 11.282
            T. CREDITO $ 70.649
            VUELTO 0
            SALDO DE PUNTOS al 21-12-2026: 40000
            Puntos Cencosud : 471
            Extra Jumbo Prime : 470
            FECHA HORA LOCAL CA TRX ID
            23/12/26 10:28 1408 300 0464 750
        """.trimIndent()

        val parsed = ReceiptItemsParser.parseOcrItemsText(sample)
        assertNotNull(parsed)
        parsed!!
        assertEquals("Jumbo", parsed.comercio)
        assertEquals("2026-12-23", parsed.fechaIso)
        assertEquals(10, parsed.items.size)
        assertEquals(70_649L, parsed.totalClp)
        // El resumen DESCUENTOS $ 15.280 ya fue descontado por ítem -> no se duplica como global
        assertEquals(null, parsed.descuentoClp)
        assertEquals(70_649L, parsed.items.sumOf { it.precioTotalClp })
        assertTrue(ReceiptItemsParser.isReconciledWithTotal(parsed))

        // Productos pesados conservan peso en el nombre
        assertEquals("Tomate larga vida (1,19 kg)", parsed.items[0].nombre)
        assertEquals(2_483L, parsed.items[0].precioTotalClp)
        assertEquals("Aji verde granel (0,19 kg)", parsed.items[2].nombre)
        assertEquals("Cebollas granel (0,91 kg)", parsed.items[4].nombre)
        assertEquals("Marraqueta gde kg (1,92 kg)", parsed.items[6].nombre)

        // Productos con multiplicador previo + oferta por ítem (--, -, C-)
        assertEquals("Bebida soda 3l", parsed.items[1].nombre)
        assertEquals(2, parsed.items[1].cantidad)
        assertEquals(4_590L, parsed.items[1].precioTotalClp)
        assertEquals(1_990L, parsed.items[1].descuentoAplicadoClp)

        assertEquals(2, parsed.items[5].cantidad)
        assertEquals(23_990L, parsed.items[5].precioTotalClp)
        assertEquals(7_790L, parsed.items[5].descuentoAplicadoClp)

        assertEquals(2, parsed.items[7].cantidad)
        assertEquals(13_480L, parsed.items[7].precioTotalClp)
        assertEquals(5_500L, parsed.items[7].descuentoAplicadoClp)

        assertEquals(2, parsed.items[8].cantidad)
        assertEquals(15_980L, parsed.items[8].precioTotalClp)
    }

    @Test
    fun chooseBestResultPrefersEngineWhoseItemsReconcileWithTotal() {
        val exactOcr = ParsedReceiptDetailed(
            comercio = "Jumbo",
            fechaIso = "2026-12-23",
            items = listOf(
                ParsedReceiptItem(nombre = "Tomate (1,00 kg)", precioTotalClp = 2_000L),
                ParsedReceiptItem(nombre = "Bebida", cantidad = 2, precioTotalClp = 4_500L)
            ),
            subtotalClp = 6_500L,
            propinaClp = null,
            descuentoClp = null,
            totalClp = 6_500L,
            engine = ReceiptEngine.LOCAL_OCR
        )
        val driftedGemini = exactOcr.copy(
            items = listOf(
                ParsedReceiptItem(nombre = "Tomate", precioTotalClp = 2_000L),
                ParsedReceiptItem(nombre = "Bebida", cantidad = 2, precioTotalClp = 6_500L)
            ),
            engine = ReceiptEngine.GEMINI_NANO
        )

        val chosen = ReceiptItemsParser.chooseBestResult(
            primary = driftedGemini,
            secondary = exactOcr
        )
        assertEquals(ReceiptEngine.LOCAL_OCR, chosen?.engine)
    }

    @Test
    fun repartoBlocksAdvanceToCobroUntilEveryItemIsAssigned() {
        val p1 = BillSplitParticipant(id = "p1", nombre = "Ana")
        val p2 = BillSplitParticipant(id = "p2", nombre = "Beto")
        val unassignedDraft = BillSplitDraft(
            mode = BillSplitMode.POR_ITEM,
            items = listOf(
                BillSplitItem(
                    id = "i1",
                    nombre = "Pan",
                    precioTotalClp = 2_000L,
                    asignadosIds = setOf(p1.id)
                ),
                BillSplitItem(
                    id = "i2",
                    nombre = "Queso",
                    precioTotalClp = 4_000L,
                    asignadosIds = emptySet()
                )
            ),
            participants = listOf(p1, p2),
            payerId = p1.id
        )
        val blockedState = DividirCuentaUiState(
            currentStep = DividirCuentaStep.REPARTO,
            draft = unassignedDraft,
            calculation = BillSplitCalculator.calculate(unassignedDraft)
        )
        assertFalse(blockedState.canAdvanceFromReparto)

        val assignedDraft = unassignedDraft.copy(
            items = unassignedDraft.items.map { it.copy(asignadosIds = setOf(p1.id, p2.id)) }
        )
        val readyState = blockedState.copy(
            draft = assignedDraft,
            calculation = BillSplitCalculator.calculate(assignedDraft)
        )
        assertTrue(readyState.canAdvanceFromReparto)
    }

    @Test
    fun shareFormatterGroupsRepeatedItemsIntoCleanVerticalLines() {
        val p1 = BillSplitParticipant(id = "p1", nombre = "Ana")
        val p2 = BillSplitParticipant(id = "p2", nombre = "Beto")
        val draft = BillSplitDraft(
            titulo = "Supermercado",
            fechaIso = "2026-12-26",
            mode = BillSplitMode.POR_ITEM,
            items = listOf(
                BillSplitItem(
                    id = "i1",
                    nombre = "2106330000005 V HUACHALOMO",
                    precioTotalClp = 10_000L,
                    asignadosIds = setOf(p1.id, p2.id)
                ),
                BillSplitItem(
                    id = "i2",
                    nombre = "2106330000005 V HUACHALOMO",
                    precioTotalClp = 12_000L,
                    asignadosIds = setOf(p1.id, p2.id)
                ),
                BillSplitItem(
                    id = "i3",
                    nombre = "Pan hamburguesa$",
                    precioTotalClp = 4_000L,
                    asignadosIds = setOf(p1.id, p2.id)
                )
            ),
            participants = listOf(p1, p2),
            payerId = p1.id,
            tipPercent = 0
        )
        val calc = BillSplitCalculator.calculate(draft)
        val msg = BillSplitShareFormatter.formatForSharing(
            draft = draft,
            calculation = calc,
            includeItemBreakdown = true
        )
        assertTrue(msg.contains("  - 2x Huachalomo · $11.000 (1/2)"))
        assertTrue(msg.contains("  - Pan hamburguesa · $2.000 (1/2)"))
        assertFalse(msg.contains("2106330000005"))
        assertFalse(msg.contains("hamburguesa$"))
    }

    @Test
    fun repositoryDraftSerializationRoundTripsCleanly() {
        val p1 = BillSplitParticipant(id = "p1", nombre = "Ana", householdEmail = "ana@hogar.cl")
        val p2 = BillSplitParticipant(id = "p2", nombre = "Beto", isPagado = true)
        val original = BillSplitDraft(
            id = "split-1",
            titulo = "Café",
            fechaIso = "2026-12-26",
            mode = BillSplitMode.POR_ITEM,
            manualTotalClp = 12_000L,
            scannedTotalClp = 12_000L,
            items = listOf(
                BillSplitItem(
                    id = "i1",
                    nombre = "Latte",
                    cantidad = 2,
                    precioTotalClp = 8_000L,
                    asignadosIds = setOf("p1", "p2")
                )
            ),
            participants = listOf(p1, p2),
            payerId = "p1",
            tipPercent = 10,
            customTipClp = 0L,
            adjustmentClp = -500L,
            extraDistributionMode = ExtraDistributionMode.IGUALES,
            createdAt = 123_456L
        )

        val json = BillSplitRepository.serializeDraft(original)
        val decoded = BillSplitRepository.deserializeDraft(json)
        assertEquals(original, decoded)
    }

    @Test
    fun buildRegistrarPrefill_preservesPayerWhenAnotherSingleHouseholdMemberConsumed() {
        val ana = BillSplitParticipant(id = "p1", nombre = "Ana", householdEmail = "ana@hogar.cl")
        val beto = BillSplitParticipant(
            id = "p2",
            nombre = "Beto",
            householdEmail = "beto@hogar.cl"
        )
        val amigo = BillSplitParticipant(id = "p3", nombre = "Carlos")
        val draft = BillSplitDraft(
            titulo = "Almuerzo",
            fechaIso = "2026-12-26",
            mode = BillSplitMode.POR_ITEM,
            items = listOf(
                BillSplitItem(
                    id = "i1",
                    nombre = "Plato Beto",
                    precioTotalClp = 15_000L,
                    asignadosIds = setOf("p2")
                ),
                BillSplitItem(
                    id = "i2",
                    nombre = "Plato Carlos",
                    precioTotalClp = 10_000L,
                    asignadosIds = setOf("p3")
                )
            ),
            participants = listOf(ana, beto, amigo),
            payerId = "p1"
        )
        val calc = BillSplitCalculator.calculate(draft)
        val prefill = BillSplitCalculator.buildRegistrarPrefill(
            draft = draft,
            calculation = calc,
            householdMembers = listOf(
                Integrante("ana@hogar.cl", "Ana"),
                Integrante("beto@hogar.cl", "Beto")
            ),
            currentUserEmail = "ana@hogar.cl",
            scope = BillSplitPrefillScope.HOUSEHOLD_SHARE
        )
        assertNotNull(prefill)
        assertEquals("ana@hogar.cl", prefill!!.pagadoPorEmail)
        assertEquals(15_000L, prefill.montoClp)
        assertEquals(ModoReparto.PORCENTAJE, prefill.modoReparto)
        assertEquals(0.0, prefill.porcentajesPorEmail["ana@hogar.cl"] ?: -1.0, 0.001)
        assertEquals(100.0, prefill.porcentajesPorEmail["beto@hogar.cl"] ?: -1.0, 0.001)
    }

    @Test
    fun splitItemIntoUnits_distributesDiscountAndGeminiJsonHandlesMalformedFields() {
        val item = BillSplitItem(
            id = "i1",
            nombre = "Yogurt",
            cantidad = 2,
            precioTotalClp = 3_000L,
            descuentoAplicadoClp = 500L
        )
        val units = BillSplitCalculator.splitItemIntoUnits(item)
        assertEquals(2, units.size)
        assertEquals(500L, units.sumOf { it.descuentoAplicadoClp })

        val malformed = ReceiptItemsParser.parseGeminiItemsJson(
            """{"comercio":["Jumbo"],"fecha":"2026-02-31","items":null,"total":"$12.500,00"}"""
        )
        assertNotNull(malformed)
        assertNull(malformed!!.fechaIso)
        assertEquals(12_500L, malformed.totalClp)
        assertTrue(malformed.items.isEmpty())
    }
}
