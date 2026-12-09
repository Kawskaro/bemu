package cl.bemu.domain

import cl.bemu.data.Charge
import cl.bemu.data.ChargeType
import cl.bemu.data.ReceiptLine
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.roundToLong

/** Una fila de texto de la boleta (líneas OCR agrupadas por altura), con confianza 0..1 si existe. */
data class OcrRow(val text: String, val confidence: Float? = null)

data class ParsedReceipt(
    val merchant: String,
    val date: String,
    val lines: List<ReceiptLine>,
    val charges: List<Charge>,
    val subtotal: Long?,
    val total: Long?,
)

/**
 * Convierte el texto OCR de una boleta chilena en líneas editables.
 * El resultado es una propuesta: la persona siempre confirma o corrige.
 */
object ReceiptParser {

    private const val LOW_CONFIDENCE = 0.70f

    // Monto al final de la fila: $8.500 | 8.500 | 8500 | -1.200 | 1.234,00
    private val trailingAmount = Regex("""(-?\$?\s?(?:\d{1,3}(?:\.\d{3})+|\d+)(?:,\d{1,2})?)\s*$""")
    // 2 x 1.500 | 2 X $1.500 | 0,532 kg x $2.990 | 3 UN x 990
    private val qtyRegex = Regex("""^(\d+(?:[.,]\d{1,3})?)\s*(?:kg|kgs|un|u|und)?\s*[xX*]\s*\$?\s?(\d{1,3}(?:\.\d{3})+|\d+)""", RegexOption.IGNORE_CASE)
    private val dateRegex = Regex("""\b(\d{1,2})[/.-](\d{1,2})[/.-](\d{2,4})\b""")
    // RUT chileno: 76.123.456-7 | 12345678-K. Su dígito verificador no es un descuento.
    private val rutRegex = Regex("""\b\d{1,2}\.?\d{3}\.?\d{3}-[\dkK]\b""")
    // Cantidad con precio unitario al final, sin el total de la línea: "TOMATE 0,850 kg x 1.990".
    // El total viene en la fila siguiente ("1.692").
    private val qtyWithoutTotal = Regex(
        """^(.*?)\s*(\d+(?:[.,]\d{1,3})?)\s*(?:kg|kgs|g|un|u|und)?\s*[xX*]\s*\$?\s?(\d{1,3}(?:\.\d{3})+|\d+)\s*$""",
        RegexOption.IGNORE_CASE,
    )
    // Palabras de encabezado o pie que nunca son productos ni descuentos.
    private val headerWords = listOf(
        "rut", "r.u.t", "boleta", "folio", "caja", "cajero", "giro", "direccion", "telefono", "sii",
        "resolucion", "timbre", "verifique", "documento", "autorizacion",
    )

    private val skipWords = listOf(
        "efectivo", "vuelto", "cambio", "tarjeta", "debito", "credito", "redcompra", "transbank", "visa",
        "mastercard", "rut", "r.u.t", "boleta", "folio", "caja", "cajero", "hora", "fecha", "giro", "direccion",
        "telefono", "gracias", "timbre", "sii", "res.", "resolucion", "verifique", "documento", "atendido",
        "mesa", "garzon", "nro", "n°", "cuotas", "autorizacion", "codigo", "vendedor", "clave",
    )

    fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    fun parse(rows: List<OcrRow>): ParsedReceipt {
        var merchant = ""
        var date = ""
        var subtotal: Long? = null
        var total: Long? = null
        val lines = mutableListOf<ReceiptLine>()
        val charges = mutableListOf<Charge>()
        var pendingDescription: String? = null
        // Línea con cantidad × precio cuyo total viene en la fila siguiente.
        var pendingQty: Triple<String, Double, Long>? = null

        for (row in rows) {
            val raw = row.text.trim()
            if (raw.isEmpty()) continue
            val n = normalize(raw)
            val lowConf = row.confidence != null && row.confidence < LOW_CONFIDENCE

            val dateMatch = dateRegex.find(raw)
            if (dateMatch != null) {
                if (date.isEmpty()) {
                    val (d, mo, y) = dateMatch.destructured
                    val year = if (y.length == 2) "20$y" else y
                    date = "%s-%02d-%02d".format(year, mo.toInt(), d.toInt())
                }
                continue // Filas con fecha/hora no son productos.
            }

            // Encabezados (RUT, folio, caja…): se descartan antes de buscar montos o descuentos.
            if (rutRegex.containsMatchIn(raw) || headerWords.any { Regex("""\b${Regex.escape(it)}\b""").containsMatchIn(n) }) {
                continue
            }

            val amountMatch = trailingAmount.find(raw)
            val amount = amountMatch?.let { Money.parse(it.groupValues[1]) }
            val textPart = amountMatch?.let { raw.substring(0, it.range.first) }?.trim() ?: raw

            // Fila solo con el total de una línea "cantidad × precio" anterior.
            val pq = pendingQty
            if (pq != null && amount != null && amount > 0 && textPart.none { it.isLetter() }) {
                val (desc, qty, unit) = pq
                val expected = (qty * unit).roundToLong()
                val ok = abs(expected - amount) <= 1
                lines += ReceiptLine(
                    ocrText = raw,
                    description = desc.ifBlank { "Producto" }.take(60),
                    quantity = qty,
                    unitPrice = if (ok) unit else (amount / qty).roundToLong(),
                    lowConfidence = lowConf || !ok,
                )
                pendingQty = null
                pendingDescription = null
                continue
            }
            pendingQty = null

            // "TOMATE 0,850 kg x 1.990" sin total al final: el total viene en la próxima fila.
            if (amount != null && amount > 0) {
                val m = qtyWithoutTotal.find(raw)
                if (m != null && m.groupValues[1].any { it.isLetter() } &&
                    (m.groupValues[2].contains(',') || m.groupValues[2].contains('.') || Regex("""(?i)\b(kg|kgs|g)\b""").containsMatchIn(raw))
                ) {
                    val qty = m.groupValues[2].replace(',', '.').toDoubleOrNull()
                    val unit = Money.parse(m.groupValues[3])
                    if (qty != null && qty > 0 && unit != null) {
                        val desc = m.groupValues[1].trim().trimEnd('.', ':').trim()
                        pendingQty = Triple(desc, qty, unit)
                        continue
                    }
                }
            }

            if (amount == null) {
                // Sin monto: puede ser el comercio o la descripción de la línea siguiente.
                if (merchant.isEmpty() && raw.any { it.isLetter() } && skipWords.none { n.contains(it) }) {
                    merchant = raw
                } else if (raw.any { it.isLetter() } && skipWords.none { n.contains(it) } && !isTotalWord(n)) {
                    pendingDescription = raw
                }
                continue
            }

            when {
                n.contains("subtotal") || n.contains("sub total") || n.contains("sub-total") -> {
                    subtotal = abs(amount); continue
                }
                isTotalWord(n) -> {
                    // Nos quedamos con el último "total" (suele ser "TOTAL A PAGAR").
                    total = abs(amount); continue
                }
                n.contains("propina") || Regex("""\btip\b""").containsMatchIn(n) -> {
                    charges += Charge(type = ChargeType.TIP, amount = abs(amount)); continue
                }
                n.contains("servicio") || n.contains("serv.") -> {
                    charges += Charge(type = ChargeType.SERVICE, amount = abs(amount)); continue
                }
                n.contains("iva") || n.contains("neto") || n.contains("exento") -> {
                    // En Chile el IVA viene incluido en los precios: es informativo, no se suma.
                    continue
                }
                n.contains("descuento") || n.contains("dcto") || n.startsWith("desc") || n.contains("oferta") || amount < 0 -> {
                    val value = abs(amount)
                    val last = lines.lastOrNull()
                    if (last != null && value <= last.gross && !n.contains("total") && !n.contains("general")) {
                        lines[lines.lastIndex] = last.copy(discount = last.discount + value, ocrText = last.ocrText + " | " + raw)
                    } else {
                        charges += Charge(type = ChargeType.DISCOUNT, amount = value)
                    }
                    continue
                }
                skipWords.any { n.contains(it) } -> continue
            }

            if (lines.isEmpty() && (n.startsWith("av") || n.contains("calle") || n.contains("local") || n.contains("sucursal"))) {
                // Direcciones del encabezado no son productos.
                continue
            }

            // Línea de producto.
            var quantity = 1.0
            var unitPrice = amount
            var description = textPart
            var suspicious = lowConf
            val q = qtyRegex.find(textPart)
            if (q != null) {
                quantity = q.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 1.0
                unitPrice = Money.parse(q.groupValues[2]) ?: amount
                description = textPart.removeRange(q.range).trim()
                val expected = (quantity * unitPrice).roundToLong()
                if (abs(expected - amount) > 1) {
                    // Si cantidad × precio no coincide con el monto de la fila, confiamos en el monto y marcamos.
                    suspicious = true
                    unitPrice = if (quantity > 0) (amount / quantity).roundToLong() else amount
                }
            } else {
                // Cantidad al inicio: "2 Lomo a lo pobre  25.800"
                val lead = Regex("""^(\d{1,2})\s+(\D.*)$""").find(textPart)
                if (lead != null) {
                    val qq = lead.groupValues[1].toInt()
                    if (qq in 2..20 && amount % qq == 0L) {
                        quantity = qq.toDouble()
                        unitPrice = amount / qq
                        description = lead.groupValues[2]
                    }
                }
            }
            if (description.isBlank() || description.none { it.isLetter() }) {
                description = pendingDescription ?: "Producto"
            }
            pendingDescription = null
            description = description.trim().trimEnd('.', ':', '$').trim()

            lines += ReceiptLine(
                ocrText = raw,
                description = description.take(60),
                quantity = quantity,
                unitPrice = unitPrice,
                lowConfidence = suspicious,
            )
        }

        // Precio atípico (p. ej. $85.000 leído en vez de $8.500): más de 8 veces la mediana.
        if (lines.size >= 3) {
            val sorted = lines.map { it.gross }.sorted()
            val median = sorted[sorted.size / 2]
            if (median > 0) {
                lines.replaceAll { if (it.gross > median * 8) it.copy(lowConfidence = true) else it }
            }
        }

        return ParsedReceipt(merchant, date, lines, charges, subtotal, total)
    }

    private fun isTotalWord(n: String): Boolean =
        Regex("""\btotal\b""").containsMatchIn(n) && !n.contains("subtotal") && !n.contains("sub total") &&
            !n.contains("items") && !n.contains("articulos") && !n.contains("ahorro") && !n.contains("descuento")}
