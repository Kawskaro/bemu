package cl.bemu.domain

import cl.bemu.data.ChargeMethod
import cl.bemu.data.ChargeType
import cl.bemu.data.Person
import cl.bemu.data.Receipt
import kotlin.math.abs

data class Transfer(val fromId: String, val toId: String, val amount: Long)

data class Reconciliation(
    val sumGross: Long,
    val sumNet: Long,
    val chargesTotal: Long,
    val computedTotal: Long,
    val printedTotal: Long?,
    val printedSubtotal: Long?,
    /** computedTotal − printedTotal; null si no hay total impreso. */
    val totalDiff: Long?,
    /** null si no hay subtotal impreso. */
    val subtotalOk: Boolean?,
    val suspiciousLineIds: Set<String>,
    val lowConfidenceLineIds: Set<String>,
    /** Se puede continuar: el total cuadra o la persona confirmó que no hay total impreso. */
    val ok: Boolean,
    val message: String,
)

data class PersonLineShare(val description: String, val amount: Long, val shareLabel: String)

data class PersonResult(
    val person: Person,
    val items: List<PersonLineShare>,
    val itemsGross: Long,
    val itemDiscounts: Long,
    val chargeParts: Map<ChargeType, Long>,
    val total: Long,
    val paid: Long,
    /** pagado − parte asignada. Positivo: el grupo le debe. Negativo: debe pagar. */
    val balance: Long,
) {
    fun sentence(): String {
        val base = "Te corresponde ${Money.clp(total)}; pagaste ${Money.clp(paid)}"
        return when {
            balance > 0 -> "$base; el grupo te debe ${Money.clp(balance)}."
            balance < 0 -> "$base; debes ${Money.clp(-balance)}."
            else -> "$base; quedas al día."
        }
    }
}

data class SplitResult(
    val reconciliation: Reconciliation,
    val persons: List<PersonResult>,
    val transfers: List<Transfer>,
    val unassignedLineIds: Set<String>,
    val errors: List<String>,
    val criteria: List<String>,
) {
    val canFinish: Boolean get() = errors.isEmpty()
}

object SplitCalculator {

    fun reconcile(r: Receipt): Reconciliation {
        val sumGross = r.lines.sumOf { it.gross }
        val sumNet = r.lines.sumOf { it.net }
        val charges = r.charges.sumOf { it.signedAmount }
        val computed = sumNet + charges
        val diff = r.printedTotal?.let { computed - it }
        val subtotalOk = r.printedSubtotal?.let { it == sumNet || it == sumGross }
        val low = r.lines.filter { it.lowConfidence }.map { it.id }.toSet()

        val suspicious = mutableSetOf<String>()
        if (diff != null && diff != 0L) {
            val d = abs(diff)
            r.lines.forEach { line ->
                val matchesWholeLine = abs(line.net - d) <= 1
                // Caso típico de OCR: se leyó un cero extra ($8.500 → $85.000): sobra 9/10 de la línea.
                // Un cero de más deja una diferencia de exactamente 9/10 de la línea (±1 por redondeo);
                // un margen mayor marcaba líneas correctas por coincidencia.
                val extraZero = diff > 0 && line.gross >= 1000 && line.gross % 10 == 0L &&
                    abs(line.gross * 9 / 10 - d) <= 1
                // Falta un cero: la línea quedó en 1/10 de lo impreso.
                val missingZero = diff < 0 && line.gross > 0 &&
                    abs(line.gross * 9 - d) <= 9
                if (matchesWholeLine || extraZero || missingZero) suspicious += line.id
            }
            suspicious += low
        }

        val ok: Boolean
        val message: String
        when {
            r.lines.isEmpty() -> {
                ok = false; message = "Agrega al menos una línea."
            }
            diff == null && r.noPrintedTotalAck -> {
                ok = true; message = "Sin total impreso: confirmaste que revisaste las líneas."
            }
            diff == null -> {
                ok = false; message = "Ingresa el total impreso para verificar la boleta."
            }
            diff == 0L -> {
                ok = true; message = "La boleta cuadra con el total impreso."
            }
            diff > 0 -> {
                ok = false; message = "Sobran ${Money.clp(diff)} respecto del total impreso. Revisa las líneas marcadas."
            }
            else -> {
                ok = false; message = "Faltan ${Money.clp(-diff)} para llegar al total impreso. ¿Falta una línea o un cargo?"
            }
        }
        return Reconciliation(sumGross, sumNet, charges, computed, r.printedTotal, r.printedSubtotal,
            diff, subtotalOk, suspicious, low, ok, message)
    }

