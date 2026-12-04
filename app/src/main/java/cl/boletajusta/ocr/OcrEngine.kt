package cl.boletajusta.ocr

import android.content.Context
import android.net.Uri
import cl.boletajusta.domain.OcrRow
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await

/**
 * OCR en el dispositivo con ML Kit (sin enviar la foto a servidores).
 * Las líneas detectadas se agrupan en filas por altura, porque en muchas boletas
 * la descripción y el precio quedan en bloques/columnas distintos.
 */
object OcrEngine {

    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    suspend fun readRows(context: Context, uri: Uri): List<OcrRow> {
        val image = InputImage.fromFilePath(context, uri)
        val text = recognizer.process(image).await()
        return toRows(text)
    }

    private data class Piece(val text: String, val top: Int, val bottom: Int, val left: Int, val confidence: Float) {
        val centerY get() = (top + bottom) / 2
        val height get() = (bottom - top).coerceAtLeast(1)
    }

    private fun toRows(text: Text): List<OcrRow> {
        val pieces = text.textBlocks.flatMap { block ->
            block.lines.mapNotNull { line ->
                val box = line.boundingBox ?: return@mapNotNull null
                Piece(line.text, box.top, box.bottom, box.left, line.confidence)
            }
        }
        if (pieces.isEmpty()) return emptyList()
        val medianHeight = pieces.map { it.height }.sorted()[pieces.size / 2]
        val tolerance = (medianHeight * 0.55).toInt().coerceAtLeast(4)

        val rows = mutableListOf<MutableList<Piece>>()
        pieces.sortedBy { it.centerY }.forEach { p ->
            val row = rows.lastOrNull()
            if (row != null && kotlin.math.abs(row.map { it.centerY }.average() - p.centerY) <= tolerance) {
                row += p
            } else {
                rows += mutableListOf(p)
            }
        }
        return rows.map { row ->
            val sorted = row.sortedBy { it.left }
            OcrRow(
                text = sorted.joinToString("  ") { it.text },
                confidence = sorted.minOf { it.confidence },
            )
        }
    }
}
