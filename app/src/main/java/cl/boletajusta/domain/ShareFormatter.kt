package cl.boletajusta.domain

import cl.boletajusta.data.Receipt

/** Texto y página HTML autocontenida con el resultado, para compartir sin que nadie instale la app. */
object ShareFormatter {

    fun text(r: Receipt, res: SplitResult): String = buildString {
        val names = r.people.associate { it.id to it.name }
        appendLine("🧾 ${r.merchant.ifBlank { "Boleta" }}${if (r.date.isNotBlank()) " · ${r.date}" else ""}")
        appendLine("Total: ${Money.clp(res.reconciliation.computedTotal)}")
        appendLine()
        res.persons.forEach { p ->
            appendLine("• ${p.person.name}: ${Money.clp(p.total)}")
        }
        if (res.transfers.isNotEmpty()) {
            appendLine()
            appendLine("Transferencias:")
            res.transfers.forEach { t ->
                appendLine("  ${names[t.fromId]} → ${names[t.toId]}: ${Money.clp(t.amount)}")
            }
        }
        appendLine()
        append("Dividido con Boleta Justa")
    }

    fun html(r: Receipt, res: SplitResult): String {
        val names = r.people.associate { it.id to it.name }
        fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val people = res.persons.joinToString("") { p ->
            val items = p.items.joinToString("") {
                "<tr><td>${esc(it.description)} <span class=m>(${esc(it.shareLabel)})</span></td><td class=r>${Money.clp(it.amount)}</td></tr>"
            }
            val charges = p.chargeParts.entries.joinToString("") {
                "<tr><td>${esc(it.key.label)}</td><td class=r>${Money.clp(it.value)}</td></tr>"
            }
            """
            <details class=card><summary><b>${esc(p.person.name)}</b><span>${Money.clp(p.total)}</span></summary>
            <p class=m>${esc(p.sentence())}</p>
            <table>$items$charges</table></details>
            """.trimIndent()
        }
        val transfers = if (res.transfers.isEmpty()) "<p class=m>Nadie debe transferir.</p>" else
            res.transfers.joinToString("") {
                "<div class=t>${esc(names[it.fromId] ?: "")} → ${esc(names[it.toId] ?: "")}<b>${Money.clp(it.amount)}</b></div>"
            }
        val criteria = res.criteria.joinToString("") { "<li>${esc(it)}</li>" }
        return """
            <!DOCTYPE html><html lang=es><head><meta charset=utf-8>
            <meta name=viewport content="width=device-width,initial-scale=1">
            <title>${esc(r.merchant.ifBlank { "Boleta" })} · Boleta Justa</title>
            <style>
            body{font-family:system-ui,sans-serif;background:#F7F5EF;color:#1C2421;margin:0;padding:20px;max-width:560px;margin:auto}
            h1{font-size:22px;margin:0 0 4px}.m{color:#5B6762;font-size:14px}
            .card{background:#fff;border-radius:14px;padding:14px 16px;margin:10px 0;box-shadow:0 1px 2px #0001}
            summary{display:flex;justify-content:space-between;cursor:pointer;font-size:17px}
            table{width:100%;border-collapse:collapse;font-size:14px}td{padding:4px 0;border-top:1px solid #eee}.r{text-align:right}
            .t{display:flex;justify-content:space-between;background:#E3EFE9;border-radius:10px;padding:10px 14px;margin:6px 0}
            .tot{font-size:28px;font-weight:700;color:#1F6F5C}
            </style></head><body>
            <h1>${esc(r.merchant.ifBlank { "Boleta" })}</h1>
            <div class=m>${esc(r.date)}</div>
            <p class=tot>${Money.clp(res.reconciliation.computedTotal)}</p>
            <h2>Quién debe a quién</h2>$transfers
            <h2>Detalle por persona</h2>$people
            <h3>Cómo se calculó</h3><ul class=m>$criteria</ul>
            <p class=m>Dividido con Boleta Justa.</p>
            </body></html>
        """.trimIndent()
    }
}
