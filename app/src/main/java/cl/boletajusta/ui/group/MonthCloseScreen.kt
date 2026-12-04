package cl.boletajusta.ui.group

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cl.boletajusta.data.Payment
import cl.boletajusta.data.PaymentStatus
import cl.boletajusta.domain.GroupCalculator
import cl.boletajusta.domain.Money
import cl.boletajusta.domain.Transfer
import cl.boletajusta.ui.common.AmountRow
import cl.boletajusta.ui.common.AppScaffold
import cl.boletajusta.ui.common.dialogBody
import cl.boletajusta.ui.common.Banner
import cl.boletajusta.ui.common.BannerKind
import cl.boletajusta.ui.common.MoneyField
import cl.boletajusta.ui.common.Muted
import cl.boletajusta.ui.common.SectionCard
import cl.boletajusta.ui.common.appState
import cl.boletajusta.ui.common.monthLabel
import cl.boletajusta.ui.common.rememberRepo
import cl.boletajusta.ui.common.thisMonth
import cl.boletajusta.ui.common.today
import cl.boletajusta.ui.theme.AmountStyle
import cl.boletajusta.ui.theme.Brand
import cl.boletajusta.ui.theme.Warn
import java.time.YearMonth

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MonthCloseScreen(groupId: String, onBack: () -> Unit) {
    val state = appState()
    val repo = rememberRepo()
    val group = state.groups.find { it.id == groupId } ?: return
    var month by rememberSaveable { mutableStateOf(thisMonth()) }
    var recording by remember { mutableStateOf<Transfer?>(null) }
    var confirmClose by remember { mutableStateOf(false) }

    val closed = month in group.closedMonths
    val balances = GroupCalculator.balances(group, state.expenses, state.payments, month)
    val transfers = GroupCalculator.suggestedTransfers(balances)
    val names = group.members.associate { it.id to it.name }
    val monthExpenses = state.expenses.filter { it.groupId == groupId && it.month == month }
    val monthPayments = state.payments.filter { it.groupId == groupId && it.date.take(7) == month }

    AppScaffold(title = "Cierre mensual", onBack = onBack) { mod ->
        LazyColumn(mod.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { month = YearMonth.parse(month).minusMonths(1).toString() }) { Text("‹") }
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(monthLabel(month), style = MaterialTheme.typography.titleLarge)
                        Muted(if (closed) "Cerrado" else "Abierto · ${monthExpenses.size} gastos · ${Money.clp(monthExpenses.sumOf { it.total })}")
                    }
                    TextButton(onClick = { month = YearMonth.parse(month).plusMonths(1).toString() }) { Text("›") }
                }
            }

            item {
                SectionCard {
                    Text("Aportes vs. consumo", style = MaterialTheme.typography.titleMedium)
                    balances.forEach { b ->
                        Column {
                            Row {
                                Text(b.member.name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Text(
                                    when {
                                        b.balance > 0 -> "le deben ${Money.clp(b.balance)}"
                                        b.balance < 0 -> "debe ${Money.clp(-b.balance)}"
                                        else -> "al día"
                                    },
                                    color = when { b.balance > 0 -> Brand; b.balance < 0 -> Warn; else -> MaterialTheme.colorScheme.onSurfaceVariant },
                                )
                            }
                            Muted("Pagó ${Money.clp(b.contributed)} · le corresponde ${Money.clp(b.consumed)}" +
                                (if (b.paymentsSent > 0) " · transfirió ${Money.clp(b.paymentsSent)}" else "") +
                                (if (b.paymentsReceived > 0) " · recibió ${Money.clp(b.paymentsReceived)}" else ""))
                        }
                    }
                    Muted("Saldo = lo que pagó − lo que le corresponde ± transferencias anotadas.")
                }
            }

            item {
                SectionCard {
                    Text("Transferencias sugeridas", style = MaterialTheme.typography.titleMedium)
                    if (transfers.isEmpty()) Muted("Todo está al día este mes.")
                    transfers.forEach { t ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("${names[t.fromId]} → ${names[t.toId]}")
                                Text(Money.clp(t.amount), style = AmountStyle)
                            }
                            if (!closed) OutlinedButton(onClick = { recording = t }) { Text("Anotar pago") }
                        }
                    }
                }
            }

            if (monthPayments.isNotEmpty()) {
                item { Text("Pagos anotados", style = MaterialTheme.typography.titleMedium) }
                items(monthPayments, key = { it.id }) { p ->
                    SectionCard {
                        Row {
                            Text("${names[p.fromId]} → ${names[p.toId]}", modifier = Modifier.weight(1f))
                            Text("${Money.clp(p.effectiveAmount)} de ${Money.clp(p.amount)}")
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PaymentStatus.entries.forEach { s ->
                                FilterChip(
                                    selected = p.status == s,
                                    enabled = !closed,
                                    onClick = {
                                        repo.upsertPayment(p.copy(status = s, paidAmount = if (s == PaymentStatus.PARTIAL) p.paidAmount else 0))
                                    },
                                    label = { Text(s.label) },
                                )
                            }
                        }
                        if (p.status == PaymentStatus.PARTIAL && !closed) {
                            MoneyField(p.paidAmount, { v -> repo.upsertPayment(p.copy(paidAmount = (v ?: 0).coerceAtMost(p.amount))) },
                                "Monto pagado", Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            item {
                if (closed) {
                    Banner("Mes cerrado: sus gastos y pagos quedan protegidos de cambios de reglas.", BannerKind.OK)
                    TextButton(onClick = { repo.reopenMonth(groupId, month) }) { Text("Reabrir mes") }
                } else {
                    Button(onClick = { confirmClose = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                        Text("Confirmar cierre de ${monthLabel(month)}")
                    }
                }
            }
        }
    }

    recording?.let { t ->
        var status by remember(t) { mutableStateOf(PaymentStatus.PAID) }
        var partial by remember(t) { mutableStateOf<Long?>(null) }
        AlertDialog(
            onDismissRequest = { recording = null },
            title = { Text("Anotar pago") },
            text = {
                Column(Modifier.dialogBody(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("${names[t.fromId]} → ${names[t.toId]}: ${Money.clp(t.amount)}")
                    Muted("Solo se registra; la app no mueve dinero.")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PaymentStatus.entries.forEach { s ->
                            FilterChip(selected = status == s, onClick = { status = s }, label = { Text(s.label) })
                        }
                    }
                    if (status == PaymentStatus.PARTIAL) MoneyField(partial, { partial = it }, "Monto pagado", Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    enabled = status != PaymentStatus.PARTIAL || ((partial ?: 0) in 1 until t.amount),
                    onClick = {
                        val date = if (today().take(7) == month) today() else "$month-${YearMonth.parse(month).lengthOfMonth()}"
                        repo.upsertPayment(
                            Payment(groupId = groupId, fromId = t.fromId, toId = t.toId, amount = t.amount,
                                paidAmount = partial ?: 0, date = date, status = status)
                        )
                        recording = null
                    },
                ) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { recording = null }) { Text("Cancelar") } },
        )
    }

    if (confirmClose) {
        val pending = balances.sumOf { maxOf(0L, it.balance) }
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text("¿Cerrar ${monthLabel(month)}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AmountRow("Gastos del mes", monthExpenses.sumOf { it.total })
                    AmountRow("Saldo pendiente", pending, strong = true)
                    Muted(if (pending > 0) "Quedan saldos sin pagar; seguirán visibles en el resumen del grupo."
                    else "Todos los saldos están en cero.")
                    Muted("Al cerrar, los gastos de este mes no cambian con ediciones ni reglas en bloque.")
                }
            },
            confirmButton = { Button(onClick = { repo.closeMonth(groupId, month); confirmClose = false }) { Text("Cerrar mes") } },
            dismissButton = { TextButton(onClick = { confirmClose = false }) { Text("Cancelar") } },
        )
    }
}
