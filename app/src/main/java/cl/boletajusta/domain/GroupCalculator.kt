package cl.boletajusta.domain

import cl.boletajusta.data.Expense
import cl.boletajusta.data.Group
import cl.boletajusta.data.Member
import cl.boletajusta.data.Payment
import cl.boletajusta.data.Rule
import cl.boletajusta.data.SplitMethod

data class MemberBalance(
    val member: Member,
    /** Lo que pagó en gastos. */
    val contributed: Long,
    /** Lo que le corresponde según consumo/reglas. */
    val consumed: Long,
    val paymentsSent: Long,
    val paymentsReceived: Long,
) {
    /** Positivo: el grupo le debe. Negativo: debe al grupo. */
    val balance: Long get() = contributed - consumed + paymentsSent - paymentsReceived
}

enum class BulkStatus(val label: String) {
    UPDATE("Se actualizará"),
    UNCHANGED("Sin cambios"),
    CLOSED_MONTH("Protegido: mes cerrado"),
    SETTLED("Protegido: liquidado"),
    ITEMS("Protegido: reparto por ítems"),
}

data class BulkPreviewRow(val expense: Expense, val newShares: Map<String, Long>, val status: BulkStatus)

object GroupCalculator {

    /** Calcula las partes de un gasto según el método y ponderaciones. Siempre suma exactamente [total]. */
    fun shares(total: Long, method: SplitMethod, weights: Map<String, Double>, members: List<Member>): Map<String, Long> {
        val w: List<Pair<String, Double>> = when (method) {
            SplitMethod.EQUAL -> {
                val included = members.filter { (weights[it.id] ?: if (weights.isEmpty()) 1.0 else 0.0) > 0 }
                included.map { it.id to 1.0 }
            }
            SplitMethod.ITEMS -> return emptyMap()
            else -> members.mapNotNull { m -> weights[m.id]?.takeIf { it > 0 }?.let { m.id to it } }
        }
        return Money.allocate(total, w)
    }

    /** Explica si un método con ponderaciones queda bien definido. */
    fun weightWarning(total: Long, method: SplitMethod, weights: Map<String, Double>): String? {
        val sum = weights.values.filter { it > 0 }.sum()
        return when (method) {
            SplitMethod.PERCENT -> if (kotlin.math.abs(sum - 100.0) > 0.001)
                "Los porcentajes suman ${SplitCalculator.fmtWeight(sum)}%; se reparte en proporción." else null
            SplitMethod.EXACT -> if (sum.toLong() != total)
                "Los montos suman ${Money.clp(sum.toLong())} y el gasto es ${Money.clp(total)}; se reparte en proporción." else null
            SplitMethod.DAYS -> if (sum <= 0) "Ingresa los días de uso." else null
            else -> null
        }
    }

    fun ruleFor(rules: List<Rule>, groupId: String, category: String, date: String): Rule? =
        rules.filter { it.groupId == groupId && it.category.equals(category, ignoreCase = true) && it.effectiveFrom <= date }
            .maxByOrNull { it.effectiveFrom }

    fun balances(
        group: Group,
        expenses: List<Expense>,
        payments: List<Payment>,
        month: String? = null,
    ): List<MemberBalance> {
        val ex = expenses.filter { it.groupId == group.id && (month == null || it.month == month) }
        val pay = payments.filter { it.groupId == group.id && (month == null || it.date.take(7) == month) }
        return group.members.map { m ->
            MemberBalance(
                member = m,
                contributed = ex.sumOf { it.payers[m.id] ?: 0 },
                consumed = ex.sumOf { it.shares[m.id] ?: 0 },
                paymentsSent = pay.filter { it.fromId == m.id }.sumOf { it.effectiveAmount },
                paymentsReceived = pay.filter { it.toId == m.id }.sumOf { it.effectiveAmount },
            )
        }
    }

    fun suggestedTransfers(balances: List<MemberBalance>): List<Transfer> =
        SplitCalculator.settle(balances.map { it.member.id to it.balance })

    /**
     * Vista previa de aplicar una regla en bloque. Nunca toca meses cerrados, gastos liquidados
     * ni gastos repartidos por ítems de boleta.
     */
    fun bulkPreview(rule: Rule, group: Group, expenses: List<Expense>): List<BulkPreviewRow> =
        expenses.filter {
            it.groupId == group.id && it.category.equals(rule.category, ignoreCase = true) && it.date >= rule.effectiveFrom
        }.sortedBy { it.date }.map { e ->
            val status = when {
                e.month in group.closedMonths -> BulkStatus.CLOSED_MONTH
                e.settled -> BulkStatus.SETTLED
                e.method == SplitMethod.ITEMS -> BulkStatus.ITEMS
                else -> null
            }
            if (status != null) {
                BulkPreviewRow(e, e.shares, status)
            } else {
                val newShares = shares(e.total, rule.method, rule.weights, group.members)
                BulkPreviewRow(e, newShares, if (newShares == e.shares) BulkStatus.UNCHANGED else BulkStatus.UPDATE)
            }
        }
}
