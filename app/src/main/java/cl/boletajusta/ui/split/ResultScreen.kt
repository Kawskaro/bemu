package cl.boletajusta.ui.split

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import cl.boletajusta.data.Receipt
import cl.boletajusta.domain.Money
import cl.boletajusta.domain.PersonResult
import cl.boletajusta.domain.ShareFormatter
import cl.boletajusta.domain.SplitCalculator
import cl.boletajusta.domain.SplitResult
import cl.boletajusta.ui.common.AmountRow
import cl.boletajusta.ui.common.AppScaffold
import cl.boletajusta.ui.common.dialogBody
import cl.boletajusta.ui.common.Banner
import cl.boletajusta.ui.common.BannerKind
import cl.boletajusta.ui.common.Muted
import cl.boletajusta.ui.common.SectionCard
import cl.boletajusta.ui.common.appState
import cl.boletajusta.ui.common.rememberRepo
import cl.boletajusta.ui.theme.AmountStyle
import cl.boletajusta.ui.theme.Brand
import cl.boletajusta.ui.theme.Warn
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun ResultScreen(
    id: String,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onHome: () -> Unit,
    onOpenGroup: (String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val state = appState()
    val receipt = state.receipts.find { it.id == id } ?: return
    val result = SplitCalculator.compute(receipt)
    val names = receipt.people.associate { it.id to it.name }
    var showSave by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    AppScaffold(title = "Resultado", onBack = onBack, actions = { TextButton(onClick = onHome) { Text("Inicio") } }) { mod ->
        LazyColumn(
            mod.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column {
                    Text(receipt.merchant.ifBlank { "Boleta" }, style = MaterialTheme.typography.titleLarge)
                    Text(Money.clp(result.reconciliation.computedTotal), style = MaterialTheme.typography.headlineMedium, color = Brand)
                    Muted("${receipt.people.size} personas · ${receipt.lines.size} productos" +
                        if (receipt.date.isNotBlank()) " · ${receipt.date}" else "")
                }
            }
            if (!result.canFinish) {
                item {
                    Banner(result.errors.first(), BannerKind.ERROR)
                    TextButton(onClick = onEdit) { Text("Corregir la boleta") }
                }
                return@LazyColumn
            }

            item {
                SectionCard {
                    Text("Quién debe a quién", style = MaterialTheme.typography.titleMedium)
                    if (result.transfers.isEmpty()) Muted("Nadie debe transferir: cada uno pagó lo suyo.")
                    result.transfers.forEach { t ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${names[t.fromId]} → ${names[t.toId]}", modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyLarge)
                            Text(Money.clp(t.amount), style = AmountStyle)
                        }
                    }
                }
            }

            items(result.persons, key = { it.person.id }) { p -> PersonCard(p) }

            item {
                SectionCard {
                    Text("Cómo se calculó", style = MaterialTheme.typography.titleMedium)
                    result.criteria.forEach { Muted("• $it") }
                    Muted("Puedes cambiar el criterio de propina o descuentos en la revisión.")
                    TextButton(onClick = onEdit) { Text("Editar boleta o criterio") }
                }
            }

            item {
                ShareActions(
                    onShareText = { shareText(context, ShareFormatter.text(receipt, result)) },
                    onSharePage = { sharePage(context, receipt, result) },
                    onCopy = {
                        scope.launch {
                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("División", ShareFormatter.text(receipt, result))))
                        }
                        copied = true
                    },
                    copied = copied,
                )
            }

            item {
                val savedGroup = state.groups.find { it.id == receipt.savedGroupId }
                SectionCard {
                    if (savedGroup != null) {
                        Banner("Guardado en “${savedGroup.name}”. Si editas la boleta, vuelve a guardar para actualizarlo.", BannerKind.OK)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onOpenGroup(savedGroup.id) }) { Text("Ver grupo") }
                            TextButton(onClick = { showSave = true }) { Text("Actualizar en el grupo") }
                        }
                    } else {
                        Text("¿Esto se repite?", style = MaterialTheme.typography.titleMedium)
                        Muted("Guarda este gasto en la cuenta de tu grupo sin volver a escanear.")
                        Button(onClick = { showSave = true }, shape = RoundedCornerShape(14.dp)) { Text("Guardar también en un grupo") }
                    }
                }
            }
        }
    }

    if (showSave) {
        SaveToGroupDialog(receipt, onDismiss = { showSave = false }, onSaved = { gid -> showSave = false; onOpenGroup(gid) })
    }
}

