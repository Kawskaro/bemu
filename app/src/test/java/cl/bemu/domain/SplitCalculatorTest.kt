package cl.bemu.domain

import cl.bemu.data.Charge
import cl.bemu.data.ChargeMethod
import cl.bemu.data.ChargeType
import cl.bemu.data.Group
import cl.bemu.data.Member
import cl.bemu.data.Expense
import cl.bemu.data.Payment
import cl.bemu.data.PaymentStatus
import cl.bemu.data.Person
import cl.bemu.data.Receipt
import cl.bemu.data.ReceiptLine
import cl.bemu.data.Rule
import cl.bemu.data.SplitMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitCalculatorTest {

    private val ana = Person("a", "Ana")
    private val beto = Person("b", "Beto")
    private val caro = Person("c", "Caro")
    private val dani = Person("d", "Dani")
    private val four = listOf(ana, beto, caro, dani)
    private fun all(vararg p: Person) = p.associate { it.id to 1.0 }

    @Test
    fun allocate_alwaysSumsExactly_andBreaksTiesByOrder() {
        val parts = Money.allocate(100, listOf("a" to 1.0, "b" to 1.0, "c" to 1.0))
        assertEquals(100L, parts.values.sum())
        assertEquals(listOf(34L, 33L, 33L), parts.values.toList())
        val neg = Money.allocate(-1000, listOf("a" to 1.0, "b" to 2.0))
        assertEquals(-1000L, neg.values.sum())
    }

    @Test
    fun clpFormat() {
        assertEquals("$12.480", Money.clp(12480))
        assertEquals("-$1.000.000", Money.clp(-1_000_000))
        assertEquals(8500L, Money.parse("$8.500"))
        assertEquals(1234L, Money.parse("1.234,00"))
    }

    /** Caso 10.1: una persona paga; cuatro consumen platos distintos y comparten entrada. */
    @Test
    fun dinner_onePayer_sharedStarter_exactSum() {
        val r = Receipt(
            lines = listOf(
                ReceiptLine(description = "Entrada", unitPrice = 10_000, shares = all(ana, beto, caro, dani)),
                ReceiptLine(description = "Plato A", unitPrice = 12_990, shares = all(ana)),
                ReceiptLine(description = "Plato B", unitPrice = 9_990, shares = all(beto)),
                ReceiptLine(description = "Plato C", unitPrice = 14_500, shares = all(caro)),
                ReceiptLine(description = "Plato D", unitPrice = 11_000, shares = all(dani)),
            ),
            charges = listOf(Charge(type = ChargeType.TIP, amount = 5_848)),
            printedTotal = 64_328,
            people = four,
            payers = mapOf("a" to 64_328),
        )
        val res = SplitCalculator.compute(r)
        assertTrue(res.errors.toString(), res.canFinish)
        assertEquals(64_328L, res.persons.sumOf { it.total })
        assertEquals(0L, res.persons.sumOf { it.balance })
        // Ana pagó todo pero no queda cargada con todo.
        val anaRes = res.persons.first { it.person.id == "a" }
        assertTrue(anaRes.total < 64_328 / 2)
        assertEquals(3, res.transfers.size)
        assertTrue(res.transfers.all { it.toId == "a" })
    }

    /** Caso 10.2: supermercado con descuento, precio por peso y pago mixto. */
    @Test
    fun supermarket_discount_weight_mixedPayment() {
        val r = Receipt(
            lines = listOf(
                ReceiptLine(description = "Pan", quantity = 0.532, unitPrice = 2_290, shares = all(ana, beto)),
                ReceiptLine(description = "Leche", quantity = 6.0, unitPrice = 1_090, discount = 600,
                    shares = mapOf("a" to 4.0, "b" to 2.0)),
                ReceiptLine(description = "Detergente", unitPrice = 7_990, shares = all(beto)),
            ),
            charges = listOf(Charge(type = ChargeType.DISCOUNT, amount = 1_000)),
            people = listOf(ana, beto),
        )
        val expected = Math.round(0.532 * 2290) + 6 * 1090 - 600 + 7990 - 1000
        val withTotal = r.copy(printedTotal = expected, payers = mapOf("a" to 10_000, "b" to expected - 10_000))
        val res = SplitCalculator.compute(withTotal)
        assertTrue(res.errors.toString(), res.canFinish)
        assertEquals(expected, res.persons.sumOf { it.total })
        assertEquals(0L, res.persons.sumOf { it.balance })
    }

    /** Caso 10.3: OCR lee $8.500 como $85.000: la diferencia detiene el cálculo y resalta la línea. */
    @Test
    fun ocrExtraZero_blocksAndFlagsLine() {
        val parsed = ReceiptParser.parse(SampleReceipt.rows)
        val r = Receipt(
            lines = parsed.lines.map { it.copy(shares = all(ana)) },
            charges = parsed.charges,
            printedSubtotal = parsed.subtotal,
            printedTotal = parsed.total,
            people = listOf(ana),
            payers = mapOf("a" to 87_010),
        )
        val rec = SplitCalculator.reconcile(r)
        assertFalse(rec.ok)
        assertEquals(76_500L, rec.totalDiff)
        val pisco = r.lines.first { it.description.contains("Pisco") }
        assertTrue(pisco.id in rec.suspiciousLineIds)
        assertFalse(SplitCalculator.compute(r).canFinish)

        // Al corregir el precio, cuadra.
        val fixed = r.copy(lines = r.lines.map { if (it.id == pisco.id) it.copy(unitPrice = 8_500) else it })
        assertTrue(SplitCalculator.reconcile(fixed).ok)
        assertTrue(SplitCalculator.compute(fixed).canFinish)
    }

    @Test
    fun parser_readsSampleReceipt() {
        val p = ReceiptParser.parse(SampleReceipt.rows)
        assertEquals("RESTAURANTE LA PICADA", p.merchant)
        assertEquals("2026-12-04", p.date)
        assertEquals(6, p.lines.size)
        val lomo = p.lines.first { it.description.contains("Lomo") }
        assertEquals(2.0, lomo.quantity, 0.0)
        assertEquals(12_900L, lomo.unitPrice)
        assertEquals(79_100L, p.subtotal)
        assertEquals(87_010L, p.total)
        assertEquals(1, p.charges.count { it.type == ChargeType.TIP })
        assertTrue(p.lines.first { it.description.contains("Pisco") }.lowConfidence)
    }

    /** Boleta de supermercado: RUT en el encabezado, producto por peso con el total en la fila siguiente. */
    @Test
    fun parser_supermarketWithRutAndWeightLine_reconciles() {
        val rows = listOf(
            "SUPERMERCADO LA ESQUINA", "Av. Providencia 1234, Stgo", "RUT 76.123.456-7",
            "BOLETA ELECTRONICA N 0012345", "Fecha: 05/12/2026 Hora: 19:42",
            "----------------------------------",
            "PAN MARRAQUETA  1.290", "LECHE ENTERA 1L", "2 x 1.090  2.180", "QUESO GAUDA 250G  3.490",
            "DCTO QUESO  -500", "TOMATE 0,850 kg x 1.990", "1.692", "CERVEZA LATA 470CC", "6 x 990  5.940",
            "DETERGENTE 3L  7.990", "----------------------------------",
            "SUBTOTAL  22.082", "TOTAL  22.082", "TARJETA DEBITO  22.082", "IVA INCLUIDO  3.526",
            "GRACIAS POR SU COMPRA",
        ).map { OcrRow(it) }
        val p = ReceiptParser.parse(rows)

        assertEquals("SUPERMERCADO LA ESQUINA", p.merchant)
        assertEquals("2026-12-05", p.date)
        assertTrue("el RUT no es un descuento: ${p.charges}", p.charges.none { it.type == ChargeType.DISCOUNT })
        assertEquals(listOf("PAN MARRAQUETA", "LECHE ENTERA 1L", "QUESO GAUDA 250G", "TOMATE", "CERVEZA LATA 470CC", "DETERGENTE 3L"),
            p.lines.map { it.description })
        val tomate = p.lines.first { it.description == "TOMATE" }
        assertEquals(0.85, tomate.quantity, 0.0001)
        assertEquals(1_990L, tomate.unitPrice)
        assertEquals(1_692L, tomate.gross)
        assertEquals(500L, p.lines.first { it.description.startsWith("QUESO") }.discount)

        val r = Receipt(lines = p.lines, charges = p.charges, printedSubtotal = p.subtotal, printedTotal = p.total)
        val rec = SplitCalculator.reconcile(r)
        assertTrue(rec.message, rec.ok)
        assertTrue("sin falsas alarmas", rec.suspiciousLineIds.isEmpty())
    }

    @Test
    fun equalChargeMethod_onlyAmongConsumers() {
        val r = Receipt(
            lines = listOf(ReceiptLine(description = "X", unitPrice = 9_000, shares = all(ana, beto))),
            charges = listOf(Charge(type = ChargeType.SERVICE, amount = 1_001, method = ChargeMethod.EQUAL)),
            printedTotal = 10_001,
            people = listOf(ana, beto, caro),
            payers = mapOf("c" to 10_001),
        )
        val res = SplitCalculator.compute(r)
        assertTrue(res.canFinish)
        assertEquals(0L, res.persons.first { it.person.id == "c" }.total)
        assertEquals(10_001L, res.persons.sumOf { it.total })
    }

    @Test
    fun unassignedLine_blocks() {
        val r = Receipt(
            lines = listOf(ReceiptLine(description = "X", unitPrice = 1_000)),
            printedTotal = 1_000, people = listOf(ana), payers = mapOf("a" to 1_000),
        )
        assertFalse(SplitCalculator.compute(r).canFinish)
    }

    /** Caso 10.4: arriendo igual, internet igual, supermercado por artículos; el cierre resta lo pagado. */
    @Test
    fun household_rulesAndMonthlyBalance() {
        val m1 = Member("m1", "Ana")
        val m2 = Member("m2", "Beto")
        val g = Group("g", "Casa", members = listOf(m1, m2))
        val rent = Expense(groupId = "g", concept = "Arriendo", category = "Arriendo", date = "2026-12-01", total = 600_000,
            payers = mapOf("m1" to 600_000), shares = GroupCalculator.shares(600_000, SplitMethod.EQUAL, emptyMap(), g.members),
            method = SplitMethod.EQUAL)
        val internet = Expense(groupId = "g", concept = "Internet", category = "Internet", date = "2026-12-05", total = 25_990,
            payers = mapOf("m2" to 25_990), shares = GroupCalculator.shares(25_990, SplitMethod.EQUAL, emptyMap(), g.members),
            method = SplitMethod.EQUAL)
        val market = Expense(groupId = "g", concept = "Súper", category = "Supermercado", date = "2026-12-07", total = 40_000,
            payers = mapOf("m2" to 40_000), shares = mapOf("m1" to 10_000, "m2" to 30_000), method = SplitMethod.ITEMS)
        val all = listOf(rent, internet, market)
        val b = GroupCalculator.balances(g, all, emptyList(), "2026-12")
        assertEquals(0L, b.sumOf { it.balance })
        val beto = b.first { it.member.id == "m2" }
        // Beto: pagó 65.990, le corresponde 300.000 + 12.995 + 30.000 = 342.995 → debe 277.005
        assertEquals(-277_005L, beto.balance)
        val t = GroupCalculator.suggestedTransfers(b)
        assertEquals(listOf(Transfer("m2", "m1", 277_005)), t)

        // Con un pago anotado, el saldo baja.
        val pay = Payment(groupId = "g", fromId = "m2", toId = "m1", amount = 277_005, paidAmount = 100_000,
            date = "2026-12-20", status = PaymentStatus.PARTIAL)
        val b2 = GroupCalculator.balances(g, all, listOf(pay), "2026-12")
        assertEquals(-177_005L, b2.first { it.member.id == "m2" }.balance)
    }

    /** Caso 10.6: cambio retroactivo de regla en 25 gastos, uno ya pagado. */
    @Test
    fun bulkRuleChange_protectsSettledAndClosed() {
        val m1 = Member("m1", "Ana")
        val m2 = Member("m2", "Beto")
        val g = Group("g", "Casa", members = listOf(m1, m2), closedMonths = listOf("2026-10"))
        val expenses = (1..25).map { i ->
            val month = if (i <= 5) "2026-10" else if (i <= 15) "2026-11" else "2026-12"
            Expense(id = "e$i", groupId = "g", concept = "Luz $i", category = "Servicios", date = "$month-${(i % 28 + 1).toString().padStart(2, '0')}",
                total = 10_000, payers = mapOf("m1" to 10_000), shares = mapOf("m1" to 5_000, "m2" to 5_000),
                method = SplitMethod.EQUAL, settled = i == 20)
        }
        val rule = Rule(groupId = "g", category = "Servicios", method = SplitMethod.PERCENT,
            weights = mapOf("m1" to 70.0, "m2" to 30.0), effectiveFrom = "2026-10-01")
        val preview = GroupCalculator.bulkPreview(rule, g, expenses)
        assertEquals(25, preview.size)
        assertEquals(5, preview.count { it.status == BulkStatus.CLOSED_MONTH })
        assertEquals(1, preview.count { it.status == BulkStatus.SETTLED })
        assertEquals(19, preview.count { it.status == BulkStatus.UPDATE })
        preview.filter { it.status == BulkStatus.UPDATE }.forEach {
            assertEquals(mapOf("m1" to 7_000L, "m2" to 3_000L), it.newShares)
        }
        val settled = preview.first { it.expense.id == "e20" }
        assertEquals(settled.expense.shares, settled.newShares)
    }

    @Test
    fun settle_minimalTransfers() {
        val t = SplitCalculator.settle(listOf("a" to 300L, "b" to -100L, "c" to -200L))
        assertEquals(listOf(Transfer("c", "a", 200), Transfer("b", "a", 100)), t)
    }
}
