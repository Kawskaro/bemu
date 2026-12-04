package cl.boletajusta.ui.split

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import cl.boletajusta.data.Person
import cl.boletajusta.data.Receipt
import cl.boletajusta.data.ReceiptLine
import cl.boletajusta.domain.Money
import cl.boletajusta.domain.SplitCalculator
import cl.boletajusta.ui.common.AppScaffold
import cl.boletajusta.ui.common.Banner
import cl.boletajusta.ui.common.BannerKind
import cl.boletajusta.ui.common.MoneyField
import cl.boletajusta.ui.common.Muted
import cl.boletajusta.ui.common.SectionCard
import cl.boletajusta.ui.common.appState
import cl.boletajusta.ui.common.rememberRepo
import cl.boletajusta.ui.theme.Warn

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssignScreen(id: String, onBack: () -> Unit, onContinue: () -> Unit) {
    val repo = rememberRepo()
    val receipt = appState().receipts.find { it.id == id } ?: return
    val total = SplitCalculator.reconcile(receipt).computedTotal
    val result = SplitCalculator.compute(receipt)
    fun update(block: (Receipt) -> Receipt) = repo.updateReceipt(id, block)
    fun updateLine(lineId: String, block: (ReceiptLine) -> ReceiptLine) =
        update { r -> r.copy(lines = r.lines.map { if (it.id == lineId) block(it) else it }) }

    // Con un solo pagador, su pago sigue al total si se corrigió la boleta.
    LaunchedEffect(total, receipt.payers.size) {
        if (receipt.payers.size == 1 && receipt.payers.values.first() != total) {
            update { it.copy(payers = mapOf(it.payers.keys.first() to total)) }
        }
    }

    var mixed by remember { mutableStateOf(receipt.payers.size > 1) }
    val unassigned = receipt.lines.count { line -> line.shares.none { it.value > 0 } }

    AppScaffold(
        title = "Personas y reparto",
        onBack = onBack,
        bottomBar = {
            Surface(shadowElevation = 8.dp, color = MaterialTheme.colorScheme.background) {
                Column(Modifier.navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    result.errors.firstOrNull()?.let { Banner(it, BannerKind.WARN) }
                    Button(
                        onClick = {
                            update { it.copy(status = cl.boletajusta.data.ReceiptStatus.FINISHED) }
                            onContinue()
                        },
                        enabled = result.canFinish,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Ver resultado") }
                }
            }
        },
    ) { mod ->
        LazyColumn(
            mod.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SectionCard {
                    Text("¿Quiénes participan?", style = MaterialTheme.typography.titleMedium)
                    Muted("Nombres temporales: nadie necesita cuenta.")
                    PeopleEditor(receipt.people,
                        onAdd = { name -> update { it.copy(people = it.people + Person(name = name)) } },
                        onRemove = { p ->
                            update { r ->
                                r.copy(
                                    people = r.people.filterNot { it.id == p.id },
                                    payers = r.payers - p.id,
                                    lines = r.lines.map { l -> l.copy(shares = l.shares - p.id) },
                                )
                            }
                        })
                }
            }

            if (receipt.people.isNotEmpty()) {
                item {
                    SectionCard {
                        Text("¿Quién pagó?", style = MaterialTheme.typography.titleMedium)
                        Muted("Pagar no significa consumir: cada quien paga lo suyo al final.")
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Pago entre varias personas", modifier = Modifier.weight(1f))
                            Switch(checked = mixed, onCheckedChange = { mixed = it })
                        }
                        if (!mixed) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                receipt.people.forEach { p ->
                                    FilterChip(
                                        selected = receipt.payers.keys == setOf(p.id),
                                        onClick = { update { it.copy(payers = mapOf(p.id to total)) } },
                                        label = { Text(p.name) },
                                    )
                                }
                            }
                        } else {
                            receipt.people.forEach { p ->
                                MoneyField(
                                    value = receipt.payers[p.id],
                                    onChange = { v ->
                                        update { r ->
                                            r.copy(payers = if (v == null || v == 0L) r.payers - p.id else r.payers + (p.id to v))
                                        }
                                    },
                                    label = "Pagó ${p.name}",
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            val paid = receipt.payers.values.sum()
                            val diff = total - paid
                            if (diff != 0L) {
                                Text(
                                    if (diff > 0) "Faltan ${Money.clp(diff)} por asignar a pagadores." else "Los pagos superan el total en ${Money.clp(-diff)}.",
                                    color = Warn,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }

                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("¿Quién consumió qué?", style = MaterialTheme.typography.titleMedium)
                            Muted(if (unassigned > 0) "$unassigned línea(s) sin asignar" else "Todas las líneas asignadas")
                        }
                        TextButton(onClick = {
                            update { r ->
                                r.copy(lines = r.lines.map { l ->
                                    if (l.shares.isEmpty()) l.copy(shares = r.people.associate { it.id to 1.0 }) else l
                                })
                            }
                        }) { Text("Resto: todos") }
                    }
                }

                items(receipt.lines, key = { it.id }) { line ->
                    LineAssignCard(line, receipt.people) { block -> updateLine(line.id, block) }
                }

                item {
                    SectionCard {
                        Text("Vista rápida", style = MaterialTheme.typography.titleMedium)
                        result.persons.forEach { p ->
                            Row(Modifier.fillMaxWidth()) {
                                Text(p.person.name, modifier = Modifier.weight(1f))
                                Text(Money.clp(p.total))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeopleEditor(people: List<Person>, onAdd: (String) -> Unit, onRemove: (Person) -> Unit) {
    var name by remember { mutableStateOf("") }
    fun submit() {
        val n = name.trim()
        if (n.isNotEmpty() && people.none { it.name.equals(n, ignoreCase = true) }) onAdd(n)
        name = ""
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        people.forEach { p ->
            InputChip(
                selected = false,
                onClick = { onRemove(p) },
                label = { Text(p.name) },
                trailingIcon = { Text("×") },
            )
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Nombre") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.weight(1f),
        )
        FilledTonalButton(onClick = { submit() }) { Text("Agregar") }
    }
    if (people.isNotEmpty()) Muted("Toca un nombre para quitarlo.")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineAssignCard(line: ReceiptLine, people: List<Person>, onChange: ((ReceiptLine) -> ReceiptLine) -> Unit) {
    val hasFractions = line.shares.values.any { it != 1.0 && it > 0 }
    var byParts by remember(line.id) { mutableStateOf(hasFractions) }
    val everyone = people.isNotEmpty() && people.all { (line.shares[it.id] ?: 0.0) > 0 }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(line.description.ifBlank { "Producto" }, style = MaterialTheme.typography.titleSmall)
                if (line.quantity != 1.0) Muted("${SplitCalculator.fmtWeight(line.quantity)} unidades")
            }
            Text(Money.clp(line.net), style = MaterialTheme.typography.titleMedium)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = everyone && !byParts,
                onClick = { onChange { it.copy(shares = people.associate { p -> p.id to 1.0 }) }; byParts = false },
                label = { Text("Todos") },
            )
            if (!byParts) {
                people.forEach { p ->
                    val on = (line.shares[p.id] ?: 0.0) > 0
                    FilterChip(
                        selected = on,
                        onClick = {
                            onChange { l -> l.copy(shares = if (on) l.shares - p.id else l.shares + (p.id to 1.0)) }
                        },
                        label = { Text(p.name) },
                    )
                }
            }
            AssistChip(onClick = { byParts = !byParts }, label = { Text(if (byParts) "Listo" else "Por unidades/partes") })
        }
        if (byParts) {
            Muted(
                if (line.quantity > 1) "Indica cuántas unidades consumió cada persona (total: ${SplitCalculator.fmtWeight(line.quantity)})."
                else "Indica la parte de cada persona (ej.: 2 y 1 = dos tercios y un tercio)."
            )
            people.forEach { p ->
                val v = line.shares[p.id] ?: 0.0
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        onChange { l ->
                            val nv = (v - 1).coerceAtLeast(0.0)
                            l.copy(shares = if (nv == 0.0) l.shares - p.id else l.shares + (p.id to nv))
                        }
                    }) { Text("−", style = MaterialTheme.typography.titleLarge) }
                    Text(SplitCalculator.fmtWeight(v), modifier = Modifier.width(32.dp), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { onChange { l -> l.copy(shares = l.shares + (p.id to v + 1)) } }) {
                        Text("+", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
            val sum = line.shares.values.sum()
            if (line.quantity > 1 && line.quantity == Math.floor(line.quantity) && sum > 0 && sum != line.quantity) {
                Text(
                    "Asignaste ${SplitCalculator.fmtWeight(sum)} de ${SplitCalculator.fmtWeight(line.quantity)} unidades; se reparte en proporción.",
                    color = Warn, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
