package cl.bemu.ui.split

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import cl.bemu.data.Receipt
import cl.bemu.data.Repository
import cl.bemu.data.newId
import cl.bemu.domain.OcrRow
import cl.bemu.domain.ReceiptParser
import cl.bemu.domain.SampleReceipt
import cl.bemu.ocr.OcrEngine
import cl.bemu.ui.common.AppScaffold
import cl.bemu.ui.common.Banner
import cl.bemu.ui.common.BannerKind
import cl.bemu.ui.common.Muted
import cl.bemu.ui.common.rememberRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun CaptureScreen(
    sharedUri: Uri?,
    onSharedConsumed: () -> Unit,
    onBack: () -> Unit,
    onReady: (String) -> Unit,
) {
    val context = LocalContext.current
    val repo = rememberRepo()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingPhotoPath by rememberSaveable { mutableStateOf<String?>(null) }

    fun process(source: Uri?, existingFile: File? = null) {
        busy = true
        error = null
        scope.launch {
            try {
                val id = newId()
                val file = existingFile ?: withContext(Dispatchers.IO) { copyToStorage(context, repo, source!!, id) }
                val rows = withContext(Dispatchers.Default) {
                    OcrEngine.readRows(context, Uri.fromFile(file))
                }
                val receipt = buildReceipt(id, rows, file.absolutePath)
                repo.upsertReceipt(receipt)
                onReady(receipt.id)
            } catch (e: Exception) {
                // El detalle técnico va al registro; al usuario, un mensaje que pueda entender.
                android.util.Log.w("CaptureScreen", "No se pudo leer la imagen", e)
                error = "No pudimos abrir esa imagen. Prueba con otra foto, elígela desde la galería o ingresa las líneas a mano."
            } finally {
                busy = false
            }
        }
    }

    val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val path = pendingPhotoPath
        if (ok && path != null) process(null, File(path)) else path?.let { File(it).delete() }
        pendingPhotoPath = null
    }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) process(uri)
    }

    LaunchedEffect(sharedUri) {
        if (sharedUri != null) {
            onSharedConsumed()
            process(sharedUri)
        }
    }

    AppScaffold(title = "Dividir una cuenta", onBack = onBack) { mod ->
        Column(
            mod.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (busy) {
                Spacer(Modifier.height(80.dp))
                CircularProgressIndicator()
                Text("Leyendo la boleta…", style = MaterialTheme.typography.titleMedium)
                Muted("El texto se reconoce en tu teléfono; la foto no sale del dispositivo.")
                return@Column
            }
            Text("¿Cómo quieres agregar la boleta?", style = MaterialTheme.typography.titleLarge)
            Muted("No necesitas cuenta. Revisarás cada línea antes de repartir.")
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = {
                    val file = File(repo.imagesDir, "${newId()}.jpg")
                    pendingPhotoPath = file.absolutePath
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    takePicture.launch(uri)
                },
                modifier = Modifier.fillMaxWidth().height(60.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text("Tomar foto", style = MaterialTheme.typography.titleMedium) }
            OutlinedButton(
                onClick = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text("Elegir de la galería") }
            OutlinedButton(
                onClick = {
                    val r = Receipt(merchant = "", lines = emptyList())
                    repo.upsertReceipt(r)
                    onReady(r.id)
                },
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(16.dp),
            ) { Text("Ingresar a mano") }
            TextButton(onClick = {
                val r = buildReceipt(newId(), SampleReceipt.rows, null)
                repo.upsertReceipt(r)
                onReady(r.id)
            }) { Text("Probar con una boleta de ejemplo") }
            Muted("También puedes usar “Compartir” desde Fotos o WhatsApp y elegir Bemu.")
            error?.let { Banner(it, BannerKind.ERROR) }
        }
    }
}

private fun buildReceipt(id: String, rows: List<OcrRow>, imagePath: String?): Receipt {
    val parsed = ReceiptParser.parse(rows)
    return Receipt(
        id = id,
        merchant = parsed.merchant,
        date = parsed.date,
        imagePath = imagePath,
        lines = parsed.lines,
        charges = parsed.charges,
        printedSubtotal = parsed.subtotal,
        printedTotal = parsed.total,
    )
}

private fun copyToStorage(context: Context, repo: Repository, uri: Uri, id: String): File {
    val file = File(repo.imagesDir, "$id.jpg")
    context.contentResolver.openInputStream(uri).use { input ->
        requireNotNull(input) { "No se pudo abrir la imagen" }
        file.outputStream().use { input.copyTo(it) }
    }
    return file
}
