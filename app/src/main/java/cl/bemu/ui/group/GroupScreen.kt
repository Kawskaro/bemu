package cl.bemu.ui.group

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import cl.bemu.data.CloudSync
import kotlinx.coroutines.launch
import cl.bemu.data.Group
import cl.bemu.data.Member
import cl.bemu.data.Rule
import cl.bemu.data.SplitMethod
import cl.bemu.domain.BulkStatus
import cl.bemu.domain.GroupCalculator
import cl.bemu.domain.Money
import cl.bemu.ui.common.AppScaffold
import cl.bemu.ui.common.dialogBody
import cl.bemu.ui.common.Banner
import cl.bemu.ui.common.BannerKind
import cl.bemu.ui.common.Muted
import cl.bemu.ui.common.NumberField
import cl.bemu.ui.common.SectionCard
import cl.bemu.ui.common.appState
import cl.bemu.ui.common.monthLabel
import cl.bemu.ui.common.rememberRepo
import cl.bemu.ui.common.today
import cl.bemu.ui.theme.AmountStyle
import cl.bemu.ui.theme.Brand
import cl.bemu.ui.theme.Caution
import cl.bemu.ui.theme.Warn
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupScreen(
    id: String,
    onBack: () -> Unit,
    onAddExpense: () -> Unit,
    onEditExpense: (String) -> Unit,
    onScan: () -> Unit,
    onOpenReceipt: (String) -> Unit,
    onClose: () -> Unit,
) {
    val state = appState()
    val group = state.groups.find { it.id == id } ?: return
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Resumen", "Gastos", "Reglas", "Miembros", "Actividad")

    val context = LocalContext.current
    val syncStatus by remember { CloudSync.get(context) }.status.collectAsState()

    AppScaffold(title = group.name, onBack = onBack) { mod ->
        Column(mod.fillMaxSize()) {
            if (group.cloud) {
                val st = syncStatus[group.id]
                Muted(
                    "☁ " + (st?.label ?: "Conectando…"),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }
            PrimaryScrollableTabRow(selectedTabIndex = tab, edgePadding = 12.dp, containerColor = MaterialTheme.colorScheme.background) {
                tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
            }
            when (tab) {
                0 -> SummaryTab(group, onAddExpense, onScan, onClose)
                1 -> ExpensesTab(group, onEditExpense, onOpenReceipt)
                2 -> RulesTab(group)
                3 -> MembersTab(group)
                else -> ActivityTab(group)
            }
        }
    }
}

@Composable
private fun SummaryTab(group: Group, onAddExpense: () -> Unit, onScan: () -> Unit, onClose: () -> Unit) {
    val state = appState()
    val balances = GroupCalculator.balances(group, state.expenses, state.payments)
    val transfers = GroupCalculator.suggestedTransfers(balances)
    val names = group.members.associate { it.id to it.name }
    val recent = state.expenses.filter { it.groupId == group.id }.sortedByDescending { it.date }.take(5)

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onAddExpense, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("+ Gasto rápido") }
                OutlinedButton(onClick = onScan, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("Escanear boleta") }
            }
        }
        item {
            SectionCard {
                Text("Saldo de cada persona", style = MaterialTheme.typography.titleMedium)
                if (group.members.isEmpty()) Muted("Agrega miembros en la pestaña Miembros.")
                balances.forEach { b ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        cl.bemu.ui.common.PersonAvatar(b.member.name, 36.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(b.member.name, style = MaterialTheme.typography.titleSmall)
                            Muted("Pagó ${Money.clp(b.contributed)} · le corresponde ${Money.clp(b.consumed)}")
                        }
                        Text(
                            when {
                                b.balance > 0 -> "le deben ${Money.clp(b.balance)}"
                                b.balance < 0 -> "debe ${Money.clp(-b.balance)}"
                                else -> "al día"
                            },
                            color = when { b.balance > 0 -> Brand; b.balance < 0 -> Warn; else -> MaterialTheme.colorScheme.onSurfaceVariant },
                        )
                    }
                }
            }
        }
        if (transfers.isNotEmpty()) {
            item {
                SectionCard {
                    Text("Transferencias sugeridas", style = MaterialTheme.typography.titleMedium)
                    transfers.forEach { t ->
                        Row(Modifier.fillMaxWidth()) {
                            Text("${names[t.fromId]} → ${names[t.toId]}", modifier = Modifier.weight(1f))
                            Text(Money.clp(t.amount), style = AmountStyle)
                        }
                    }
                    Muted("Anota los pagos en el cierre mensual.")
                }
            }
        }
        item {
            OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                Text("Cierre mensual y pagos")
            }
        }
        if (recent.isNotEmpty()) {
            item { Text("Actividad reciente", style = MaterialTheme.typography.titleMedium) }
            items(recent, key = { it.id }) { e ->
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(e.concept)
                        Muted("${e.date} · ${e.category} · pagó ${e.payers.keys.joinToString { names[it] ?: "?" }}")
                    }
                    Text(Money.clp(e.total))
                }
            }
        }
    }
}

