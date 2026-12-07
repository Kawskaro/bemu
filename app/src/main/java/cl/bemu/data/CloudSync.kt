package cl.bemu.data

import android.content.Context
import android.util.Log
import cl.bemu.BuildConfig
import cl.bemu.domain.ShareFormatter
import cl.bemu.domain.SplitCalculator
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Recibe los cambios locales de grupos en la nube (ver [Repository.cloud]). */
interface CloudSink {
    fun putGroup(g: Group)
    fun putExpense(e: Expense)
    fun putRule(r: Rule)
    fun putPayment(p: Payment)
    fun putAudit(a: AuditEvent)
    fun delete(groupId: String, collection: String, id: String)
}

@Serializable
data class GroupBundle(
    val group: Group,
    val expenses: List<Expense>,
    val rules: List<Rule>,
    val payments: List<Payment>,
    val audit: List<AuditEvent>,
)

enum class SyncState(val label: String) {
    SYNCED("Sincronizado"),
    PENDING("Cambios por enviar"),
    OFFLINE("Sin conexión: se enviará al volver la señal"),
    ERROR("Sin acceso a este grupo en la nube"),
}

/**
 * Sincronización con Firebase (plan gratuito Spark): inicio de sesión anónimo y Firestore.
 *
 * Estructura en Firestore:
 *   groups/{groupId}                      { json, memberUids[] }      ← groupId es el código de invitación
 *   groups/{groupId}/expenses|rules|payments|audit/{id}   { json, updatedAt }
 *   shares/{shareId}                      { payload, ownerUid, revoked, createdAt }  ← enlace web público
 *
 * Cada documento guarda el objeto completo como JSON; Firestore trae caché sin conexión,
 * así que los cambios hechos sin señal se envían solos cuando vuelve.
 */
class CloudSync private constructor(context: Context, private val repo: Repository) : CloudSink {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val app: FirebaseApp? = initFirebase(context)
    val available: Boolean get() = app != null

    private val db: FirebaseFirestore? = app?.let { FirebaseFirestore.getInstance(it) }
    private val auth: FirebaseAuth? = app?.let { FirebaseAuth.getInstance(it) }

    private val _uid = MutableStateFlow<String?>(null)
    val uid: StateFlow<String?> = _uid.asStateFlow()

    private val _status = MutableStateFlow<Map<String, SyncState>>(emptyMap())
    val status: StateFlow<Map<String, SyncState>> = _status.asStateFlow()

    private val listeners = HashMap<String, List<ListenerRegistration>>()
    private var started = false

    init {
        val host = BuildConfig.FIREBASE_EMULATOR_HOST
        if (host.isNotEmpty()) {
            db?.useEmulator(host, 8080)
            auth?.useEmulator(host, 9099)
        }
    }

    /** Inicia sesión anónima y escucha los grupos en la nube. Se llama al abrir la app. */
    fun start() {
        if (!available || started) return
        started = true
        repo.cloud = this
        scope.launch {
            runCatching { ensureUid() }.onFailure { Log.w(TAG, "Sin sesión en Firebase", it) }
            repo.state.value.groups.filter { it.cloud }.forEach { listen(it.id) }
        }
    }

    suspend fun ensureUid(): String {
        val a = requireNotNull(auth) { "Firebase no está configurado" }
        val id = a.currentUser?.uid ?: requireNotNull(a.signInAnonymously().await().user).uid
        _uid.value = id
        return id
    }

    // ------------------------------------------------------------------ grupos

