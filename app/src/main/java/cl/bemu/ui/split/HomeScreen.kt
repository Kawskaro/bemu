package cl.bemu.ui.split

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cl.bemu.data.Receipt
import cl.bemu.data.ReceiptStatus
import cl.bemu.domain.GroupCalculator
import cl.bemu.domain.Money
import cl.bemu.domain.SplitCalculator
import cl.bemu.ui.common.ActionCard
import cl.bemu.ui.common.AvatarStack
import cl.bemu.ui.common.HowItWorks
import cl.bemu.ui.common.Muted
import cl.bemu.ui.common.PillTone
import cl.bemu.ui.common.SectionCard
import cl.bemu.ui.common.StatusPill
import cl.bemu.ui.common.appState
import cl.bemu.ui.common.rememberRepo
import cl.bemu.ui.theme.Brand
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    onNewSplit: () -> Unit,
    onOpenReceipt: (String, Boolean) -> Unit,
    onGroups: () -> Unit,
    onOpenGroup: (String) -> Unit,
) {
    val state = appState()
    val repo = rememberRepo()
    var discarding by remember { mutableStateOf<Receipt?>(null) }
    val receipts = state.receipts.sortedByDescending { it.createdAt }
    val draft = receipts.firstOrNull { it.status == ReceiptStatus.DRAFT && (it.lines.isNotEmpty() || it.merchant.isNotBlank()) }
    val isEmpty = receipts.isEmpty() && state.groups.isEmpty()

    LazyColumn(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Brand),
                    contentAlignment = Alignment.Center,
                ) { Text("B", color = Color.White, fontWeight = FontWeight.Black, fontSize = 22.sp) }
                Column(Modifier.padding(start = 12.dp)) {
                    Text("Bemu", style = MaterialTheme.typography.headlineMedium, color = Brand)
                }
            }
            Muted("Fotografía una vez; divide al instante o súmalo a la cuenta del grupo.", Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(8.dp))
        }

        draft?.let { d ->
            item {
                val total = SplitCalculator.reconcile(d).computedTotal
                ActionCardDraft(d, total, onClick = { onOpenReceipt(d.id, false) })
            }
        }

        item {
            ActionCard(
                icon = Icons.Filled.Add,
                title = "Dividir una cuenta",
                subtitle = "Foto, galería o a mano. Sin crear cuenta.",
                onClick = onNewSplit,
                primary = true,
            )
        }
        item {
            ActionCard(
                icon = Icons.Filled.Home,
                title = "Mis grupos",
                subtitle = "Gastos del hogar, reglas y cierre del mes.",
                onClick = onGroups,
            )
        }

        if (isEmpty) {
            item { HowItWorks(Modifier.padding(top = 8.dp)) }
        }

        if (state.groups.isNotEmpty()) {
            item { SectionTitle("Tus grupos") }
            items(state.groups.take(3), key = { "g" + it.id }) { g ->
                val balances = GroupCalculator.balances(g, state.expenses, state.payments)
                val pending = balances.sumOf { maxOf(0L, it.balance) }
                SectionCard(Modifier.clickable { onOpenGroup(g.id) }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(g.name + if (g.cloud) "  ☁" else "", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            AvatarStack(g.members.map { it.name })
                        }
                        if (pending == 0L) StatusPill("Al día", PillTone.BRAND)
                        else StatusPill("${Money.clp(pending)} por saldar", PillTone.CAUTION)
                    }
                }
            }
        }

        val recent = receipts.filter { it.id != draft?.id }
        if (recent.isNotEmpty()) {
            item { SectionTitle("Recientes") }
            items(recent.take(15), key = { "r" + it.id }) { r ->
                val finished = r.status == ReceiptStatus.FINISHED
                val total = SplitCalculator.reconcile(r).computedTotal
                val groupName = state.groups.find { it.id == r.savedGroupId }?.name
                SectionCard(Modifier.clickable { onOpenReceipt(r.id, finished) }) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.merchant.ifBlank { "Boleta sin nombre" }, style = MaterialTheme.typography.titleSmall)
                            Muted(buildString {
                                append(shortDate(r))
                                if (r.people.isNotEmpty()) append(" · ${r.people.size} personas")
                                if (groupName != null) append(" · $groupName")
                            })
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Money.clp(total), style = MaterialTheme.typography.titleMedium)
                            if (finished) StatusPill("Dividida", PillTone.BRAND)
                            else StatusPill("Borrador", PillTone.CAUTION)
                        }
                    }
                    if (!finished) {
                        TextButton(onClick = { discarding = r }) {
                            Text("Descartar borrador", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    discarding?.let { r ->
        AlertDialog(
            onDismissRequest = { discarding = null },
            title = { Text("¿Descartar este borrador?") },
            text = { Text("Se borran la boleta “${r.merchant.ifBlank { "sin nombre" }}” y su foto. No se puede deshacer.") },
            confirmButton = {
                TextButton(onClick = { repo.deleteReceipt(r.id); discarding = null }) {
                    Text("Descartar", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { discarding = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))
}

/** Tarjeta "Continuar" para el último borrador: retomar es lo más probable al abrir la app. */
@Composable
private fun ActionCardDraft(r: Receipt, total: Long, onClick: () -> Unit) {
    SectionCard(Modifier.clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                StatusPill("Continuar donde quedaste", PillTone.CAUTION)
                Spacer(Modifier.height(6.dp))
                Text(r.merchant.ifBlank { "Boleta sin nombre" }, style = MaterialTheme.typography.titleMedium)
                Muted("${r.lines.size} productos" + if (r.people.isNotEmpty()) " · ${r.people.size} personas" else "")
            }
            Text(Money.clp(total), style = MaterialTheme.typography.titleLarge, color = Brand)
        }
    }
}

private val dateFormat = SimpleDateFormat("d MMM", Locale.forLanguageTag("es-CL"))

private fun shortDate(r: Receipt): String =
    r.date.takeIf { it.length == 10 }?.let { iso ->
        runCatching { dateFormat.format(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(iso)!!) }.getOrNull()
    } ?: dateFormat.format(Date(r.createdAt))
