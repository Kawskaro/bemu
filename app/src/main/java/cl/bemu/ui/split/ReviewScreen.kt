package cl.bemu.ui.split

import android.graphics.BitmapFactory
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import cl.bemu.data.Charge
import cl.bemu.data.ChargeMethod
import cl.bemu.data.ChargeType
import cl.bemu.data.Receipt
import cl.bemu.data.ReceiptLine
import cl.bemu.domain.Money
import cl.bemu.domain.SplitCalculator
import cl.bemu.ui.common.AmountRow
import cl.bemu.ui.common.AppScaffold
import cl.bemu.ui.common.Banner
import cl.bemu.ui.common.BannerKind
import cl.bemu.ui.common.MoneyField
import cl.bemu.ui.common.Muted
import cl.bemu.ui.common.NumberField
import cl.bemu.ui.common.SectionCard
import cl.bemu.ui.common.appState
import cl.bemu.ui.common.rememberRepo
import cl.bemu.ui.theme.Caution
import cl.bemu.ui.theme.CautionSoft
import cl.bemu.ui.theme.Warn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ReviewScreen(id: String, onBack: () -> Unit, onContinue: () -> Unit) {
    val repo = rememberRepo()
    val receipt = appState().receipts.find { it.id == id } ?: return
    val rec = SplitCalculator.reconcile(receipt)
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    fun update(block: (Receipt) -> Receipt) = repo.updateReceipt(id, block)
    fun updateLine(lineId: String, block: (ReceiptLine) -> ReceiptLine) =
        update { r -> r.copy(lines = r.lines.map { if (it.id == lineId) block(it) else it }) }

    AppScaffold(
        title = "Revisar boleta",
        onBack = onBack,
        bottomBar = {
            Surface(shadowElevation = 8.dp, color = MaterialTheme.colorScheme.background) {
                Column(Modifier.navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Banner(rec.message, if (rec.ok) BannerKind.OK else BannerKind.ERROR)
                    Button(
                        onClick = { focusManager.clearFocus(); onContinue() },
                        enabled = rec.ok,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Continuar: personas y reparto") }
                }
            }
        },
    ) { mod ->
        LazyColumn(
            mod.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { cl.bemu.ui.common.StepHeader(1) }
            item {
                SectionCard {
                    receipt.imagePath?.let { ReceiptPhoto(it) }
                    OutlinedTextField(
                        value = receipt.merchant,
                        onValueChange = { v -> update { it.copy(merchant = v) } },
                        label = { Text("Comercio o concepto") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = receipt.date,
                        onValueChange = { v -> update { it.copy(date = v) } },
                        label = { Text("Fecha (aaaa-mm-dd)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Productos (${receipt.lines.size})", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (rec.lowConfidenceLineIds.isNotEmpty()) {
                        Text("${rec.lowConfidenceLineIds.size} por revisar", color = Caution, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            if (receipt.imagePath != null && receipt.lines.isEmpty()) {
                item {
                    Banner(
                        "No encontramos productos en la foto. Prueba con buena luz, la boleta completa y sin arrugas, " +
                            "o agrégalos con “+ Agregar línea”.",
                        BannerKind.WARN,
                    )
                }
            }

            items(receipt.lines, key = { it.id }) { line ->
                LineEditor(
                    line = line,
                    suspicious = line.id in rec.suspiciousLineIds,
                    onChange = { block -> updateLine(line.id, block) },
                    onDelete = { update { r -> r.copy(lines = r.lines.filterNot { it.id == line.id }) } },
                )
            }

            item {
                OutlinedButton(
                    onClick = { update { it.copy(lines = it.lines + ReceiptLine(description = "", unitPrice = 0)) } },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("+ Agregar línea") }
            }

            item { ChargesEditor(receipt, ::update) }

            item {
                SectionCard {
                    Text("Comparar con la boleta", style = MaterialTheme.typography.titleMedium)
                    AmountRow("Suma de productos", rec.sumNet)
                    if (rec.chargesTotal != 0L) AmountRow("Cargos y descuentos", rec.chargesTotal)
                    AmountRow("Total calculado", rec.computedTotal, strong = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MoneyField(
                            value = receipt.printedSubtotal,
                            onChange = { v -> update { it.copy(printedSubtotal = v) } },
                            label = "Subtotal impreso",
                            modifier = Modifier.weight(1f),
                            isError = rec.subtotalOk == false,
                        )
                        MoneyField(
                            value = receipt.printedTotal,
                            onChange = { v -> update { it.copy(printedTotal = v) } },
                            label = "Total impreso",
                            modifier = Modifier.weight(1f),
                            isError = rec.totalDiff != null && rec.totalDiff != 0L,
                        )
                    }
                    if (rec.subtotalOk == false) {
                        Muted("El subtotal impreso no coincide con la suma de productos (${Money.clp(rec.sumNet)}).")
                    }
                    if (receipt.printedTotal == null) {
                        // Toda la fila marca la casilla, no solo el cuadrito.
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().toggleable(
                                value = receipt.noPrintedTotalAck,
                                role = Role.Checkbox,
                                onValueChange = { c -> update { it.copy(noPrintedTotalAck = c) } },
                            ),
                        ) {
                            Checkbox(checked = receipt.noPrintedTotalAck, onCheckedChange = null)
                            Text("La boleta no trae total impreso; revisé las líneas.", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            item { Spacer(Modifier.width(1.dp)) }
        }
    }
}

@Composable
private fun LineEditor(
    line: ReceiptLine,
    suspicious: Boolean,
    onChange: ((ReceiptLine) -> ReceiptLine) -> Unit,
    onDelete: () -> Unit,
) {
    val border = when {
        suspicious -> BorderStroke(2.dp, Warn)
        line.lowConfidence -> BorderStroke(1.5.dp, Caution)
        else -> null
    }
    var expanded by remember { mutableStateOf(line.description.isBlank() || line.unitPrice == 0L) }
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = if (line.lowConfidence || suspicious) CautionSoft else Color.White),
        border = border,
        modifier = Modifier.fillMaxWidth().animateContentSize(),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(line.description.ifBlank { "Nueva línea" }, style = MaterialTheme.typography.titleSmall)
                    val qty = if (line.quantity != 1.0) "${SplitCalculator.fmtWeight(line.quantity)} × ${Money.clp(line.unitPrice)}" else ""
                    val disc = if (line.discount > 0) "  dcto. ${Money.clp(line.discount)}" else ""
                    if (qty.isNotEmpty() || disc.isNotEmpty()) Muted(qty + disc)
                }
                Text(Money.clp(line.net), style = MaterialTheme.typography.titleMedium)
            }
            if (suspicious) {
                Text("Este monto podría explicar la diferencia con el total. Revísalo con la foto.", color = Warn,
                    style = MaterialTheme.typography.bodySmall)
            } else if (line.lowConfidence) {
                Text("Lectura dudosa: confirma con la foto.", color = Caution, style = MaterialTheme.typography.bodySmall)
            }
            if (expanded) {
                OutlinedTextField(
                    value = line.description,
                    onValueChange = { v -> onChange { it.copy(description = v) } },
                    label = { Text("Descripción") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumberField(
                        value = line.quantity,
                        onChange = { v -> if (v != null && v > 0) onChange { it.copy(quantity = v, lowConfidence = false) } },
                        label = "Cantidad",
                        modifier = Modifier.weight(0.8f),
                    )
                    MoneyField(
                        // Una línea nueva parte con el campo vacío (no "0"), para que lo escrito no quede pegado a un cero.
                        value = line.unitPrice.takeIf { it > 0 },
                        onChange = { v -> onChange { it.copy(unitPrice = v ?: 0, lowConfidence = false) } },
                        label = "Precio unitario",
                        modifier = Modifier.weight(1.2f),
                    )
                }
                MoneyField(
                    value = line.discount.takeIf { it > 0 },
                    onChange = { v -> onChange { it.copy(discount = v ?: 0) } },
                    label = "Descuento de esta línea",
                    modifier = Modifier.fillMaxWidth(),
                )
                if (line.ocrText.isNotBlank()) Muted("Texto leído: “${line.ocrText}”")
                Row {
                    if (line.lowConfidence) {
                        TextButton(onClick = { onChange { it.copy(lowConfidence = false) } }) { Text("Está bien") }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onDelete) { Text("Eliminar línea", color = MaterialTheme.colorScheme.error) }
                }
            } else if (line.lowConfidence) {
                Row {
                    TextButton(onClick = { expanded = true }) { Text("Corregir") }
                    TextButton(onClick = { onChange { it.copy(lowConfidence = false) } }) { Text("Está bien") }
                }
            }
        }
    }
}

@Composable
private fun ChargesEditor(receipt: Receipt, update: ((Receipt) -> Receipt) -> Unit) {
    fun updateCharge(id: String, block: (Charge) -> Charge) =
        update { r -> r.copy(charges = r.charges.map { if (it.id == id) block(it) else it }) }

    SectionCard {
        Text("Propina, servicio y descuentos", style = MaterialTheme.typography.titleMedium)
        Muted("Se reparten entre quienes consumieron. Puedes cambiar el criterio antes de cerrar.")
        receipt.charges.forEach { c ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MoneyField(
                        value = c.amount,
                        onChange = { v -> updateCharge(c.id) { it.copy(amount = v ?: 0) } },
                        label = c.type.label,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { update { r -> r.copy(charges = r.charges.filterNot { it.id == c.id }) } }) {
                        Text("Quitar", color = MaterialTheme.colorScheme.error)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ChargeMethod.entries.forEach { m ->
                        FilterChip(
                            selected = c.method == m,
                            onClick = { updateCharge(c.id) { it.copy(method = m) } },
                            label = { Text(m.label) },
                        )
                    }
                }
            }
        }
        val sumNet = receipt.lines.sumOf { it.net }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            if (receipt.charges.none { it.type == ChargeType.TIP }) {
                FilterChip(selected = false, label = { Text("+ Propina 10%") }, onClick = {
                    update { it.copy(charges = it.charges + Charge(type = ChargeType.TIP, amount = Math.round(sumNet * 0.10))) }
                })
            }
            FilterChip(selected = false, label = { Text("+ Descuento") }, onClick = {
                update { it.copy(charges = it.charges + Charge(type = ChargeType.DISCOUNT, amount = 0)) }
            })
            FilterChip(selected = false, label = { Text("+ Otro cargo") }, onClick = {
                update { it.copy(charges = it.charges + Charge(type = ChargeType.SERVICE, amount = 0)) }
            })
        }
    }
}

@Composable
fun ReceiptPhoto(path: String) {
    var large by remember { mutableStateOf(false) }
    val bitmap by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 1400) sample *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
            }.getOrNull()
        }
    }
    bitmap?.let {
        Image(
            bitmap = it,
            contentDescription = "Foto de la boleta",
            contentScale = if (large) ContentScale.FillWidth else ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = if (large) 900.dp else 160.dp)
                .clip(RoundedCornerShape(12.dp))
                .clickable { large = !large },
        )
        Muted(if (large) "Toca la foto para achicarla." else "Toca la foto para verla completa.")
    }
}
