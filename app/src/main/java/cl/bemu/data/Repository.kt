package cl.bemu.data

import android.content.Context
import cl.bemu.domain.GroupCalculator
import cl.bemu.domain.Money
import cl.bemu.domain.SplitCalculator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Almacenamiento local en un archivo JSON. Cada cambio se guarda de inmediato,
 * así cerrar la app o perder señal no borra un escaneo (los borradores persisten).
 */
class Repository(context: Context) {

    private val file = File(context.filesDir, "bemu_state.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val saves = Channel<AppState>(Channel.CONFLATED)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppState> = _state.asStateFlow()

    val imagesDir: File = File(context.filesDir, "receipts").apply { mkdirs() }

    init {
        scope.launch {
            saves.receiveAsFlow().collect { s ->
                val tmp = File(file.parentFile, file.name + ".tmp")
                tmp.writeText(json.encodeToString(AppState.serializer(), s))
                tmp.renameTo(file)
            }
        }
    }

    private fun load(): AppState = try {
        if (file.exists()) json.decodeFromString(AppState.serializer(), file.readText()) else AppState()
    } catch (e: Exception) {
        AppState()
    }

    /** Solo para pruebas: deja la app como recién instalada. */
    @androidx.annotation.VisibleForTesting
    fun resetForTests() {
        imagesDir.listFiles()?.forEach { it.delete() }
        applyRemote { AppState() } // nunca borra nada en la nube
    }

    /** Destino de los cambios de grupos en la nube (Firestore). Null si Firebase no está configurado. */
    @Volatile var cloud: CloudSink? = null

    private fun mutate(block: (AppState) -> AppState) = mutateInternal(block, push = true)

    /** Aplica un cambio que vino de la nube: se guarda localmente pero no se vuelve a enviar. */
    fun applyRemote(block: (AppState) -> AppState) = mutateInternal(block, push = false)

    private fun mutateInternal(block: (AppState) -> AppState, push: Boolean) {
        var before: AppState? = null
        _state.update { old -> before = old; block(old) }
        val after = _state.value
        saves.trySend(after)
        val sink = cloud
        if (push && sink != null) before?.let { pushCloudDiff(it, after, sink) }
    }

    /** Envía a la nube lo que cambió en los grupos compartidos, documento por documento. */
    private fun pushCloudDiff(old: AppState, new: AppState, sink: CloudSink) {
        val cloudGroups = new.groups.filter { it.cloud }.map { it.id }.toSet()
        if (cloudGroups.isEmpty()) return
        val oldGroups = old.groups.associateBy { it.id }
        new.groups.filter { it.id in cloudGroups && oldGroups[it.id] != it }.forEach(sink::putGroup)

        fun <T> diff(oldList: List<T>, newList: List<T>, id: (T) -> String, gid: (T) -> String,
                     put: (T) -> Unit, delete: (String, String) -> Unit) {
            val o = oldList.filter { gid(it) in cloudGroups }.associateBy(id)
            val n = newList.filter { gid(it) in cloudGroups }.associateBy(id)
            n.values.filter { o[id(it)] != it }.forEach(put)
            o.values.filter { id(it) !in n }.forEach { delete(gid(it), id(it)) }
        }
        diff(old.expenses, new.expenses, { it.id }, { it.groupId }, sink::putExpense) { g, i -> sink.delete(g, "expenses", i) }
        diff(old.rules, new.rules, { it.id }, { it.groupId }, sink::putRule) { g, i -> sink.delete(g, "rules", i) }
        diff(old.payments, new.payments, { it.id }, { it.groupId }, sink::putPayment) { g, i -> sink.delete(g, "payments", i) }
        diff(old.audit, new.audit, { it.id }, { it.groupId }, sink::putAudit) { g, i -> sink.delete(g, "audit", i) }
    }

    // ------------------------------------------------------------------ boletas

    fun receipt(id: String): Receipt? = _state.value.receipts.find { it.id == id }

    fun upsertReceipt(r: Receipt) = mutate { s ->
        val exists = s.receipts.any { it.id == r.id }
        s.copy(receipts = if (exists) s.receipts.map { if (it.id == r.id) r else it } else listOf(r) + s.receipts)
    }

    fun updateReceipt(id: String, block: (Receipt) -> Receipt) = mutate { s ->
        s.copy(receipts = s.receipts.map { if (it.id == id) block(it) else it })
    }

    fun deleteReceipt(id: String) = mutate { s ->
        s.receipts.find { it.id == id }?.imagePath?.let { File(it).delete() }
        s.copy(receipts = s.receipts.filterNot { it.id == id })
    }

    // ------------------------------------------------------------------ grupos

    fun createGroup(name: String, memberNames: List<String>): Group {
        val g = Group(name = name.trim(), members = memberNames.filter { it.isNotBlank() }.map { Member(name = it.trim()) })
        mutate { s -> s.copy(groups = s.groups + g) }
        audit(g.id, "Grupo creado", after = "${g.name}: ${g.members.joinToString { it.name }}")
        return g
    }

    fun updateGroup(id: String, block: (Group) -> Group) = mutate { s ->
        s.copy(groups = s.groups.map { if (it.id == id) block(it) else it })
    }

    fun addMember(groupId: String, name: String): Member {
        val m = Member(name = name.trim())
        updateGroup(groupId) { it.copy(members = it.members + m) }
        audit(groupId, "Miembro agregado", after = m.name)
        return m
    }

    /**
     * Un invitado reclama su identidad (pasa a miembro activo). No duplica ni modifica gastos:
     * el historial ya está asociado a su id de miembro.
     */
    fun claimMember(groupId: String, memberId: String, newName: String, uid: String? = null) {
        val g = _state.value.groups.find { it.id == groupId } ?: return
        val old = g.members.find { it.id == memberId } ?: return
        updateGroup(groupId) { grp ->
            grp.copy(members = grp.members.map { m ->
                when {
                    m.id == memberId -> m.copy(name = newName.trim(), guest = false, uid = uid ?: m.uid)
                    // Un usuario de la nube solo puede ser un miembro a la vez.
                    uid != null && m.uid == uid -> m.copy(uid = null)
                    else -> m
                }
            })
        }
        audit(groupId, "Invitado reclamó su identidad", before = "${old.name} (invitado)", after = "${newName.trim()} (activo)")
    }

    fun upsertExpense(e: Expense) {
        val before = _state.value.expenses.find { it.id == e.id }
        mutate { s ->
            s.copy(expenses = if (before != null) s.expenses.map { if (it.id == e.id) e else it } else s.expenses + e)
        }
        audit(e.groupId, if (before == null) "Gasto agregado" else "Gasto editado",
            before = before?.let { "${it.concept} ${Money.clp(it.total)}" } ?: "",
            after = "${e.concept} ${Money.clp(e.total)} (${e.method.label})")
    }

    fun deleteExpense(id: String) {
        val e = _state.value.expenses.find { it.id == id } ?: return
        mutate { s -> s.copy(expenses = s.expenses.filterNot { it.id == id }) }
        audit(e.groupId, "Gasto eliminado", before = "${e.concept} ${Money.clp(e.total)}")
    }

    fun setExpenseSettled(id: String, settled: Boolean) {
        val e = _state.value.expenses.find { it.id == id } ?: return
        upsertExpense(e.copy(settled = settled))
    }

    fun upsertRule(r: Rule) {
        val before = _state.value.rules.find { it.id == r.id }
        mutate { s -> s.copy(rules = if (before != null) s.rules.map { if (it.id == r.id) r else it } else s.rules + r) }
        audit(r.groupId, if (before == null) "Regla creada" else "Regla editada",
            before = before?.let { "${it.category}: ${it.method.label}" } ?: "",
            after = "${r.category}: ${r.method.label} desde ${r.effectiveFrom}")
    }

    fun deleteRule(id: String) {
        val r = _state.value.rules.find { it.id == id } ?: return
        mutate { s -> s.copy(rules = s.rules.filterNot { it.id == id }) }
        audit(r.groupId, "Regla eliminada", before = "${r.category}: ${r.method.label}")
    }

    /** Aplica la regla solo a los gastos que la vista previa marcó como actualizables. */
    fun applyRuleInBulk(rule: Rule): Int {
        val s = _state.value
        val group = s.groups.find { it.id == rule.groupId } ?: return 0
        val rows = GroupCalculator.bulkPreview(rule, group, s.expenses)
            .filter { it.status == cl.bemu.domain.BulkStatus.UPDATE }
        val updates = rows.associate { it.expense.id to it.newShares }
        mutate { st ->
            st.copy(expenses = st.expenses.map { e ->
                updates[e.id]?.let { e.copy(shares = it, method = rule.method, weights = rule.weights, ruleId = rule.id) } ?: e
            })
        }
        audit(rule.groupId, "Regla aplicada en bloque",
            after = "${rule.category}: ${rule.method.label} en ${updates.size} gasto(s)")
        return updates.size
    }

    fun upsertPayment(p: Payment) {
        val before = _state.value.payments.find { it.id == p.id }
        mutate { s -> s.copy(payments = if (before != null) s.payments.map { if (it.id == p.id) p else it } else s.payments + p) }
        val g = _state.value.groups.find { it.id == p.groupId }
        fun name(id: String) = g?.members?.find { it.id == id }?.name ?: "?"
        audit(p.groupId, if (before == null) "Pago anotado" else "Pago actualizado",
            before = before?.let { "${it.status.label} ${Money.clp(it.effectiveAmount)}" } ?: "",
            after = "${name(p.fromId)} → ${name(p.toId)}: ${p.status.label} ${Money.clp(p.effectiveAmount)} de ${Money.clp(p.amount)}")
    }

    fun closeMonth(groupId: String, month: String) {
        updateGroup(groupId) { it.copy(closedMonths = (it.closedMonths + month).distinct().sorted()) }
        audit(groupId, "Mes cerrado", after = month)
    }

    fun reopenMonth(groupId: String, month: String) {
        updateGroup(groupId) { it.copy(closedMonths = it.closedMonths - month) }
        audit(groupId, "Mes reabierto", before = month)
    }

    private fun audit(groupId: String, entity: String, before: String = "", after: String = "") = mutate { s ->
        s.copy(audit = s.audit + AuditEvent(groupId = groupId, entity = entity, before = before, after = after))
    }

    /**
     * Guarda una división puntual como gasto del grupo, sin recaptura.
     * Cada persona temporal se vincula al miembro con el mismo nombre o se crea como invitado.
     */
    fun saveReceiptToGroup(receiptId: String, groupId: String, category: String, mapping: Map<String, String?>): Expense? {
        val r = receipt(receiptId) ?: return null
        val result = SplitCalculator.compute(r)
        if (!result.canFinish) return null
        var group = _state.value.groups.find { it.id == groupId } ?: return null

        val personToMember = HashMap<String, String>()
        r.people.forEach { p ->
            val target = mapping[p.id]
            val memberId = target ?: group.members.find { it.name.equals(p.name, ignoreCase = true) }?.id
            if (memberId != null) {
                personToMember[p.id] = memberId
            } else {
                val m = addMember(groupId, p.name)
                group = group.copy(members = group.members + m)
                personToMember[p.id] = m.id
            }
        }
        fun remap(src: Map<String, Long>): Map<String, Long> {
            val out = LinkedHashMap<String, Long>()
            src.forEach { (pid, v) -> personToMember[pid]?.let { out[it] = (out[it] ?: 0) + v } }
            return out
        }
        val date = r.date.ifBlank { java.time.LocalDate.now().toString() }
        val expense = Expense(
            id = r.savedExpenseId ?: newId(),
            groupId = groupId,
            concept = r.merchant.ifBlank { "Boleta" },
            category = category,
            date = date,
            total = result.reconciliation.computedTotal,
            payers = remap(r.payers),
            shares = remap(result.persons.associate { it.person.id to it.total }),
            method = SplitMethod.ITEMS,
            receiptId = r.id,
        )
        upsertExpense(expense)
        updateReceipt(r.id) { it.copy(savedGroupId = groupId, savedExpenseId = expense.id, status = ReceiptStatus.FINISHED) }
        return expense
    }

    /** Los datos de un grupo, para subirlo completo a la nube. */
    fun groupBundle(groupId: String): GroupBundle? {
        val s = _state.value
        val g = s.groups.find { it.id == groupId } ?: return null
        return GroupBundle(
            group = g,
            expenses = s.expenses.filter { it.groupId == groupId },
            rules = s.rules.filter { it.groupId == groupId },
            payments = s.payments.filter { it.groupId == groupId },
            audit = s.audit.filter { it.groupId == groupId },
        )
    }

    companion object {
        @Volatile private var instance: Repository? = null
        fun get(context: Context): Repository =
            instance ?: synchronized(this) { instance ?: Repository(context.applicationContext).also { instance = it } }
    }
}