    fun compute(r: Receipt): SplitResult {
        val rec = reconcile(r)
        val errors = mutableListOf<String>()
        if (!rec.ok) errors += rec.message
        if (r.people.isEmpty()) errors += "Agrega a las personas que participan."

        val peopleIds = r.people.map { it.id }.toSet()
        val gross = LinkedHashMap<String, Long>().apply { r.people.forEach { put(it.id, 0L) } }
        val disc = LinkedHashMap<String, Long>().apply { r.people.forEach { put(it.id, 0L) } }
        val items = HashMap<String, MutableList<PersonLineShare>>()
        val unassigned = mutableSetOf<String>()

        // 1) Cada línea se reparte entre sus consumidores. La suma de partes = precio de la línea.
        r.lines.forEach { line ->
            val weights = r.people.mapNotNull { p ->
                val w = line.shares[p.id] ?: 0.0
                if (w > 0 && p.id in peopleIds) p.id to w else null
            }
            if (weights.isEmpty()) {
                unassigned += line.id
                return@forEach
            }
            val totalW = weights.sumOf { it.second }
            val g = Money.allocate(line.gross, weights)
            val d = Money.allocate(line.discount, weights)
            weights.forEach { (pid, w) ->
                gross[pid] = gross.getValue(pid) + (g[pid] ?: 0)
                disc[pid] = disc.getValue(pid) + (d[pid] ?: 0)
                val label = if (weights.size == 1) "completo" else "${fmtWeight(w)} de ${fmtWeight(totalW)}"
                items.getOrPut(pid) { mutableListOf() } +=
                    PersonLineShare(line.description, (g[pid] ?: 0) - (d[pid] ?: 0), label)
            }
        }
        if (unassigned.isNotEmpty()) errors += "Hay ${unassigned.size} línea(s) sin asignar."

        val net = LinkedHashMap<String, Long>()
        r.people.forEach { net[it.id] = gross.getValue(it.id) - disc.getValue(it.id) }
        val consumers = r.people.filter { (net[it.id] ?: 0) > 0 }.map { it.id }

        // 2) Descuentos generales primero (sobre el consumo neto), luego propina/servicio/impuestos.
        val chargeParts = HashMap<String, MutableMap<ChargeType, Long>>()
        fun addPart(pid: String, type: ChargeType, v: Long) {
            val m = chargeParts.getOrPut(pid) { mutableMapOf() }
            m[type] = (m[type] ?: 0) + v
        }
        val afterDiscount = LinkedHashMap(net)
        r.charges.filter { it.type == ChargeType.DISCOUNT }.forEach { c ->
            val parts = Money.allocate(c.signedAmount, weightsFor(c.method, consumers, net))
            parts.forEach { (pid, v) -> addPart(pid, c.type, v); afterDiscount[pid] = afterDiscount.getValue(pid) + v }
        }
        if (r.charges.isNotEmpty() && consumers.isEmpty() && r.lines.isNotEmpty()) {
            errors += "Asigna productos antes de repartir cargos."
        }
        r.charges.filter { it.type != ChargeType.DISCOUNT }.forEach { c ->
            val parts = Money.allocate(c.signedAmount, weightsFor(c.method, consumers, afterDiscount))
            parts.forEach { (pid, v) -> addPart(pid, c.type, v) }
        }

        // 3) Pagadores: independiente de quién consumió.
        val paidTotal = r.payers.values.sum()
        if (r.payers.isEmpty()) {
            errors += "Elige quién pagó."
        } else if (paidTotal != rec.computedTotal) {
            errors += "Los pagos suman ${Money.clp(paidTotal)} pero el total es ${Money.clp(rec.computedTotal)}."
        }

        val persons = r.people.map { p ->
            val parts = chargeParts[p.id] ?: emptyMap<ChargeType, Long>()
            val total = (net[p.id] ?: 0) + parts.values.sum()
            val paid = r.payers[p.id] ?: 0
            PersonResult(
                person = p,
                items = items[p.id].orEmpty(),
                itemsGross = gross.getValue(p.id),
                itemDiscounts = disc.getValue(p.id),
                chargeParts = parts,
                total = total,
                paid = paid,
                balance = paid - total,
            )
        }

        val transfers = if (errors.isEmpty()) settle(persons.map { it.person.id to it.balance }) else emptyList()

        val criteria = buildList {
            add("Cada producto se reparte entre quienes lo consumieron, según sus partes.")
            if (r.lines.any { it.discount > 0 }) add("Los descuentos por producto se aplican solo a sus consumidores.")
            r.charges.forEach { c ->
                val base = if (c.type == ChargeType.DISCOUNT) "consumo neto" else "consumo neto después de descuentos"
                add("${c.type.label} ${Money.clp(c.amount)}: " +
                    if (c.method == ChargeMethod.PROPORTIONAL) "proporcional al $base." else "en partes iguales entre quienes consumieron.")
            }
            add(Money.ROUNDING_RULE)
            add("Saldo = lo que pagaste − lo que te corresponde. La suma de saldos es cero.")
        }

        return SplitResult(rec, persons, transfers, unassigned, errors, criteria)
    }

