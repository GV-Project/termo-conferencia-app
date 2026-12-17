package com.gvproject.termo

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.math.abs

object Ocr {
    private val UNITS = setOf("BOMB", "UNIDADE", "UNID", "UN", "PACOTE", "PCT", "RESMA", "CX", "CAIXA", "KG", "LT", "PAR", "FRASCO", "L")
    private val SMALL = setOf("de", "da", "do", "das", "dos", "e", "a", "o", "com", "para", "em")

    data class Linha(val texto: String, val box: Rect)
    data class Parte(val linhas: List<Linha>, val area: Rect)
    class Deteccao(val comprovante: Boolean, val bmp: Bitmap, val linhas: List<Linha>) {
        val texto: String get() = linhas.joinToString(" ") { it.texto }
    }

    /** Lê o texto da imagem (cada linha com sua posição). */
    suspend fun reconhecer(bmp: Bitmap): List<Linha> = suspendCancellableCoroutine { cont ->
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { t ->
                cont.resume(t.textBlocks.flatMap { it.lines }.mapNotNull { l -> l.boundingBox?.let { Linha(l.text, it) } })
            }
            .addOnFailureListener { cont.resumeWithException(it) }
    }

    suspend fun linhas(bmp: Bitmap): List<String> = agrupar(reconhecer(bmp))

    private fun rodar(b: Bitmap, deg: Int): Bitmap =
        if (deg == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(deg.toFloat()) }, true)

    private val PISTA = Regex("COMPROVANTE|Requisi|Atendid|Unidade de Custo|Total Atendido", RegexOption.IGNORE_CASE)

    /** Descobre se a imagem é um comprovante (testando as 4 rotações) ou uma foto comum. */
    suspend fun detectar(bmp: Bitmap): Deteccao {
        var primeira: List<Linha>? = null
        for (deg in intArrayOf(0, 90, 270, 180)) {
            val b = rodar(bmp, deg)
            val ls = reconhecer(b)
            if (primeira == null) primeira = ls
            if (PISTA.findAll(ls.joinToString(" ") { it.texto }).count() >= 2) return Deteccao(true, b, ls)
        }
        return Deteccao(false, bmp, primeira ?: emptyList())
    }

    /** Separa vários comprovantes que estejam na mesma foto (um título "COMPROVANTE" por papel). */
    fun dividir(ls: List<Linha>, w: Int, h: Int): List<Parte> {
        val pad = 40
        fun uniao(l: List<Linha>): Rect { val r = Rect(l[0].box); l.forEach { r.union(it.box) }; return r }
        fun limitar(r: Rect, l: Int, t: Int, rt: Int, b: Int): Rect =
            Rect(maxOf(r.left - pad, l), maxOf(r.top - pad, t), minOf(r.right + pad, rt), minOf(r.bottom + pad, b))
        if (ls.isEmpty()) return emptyList()
        val tit = ls.filter { it.texto.contains("COMPROVANTE", true) }
        if (tit.size < 2) return listOf(Parte(ls, limitar(uniao(ls), 0, 0, w, h)))
        val xs = tit.map { it.box.centerX() }; val ys = tit.map { it.box.centerY() }
        val horizontal = (xs.max() - xs.min()) >= (ys.max() - ys.min())
        val lim = (if (horizontal) xs else ys).sorted().zipWithNext { a, b -> (a + b) / 2 }
        fun idx(l: Linha): Int { val c = if (horizontal) l.box.centerX() else l.box.centerY(); return lim.count { c >= it } }
        return ls.groupBy { idx(it) }.toSortedMap().map { (k, g) ->
            val a = if (k > 0) lim[k - 1] else 0
            val z = if (k < lim.size) lim[k] else (if (horizontal) w else h)
            val u = uniao(g)
            Parte(g, if (horizontal) limitar(u, a, 0, z, h) else limitar(u, 0, a, w, z))
        }
    }

    fun agrupar(ls: List<Linha>): List<String> {
        val ordenadas = ls.sortedBy { it.box.centerY() }
        val rows = mutableListOf<MutableList<Linha>>()
        for (l in ordenadas) {
            val last = rows.lastOrNull()
            if (last != null) {
                val cy = last.map { it.box.centerY() }.average()
                if (abs(l.box.centerY() - cy) < 0.6 * l.box.height()) { last.add(l); continue }
            }
            rows.add(mutableListOf(l))
        }
        return rows.map { r -> r.sortedBy { it.box.left }.joinToString(" ") { it.texto } }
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
