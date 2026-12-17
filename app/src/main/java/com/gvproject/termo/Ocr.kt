package com.gvproject.termo

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.math.abs

object Ocr {
    private val UNITS = setOf("BOMB", "UNIDADE", "UNID", "UN", "PACOTE", "PCT", "RESMA", "CX", "CAIXA", "KG", "LT", "PAR", "FRASCO", "L")
    private val SMALL = setOf("de", "da", "do", "das", "dos", "e", "a", "o", "com", "para", "em")

    /** Lê o texto da imagem e devolve as linhas já agrupadas por posição vertical (uma linha da tabela = uma string). */
    suspend fun linhas(bmp: Bitmap): List<String> = suspendCancellableCoroutine { cont ->
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { cont.resume(agrupar(it)) }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    private fun agrupar(t: Text): List<String> {
        val ls = t.textBlocks.flatMap { it.lines }.filter { it.boundingBox != null }.sortedBy { it.boundingBox!!.centerY() }
        val rows = mutableListOf<MutableList<Text.Line>>()
        for (l in ls) {
            val b = l.boundingBox!!
            val last = rows.lastOrNull()
            if (last != null) {
                val cy = last.map { it.boundingBox!!.centerY() }.average()
                if (abs(b.centerY() - cy) < 0.6 * b.height()) { last.add(l); continue }
            }
            rows.add(mutableListOf(l))
        }
        return rows.map { r -> r.sortedBy { it.boundingBox!!.left }.joinToString(" ") { it.text } }
    }

    private fun money(s: String) = s.replace(".", "").replace(",", ".").toDouble()

    fun bonito(s0: String): String {
        var s = s0.replace(Regex("[_—\\\\|{}\\[\\]]+"), " ")
        s = s.replace(Regex("(\\d+)\\s*G/M2", RegexOption.IGNORE_CASE), "$1 g/m²")
        val out = ArrayList<String>()
        for ((i, w0) in s.trim().split(Regex("\\s+")).withIndex()) {
            val w = w0.trim('-', ',', '.')
            if (w.isEmpty()) continue
            out.add(
                when {
                    w.uppercase() in setOf("AA", "AAA") -> w.uppercase()
                    w.any { it.isDigit() } -> if (Regex("[A-Z]\\d+").matches(w)) w else w.lowercase()
                    w.lowercase() in SMALL && i > 0 -> w.lowercase()
                    else -> w.lowercase().replaceFirstChar { it.uppercase() }
                }
            )
        }
        return out.joinToString(" ")
    }

    fun interpretar(rows: List<String>): ReqOcr {
        val texto = rows.joinToString("\n")
        val num = Regex("""\b(\d{3,5})\s*/\s*(20\d\d)\b""").find(texto)?.let { "${it.groupValues[1]}/${it.groupValues[2]}" } ?: ""
        val data = (Regex("""Atendid\S*\s+em:?\s*(\d{2}/\d{2}/\d{4})""").find(texto)
            ?: Regex("""(\d{2}/\d{2}/\d{4})""").find(texto))?.groupValues?.get(1) ?: ""
        var sigla = ""; var unidade = ""
        Regex("""Requisit\w*:?\s*(.+)""").find(texto)?.let {
            val p = it.groupValues[1].split(" - ").map { s -> s.trim() }
            if (p.size >= 3) {
                sigla = p.last()
                unidade = bonito(p[2].replace(Regex("""\s*\(.*?\)"""), ""))
            } else unidade = bonito(it.groupValues[1])
        }
        val total = Regex("""Total\s+Atendido:?\W*R\S?\s*([\d.]+,\d{2})""").find(texto)?.let { money(it.groupValues[1]) }
        val itemRe = Regex("""^\W*(\d{10,13})\s+(.+?)\s+(\d{1,5})[.,]?\s*\W{0,2}R[S${'$'}]\s?([\d.]+,\d{2})""")
        val itens = rows.mapNotNull { ln ->
            val m = itemRe.find(ln.trim()) ?: return@mapNotNull null
            val nome = m.groupValues[2].replace(Regex("[_—\\\\|]+"), " ").trim().split(Regex("\\s+")).toMutableList()
            while (nome.isNotEmpty() && nome.last().trim('.', ',').uppercase() in UNITS) nome.removeAt(nome.size - 1)
            ItemOcr(bonito(nome.joinToString(" ")), m.groupValues[3].toDouble(), money(m.groupValues[4]))
        }
        return ReqOcr(num, data, sigla, unidade, itens, total)
    }
}
