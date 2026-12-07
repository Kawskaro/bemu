package cl.bemu.ui.split

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import cl.bemu.data.Person
import cl.bemu.data.Receipt
import cl.bemu.data.ReceiptLine
import cl.bemu.domain.Money
import cl.bemu.domain.SplitCalculator
import cl.bemu.ui.common.AppScaffold
import cl.bemu.ui.common.Banner
import cl.bemu.ui.common.BannerKind
import cl.bemu.ui.common.MoneyField
import cl.bemu.ui.common.Muted
import cl.bemu.ui.common.PersonAvatar
import cl.bemu.ui.common.PersonRow
import cl.bemu.ui.common.SectionCard
import cl.bemu.ui.common.StepHeader
import cl.bemu.ui.common.appState
import cl.bemu.ui.common.rememberRepo
import cl.bemu.ui.theme.Brand
import cl.bemu.ui.theme.Warn

private enum class AssignMode { BY_ITEM, BY_PERSON }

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

    val focusManager = LocalFocusManager.current
    var mixed by remember { mutableStateOf(receipt.payers.size > 1) }
    var mode by rememberSaveable { mutableStateOf(AssignMode.BY_ITEM) }
    var focusPersonId by rememberSaveable { mutableStateOf<String?>(null) }
    val focusPerson = receipt.people.find { it.id == focusPersonId } ?: receipt.people.firstOrNull()
    val assigned = receipt.lines.count { line -> line.shares.any { it.value > 0 } }

    AppScaffold(
        title = "Personas y reparto",
        onBack = onBack,
        bottomBar = {
            Surface(shadowElevation = 8.dp, color = MaterialTheme.colorScheme.background) {
                Column(Modifier.navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    result.errors.firstOrNull()?.let { Banner(it, BannerKind.WARN) }
                    Button(
                        onClick = {
                            focusManager.clearFocus() // que el teclado no tape el resultado
                            update { it.copy(status = cl.bemu.data.ReceiptStatus.FINISHED) }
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
            item { StepHeader(2) }
            item {
                SectionCard {
                    Text("¿Quiénes participan?", style = MaterialTheme.typography.titleMedium)
                    Muted("Nombres temporales: nadie necesita cuenta. Puedes escribir varios separados por coma.")
                    PeopleEditor(receipt.people,
                        onAdd = { names ->
                            update { r -> r.copy(people = r.people + names.map { Person(name = it) }) }
                        },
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
                        Text("¿Quién pagó la cuenta?", style = MaterialTheme.typography.titleMedium)
                        Muted("Pagar no significa consumir: cada quien paga lo suyo al final.")
                        if (!mixed) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                receipt.people.forEach { p ->
                                    FilterChip(
                                        selected = receipt.payers.keys == setOf(p.id),
                                        onClick = { update { it.copy(payers = mapOf(p.id to total)) } },
                                        label = { Text(p.name) },
                                        leadingIcon = { PersonAvatar(p.name, 20.dp) },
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
                            val diff = total - receipt.payers.values.sum()
                            if (diff != 0L) {
                                Text(
                                    if (diff > 0) "Faltan ${Money.clp(diff)} por asignar a pagadores." else "Los pagos superan el total en ${Money.clp(-diff)}.",
                                    color = Warn,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Pagaron entre varias personas", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                            Switch(checked = mixed, onCheckedChange = { mixed = it })
                        }
                    }
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("¿Quién consumió qué?", style = MaterialTheme.typography.titleMedium)
                                Muted("$assigned de ${receipt.lines.size} productos asignados")
                            }
                            if (assigned < receipt.lines.size) {
                                TextButton(onClick = {
                                    update { r ->
                                        r.copy(lines = r.lines.map { l ->
                                            if (l.shares.isEmpty()) l.copy(shares = r.people.associate { it.id to 1.0 }) else l
                                        })
                                    }
                                }) { Text("Resto: todos") }
                            }
                        }
                        LinearProgressIndicator(
                            progress = { if (receipt.lines.isEmpty()) 0f else assigned / receipt.lines.size.toFloat() },
                            modifier = Modifier.fillMaxWidth(),
                            color = Brand,
                        )
                        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                            SegmentedButton(
                                selected = mode == AssignMode.BY_ITEM,
                                onClick = { mode = AssignMode.BY_ITEM },
                                shape = SegmentedButtonDefaults.itemShape(0, 2),
                            ) { Text("Por producto") }
                            SegmentedButton(
                                selected = mode == AssignMode.BY_PERSON,
                                onClick = { mode = AssignMode.BY_PERSON },
                                shape = SegmentedButtonDefaults.itemShape(1, 2),
                            ) { Text("Por persona") }
                        }
                    }
                }

                if (mode == AssignMode.BY_ITEM) {
                    items(receipt.lines, key = { it.id }) { line ->
                        LineAssignCard(line, receipt.people) { block -> updateLine(line.id, block) }
                    }
                } else if (focusPerson != null) {
                    item {
                        PersonPicker(receipt.people, focusPerson.id, result.persons.associate { it.person.id to it.total }) {
                            focusPersonId = it
                        }
                    }
                    item {
                        PersonItems(receipt, focusPerson,
                            onToggle = { line, on ->
                                updateLine(line.id) { l ->
                                    l.copy(shares = if (on) l.shares + (focusPerson.id to 1.0) else l.shares - focusPerson.id)
                                }
                            },
                            onNext = {
                                val i = receipt.people.indexOfFirst { it.id == focusPerson.id }
                                focusPersonId = receipt.people[(i + 1) % receipt.people.size].id
                            },
                        )
                    }
                }

                item {
                    SectionCard {
                        Text("Vista rápida", style = MaterialTheme.typography.titleMedium)
                        result.persons.forEach { p ->
                            PersonRow(p.person.name, trailing = {
                                Text(Money.clp(p.total), style = MaterialTheme.typography.titleSmall)
                            })
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeopleEditor(people: List<Person>, onAdd: (List<String>) -> Unit, onRemove: (Person) -> Unit) {
    var name by remember { mutableStateOf("") }
    val focus = LocalFocusManager.current
    fun submit() {
        val existing = people.map { it.name.lowercase() }.toMutableSet()
        val names = name.split(",", ";", "\n").map { it.trim() }.filter { it.isNotEmpty() }
            .filter { existing.add(it.lowercase()) }
        if (names.isNotEmpty()) onAdd(names)
        name = ""
    }
    if (people.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            people.forEach { p ->
                InputChip(
                    selected = false,
                    onClick = { onRemove(p) },
                    label = { Text(p.name) },
                    avatar = { PersonAvatar(p.name, 22.dp) },
                    trailingIcon = { Text("×") },
                )
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Nombre") },
            placeholder = { Text("Ana, Beto, Caro") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                // Con el campo vacío, "listo" cierra el teclado; si hay texto, agrega y sigue escribiendo.
                if (name.isBlank()) focus.clearFocus() else submit()
            }),
            modifier = Modifier.weight(1f),
        )
        FilledTonalButton(onClick = { submit() }) { Text("Agregar") }
    }
    if (people.isNotEmpty()) Muted("Toca un nombre para quitarlo.")
}

/** Selector de persona para el modo "Por persona", con lo que lleva cada una. */
@Composable
private fun PersonPicker(people: List<Person>, selectedId: String, totals: Map<String, Long>, onSelect: (String) -> Unit) {
    androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(people, key = { it.id }) { p ->
            val selected = p.id == selectedId
            Surface(
                onClick = { onSelect(p.id) },
                shape = RoundedCornerShape(16.dp),
                color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                border = if (selected) androidx.compose.foundation.BorderStroke(2.dp, Brand)
                         else androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    PersonAvatar(p.name, 36.dp)
                    Text(p.name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
                    Text(Money.clp(totals[p.id] ?: 0), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Lista de productos para que una persona marque lo que consumió. */
@Composable
private fun PersonItems(receipt: Receipt, person: Person, onToggle: (ReceiptLine, Boolean) -> Unit, onNext: () -> Unit) {
    val names = receipt.people.associate { it.id to it.name }
    SectionCard {
        Text("¿Qué consumió ${person.name}?", style = MaterialTheme.typography.titleMedium)
        Muted("Marca sus productos. Si lo compartió con otros, se reparte entre quienes lo marquen.")
        receipt.lines.forEach { line ->
            val on = (line.shares[person.id] ?: 0.0) > 0
            val others = line.shares.filter { it.key != person.id && it.value > 0 }.keys.mapNotNull { names[it] }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onToggle(line, !on) }
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(checked = on, onCheckedChange = { onToggle(line, it) })
                Column(Modifier.weight(1f)) {
                    Text(line.description.ifBlank { "Producto" }, style = MaterialTheme.typography.bodyLarge)
                    if (others.isNotEmpty()) Muted((if (on) "Compartido con " else "Lo tiene ") + others.joinToString())
                }
                Text(Money.clp(line.net), style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (receipt.people.size > 1) {
            TextButton(onClick = onNext, modifier = Modifier.align(Alignment.End)) { Text("Siguiente persona") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineAssignCard(line: ReceiptLine, people: List<Person>, onChange: ((ReceiptLine) -> ReceiptLine) -> Unit) {
    val hasFractions = line.shares.values.any { it != 1.0 && it > 0 }
    var byParts by remember(line.id) { mutableStateOf(hasFractions) }
    val everyone = people.isNotEmpty() && people.all { (line.shares[it.id] ?: 0.0) > 0 }
    val unassigned = line.shares.none { it.value > 0 }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(line.description.ifBlank { "Producto" }, style = MaterialTheme.typography.titleSmall)
                Muted(buildString {
                    if (line.quantity != 1.0) append("${SplitCalculator.fmtWeight(line.quantity)} unidades · ")
                    append(if (unassigned) "Sin asignar" else if (everyone) "Todos" else
                        "${line.shares.count { it.value > 0 }} persona(s)")
                })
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
                        leadingIcon = { PersonAvatar(p.name, 20.dp) },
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
                    PersonAvatar(p.name, 28.dp)
                    Text(p.name, modifier = Modifier.weight(1f).padding(start = 10.dp))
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
