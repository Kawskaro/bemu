package cl.boletajusta.domain

import kotlin.math.abs
import kotlin.math.floor

object Money {

    /** Formato de pesos chilenos: $12.480 (sin decimales). */
    fun clp(amount: Long): String {
        val sign = if (amount < 0) "-" else ""
        val digits = abs(amount).toString()
        val sb = StringBuilder()
        digits.forEachIndexed { i, c ->
            if (i > 0 && (digits.length - i) % 3 == 0) sb.append('.')
            sb.append(c)
        }
        return "$sign$$sb"
    }

    /** Interpreta "$8.500", "8500", "8.500,00", "-1.200". Devuelve null si no hay número. */
    fun parse(text: String): Long? {
        var t = text.trim().replace("$", "").replace(" ", "")
        if (t.isEmpty()) return null
        val negative = t.startsWith("-")
        t = t.removePrefix("-")
        // Decimales con coma (",00") se descartan: el peso chileno no usa centavos.
        t = t.replace(Regex(",\\d{1,2}$"), "")
        t = t.replace(".", "").replace(",", "")
        val v = t.toLongOrNull() ?: return null
        return if (negative) -v else v
    }

    /**
     * Reparte [amount] pesos enteros según [weights] usando el método del mayor residuo.
     * Garantiza que la suma de las partes es exactamente [amount].
     * Desempate determinista y visible: a igual residuo, gana quien aparece primero en la lista.
     */
    fun allocate(amount: Long, weights: List<Pair<String, Double>>): LinkedHashMap<String, Long> {
        val result = LinkedHashMap<String, Long>()
        val valid = weights.filter { it.second > 0.0 }
        if (valid.isEmpty()) return result
        if (amount == 0L) {
            valid.forEach { result[it.first] = 0L }
            return result
        }
        val sign = if (amount < 0) -1L else 1L
        val absAmount = abs(amount)
        val totalWeight = valid.sumOf { it.second }
        val raw = valid.map { (id, w) -> id to absAmount * (w / totalWeight) }
        val floors = raw.map { (id, r) -> id to floor(r).toLong() }
        var remaining = absAmount - floors.sumOf { it.second }
        val order = raw.mapIndexed { index, (id, r) -> Triple(id, r - floor(r), index) }
            .sortedWith(compareByDescending<Triple<String, Double, Int>> { it.second }.thenBy { it.third })
        val extra = HashMap<String, Long>()
        var i = 0
        while (remaining > 0 && order.isNotEmpty()) {
            val id = order[i % order.size].first
            extra[id] = (extra[id] ?: 0L) + 1
            remaining--
            i++
        }
        floors.forEach { (id, f) -> result[id] = sign * (f + (extra[id] ?: 0L)) }
        return result
    }

    const val ROUNDING_RULE =
        "Los pesos sobrantes por redondeo van a quien tenga la mayor fracción; en empate, a quien aparece primero en la lista."
}
