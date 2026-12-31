package cl.cuadracasa.app

import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.data.local.BankSuggestionRepository
import cl.cuadracasa.app.data.local.db.BankSuggestionEntity
import cl.cuadracasa.app.domain.logic.BankNotificationParser
import cl.cuadracasa.app.domain.model.ModoReparto
import cl.cuadracasa.app.domain.model.Moneda
import cl.cuadracasa.app.domain.model.SupportedBank
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BankNotificationParserTest {

    private val fallbackTimeMillis = 1_796_497_200_000L // 2026-12-05

    @Test
    fun parsesAllFiveRealItauChileNotifications() {
        val cases = listOf(
            Triple(
                "Hiciste una compra por \$6.900 en COPEC  *P MARINA MALL  /SANTIAGO /CHL " +
                    "con tu tarjeta de crédito terminada en 5793 el día 05-12-2026 a las 15:20. " +
                    "Si tienes dudas, llámanos al 226860888",
                6900.0,
                "COPEC *P MARINA MALL"
            ),
            Triple(
                "Hiciste una compra por \$4.590 en YOGEN FRUZ VINA ESPACI /VALPARAISO/CHL " +
                    "con tu tarjeta de crédito terminada en 5793 el día 05-12-2026 a las 15:01. " +
                    "Si tienes dudas, llámanos al 226860888",
                4590.0,
                "YOGEN FRUZ VINA ESPACI"
            ),
            Triple(
                "Hiciste una compra por \$53.000 en DECATHLON VINA DEL MAR /VALPARAISO/CHL " +
                    "con tu tarjeta de crédito terminada en 5793 el día 05-12-2026 a las 14:50. " +
                    "Si tienes dudas, llámanos al 226860888",
                53000.0,
                "DECATHLON VINA DEL MAR"
            ),
            Triple(
                "Hiciste una compra por \$5.980 en JM MALL MARINA ARAUCO  /VALPARAISO/CHL " +
                    "con tu tarjeta de crédito terminada en 5793 el día 05-12-2026 a las 13:57. " +
                    "Si tienes dudas, llámanos al 226860888",
                5980.0,
                "JM MALL MARINA ARAUCO"
            ),
            Triple(
                "Hiciste una compra por \$22.100 en NIU EXPRESS MALL MARIN /VINA DEL M/CHL " +
                    "con tu tarjeta de crédito terminada en 5793 el día 05-12-2026 a las 13:34. " +
                    "Si tienes dudas, llámanos al 226860888",
                22100.0,
                "NIU EXPRESS MALL MARIN"
            )
        )

        cases.forEach { (body, expectedAmount, expectedMerchant) ->
            val parsed = BankNotificationParser.parse(
                bank = SupportedBank.ITAU,
                title = "Notificaciones",
                text = body,
                postTimeMillis = fallbackTimeMillis
            )
            assertNotNull("Expected parsed result for: $body", parsed)
            parsed!!
            assertEquals("itau", parsed.bankId)
            assertEquals("Itaú", parsed.bankName)
            assertEquals(Moneda.CLP, parsed.moneda)
            assertEquals(expectedAmount, parsed.montoOriginal, 0.001)
            assertEquals(expectedMerchant, parsed.descripcion)
            assertEquals("2026-12-05", parsed.fechaIso)
        }
    }

    @Test
    fun parsesUsdPurchaseAndMerchantWithDot() {
        val parsed = BankNotificationParser.parse(
            bank = SupportedBank.BCI,
            title = "Compra internacional",
            text = "Compraste US\$14.99 en AMAZON.COM el 05/12/2026 a las 10:15.",
            postTimeMillis = fallbackTimeMillis
        )
        assertNotNull(parsed)
        parsed!!
        assertEquals(Moneda.USD, parsed.moneda)
        assertEquals(14.99, parsed.montoOriginal, 0.001)
        assertEquals("AMAZON.COM", parsed.descripcion)
        assertEquals("2026-12-05", parsed.fechaIso)
    }

    @Test
    fun parsesWithdrawalWithoutMerchantFallingBackToGiroBankName() {
        val parsed = BankNotificationParser.parse(
            bank = SupportedBank.ITAU,
            title = "Notificaciones",
            text = "Hiciste un giro por \$40.000 con tu tarjeta de débito terminada en 1234 " +
                "el día 05-12-2026 a las 18:10.",
            postTimeMillis = fallbackTimeMillis
        )
        assertNotNull(parsed)
        parsed!!
        assertEquals(Moneda.CLP, parsed.moneda)
        assertEquals(40000.0, parsed.montoOriginal, 0.001)
        assertEquals("Giro Itaú", parsed.descripcion)
    }

    @Test
    fun parsesMerchantBeforeAmount() {
        val parsed = BankNotificationParser.parse(
            bank = SupportedBank.BANCO_DE_CHILE,
            title = "Mi Banco",
            text = "Compra en LIDER EXPRESS por \$25.490 con tarjeta terminada en 4321.",
            postTimeMillis = fallbackTimeMillis
        )
        assertNotNull(parsed)
        parsed!!
        assertEquals(25490.0, parsed.montoOriginal, 0.001)
        assertEquals("LIDER EXPRESS", parsed.descripcion)
    }

    @Test
    fun ignoresOtpRejectedPromoAndIncomingTransferNotifications() {
        val ignoredSamples = listOf(
            "Tu clave dinámica para autorizar la compra por \$15.000 es 482910.",
            "Código de verificación 993102 para tu pago por \$8.990.",
            "Tu compra por \$12.000 en JUMBO fue rechazada por fondos insuficientes.",
            "Aprovecha un 30% de descuento en tu compra sobre \$20.000 este fin de semana.",
            "Recibiste un abono por \$50.000 en tu cuenta corriente.",
            "Te transfirieron \$30.000 desde BancoEstado."
        )

        ignoredSamples.forEach { sample ->
            val parsed = BankNotificationParser.parse(
                bank = SupportedBank.ITAU,
                title = "Notificaciones",
                text = sample,
                postTimeMillis = fallbackTimeMillis
            )
            assertNull("Should ignore: $sample", parsed)
        }
    }

    @Test
    fun dedupKeyMatchesRepeatedNotificationAndDistinguishesDifferentTimes() {
        val first = BankNotificationParser.parse(
            bank = SupportedBank.ITAU,
            title = "Notificaciones",
            text = "Hiciste una compra por \$6.900 en COPEC /SANTIAGO/CHL con tu tarjeta " +
                "el día 05-12-2026 a las 15:20.",
            postTimeMillis = fallbackTimeMillis
        )!!
        val repeated = BankNotificationParser.parse(
            bank = SupportedBank.ITAU,
            title = "Notificaciones",
            text = "Hiciste una compra por \$6.900 en COPEC /SANTIAGO/CHL con tu tarjeta " +
                "el día 05-12-2026 a las 15:20.",
            postTimeMillis = fallbackTimeMillis + 15_000L
        )!!
        val later = BankNotificationParser.parse(
            bank = SupportedBank.ITAU,
            title = "Notificaciones",
            text = "Hiciste una compra por \$6.900 en COPEC /SANTIAGO/CHL con tu tarjeta " +
                "el día 05-12-2026 a las 15:25.",
            postTimeMillis = fallbackTimeMillis + 300_000L
        )!!

        assertEquals(first.dedupKey, repeated.dedupKey)
        assertNotEquals(first.dedupKey, later.dedupKey)
    }

    @Test
    fun supportedBankAllowlistRejectsNonSelectedAndNonBankPackages() {
        assertTrue(SupportedBank.isKnownBankPackage("com.konylabs.ItauMobileBank"))
        assertFalse(SupportedBank.isKnownBankPackage("com.whatsapp"))
        assertFalse(SupportedBank.isKnownBankPackage("com.android.shell"))
        assertNull(
            SupportedBank.findEnabledForPackage(
                packageName = "com.konylabs.ItauMobileBank",
                enabledBankIds = emptySet()
            )
        )
        assertNull(
            SupportedBank.findEnabledForPackage(
                packageName = "com.whatsapp",
                enabledBankIds = setOf(SupportedBank.ITAU.id, SupportedBank.BCI.id)
            )
        )
        assertNull(
            SupportedBank.findEnabledForPackage(
                packageName = "cl.bci.app.personas",
                enabledBankIds = setOf(SupportedBank.ITAU.id)
            )
        )
        assertEquals(
            SupportedBank.ITAU,
            SupportedBank.findEnabledForPackage(
                packageName = "com.konylabs.ItauMobileBank",
                enabledBankIds = setOf(SupportedBank.ITAU.id)
            )
        )
    }

    @Test
    fun parseFreeTextDetectsBankAndHandlesShortSnippetsWhileRejectingOtp() {
        val fullItau = BankNotificationParser.parseFreeText(
            rawText = "Hiciste una compra por \$6.900 en COPEC  *P MARINA MALL  /SANTIAGO /CHL " +
                "con tu tarjeta de crédito terminada en 5793 el día 05-12-2026 a las 15:20. " +
                "Si tienes dudas, llámanos al 226860888",
            postTimeMillis = fallbackTimeMillis
        )
        assertNotNull(fullItau)
        fullItau!!
        assertEquals("Itaú", fullItau.bankName)
        assertEquals(6900.0, fullItau.montoOriginal, 0.001)
        assertEquals("COPEC *P MARINA MALL", fullItau.descripcion)

        val shortSnippet = BankNotificationParser.parseFreeText(
            rawText = "\$12.500 en JUMBO VINA",
            postTimeMillis = fallbackTimeMillis
        )
        assertNotNull(shortSnippet)
        shortSnippet!!
        assertEquals(12500.0, shortSnippet.montoOriginal, 0.001)
        assertEquals("JUMBO VINA", shortSnippet.descripcion)

        assertNull(
            BankNotificationParser.parseFreeText(
                rawText = "Tu clave dinámica para autorizar \$15.000 es 482910",
                postTimeMillis = fallbackTimeMillis
            )
        )

        val authorizedPurchase = BankNotificationParser.parse(
            bank = SupportedBank.SANTANDER,
            title = "Santander",
            text = "Compra autorizada por \$18.990 en JUMBO COSTANERA el 05/12/2026 a las 11:10.",
            postTimeMillis = fallbackTimeMillis
        )
        assertNotNull(authorizedPurchase)
        authorizedPurchase!!
        assertEquals(18990.0, authorizedPurchase.montoOriginal, 0.001)
        assertEquals("JUMBO COSTANERA", authorizedPurchase.descripcion)
    }

    @Test
    fun buildBatchSuggestionEntities_mapsClpUsdCategoriesAndReparto() {
        val suggestions = listOf(
            BankSuggestionEntity(
                id = 1L,
                bankId = "itau",
                bankName = "Banco Itaú",
                descripcion = "Lider Express",
                moneda = "CLP",
                montoOriginal = 18_500.0,
                fechaIso = "2026-12-26",
                dedupKey = "k1",
                detectedAt = 100L
            ),
            BankSuggestionEntity(
                id = 2L,
                bankId = "itau",
                bankName = "Banco Itaú",
                descripcion = "Cloud Storage",
                moneda = "USD",
                montoOriginal = 10.0,
                fechaIso = "2026-12-25",
                dedupKey = "k2",
                detectedAt = 200L
            )
        )
        val entities = BankSuggestionRepository.buildBatchSuggestionPairs(
            suggestions = suggestions,
            pagadoPor = "ana@hogar.cl",
            registradoPor = "ana@hogar.cl",
            modoReparto = ModoReparto.IGUALES,
            detalleRepartoJson = """{"ana@hogar.cl":50.0,"beto@hogar.cl":50.0}""",
            usdRate = 950.0,
            categoryHistory = mapOf("cloud storage" to "Cuentas y Servicios"),
            expenseCategories = Constants.DEFAULT_CATEGORIES
        ).map { it.first }
        assertEquals(2, entities.size)
        assertEquals(18_500L, entities[0].montoClp)
        assertEquals("Supermercado", entities[0].categoria)
        assertEquals("2026-12", entities[0].mesAnio)
        assertEquals("Partes iguales", entities[0].modoReparto)

        assertEquals(9_500L, entities[1].montoClp)
        assertEquals(950.0, entities[1].tipoCambio, 0.001)
        assertEquals("Cuentas y Servicios", entities[1].categoria)
        assertNotEquals(entities[0].idUuid, entities[1].idUuid)
    }

    @Test
    fun parse_preservesFullMerchantWhenAmountIsInTitleAndHandlesDecimalClp() {
        val itau = SupportedBank.ITAU
        val fromTitle = BankNotificationParser.parse(
            bank = itau,
            title = "Compra por \$15.000",
            text = "Realizada en CAFE MARTINEZ con tu tarjeta",
            postTimeMillis = 1_766_700_000_000L
        )
        assertNotNull(fromTitle)
        assertEquals(15_000.0, fromTitle!!.montoOriginal, 0.001)
        assertEquals("CAFE MARTINEZ", fromTitle.descripcion)

        val decimalClp = BankNotificationParser.parse(
            bank = itau,
            title = "Banco Itaú",
            text = "Compra por \$15990.00 en UBER",
            postTimeMillis = 1_766_700_000_000L
        )
        assertNotNull(decimalClp)
        assertEquals(15_990.0, decimalClp!!.montoOriginal, 0.001)

        val multiDotClp = BankNotificationParser.parse(
            bank = itau,
            title = "Banco Itaú",
            text = "Compra por \$15.990.00 en LIDER",
            postTimeMillis = 1_766_700_000_000L
        )
        assertNotNull(multiDotClp)
        assertEquals(15_990.0, multiDotClp!!.montoOriginal, 0.001)

        val multiCommaClp = BankNotificationParser.parse(
            bank = itau,
            title = "Banco Itaú",
            text = "Compra por \$15,990,00 en JUMBO",
            postTimeMillis = 1_766_700_000_000L
        )
        assertNotNull(multiCommaClp)
        assertEquals(15_990.0, multiCommaClp!!.montoOriginal, 0.001)

        val usdCommaThousands = BankNotificationParser.parse(
            bank = itau,
            title = "Banco Itaú",
            text = "Compra por US\$ 1,200 en APPLE STORE",
            postTimeMillis = 1_766_700_000_000L
        )
        assertNotNull(usdCommaThousands)
        assertEquals(Moneda.USD, usdCommaThousands!!.moneda)
        assertEquals(1200.0, usdCommaThousands.montoOriginal, 0.001)

        val usdCommaDecimal = BankNotificationParser.parse(
            bank = itau,
            title = "Banco Itaú",
            text = "Compra por US\$ 14,99 en SPOTIFY",
            postTimeMillis = 1_766_700_000_000L
        )
        assertNotNull(usdCommaDecimal)
        assertEquals(Moneda.USD, usdCommaDecimal!!.moneda)
        assertEquals(14.99, usdCommaDecimal.montoOriginal, 0.001)
    }

    @Test
    fun parsesGoogleWalletClpAndUsdTapToPayNotifications() {
        val clpCases = listOf(
            Triple(
                "CAFE CENTRAL SPA",
                "CLP 13,680 con Mastercard Legend ••1234",
                13_680.0
            ),
            Triple(
                "RESTAURANTE DEL SUR",
                "CLP 70,070 con Mastercard Legend ••1234",
                70_070.0
            ),
            Triple(
                "ESTACION NORTE",
                "CLP 2,450 con Visa Débito ••4321",
                2_450.0
            ),
            Triple(
                "TIENDA DEPORTES",
                "CLP 116,000 con Mastercard ••1234",
                116_000.0
            ),
            Triple(
                "METRO URBANO",
                "CLP 840 con Visa ••4321",
                840.0
            ),
            Triple(
                "PANADERIA BARRIO",
                "\$13.680 con Banco en Linea ••9876",
                13_680.0
            )
        )

        clpCases.forEach { (title, body, expectedAmount) ->
            val parsed = BankNotificationParser.parse(
                bank = SupportedBank.GOOGLE_WALLET,
                title = title,
                text = body,
                postTimeMillis = fallbackTimeMillis
            )
            assertNotNull("Expected Google Wallet result for: $title / $body", parsed)
            parsed!!
            assertEquals("google_wallet", parsed.bankId)
            assertEquals("Billetera de Google", parsed.bankName)
            assertEquals(Moneda.CLP, parsed.moneda)
            assertEquals(expectedAmount, parsed.montoOriginal, 0.001)
            assertEquals(title, parsed.descripcion)
            assertEquals("2026-12-05", parsed.fechaIso)
        }

        val usdEnglish = BankNotificationParser.parse(
            bank = SupportedBank.GOOGLE_WALLET,
            title = "CORNER COFFEE",
            text = "USD 14.99 with Visa ••4321",
            postTimeMillis = fallbackTimeMillis
        )
        assertNotNull(usdEnglish)
        usdEnglish!!
        assertEquals(Moneda.USD, usdEnglish.moneda)
        assertEquals(14.99, usdEnglish.montoOriginal, 0.001)
        assertEquals("CORNER COFFEE", usdEnglish.descripcion)

        val genericTitleFallback = BankNotificationParser.parse(
            bank = SupportedBank.GOOGLE_WALLET,
            title = "Billetera de Google",
            text = "CLP 5,980 con Mastercard ••1234",
            postTimeMillis = fallbackTimeMillis
        )
        assertNotNull(genericTitleFallback)
        assertEquals("Compra Billetera de Google", genericTitleFallback!!.descripcion)
    }

    @Test
    fun ignoresNonPurchaseGoogleWalletNotificationsAndValidatesAllowlist() {
        val ignoredSamples = listOf(
            "Vuelo LA123" to "Embarque en puerta 14 · 16:30",
            "Club Puntos" to "Saldo disponible: \$5.000",
            "Billetera de Google" to "Ahorra \$5.000 con Mastercard este fin de semana",
            "CAFE CENTRAL" to "Pago rechazado · CLP 13,680 con Mastercard ••1234",
            "CORNER COFFEE" to "Payment declined · USD 14.99 with Visa ••4321",
            "TIENDA EJEMPLO" to "Reembolso de CLP 13,680 con Mastercard ••1234",
            "TIENDA EJEMPLO" to "Refund of USD 14.99 with Visa ••4321",
            "Billetera de Google" to "Código de verificación 123456"
        )

        ignoredSamples.forEach { (title, body) ->
            assertNull(
                "Should ignore Google Wallet notification: $title / $body",
                BankNotificationParser.parse(
                    bank = SupportedBank.GOOGLE_WALLET,
                    title = title,
                    text = body,
                    postTimeMillis = fallbackTimeMillis
                )
            )
        }

        assertTrue(SupportedBank.isKnownBankPackage("com.google.android.apps.walletnfcrel"))
        assertNull(
            SupportedBank.findEnabledForPackage(
                packageName = "com.google.android.apps.walletnfcrel",
                enabledBankIds = setOf(SupportedBank.ITAU.id)
            )
        )
        assertEquals(
            SupportedBank.GOOGLE_WALLET,
            SupportedBank.findEnabledForPackage(
                packageName = "com.google.android.apps.walletnfcrel",
                enabledBankIds = setOf(SupportedBank.GOOGLE_WALLET.id)
            )
        )

        val first = BankNotificationParser.parse(
            bank = SupportedBank.GOOGLE_WALLET,
            title = "CAFE CENTRAL",
            text = "CLP 4,500 con Mastercard ••1234",
            postTimeMillis = fallbackTimeMillis
        )!!
        val repeatedSameMinute = BankNotificationParser.parse(
            bank = SupportedBank.GOOGLE_WALLET,
            title = "CAFE CENTRAL",
            text = "CLP 4,500 con Mastercard ••1234",
            postTimeMillis = fallbackTimeMillis + 15_000L
        )!!
        val laterPurchase = BankNotificationParser.parse(
            bank = SupportedBank.GOOGLE_WALLET,
            title = "CAFE CENTRAL",
            text = "CLP 4,500 con Mastercard ••1234",
            postTimeMillis = fallbackTimeMillis + 180_000L
        )!!
        assertEquals(first.dedupKey, repeatedSameMinute.dedupKey)
        assertNotEquals(first.dedupKey, laterPurchase.dedupKey)

        val clDollarPrefix = BankNotificationParser.parse(
            bank = SupportedBank.GOOGLE_WALLET,
            title = "SUPERMERCADO CENTRAL",
            text = "CL\$12.500 con Visa ••4321",
            postTimeMillis = fallbackTimeMillis
        )
        assertNotNull(clDollarPrefix)
        assertEquals(Moneda.CLP, clDollarPrefix!!.moneda)
        assertEquals(12_500.0, clDollarPrefix.montoOriginal, 0.001)
        assertEquals("SUPERMERCADO CENTRAL", clDollarPrefix.descripcion)

        listOf(
            "CORNER COFFEE" to "Payment failed · USD 14.99 with Visa ••4321",
            "CORNER COFFEE" to "Canceled · CLP 5,000 con Mastercard ••1234",
            "CORNER COFFEE" to "Cancelled · USD 9.99 with Visa ••4321",
            "CORNER COFFEE" to "Reversed · CLP 10,000 con Mastercard ••1234"
        ).forEach { (title, body) ->
            assertNull(
                "Should reject English failed/canceled/reversed wallet notification: $body",
                BankNotificationParser.parse(
                    bank = SupportedBank.GOOGLE_WALLET,
                    title = title,
                    text = body,
                    postTimeMillis = fallbackTimeMillis
                )
            )
        }
    }
}
