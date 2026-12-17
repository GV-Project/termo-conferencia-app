package com.gvproject.termo

import android.graphics.*
import android.graphics.pdf.PdfDocument
import java.io.OutputStream
import java.util.Locale
import kotlin.math.min

private data class Card(val r: PReq, val i: PItem, val f: String, val k: Int)

/** Gera o PDF do Termo de Conferência (modelo executivo). Coordenadas y contadas de baixo para cima. */
class PdfMaker(private val cfg: Cfg, private val dataConf: String, private val reqs: List<PReq>) {
    companion object {
        const val W = 595f
        const val HT = 842f
        const val M = 36f
        const val CW = W - 2 * M
        val NAVY = Color.parseColor("#0B1F3A"); val GRAY = Color.parseColor("#5B6573"); val LINE = Color.parseColor("#D5DBE3")
        val BG = Color.parseColor("#F3F5F8"); val GREEN = Color.parseColor("#1E7B45"); val OR = Color.parseColor("#B35C00")
        val ORBG = Color.parseColor("#FFF3E0"); val GOLD = Color.parseColor("#B8954A"); val RED = Color.parseColor("#B3261E")
        val REDBG = Color.parseColor("#FDECEA"); val SOFT = Color.parseColor("#DCE5F2")
        val REG: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        val BOLD: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }

    fun write(out: OutputStream) {
        val n = Doc(PdfDocument(), 0).run()
        val d = PdfDocument()
        Doc(d, n).run()
        d.writeTo(out)
        d.close()
    }

    private fun n(x: Double) = if (x == Math.rint(x)) x.toLong().toString() else x.toString().replace('.', ',')
    private fun brl(v: Double) = String.format(Locale("pt", "BR"), "R$ %,.2f", v)
    private fun juntar(l: List<String>) = if (l.size == 1) l[0] else l.dropLast(1).joinToString(", ") + " e " + l.last()
    private fun estado(i: PItem): Triple<String, Int, String> {
        val d = i.recebido - i.pedido
        return when {
            d == 0.0 -> Triple("ok", GREEN, "OK")
            d > 0 -> Triple("mais", OR, "+" + n(d))
            else -> Triple("menos", RED, "-" + n(-d))
        }
    }