@Composable
private fun PersonCard(p: PersonResult) {
    var open by remember { mutableStateOf(false) }
    SectionCard(Modifier.animateContentSize().clickable { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(p.person.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(Money.clp(p.total), style = AmountStyle)
        }
        Text(
            p.sentence(),
            style = MaterialTheme.typography.bodyMedium,
            color = if (p.balance < 0) Warn else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (open) {
            HorizontalDivider()
            p.items.forEach { AmountRow("${it.description} (${it.shareLabel})", it.amount) }
            p.chargeParts.forEach { (type, v) -> AmountRow(type.label, v) }
            AmountRow("Total", p.total, strong = true)
        } else {
            Muted("Toca para ver el detalle")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShareActions(onShareText: () -> Unit, onSharePage: () -> Unit, onCopy: () -> Unit, copied: Boolean) {
    SectionCard {
        Text("Compartir", style = MaterialTheme.typography.titleMedium)
        Muted("La página se abre en cualquier navegador: nadie necesita instalar la app ni registrarse.")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onShareText) { Text("Enviar resumen") }
            OutlinedButton(onClick = onSharePage) { Text("Enviar página con detalle") }
            TextButton(onClick = onCopy) { Text(if (copied) "Copiado ✓" else "Copiar") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SaveToGroupDialog(receipt: Receipt, onDismiss: () -> Unit, onSaved: (String) -> Unit) {
    val repo = rememberRepo()
    val state = appState()
    var groupId by remember { mutableStateOf(receipt.savedGroupId ?: state.groups.firstOrNull()?.id) }
    var newName by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Salidas") }
    val creating = groupId == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Guardar en un grupo") },
        text = {
            Column(Modifier.dialogBody(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.groups.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.groups.forEach { g ->
                            FilterChip(selected = groupId == g.id, onClick = { groupId = g.id }, label = { Text(g.name) })
                        }
                        FilterChip(selected = creating, onClick = { groupId = null }, label = { Text("+ Nuevo grupo") })
                    }
                }
                if (creating) {
                    OutlinedTextField(value = newName, onValueChange = { newName = it }, label = { Text("Nombre del grupo") }, singleLine = true)
                    Muted("Se crea con las personas de esta boleta como invitados.")
                } else {
                    Muted("Las personas se vinculan con miembros del mismo nombre; las nuevas se agregan como invitadas.")
                }
                OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Categoría") }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Salidas", "Supermercado", "Hogar").forEach { c ->
                        FilterChip(selected = category == c, onClick = { category = c }, label = { Text(c) })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !creating || newName.isNotBlank(),
                onClick = {
                    val gid = groupId ?: repo.createGroup(newName, receipt.people.map { it.name }).id
                    repo.saveReceiptToGroup(receipt.id, gid, category.ifBlank { "General" }, emptyMap())
                    onSaved(gid)
                },
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

private fun shareText(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Compartir división"))
}

private fun sharePage(context: Context, receipt: Receipt, result: SplitResult) {
    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
    val safe = receipt.merchant.ifBlank { "boleta" }.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "boleta" }
    val file = File(dir, "$safe-${receipt.id}.html")
    file.writeText(ShareFormatter.html(receipt, result))
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/html"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, ShareFormatter.text(receipt, result))
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Compartir página"))
}
