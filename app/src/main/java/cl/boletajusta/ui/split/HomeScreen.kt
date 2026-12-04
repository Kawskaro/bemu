package cl.boletajusta.ui.split

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cl.boletajusta.data.ReceiptStatus
import cl.boletajusta.domain.GroupCalculator
import cl.boletajusta.domain.Money
import cl.boletajusta.domain.SplitCalculator
import cl.boletajusta.ui.common.Muted
import cl.boletajusta.ui.common.SectionCard
import cl.boletajusta.ui.common.appState
import cl.boletajusta.ui.common.rememberRepo

@Composable
fun HomeScreen(
    onNewSplit: () -> Unit,
    onOpenReceipt: (String, Boolean) -> Unit,
    onGroups: () -> Unit,
    onOpenGroup: (String) -> Unit,
) {
    val state = appState()
    val repo = rememberRepo()

    LazyColumn(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Spacer(Modifier.height(24.dp))
            Text("Boleta Justa", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            Muted("Fotografía una vez; divide al instante o súmalo a la cuenta del grupo.")
            Spacer(Modifier.height(12.dp))
        }
        item {
            Button(
                onClick = onNewSplit,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text("Dividir una cuenta", style = MaterialTheme.typography.titleMedium) }
        }
        item {
            OutlinedButton(
                onClick = onGroups,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.primary),
            ) { Text("Mis grupos", style = MaterialTheme.typography.titleMedium) }
        }

        if (state.groups.isNotEmpty()) {
            item { Text("Grupos", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp)) }
            items(state.groups.take(3), key = { "g" + it.id }) { g ->
                val balances = GroupCalculator.balances(g, state.expenses, state.payments)
                val pending = balances.sumOf { maxOf(0L, it.balance) }
                SectionCard(Modifier.clickable { onOpenGroup(g.id) }) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(g.name, style = MaterialTheme.typography.titleMedium)
                        Text(if (pending == 0L) "Al día" else "${Money.clp(pending)} por saldar",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Muted(g.members.joinToString { it.name })
                }
            }
        }

        val receipts = state.receipts.sortedByDescending { it.createdAt }
        if (receipts.isNotEmpty()) {
            item { Text("Recientes", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp)) }
            items(receipts.take(15), key = { "r" + it.id }) { r ->
                val finished = r.status == ReceiptStatus.FINISHED
                val total = SplitCalculator.reconcile(r).computedTotal
                SectionCard(Modifier.clickable { onOpenReceipt(r.id, finished) }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.merchant.ifBlank { "Boleta sin nombre" }, style = MaterialTheme.typography.titleMedium)
                            Muted(
                                buildString {
                                    append(if (finished) "Dividida" else "Borrador")
                                    if (r.people.isNotEmpty()) append(" · ${r.people.size} personas")
                                    if (r.savedGroupId != null) {
                                        append(" · en ").append(state.groups.find { it.id == r.savedGroupId }?.name ?: "grupo")
                                    }
                                }
                            )
                        }
                        Text(Money.clp(total), style = MaterialTheme.typography.titleMedium)
                    }
                    if (!finished) {
                        TextButton(onClick = { repo.deleteReceipt(r.id) }, contentPadding = ButtonDefaults.TextButtonContentPadding) {
                            Text("Descartar borrador", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(32.dp)) }
    }
}