    private fun weightsFor(
        method: ChargeMethod,
        consumers: List<String>,
        base: Map<String, Long>,
    ): List<Pair<String, Double>> = when (method) {
        ChargeMethod.EQUAL -> consumers.map { it to 1.0 }
        ChargeMethod.PROPORTIONAL -> consumers.map { it to (base[it] ?: 0).coerceAtLeast(0).toDouble() }
    }

    /**
     * Propone transferencias para dejar todos los saldos en cero: los deudores pagan a los acreedores,
     * empezando por los montos más grandes (orden determinista).
     */
    fun settle(balances: List<Pair<String, Long>>): List<Transfer> {
        class Slot(val id: String, var left: Long, val index: Int)
        val slots = balances.mapIndexed { i, (id, b) -> Slot(id, b, i) }
        val cmp = compareByDescending<Slot> { it.left }.thenBy { it.index }
        val creditors = slots.filter { it.left > 0 }.sortedWith(cmp)
        val debtors = slots.filter { it.left < 0 }.onEach { it.left = -it.left }.sortedWith(cmp)
        val out = mutableListOf<Transfer>()
        var di = 0
        var ci = 0
        while (di < debtors.size && ci < creditors.size) {
            val d = debtors[di]
            val c = creditors[ci]
            val amt = minOf(d.left, c.left)
            if (amt > 0) out += Transfer(d.id, c.id, amt)
            d.left -= amt
            c.left -= amt
            if (d.left == 0L) di++
            if (c.left == 0L) ci++
        }
        return out
    }

    /** Cantidades con coma decimal, como se escriben en Chile: 0,85 · 0,532 · 2. Hasta 3 decimales (gramos). */
    fun fmtWeight(w: Double): String =
        if (w == Math.floor(w)) w.toLong().toString()
        else String.format(java.util.Locale.US, "%.3f", w).trimEnd('0').trimEnd('.').replace('.', ',')
}