    /** Sube un grupo local a la nube. Desde ahí, su id sirve como código de invitación. */
    suspend fun publishGroup(groupId: String) {
        val db = requireNotNull(db)
        val me = ensureUid()
        val bundle = requireNotNull(repo.groupBundle(groupId))
        val group = bundle.group.copy(cloud = true)
        val ref = db.collection(GROUPS).document(groupId)
        // Primero el grupo (las reglas de seguridad de las subcolecciones lo consultan).
        ref.set(mapOf("json" to encode(Group.serializer(), group), "memberUids" to listOf(me))).await()
        val docs = bundle.expenses.map { "expenses" to (it.id to encode(Expense.serializer(), it)) } +
            bundle.rules.map { "rules" to (it.id to encode(Rule.serializer(), it)) } +
            bundle.payments.map { "payments" to (it.id to encode(Payment.serializer(), it)) } +
            bundle.audit.map { "audit" to (it.id to encode(AuditEvent.serializer(), it)) }
        docs.chunked(400).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { (col, pair) -> batch.set(ref.collection(col).document(pair.first), doc(pair.second)) }
            batch.commit().await()
        }
        repo.applyRemote { s -> s.copy(groups = s.groups.map { if (it.id == groupId) group else it }) }
        listen(groupId)
    }

    /** Se une a un grupo con el código que le compartieron. Devuelve el id del grupo. */
    suspend fun joinGroup(code: String): String {
        val db = requireNotNull(db)
        val me = ensureUid()
        val id = code.trim().lowercase()
        require(id.matches(Regex("[a-z0-9]{6,40}"))) { "El código no es válido." }
        val ref = db.collection(GROUPS).document(id)
        try {
            ref.update("memberUids", FieldValue.arrayUnion(me)).await()
        } catch (e: FirebaseFirestoreException) {
            throw IllegalArgumentException(
                if (e.code == FirebaseFirestoreException.Code.NOT_FOUND || e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED)
                    "No encontramos un grupo con ese código." else "No se pudo conectar: ${e.message}"
            )
        }
        val snap = ref.get().await()
        val group = decode(Group.serializer(), snap.getString("json")).copy(cloud = true)
        repo.applyRemote { s -> s.copy(groups = s.groups.filterNot { it.id == id } + group) }
        listen(id)
        return id
    }

    private fun listen(groupId: String) {
        val db = db ?: return
        if (listeners.containsKey(groupId)) return
        val ref = db.collection(GROUPS).document(groupId)
        val pending = HashMap<String, Boolean>()
        val fromCache = HashMap<String, Boolean>()
        fun report(key: String, hasPending: Boolean, cache: Boolean) {
            pending[key] = hasPending
            fromCache[key] = cache
            val state = when {
                pending.values.any { it } -> SyncState.PENDING
                fromCache.values.any { it } -> SyncState.OFFLINE
                else -> SyncState.SYNCED
            }
            _status.update { it + (groupId to state) }
        }

        val regs = mutableListOf<ListenerRegistration>()
        regs += ref.addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
            if (err != null) {
                _status.update { it + (groupId to SyncState.ERROR) }
                return@addSnapshotListener
            }
            if (snap == null || !snap.exists()) return@addSnapshotListener
            report("group", snap.metadata.hasPendingWrites(), snap.metadata.isFromCache)
            val remote = runCatching { decode(Group.serializer(), snap.getString("json")) }.getOrNull() ?: return@addSnapshotListener
            val group = remote.copy(cloud = true)
            repo.applyRemote { s -> s.copy(groups = s.groups.map { if (it.id == groupId) group else it }) }
        }
        fun <T> sub(col: String, ser: KSerializer<T>, replace: (AppState, List<T>) -> AppState) {
            regs += ref.collection(col).addSnapshotListener(MetadataChanges.INCLUDE) { snap, err ->
                if (err != null || snap == null) return@addSnapshotListener
                report(col, snap.metadata.hasPendingWrites(), snap.metadata.isFromCache)
                val items = snap.documents.mapNotNull { d -> runCatching { decode(ser, d.getString("json")) }.getOrNull() }
                repo.applyRemote { s -> replace(s, items) }
            }
        }
        sub("expenses", Expense.serializer()) { s, l -> s.copy(expenses = s.expenses.filterNot { it.groupId == groupId } + l) }
        sub("rules", Rule.serializer()) { s, l -> s.copy(rules = s.rules.filterNot { it.groupId == groupId } + l) }
        sub("payments", Payment.serializer()) { s, l -> s.copy(payments = s.payments.filterNot { it.groupId == groupId } + l) }
        sub("audit", AuditEvent.serializer()) { s, l ->
            s.copy(audit = (s.audit.filterNot { it.groupId == groupId } + l).sortedBy { it.at })
        }
        listeners[groupId] = regs
    }

    // ------------------------------------------------------------------ CloudSink

    private fun groupRef(groupId: String) = requireNotNull(db).collection(GROUPS).document(groupId)

    private fun doc(jsonText: String) = mapOf("json" to jsonText, "updatedAt" to FieldValue.serverTimestamp())

    // Las escrituras no se esperan: Firestore las guarda en caché y las envía cuando hay señal.
    override fun putGroup(g: Group) {
        groupRef(g.id).set(mapOf("json" to encode(Group.serializer(), g)), SetOptions.merge())
            .addOnFailureListener { Log.w(TAG, "putGroup", it) }
    }

    override fun putExpense(e: Expense) = put(e.groupId, "expenses", e.id, encode(Expense.serializer(), e))
    override fun putRule(r: Rule) = put(r.groupId, "rules", r.id, encode(Rule.serializer(), r))
    override fun putPayment(p: Payment) = put(p.groupId, "payments", p.id, encode(Payment.serializer(), p))
    override fun putAudit(a: AuditEvent) = put(a.groupId, "audit", a.id, encode(AuditEvent.serializer(), a))

    override fun delete(groupId: String, collection: String, id: String) {
        groupRef(groupId).collection(collection).document(id).delete()
            .addOnFailureListener { Log.w(TAG, "delete $collection", it) }
    }

    private fun put(groupId: String, col: String, id: String, jsonText: String) {
        groupRef(groupId).collection(col).document(id).set(doc(jsonText))
            .addOnFailureListener { Log.w(TAG, "put $col", it) }
    }

    // ------------------------------------------------------------------ enlaces web

    /** Publica el resultado de una boleta como página web pública y devuelve la URL. */
    suspend fun shareReceipt(receiptId: String): String {
        val db = requireNotNull(db)
        val me = ensureUid()
        val r = requireNotNull(repo.receipt(receiptId))
        val result = SplitCalculator.compute(r)
        require(result.canFinish) { "La boleta tiene errores." }
        val id = r.shareId ?: (newId() + newId())
        val payload = encode(ShareFormatter.Payload.serializer(), ShareFormatter.payload(r, result))
        db.collection(SHARES).document(id).set(
            mapOf("payload" to payload, "ownerUid" to me, "revoked" to false, "createdAt" to FieldValue.serverTimestamp())
        ).await()
        repo.updateReceipt(receiptId) { it.copy(shareId = id, shareRevoked = false) }
        return shareUrl(id)
    }

    suspend fun revokeShare(receiptId: String) {
        val db = requireNotNull(db)
        ensureUid()
        val id = requireNotNull(repo.receipt(receiptId)?.shareId)
        db.collection(SHARES).document(id).update("revoked", true).await()
        repo.updateReceipt(receiptId) { it.copy(shareRevoked = true) }
    }

    fun shareUrl(shareId: String): String {
        val host = BuildConfig.FIREBASE_EMULATOR_HOST
        val project = app?.options?.projectId ?: ""
        return if (host.isNotEmpty()) "http://$host:5000/s/$shareId" else "https://$project.web.app/s/$shareId"
    }

    private fun <T> encode(ser: KSerializer<T>, v: T) = json.encodeToString(ser, v)
    private fun <T> decode(ser: KSerializer<T>, text: String?): T = json.decodeFromString(ser, requireNotNull(text))

    companion object {
        private const val TAG = "CloudSync"
        private const val GROUPS = "groups"
        private const val SHARES = "shares"

        @Volatile private var instance: CloudSync? = null
        fun get(context: Context): CloudSync = instance ?: synchronized(this) {
            instance ?: CloudSync(context.applicationContext, Repository.get(context)).also { instance = it }
        }

        /**
         * Usa app/google-services.json si existe. Si no, y la app se compiló para el emulador local,
         * crea un proyecto de prueba "demo-…" (no necesita cuenta). Si no hay nada, devuelve null.
         */
        private fun initFirebase(context: Context): FirebaseApp? {
            FirebaseApp.getApps(context).firstOrNull()?.let { return it }
            FirebaseApp.initializeApp(context)?.let { return it }
            if (BuildConfig.FIREBASE_EMULATOR_HOST.isEmpty()) return null
            val options = FirebaseOptions.Builder()
                .setProjectId("demo-bemu")
                .setApplicationId("1:000000000000:android:0000000000000000")
                .setApiKey("demo-api-key")
                .build()
            return FirebaseApp.initializeApp(context, options)
        }
    }
}
