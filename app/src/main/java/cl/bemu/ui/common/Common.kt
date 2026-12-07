package cl.bemu.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import cl.bemu.domain.Money
import cl.bemu.ui.theme.Caution
import cl.bemu.ui.theme.CautionSoft
import cl.bemu.ui.theme.Warn
import cl.bemu.ui.theme.WarnSoft

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(title, style = MaterialTheme.typography.titleMedium) },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Atrás")
                    }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        // Con el diseño de borde a borde la ventana no se encoge con el teclado:
        // imePadding sube la barra inferior (Continuar, Ver resultado) sobre el teclado.
        bottomBar = { androidx.compose.foundation.layout.Box(Modifier.imePadding()) { bottomBar() } },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding -> content(Modifier.padding(padding)) }
}

@Composable
fun SectionCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

enum class BannerKind { OK, WARN, ERROR }

@Composable
fun Banner(text: String, kind: BannerKind, modifier: Modifier = Modifier) {
    val (bg, fg) = when (kind) {
        BannerKind.OK -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        BannerKind.WARN -> CautionSoft to Caution
        BannerKind.ERROR -> WarnSoft to Warn
    }
    val icon = when (kind) { BannerKind.OK -> "✓"; BannerKind.WARN -> "!"; BannerKind.ERROR -> "✕" }
    Row(
        modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(icon, color = fg, style = MaterialTheme.typography.titleMedium)
        Text(text, color = fg, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Campo de monto en pesos. Muestra el número con puntos de miles mientras no se edita. */
@Composable
fun MoneyField(
    value: Long?,
    onChange: (Long?) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false,
) {
    // 0 se muestra vacío: así lo que se escribe no queda pegado a un cero ("3500" + "0" = 35000).
    fun fmt(v: Long?) = v?.takeIf { it != 0L }?.let { Money.clp(it).removePrefix("$") } ?: ""
    var text by remember { mutableStateOf(fmt(value)) }
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    // Mientras se escribe, el texto manda. Fuera de foco se muestra el valor con puntos de miles.
    LaunchedEffect(value, focused) {
        if (!focused && text != fmt(value)) text = fmt(value)
    }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t.filter { it.isDigit() || it == '.' }
            onChange(Money.parse(text))
        },
        label = { Text(label) },
        prefix = { Text("$") },
        singleLine = true,
        isError = isError,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        modifier = modifier.onFocusChanged { focused = it.isFocused },
    )
}

/** Campo numérico decimal (cantidades, porcentajes, días). */
@Composable
fun NumberField(
    value: Double?,
    onChange: (Double?) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    suffix: String? = null,
) {
    fun fmt(v: Double?) = v?.let { cl.bemu.domain.SplitCalculator.fmtWeight(it).replace('.', ',') } ?: ""
    var text by remember { mutableStateOf(fmt(value)) }
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(value, focused) {
        if (!focused && text != fmt(value)) text = fmt(value)
    }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            text = t.filter { it.isDigit() || it == ',' || it == '.' }
            onChange(text.replace(',', '.').toDoubleOrNull())
        },
        label = { Text(label) },
        suffix = suffix?.let { { Text(it) } },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        modifier = modifier.onFocusChanged { focused = it.isFocused },
    )
}

/**
 * Cuerpo desplazable para diálogos. Con el teclado abierto se achica para que
 * los botones del diálogo (Guardar, Cancelar) sigan a la vista.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Modifier.dialogBody(maxHeight: Dp = 520.dp): Modifier {
    val imeVisible = WindowInsets.isImeVisible
    return this
        .heightIn(max = if (imeVisible) 240.dp else maxHeight)
        .verticalScroll(rememberScrollState())
}

@Composable
fun AmountRow(label: String, amount: Long, strong: Boolean = false, color: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium)
        Text(
            Money.clp(amount),
            style = if (strong) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            color = color,
        )
    }
}

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier)
}

fun today(): String = java.time.LocalDate.now().toString()
fun thisMonth(): String = today().take(7)

private val monthNames = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
    "septiembre", "octubre", "noviembre", "diciembre")

fun monthLabel(yyyyMM: String): String {
    val parts = yyyyMM.split("-")
    val m = parts.getOrNull(1)?.toIntOrNull() ?: return yyyyMM
    return "${monthNames[m - 1].replaceFirstChar { it.uppercase() }} ${parts[0]}"
}