    private inner class Doc(val doc: PdfDocument, val total: Int) {
        var p = 0
        var page: PdfDocument.Page? = null
        lateinit var c: Canvas
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val itens = reqs.flatMap { r -> r.itens.map { r to it } }

        fun start() {
            page?.let { doc.finishPage(it) }
            p++
            page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, p).create())
            c = page!!.canvas
        }

        fun t(x: Float, y: Float, s: String, size: Float = 10f, bold: Boolean = false, col: Int = NAVY, al: Int = 0) {
            paint.reset(); paint.isAntiAlias = true; paint.textSize = size
            paint.typeface = if (bold) BOLD else REG; paint.color = col
            val xx = when (al) { 1 -> x - paint.measureText(s) / 2; 2 -> x - paint.measureText(s); else -> x }
            c.drawText(s, xx, HT - y, paint)
        }

        fun fit(s0: String, w: Float, size: Float, bold: Boolean = false): String {
            paint.reset(); paint.textSize = size; paint.typeface = if (bold) BOLD else REG
            var s = s0
            while (paint.measureText(s) > w && s.length > 4) s = s.dropLast(2).trimEnd().removeSuffix("…") + "…"
            return s
        }

        fun rect(x: Float, y: Float, w: Float, h: Float, col: Int, r: Float = 0f, stroke: Boolean = false, sw: Float = 1f) {
            paint.reset(); paint.isAntiAlias = true; paint.color = col
            paint.style = if (stroke) Paint.Style.STROKE else Paint.Style.FILL; paint.strokeWidth = sw
            val rf = RectF(x, HT - y - h, x + w, HT - y)
            if (r > 0) c.drawRoundRect(rf, r, r, paint) else c.drawRect(rf, paint)
        }

        fun line(x1: Float, y1: Float, x2: Float, y2: Float, col: Int, sw: Float = 1f, round: Boolean = false) {
            paint.reset(); paint.isAntiAlias = true; paint.color = col; paint.strokeWidth = sw
            if (round) paint.strokeCap = Paint.Cap.ROUND
            c.drawLine(x1, HT - y1, x2, HT - y2, paint)
        }

        fun fitImg(path: String, x: Float, y: Float, w: Float, h: Float, border: Int? = null) {
            val b = BitmapFactory.decodeFile(path) ?: return
            val k = min(w / b.width, h / b.height)
            val dw = b.width * k; val dh = b.height * k
            val l = x + (w - dw) / 2; val bt = y + (h - dh) / 2
            c.drawBitmap(b, null, RectF(l, HT - bt - dh, l + dw, HT - bt), Paint(Paint.FILTER_BITMAP_FLAG))
            if (border != null) rect(l, bt, dw, dh, border, stroke = true)
            b.recycle()
        }

        fun nova(titulo: String, sub: String) {
            start()
            rect(0f, HT - 76, W, 76f, NAVY); rect(0f, HT - 79, W, 3f, GOLD)
            t(M, HT - 27, "${cfg.sigla}  ·  ${cfg.setor.uppercase()}", 9f, true, GOLD)
            t(M, HT - 49, titulo, 19f, true, Color.WHITE)
            t(M, HT - 65, sub, 10f, false, SOFT)
            line(M, 36f, W - M, 36f, LINE)
            t(M, 23f, "Termo de Conferência de Materiais · " + juntar(reqs.map { it.num }), 8f, false, GRAY)
            t(W - M, 23f, "Página $p de $total", 8f, false, GRAY, 2)
        }

        fun check(x: Float, y: Float, col: Int, kind: String = "ok") {
            rect(x, y, 22f, 22f, col, 4f)
            if (kind == "menos") {
                line(x + 6, y + 6, x + 16, y + 16, Color.WHITE, 2.8f, true); line(x + 6, y + 16, x + 16, y + 6, Color.WHITE, 2.8f, true)
            } else {
                line(x + 5, y + 11, x + 9.5f, y + 6.5f, Color.WHITE, 2.8f, true); line(x + 9.5f, y + 6.5f, x + 17, y + 15.5f, Color.WHITE, 2.8f, true)
            }
        }

        fun capa() {
            start()
            rect(0f, 0f, W, HT, NAVY); rect(24f, 24f, W - 48, HT - 48, GOLD, stroke = true)
            t(W / 2, HT - 110, cfg.instituicao.uppercase(), 11f, true, Color.WHITE, 1)
            t(W / 2, HT - 128, cfg.setor.uppercase(), 10f, true, GOLD, 1)
            t(W / 2, 520f, "TERMO DE CONFERÊNCIA", 32f, true, Color.WHITE, 1)
            t(W / 2, 480f, "DE MATERIAIS", 32f, true, Color.WHITE, 1)
            line(W / 2 - 60, 405f, W / 2 + 60, 405f, GOLD, 2f)
            val nums = reqs.map { it.num }
            t(W / 2, 378f, (if (nums.size == 1) "Requisição " else "Requisições ") + juntar(nums), 15f, false, SOFT, 1)
            t(W / 2, 358f, "Conferência realizada em $dataConf", 11f, false, GOLD, 1)
            t(W / 2, 110f, cfg.responsavel, 13f, true, Color.WHITE, 1)
            t(W / 2, 93f, cfg.cargo, 10f, false, GOLD, 1)
        }

        fun resumo() {
            val its = itens.map { it.second }
            val div = itens.filter { it.second.recebido != it.second.pedido }
            val sub = "O que foi pedido e o que chegou"
            nova("Resumo", sub)
            val top = HT - 148
            rect(M, top, CW, 52f, BG, 6f)
            if (div.isEmpty()) {
                check(M + 16, top + 15, GREEN)
                t(M + 52, top + 29, if (its.size > 1) "Todos os ${its.size} itens chegaram na quantidade pedida" else "O item chegou na quantidade pedida", 15f, true)
                t(M + 52, top + 11, "Nenhuma divergência encontrada na conferência.", 11f, false, GREEN)
            } else {
                check(M + 16, top + 15, OR)
                t(M + 52, top + 29, "${its.size - div.size} de ${its.size} itens na quantidade pedida", 15f, true)
                val tx = div.take(2).joinToString("; ") { "${it.second.nome}: pedido ${n(it.second.pedido)}, recebido ${n(it.second.recebido)}" }
                t(M + 52, top + 11, fit("Atenção: $tx" + if (div.size > 2) "…" else "", CW - 64, 10.5f), 10.5f, false, OR)
            }
            var y = HT - 178

            fun grupo(y: Float, r: PReq, cont: Boolean): Float {
                val v = r.itens.sumOf { it.preco * it.pedido }
                t(M, y, "Requisição ${r.num}" + (if (r.unidade.isNotBlank()) " · ${r.unidade}" else "") + (if (cont) " (cont.)" else ""), 12.5f, true)
                t(W - M, y, brl(v), 11f, true, NAVY, 2)
                line(M, y - 7, W - M, y - 7, GOLD, 1.5f)
                t(M + 368, y - 22, "PEDIDO", 8f, true, GRAY, 1); t(M + 430, y - 22, "RECEBIDO", 8f, true, GRAY, 1)
                return y - 77
            }
            for (r in reqs) {
                if (y < 210) { nova("Resumo", "$sub (continuação)"); y = HT - 112 }
                var ry = grupo(y, r, false)
                for (i in r.itens) {
                    if (ry < 130) { nova("Resumo", "$sub (continuação)"); ry = grupo(HT - 112, r, true) }
                    val (k, col, lab) = estado(i)
                    if (k != "ok") rect(M, ry, CW, 46f, if (k == "mais") ORBG else REDBG, 5f)
                    check(M + 10, ry + 12, col, k)
                    t(M + 46, ry + 27, fit(i.nome, 300f, 13f, true), 13f, true)
                    if (i.obs.isNotBlank()) t(M + 46, ry + 11, fit(i.obs, 300f, 10f), 10f, false, GRAY)
                    t(M + 368, ry + 16, n(i.pedido), 18f, false, NAVY, 1)
                    t(M + 430, ry + 16, n(i.recebido), 18f, true, col, 1)
                    t(W - M - 8, ry + 19, lab, 11f, true, col, 2)
                    line(M, ry - 3, W - M, ry - 3, LINE)
                    ry -= 52
                }
                y = ry - 4
            }
            line(W / 2 - 120, 95f, W / 2 + 120, 95f, GOLD)
            t(W / 2, 80f, cfg.responsavel, 11f, true, NAVY, 1)
            t(W / 2, 66f, cfg.cargo, 10f, false, GRAY, 1)
        }

        fun fotos() {
            val cards = itens.flatMap { (r, i) -> i.fotos.mapIndexed { k, f -> Card(r, i, f, k) } }
            val w = (CW - 12) / 2; val h = 230f
            for (q in cards.indices step 6) {
                nova("Registro fotográfico", "O que chegou ao Almoxarifado")
                for ((j, cd) in cards.subList(q, min(q + 6, cards.size)).withIndex()) {
                    val x = M + (j % 2) * (w + 12); val y = HT - 88 - (j / 2) * (h + 10) - h
                    val (kind, col, lab) = estado(cd.i)
                    rect(x, y, w, h, white(), 5f); rect(x, y, w, h, if (kind == "ok") LINE else col, 5f, true)
                    t(x + 8, y + h - 16, fit(cd.i.nome + (if (cd.k > 0) " · foto ${cd.k + 1}" else ""), w - 16, 11f, true), 11f, true)
                    val rec = "Pedido: ${n(cd.i.pedido)} · Recebido: ${n(cd.i.recebido)}" + (if (kind == "ok") "" else " ($lab)") + " · Req. ${cd.r.num}"
                    t(x + 8, y + h - 29, fit(rec, w - 16, 9f, kind != "ok"), 9f, kind != "ok", col)
                    fitImg(cd.f, x + 5, y + 22, w - 10, h - 58)
                    t(x + 8, y + 9, fit(cd.i.obs, w - 16, 9f), 9f, false, GRAY)
                }
            }
        }

        fun white() = Color.WHITE

        fun anexos() {
            for (r in reqs) {
                nova("Comprovante de atendimento", "Requisição ${r.num}" + if (r.unidade.isNotBlank()) " · ${r.unidade}" else "")
                fitImg(r.scan, M, 48f, CW, HT - 138, GOLD)
            }
        }

        fun run(): Int {
            capa(); resumo(); fotos(); anexos()
            page?.let { doc.finishPage(it) }
            return p
        }
    }
}
