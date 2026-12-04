package cl.boletajusta.ui.group

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cl.boletajusta.domain.GroupCalculator
import cl.boletajusta.domain.Money
import cl.boletajusta.ui.common.AppScaffold
import cl.boletajusta.ui.common.dialogBody
import cl.boletajusta.ui.common.Muted
import cl.boletajusta.ui.common.SectionCard
import cl.boletajusta.ui.common.appState
import cl.boletajusta.ui.common.rememberRepo
import cl.boletajusta.ui.common.thisMonth

@Composable
fun GroupsScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val state = appState()
    val repo = rememberRepo()
    var creating by remember { mutableStateOf(false) }

    AppScaffold(title = "Mis grupos", onBack = onBack) { mod ->
        LazyColumn(mod.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Button(onClick = { creating = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) {
                    Text("+ Crear grupo")
                }
            }
            if (state.groups.isEmpty()) {
                item {
                    SectionCard {
                        Text("Para gastos que se repiten", style = MaterialTheme.typography.titleMedium)
                        Muted("Pareja, roommates o familia: registra quién pagó y quién consumió, usa reglas por categoría (arriendo, internet, supermercado) y cierra el mes con transferencias sugeridas.")
                    }
                }
            }
            items(state.groups, key = { it.id }) { g ->
                val month = thisMonth()
                val count = state.expenses.count { it.groupId == g.id && it.month == month }
                val spent = state.expenses.filter { it.groupId == g.id && it.month == month }.sumOf { it.total }
                val open = GroupCalculator.balances(g, state.expenses, state.payments).sumOf { maxOf(0L, it.balance) }
                SectionCard(Modifier.clickable { onOpen(g.id) }) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(g.name, style = MaterialTheme.typography.titleMedium)
                        Text(if (open == 0L) "Al día" else "${Money.clp(open)} por saldar")
                    }
                    Muted("${g.members.size} miembros · $count gastos este mes · ${Money.clp(spent)}")
                }
            }
        }
    }

    if (creating) {
        var name by remember { mutableStateOf("") }
        var members by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("Nuevo grupo") },
            text = {
                Column(Modifier.dialogBody(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Nombre (ej.: Depto Ñuñoa)") }, singleLine = true)
                    OutlinedTextField(members, { members = it }, label = { Text("Miembros, separados por coma") })
                    Muted("Se agregan como invitados; pueden reclamar su identidad más adelante.")
                }
            },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    val g = repo.createGroup(name, members.split(",", "\n").map { it.trim() }.filter { it.isNotEmpty() }.distinct())
                    creating = false
                    onOpen(g.id)
                }) { Text("Crear") }
            },
            dismissButton = { TextButton(onClick = { creating = false }) { Text("Cancelar") } },
        )
    }
}
