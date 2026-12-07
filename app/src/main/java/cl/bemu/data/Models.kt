package cl.bemu.data

import kotlinx.serialization.Serializable
import java.util.UUID
import kotlin.math.roundToLong

/** Id aleatorio de 12 caracteres hex (48 bits). En grupos en la nube también es el código de invitación. */
fun newId(): String = UUID.randomUUID().toString().replace("-", "").substring(0, 12)

// ---------------------------------------------------------------------------
// División puntual (boleta)
// ---------------------------------------------------------------------------

@Serializable
data class Person(val id: String = newId(), val name: String)

@Serializable
enum class ChargeType(val label: String) {
    TIP("Propina"),
    SERVICE("Servicio"),
    TAX("Impuesto adicional"),
    DISCOUNT("Descuento general"),
}

/** Cómo se reparte un cargo común entre quienes consumieron. */
@Serializable
enum class ChargeMethod(val label: String) {
    PROPORTIONAL("Según consumo"),
    EQUAL("Partes iguales"),
}

/** Cargo o descuento común de la boleta. [amount] siempre es positivo; el tipo define el signo. */
@Serializable
data class Charge(
    val id: String = newId(),
    val type: ChargeType,
    val amount: Long,
    val method: ChargeMethod = ChargeMethod.PROPORTIONAL,
) {
    val signedAmount: Long get() = if (type == ChargeType.DISCOUNT) -amount else amount
}

@Serializable
data class ReceiptLine(
    val id: String = newId(),
    /** Texto tal como lo leyó el OCR (se conserva para auditoría). */
    val ocrText: String = "",
    val description: String,
    val quantity: Double = 1.0,
    val unitPrice: Long,
    /** Descuento propio de la línea (positivo). */
    val discount: Long = 0,
    val lowConfidence: Boolean = false,
    /** Asignación: id de persona → partes (unidades o fracción). Vacío = sin asignar. */
    val shares: Map<String, Double> = emptyMap(),
) {
    val gross: Long get() = (quantity * unitPrice).roundToLong()
    val net: Long get() = gross - discount
}

@Serializable
enum class ReceiptStatus { DRAFT, FINISHED }

@Serializable
data class Receipt(
    val id: String = newId(),
    val createdAt: Long = System.currentTimeMillis(),
    val merchant: String = "",
    val date: String = "",
    val currency: String = "CLP",
    val imagePath: String? = null,
    val lines: List<ReceiptLine> = emptyList(),
    val charges: List<Charge> = emptyList(),
    val printedSubtotal: Long? = null,
    val printedTotal: Long? = null,
    /** La persona confirmó que la boleta no trae total impreso y revisó las líneas. */
    val noPrintedTotalAck: Boolean = false,
    val people: List<Person> = emptyList(),
    /** Quién pagó: id de persona → monto pagado. Independiente de quién consumió. */
    val payers: Map<String, Long> = emptyMap(),
    val status: ReceiptStatus = ReceiptStatus.DRAFT,
    val savedGroupId: String? = null,
    val savedExpenseId: String? = null,
    /** Enlace web público (Firebase). Null si nunca se compartió. */
    val shareId: String? = null,
    val shareRevoked: Boolean = false,
)

// ---------------------------------------------------------------------------
// Cuenta compartida (grupo)
// ---------------------------------------------------------------------------

@Serializable
data class Member(
    val id: String = newId(),
    val name: String,
    /** Invitado (sin cuenta) o activo (reclamó su identidad). */
    val guest: Boolean = true,
    /** Usuario de Firebase que reclamó esta identidad (grupos en la nube). */
    val uid: String? = null,
    val joinedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class Group(
    val id: String = newId(),
    val name: String,
    val currency: String = "CLP",
    val timezone: String = "America/Santiago",
    val members: List<Member> = emptyList(),
    /** Meses cerrados en formato yyyy-MM. Sus gastos quedan protegidos. */
    val closedMonths: List<String> = emptyList(),
    /** Grupo compartido en la nube: se sincroniza entre los teléfonos de sus miembros. */
    val cloud: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

@Serializable
enum class SplitMethod(val label: String, val weightLabel: String) {
    ITEMS("Por consumo de ítems", ""),
    EQUAL("Partes iguales", ""),
    PERCENT("Porcentajes", "%"),
    EXACT("Monto exacto", "$"),
    DAYS("Días de uso", "días"),
}

/** Regla guardada por categoría, con vigencia desde una fecha. */
@Serializable
data class Rule(
    val id: String = newId(),
    val groupId: String,
    val category: String,
    val method: SplitMethod,
    /** Miembro → porcentaje / monto / días. Para EQUAL: miembros incluidos con peso 1. */
    val weights: Map<String, Double> = emptyMap(),
    /** yyyy-MM-dd */
    val effectiveFrom: String,
)

@Serializable
data class Expense(
    val id: String = newId(),
    val groupId: String,
    val concept: String,
    val category: String,
    /** yyyy-MM-dd */
    val date: String,
    val total: Long,
    val payers: Map<String, Long>,
    val shares: Map<String, Long>,
    val method: SplitMethod,
    val weights: Map<String, Double> = emptyMap(),
    val receiptId: String? = null,
    val ruleId: String? = null,
    /** Gasto liquidado: no se modifica con cambios de regla en bloque. */
    val settled: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
) {
    val month: String get() = date.take(7)
}

@Serializable
enum class PaymentStatus(val label: String) {
    PENDING("Pendiente"),
    PARTIAL("Parcial"),
    PAID("Pagado"),
}

/** Liquidación anotada entre miembros (no mueve dinero: solo registra). */
@Serializable
data class Payment(
    val id: String = newId(),
    val groupId: String,
    val fromId: String,
    val toId: String,
    val amount: Long,
    val paidAmount: Long = 0,
    /** yyyy-MM-dd */
    val date: String,
    val method: String = "Transferencia",
    val status: PaymentStatus = PaymentStatus.PENDING,
) {
    val effectiveAmount: Long
        get() = when (status) {
            PaymentStatus.PENDING -> 0
            PaymentStatus.PARTIAL -> paidAmount
            PaymentStatus.PAID -> amount
        }
}

@Serializable
data class AuditEvent(
    val id: String = newId(),
    val groupId: String,
    val at: Long = System.currentTimeMillis(),
    val actor: String = "Yo",
    val entity: String,
    val before: String = "",
    val after: String = "",
)

@Serializable
data class AppState(
    val receipts: List<Receipt> = emptyList(),
    val groups: List<Group> = emptyList(),
    val rules: List<Rule> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val payments: List<Payment> = emptyList(),
    val audit: List<AuditEvent> = emptyList(),
)
