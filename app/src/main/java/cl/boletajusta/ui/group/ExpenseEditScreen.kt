package cl.boletajusta.ui.group

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cl.boletajusta.data.Expense
import cl.boletajusta.data.SplitMethod
import cl.boletajusta.data.newId
import cl.boletajusta.domain.GroupCalculator
import cl.boletajusta.domain.Money
import cl.boletajusta.ui.common.AmountRow
import cl.boletajusta.ui.common.AppScaffold
import cl.boletajusta.ui.common.Banner
import cl.boletajusta.ui.common.BannerKind
import cl.boletajusta.ui.common.MoneyField
import cl.boletajusta.ui.common.Muted
import cl.boletajusta.ui.common.SectionCard
import cl.boletajusta.ui.common.appState
import cl.boletajusta.ui.common.rememberRepo
import cl.boletajusta.ui.common.today

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpenseEditScreen(groupId: String, expenseId: String?, onBack: () -> Unit) {
    val state = appState()
    val repo = rememberRepo()
    val group = state.groups.find { it.id == groupId } ?: return
    val existing = expenseId?.let { id -> state.expenses.find { it.id == id } }
    val members = group.members

    var concept by remember { mutableStateOf(existing?.concept ?: "") }
    var category by remember { mutableStateOf(existing?.category ?: "") }
    var date by remember { mutableStateOf(existing?.date ?: today()) }
    var total by remember { mutableStateOf(existing?.total) }
    var payers by remember { mutableStateOf(existing?.payers ?: emptyMap()) }
    var mixed by remember { mutableStateOf((existing?.payers?.size ?: 0) > 1) }
    var method by remember { mutableStateOf(existing?.method ?: SplitMethod.EQUAL) }
    var weights by remember { mutableStateOf(existing?.weights ?: emptyMap()) }
    var ruleId by remember { mutableStateOf(existing?.ruleId) }

    val locked = existing != null && (existing.month in group.closedMonths || existing.settled)
    val itemsBased = existing?.method == SplitMethod.ITEMS
    val readOnly = locked || itemsBased

    val categories = (state.rules.filter { it.groupId == groupId }.map { it.category } +
        listOf("Arriendo", "Internet", "Servicios", "Supermercado", "Salidas")).distinct()

    fun applyRuleFor(cat: String, d: String) {
        val rule = GroupCalculator.ruleFor(state.rules, groupId, cat, d)
        if (rule != null) {
            method = rule.method; weights = rule.weights; ruleId = rule.id
        } else {
            ruleId = null
        }
    }

    val t = total ?: 0
    val shares = if (itemsBased) existing.shares else GroupCalculator.shares(t, method, weights, members)
    val effectivePayers = if (!mixed && payers.size == 1) mapOf(payers.keys.first() to t) else payers
    val paidSum = effectivePayers.values.sum()
    val warning = GroupCalculator.weightWarning(t, method, weights)
    val errors = buildList {
        if (concept.isBlank()) add("Escribe un concepto.")
        if (t <= 0) add("Ingresa el monto.")
        if (effectivePayers.isEmpty()) add("Elige quién pagó.")
        else if (paidSum != t) add("Los pagos suman ${Money.clp(paidSum)} y el gasto es ${Money.clp(t)}.")
        if (shares.isEmpty() || shares.values.sum() != t) add("Define entre quiénes se reparte.")
        if (date.length != 10) add("Fecha en formato aaaa-mm-dd.")
        if (date.take(7) in group.closedMonths) add("${date.take(7)} está cerrado: reábrelo en el cierre mensual para agregar gastos.")
    }
    val rule = ruleId?.let { id -> state.rules.find { it.id == id } }

    AppScaffold(title = if (existing == null) "Gasto rápido" else "Gasto", onBack = onBack) { mod ->
        Column(
            mod.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (locked) Banner(
                if (existing.settled) "Gasto liquidado: está protegido. Quita la marca para editarlo."
                else "El mes ${existing.month} está cerrado: este gasto no se puede editar.",
                BannerKind.WARN,
            )
            if (itemsBased) Banner("Repartido por consumo de ítems desde una boleta. Para cambiar el reparto, edita la boleta y vuelve a guardarla.", BannerKind.OK)

            SectionCard {
                OutlinedTextField(concept, { concept = it }, label = { Text("Concepto (ej.: Arriendo diciembre)") },
                    singleLine = true, enabled = !readOnly, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(category, { category = it; applyRuleFor(it, date) }, label = { Text("Categoría") },
                    singleLine = true, enabled = !readOnly, modifier = Modifier.fillMaxWidth())
                if (!readOnly) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { c ->
                        FilterChip(selected = category == c, onClick = { category = c; applyRuleFor(c, date) }, label = { Text(c) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(date, { date = it; if (it.length == 10) applyRuleFor(category, it) },
                        label = { Text("Fecha") }, singleLine = true, enabled = !readOnly, modifier = Modifier.weight(1f))
                    if (readOnly) {
                        OutlinedTextField(Money.clp(t), {}, label = { Text("Monto") }, enabled = false, modifier = Modifier.weight(1f))
                    } else {
                        MoneyField(total, { total = it }, "Monto", Modifier.weight(1f))
                    }
                }
            }

            SectionCard {
                Text("¿Quién pagó?", style = MaterialTheme.typography.titleMedium)
                if (!readOnly) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Pago entre varias personas", modifier = Modifier.weight(1f))
                    Switch(checked = mixed, onCheckedChange = { mixed = it })
                }
                if (!mixed || readOnly) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        members.forEach { m ->
                            FilterChip(
                                selected = m.id in effectivePayers,
                                enabled = !readOnly,
                                onClick = { payers = mapOf(m.id to t) },
                                label = { Text(if (readOnly && m.id in effectivePayers) "${m.name} ${Money.clp(effectivePayers[m.id]!!)}" else m.name) },
                            )
                        }
                    }
                } else {
                    members.forEach { m ->
                        MoneyField(payers[m.id], { v -> payers = if (v == null || v == 0L) payers - m.id else payers + (m.id to v) },
                            "Pagó ${m.name}", Modifier.fillMaxWidth())
                    }
                }
            }

            SectionCard {
                Text("¿Cómo se reparte?", style = MaterialTheme.typography.titleMedium)
                if (rule != null && !itemsBased) Muted("Usando la regla de “${rule.category}” (desde ${rule.effectiveFrom}). Puedes cambiarla solo para este gasto.")
                if (!readOnly) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SplitMethod.entries.filter { it != SplitMethod.ITEMS }.forEach { m ->
                            FilterChip(selected = method == m, onClick = { method = m; weights = emptyMap() }, label = { Text(m.label) })
                        }
                    }
                    WeightsEditor(members, method, weights) { weights = it }
                    warning?.let { Muted(it) }
                }
                Text("Resultado", style = MaterialTheme.typography.titleSmall)
                members.forEach { m -> AmountRow(m.name, shares[m.id] ?: 0) }
            }

            if (!readOnly) {
                errors.firstOrNull()?.let { Banner(it, BannerKind.WARN) }
                Button(
                    enabled = errors.isEmpty(),
                    onClick = {
                        repo.upsertExpense(
                            Expense(
                                id = existing?.id ?: newId(),
                                groupId = groupId,
                                concept = concept.trim(),
                                category = category.trim().ifBlank { "General" },
                                date = date,
                                total = t,
                                payers = effectivePayers,
                                shares = shares,
                                method = method,
                                weights = weights,
                                ruleId = ruleId,
                                createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                            )
                        )
                        onBack()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Guardar gasto") }
            }

            if (existing != null && existing.month !in group.closedMonths) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { repo.setExpenseSettled(existing.id, !existing.settled) }) {
                        Text(if (existing.settled) "Quitar marca de liquidado" else "Marcar como liquidado")
                    }
                    if (!existing.settled) TextButton(onClick = { repo.deleteExpense(existing.id); onBack() }) {
                        Text("Eliminar", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}