@Composable
private fun ExpensesTab(group: Group, onEdit: (String) -> Unit, onOpenReceipt: (String) -> Unit) {
    val state = appState()
    val names = group.members.associate { it.id to it.name }
    val byMonth = state.expenses.filter { it.groupId == group.id }.sortedByDescending { it.date }.groupBy { it.month }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (byMonth.isEmpty()) item { Muted("Aún no hay gastos. Agrega uno o guarda una boleta dividida.") }
        byMonth.forEach { (month, list) ->
            item(key = "m$month") {
                val closed = month in group.closedMonths
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text(monthLabel(month), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text((if (closed) "Cerrado · " else "") + Money.clp(list.sumOf { it.total }),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(list, key = { it.id }) { e ->
                val locked = e.month in group.closedMonths || e.settled
                SectionCard(Modifier.clickable {
                    if (e.receiptId != null && state.receipts.any { it.id == e.receiptId }) onOpenReceipt(e.receiptId) else onEdit(e.id)
                }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.concept, style = MaterialTheme.typography.titleSmall)
                            Muted("${e.date} · ${e.category} · ${e.method.label}")
                            Muted("Pagó: " + e.payers.entries.joinToString { "${names[it.key] ?: "?"} ${Money.clp(it.value)}" })
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(Money.clp(e.total), style = MaterialTheme.typography.titleMedium)
                            if (locked) Text(if (e.settled) "Liquidado" else "Mes cerrado", color = Caution,
                                style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (e.receiptId != null) TextButton(onClick = { onEdit(e.id) }) { Text("Ver reparto del gasto") }
                }
            }
        }
    }
}


@Composable
private fun RulesTab(group: Group) {
    val state = appState()
    val repo = rememberRepo()
    val rules = state.rules.filter { it.groupId == group.id }.sortedWith(compareBy({ it.category }, { it.effectiveFrom }))
    var editing by remember { mutableStateOf<Rule?>(null) }
    var preview by remember { mutableStateOf<Rule?>(null) }
    val names = group.members.associate { it.id to it.name }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Muted("Cada categoría puede dividirse distinto: arriendo en partes iguales, internet por porcentaje, supermercado por consumo.")
        }
        item {
            Button(
                onClick = { editing = Rule(groupId = group.id, category = "", method = SplitMethod.EQUAL, effectiveFrom = today().take(7) + "-01") },
                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
            ) { Text("+ Nueva regla") }
        }
        items(rules, key = { it.id }) { r ->
            SectionCard {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text(r.category, style = MaterialTheme.typography.titleSmall)
                        Muted("${r.method.label} · desde ${r.effectiveFrom}")
                        if (r.method != SplitMethod.EQUAL && r.method != SplitMethod.ITEMS) {
                            Muted(r.weights.entries.joinToString { "${names[it.key] ?: "?"}: ${fmtWeight(it.value)}${r.method.weightLabel}" })
                        } else if (r.weights.isNotEmpty()) {
                            Muted("Entre: " + r.weights.keys.joinToString { names[it] ?: "?" })
                        }
                    }
                }
                Row {
                    TextButton(onClick = { editing = r }) { Text("Editar") }
                    TextButton(onClick = { preview = r }) { Text("Aplicar a gastos abiertos") }
                    TextButton(onClick = { repo.deleteRule(r.id) }) { Text("Eliminar", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }

    editing?.let { r ->
        RuleEditorDialog(group, r, onDismiss = { editing = null }, onSave = { saved ->
            repo.upsertRule(saved)
            editing = null
            preview = saved
        })
    }
    preview?.let { r -> BulkPreviewDialog(group, r, onDismiss = { preview = null }) }
}

private fun fmtWeight(v: Double) = cl.bemu.domain.SplitCalculator.fmtWeight(v)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleEditorDialog(group: Group, initial: Rule, onDismiss: () -> Unit, onSave: (Rule) -> Unit) {
    var category by remember { mutableStateOf(initial.category) }
    var method by remember { mutableStateOf(initial.method) }
    var weights by remember { mutableStateOf(initial.weights) }
    var from by remember { mutableStateOf(initial.effectiveFrom) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.category.isEmpty()) "Nueva regla" else "Editar regla") },
        text = {
            Column(Modifier.dialogBody(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(category, { category = it }, label = { Text("Categoría (ej.: Arriendo)") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Arriendo", "Internet", "Servicios", "Supermercado").forEach { c ->
                        FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c) })
                    }
                }
                Text("Método", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SplitMethod.entries.filter { it != SplitMethod.ITEMS }.forEach { m ->
                        FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m.label) })
                    }
                }
                WeightsEditor(group.members, method, weights) { weights = it }
                OutlinedTextField(from, { from = it }, label = { Text("Vigente desde (aaaa-mm-dd)") }, singleLine = true)
                Muted("Para usar consumo por ítems, escanea la boleta y guárdala en el grupo.")
            }
        },
        confirmButton = {
            Button(enabled = category.isNotBlank() && from.length == 10, onClick = {
                onSave(initial.copy(category = category.trim(), method = method, weights = weights.filterValues { it > 0 }, effectiveFrom = from))
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Edita a quién incluye una división y con qué peso (porcentaje, monto o días). */
@Composable
fun WeightsEditor(members: List<Member>, method: SplitMethod, weights: Map<String, Double>, onChange: (Map<String, Double>) -> Unit) {
    when (method) {
        SplitMethod.ITEMS -> Unit
        SplitMethod.EQUAL -> {
            Muted("Incluye a:")
            val all = weights.isEmpty()
            members.forEach { m ->
                val on = all || (weights[m.id] ?: 0.0) > 0
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = on, onCheckedChange = { c ->
                        val base = if (all) members.associate { it.id to 1.0 } else weights
                        onChange(if (c) base + (m.id to 1.0) else base - m.id)
                    })
                    Text(m.name)
                }
            }
        }
        else -> {
            members.forEach { m ->
                NumberField(
                    value = weights[m.id],
                    onChange = { v -> onChange(if (v == null || v <= 0) weights - m.id else weights + (m.id to v)) },
                    label = m.name,
                    suffix = method.weightLabel,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (method == SplitMethod.PERCENT) {
                val sum = weights.values.sum()
                Muted("Suma: ${fmtWeight(sum)}%" + if (sum != 100.0) " (debería ser 100%)" else "")
            }
        }
    }
}

@Composable
private fun BulkPreviewDialog(group: Group, rule: Rule, onDismiss: () -> Unit) {
    val state = appState()
    val repo = rememberRepo()
    val rows = GroupCalculator.bulkPreview(rule, group, state.expenses)
    val names = group.members.associate { it.id to it.name }
    val toUpdate = rows.count { it.status == BulkStatus.UPDATE }
    var done by remember { mutableStateOf<Int?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Vista previa: ${rule.category}") },
        text = {
            Column(Modifier.dialogBody(480.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (done != null) {
                    Banner("Se actualizaron $done gasto(s).", BannerKind.OK)
                    return@Column
                }
                if (rows.isEmpty()) {
                    Muted("No hay gastos de “${rule.category}” desde ${rule.effectiveFrom}. La regla se usará en gastos nuevos.")
                    return@Column
                }
                Muted("$toUpdate de ${rows.size} gasto(s) cambiarán. Los meses cerrados, gastos liquidados y repartos por ítems quedan protegidos.")
                rows.forEach { row ->
                    Column {
                        Row {
                            Text("${row.expense.date} · ${row.expense.concept}", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text(Money.clp(row.expense.total), style = MaterialTheme.typography.bodyMedium)
                        }
                        Text(row.status.label, style = MaterialTheme.typography.labelSmall,
                            color = when (row.status) { BulkStatus.UPDATE -> Brand; BulkStatus.UNCHANGED -> MaterialTheme.colorScheme.onSurfaceVariant; else -> Caution })
                        if (row.status == BulkStatus.UPDATE) {
                            Muted(group.members.joinToString { m ->
                                "${names[m.id]}: ${Money.clp(row.expense.shares[m.id] ?: 0)} → ${Money.clp(row.newShares[m.id] ?: 0)}"
                            })
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (done == null && toUpdate > 0) {
                Button(onClick = { done = repo.applyRuleInBulk(rule) }) { Text("Confirmar $toUpdate cambio(s)") }
            } else {
                Button(onClick = onDismiss) { Text("Listo") }
            }
        },
        dismissButton = { if (done == null && toUpdate > 0) TextButton(onClick = onDismiss) { Text("No aplicar") } },
    )
}

/** Compartir el grupo en la nube, el código de invitación y el estado de sincronización. */
@Composable
private fun CloudCard(group: Group, cloud: CloudSync, needsIdentity: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    SectionCard {
        if (!group.cloud) {
            Text("Compartir en la nube", style = MaterialTheme.typography.titleMedium)
            Muted("Los demás se unen con un código y ven y agregan gastos desde su teléfono. Sin cuentas ni contraseñas.")
            Button(enabled = !busy, onClick = {
                busy = true; error = null
                scope.launch {
                    try { cloud.publishGroup(group.id) } catch (e: Exception) { error = e.message ?: "No se pudo conectar." }
                    finally { busy = false }
                }
            }) { Text(if (busy) "Subiendo…" else "Compartir grupo") }
        } else {
            Text("Código de invitación", style = MaterialTheme.typography.titleMedium)
            Text(group.id, style = MaterialTheme.typography.headlineSmall, color = Brand)
            Button(onClick = {
                val text = "Únete a “${group.name}” en Bemu: Mis grupos → Unirse con un código → ${group.id}"
                context.startActivity(android.content.Intent.createChooser(
                    android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"; putExtra(android.content.Intent.EXTRA_TEXT, text)
                    }, "Invitar al grupo"))
            }) { Text("Invitar") }
            if (needsIdentity) Banner("Elige abajo quién eres en este grupo (“Soy yo”).", BannerKind.WARN)
        }
        error?.let { Banner(it, BannerKind.ERROR) }
    }
}

@Composable
private fun MembersTab(group: Group) {
    val repo = rememberRepo()
    val context = LocalContext.current
    val cloud = remember { CloudSync.get(context) }
    val myUid by cloud.uid.collectAsState()
    var newName by remember { mutableStateOf("") }
    var claiming by remember { mutableStateOf<Member?>(null) }
    val iAmLinked = group.cloud && myUid != null && group.members.any { it.uid == myUid }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (cloud.available) item { CloudCard(group, cloud, needsIdentity = group.cloud && !iAmLinked) }
        items(group.members, key = { it.id }) { m ->
            val isMe = group.cloud && m.uid != null && m.uid == myUid
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m.name + if (isMe) " (tú)" else "", style = MaterialTheme.typography.titleSmall)
                        Muted(when {
                            isMe -> "Vinculado a este teléfono"
                            m.uid != null -> "Miembro activo en otro teléfono"
                            m.guest -> "Invitado"
                            else -> "Miembro activo"
                        })
                    }
                    when {
                        group.cloud && m.uid == null && !iAmLinked -> TextButton(onClick = { claiming = m }) { Text("Soy yo") }
                        !group.cloud && m.guest -> TextButton(onClick = { claiming = m }) { Text("Reclamar identidad") }
                    }
                }
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(newName, { newName = it }, label = { Text("Nuevo miembro") }, singleLine = true, modifier = Modifier.weight(1f))
                Button(enabled = newName.isNotBlank() && group.members.none { it.name.equals(newName.trim(), true) }, onClick = {
                    repo.addMember(group.id, newName); newName = ""
                }) { Text("Agregar") }
            }
        }
        item {
            Muted("Al reclamar identidad, el invitado pasa a miembro activo y conserva su historial: no se duplican ni cambian montos.")
        }
    }

    claiming?.let { m ->
        var name by remember(m.id) { mutableStateOf(m.name) }
        AlertDialog(
            onDismissRequest = { claiming = null },
            title = { Text("¿Eres ${m.name}?") },
            text = {
                Column(Modifier.dialogBody(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Muted("Confirma para vincular todos los gastos de “${m.name}” a tu perfil. Los montos ya liquidados no cambian.")
                    OutlinedTextField(name, { name = it }, label = { Text("Nombre a mostrar") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    repo.claimMember(group.id, m.id, name, uid = if (group.cloud) myUid else null); claiming = null
                }) { Text("Confirmar") }
            },
            dismissButton = { TextButton(onClick = { claiming = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun ActivityTab(group: Group) {
    val state = appState()
    val events = state.audit.filter { it.groupId == group.id }.sortedByDescending { it.at }
    val fmt = remember { SimpleDateFormat("dd-MM-yyyy HH:mm", Locale.forLanguageTag("es-CL")) }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (events.isEmpty()) item { Muted("Sin actividad todavía.") }
        items(events, key = { it.id }) { ev ->
            Column {
                Row {
                    Text(ev.entity, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Muted(fmt.format(Date(ev.at)))
                }
                if (ev.before.isNotBlank()) Muted("Antes: ${ev.before}")
                if (ev.after.isNotBlank()) Muted(if (ev.before.isNotBlank()) "Después: ${ev.after}" else ev.after)
            }
        }
    }
}
