package cl.bemu.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cl.bemu.ui.theme.Brand
import cl.bemu.ui.theme.BrandSoft
import cl.bemu.ui.theme.Caution
import cl.bemu.ui.theme.CautionSoft

/** Colores de avatar: tonos apagados que contrastan con texto blanco. */
private val avatarColors = listOf(
    Color(0xFF1F6F5C), Color(0xFFB0602F), Color(0xFF4F5FA8), Color(0xFF8A4F8C),
    Color(0xFF2E7D8C), Color(0xFF9A7B1F), Color(0xFFA34B4B), Color(0xFF5A6B2E),
)

fun avatarColor(name: String): Color =
    avatarColors[Math.floorMod(name.trim().lowercase().hashCode(), avatarColors.size)]

/** Círculo con la inicial de la persona. Es decorativo: el nombre siempre va al lado. */
@Composable
fun PersonAvatar(name: String, size: Dp = 32.dp, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(avatarColor(name))
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase().ifEmpty { "?" },
            color = Color.White,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.45f).sp,
        )
    }
}

/** Avatares superpuestos (miembros de un grupo). */
@Composable
fun AvatarStack(names: List<String>, size: Dp = 26.dp, max: Int = 5) {
    Row {
        names.take(max).forEachIndexed { i, n ->
            PersonAvatar(
                n, size,
                Modifier
                    .offset(x = (-8 * i).dp)
                    .border(2.dp, Color.White, CircleShape),
            )
        }
        if (names.size > max) {
            Text("+${names.size - max}", style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(start = 4.dp).offset(x = (-8 * max).dp).align(Alignment.CenterVertically))
        }
    }
}

/** Pasos de la división puntual: 1 Revisar · 2 Reparto · 3 Resultado. */
@Composable
fun StepHeader(current: Int, modifier: Modifier = Modifier) {
    val steps = listOf("Revisar", "Reparto", "Resultado")
    Row(
        modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        steps.forEachIndexed { i, label ->
            val n = i + 1
            val done = n < current
            val active = n == current
            Box(
                Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (done || active) Brand else MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (done) "✓" else "$n", color = if (done || active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(6.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
            )
            if (n < steps.size) {
                Box(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp)
                        .height(2.dp)
                        .background(if (done) Brand else MaterialTheme.colorScheme.outlineVariant),
                )
            }
        }
    }
}

/** Tarjeta grande de acción para la pantalla de inicio. */
@Composable
fun ActionCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val container = if (primary) Brand else Color.White
    val content = if (primary) Color.White else MaterialTheme.colorScheme.onSurface
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = container,
        shadowElevation = if (primary) 2.dp else 1.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (primary) Color.White.copy(alpha = 0.18f) else BrandSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = if (primary) Color.White else Brand)
            }
            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = content)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = content.copy(alpha = 0.8f))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = content.copy(alpha = 0.7f))
        }
    }
}

enum class PillTone { BRAND, CAUTION, NEUTRAL, DANGER }

/** Etiqueta pequeña de estado (Borrador, Dividida, Al día…). */
@Composable
fun StatusPill(text: String, tone: PillTone = PillTone.NEUTRAL) {
    val (bg, fg) = when (tone) {
        PillTone.BRAND -> BrandSoft to Color(0xFF0D3B30)
        PillTone.CAUTION -> CautionSoft to Caution
        PillTone.DANGER -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.error
        PillTone.NEUTRAL -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Text(
        text,
        color = fg,
        style = MaterialTheme.typography.labelMedium,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    )
}

/** Explicación breve en 3 pasos cuando la app todavía no tiene datos. */
@Composable
fun HowItWorks(modifier: Modifier = Modifier) {
    val steps = listOf(
        "Fotografía la boleta" to "Bemu lee los productos y te avisa si algo no cuadra.",
        "Marca quién consumió qué" to "Cada uno paga lo suyo, aunque haya pagado otra persona.",
        "Comparte el resultado" to "Por WhatsApp o con un enlace. Nadie necesita instalar nada.",
    )
    SectionCard(modifier) {
        Text("Cómo funciona", style = MaterialTheme.typography.titleMedium)
        steps.forEachIndexed { i, (title, body) ->
            Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(top = 4.dp)) {
                Box(
                    Modifier.size(28.dp).clip(CircleShape).background(BrandSoft),
                    contentAlignment = Alignment.Center,
                ) { Text("${i + 1}", color = Brand, fontWeight = FontWeight.Bold) }
                Column(Modifier.padding(start = 12.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Muted(body)
                }
            }
        }
    }
}

/** Fila de persona con avatar, nombre, detalle y un valor a la derecha. */
@Composable
fun PersonRow(
    name: String,
    detail: String? = null,
    trailing: @Composable () -> Unit = {},
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PersonAvatar(name, 36.dp)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            detail?.let { Muted(it) }
        }
        trailing()
    }
}

/** Texto centrado para listas vacías. */
@Composable
fun EmptyNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
    )
}
