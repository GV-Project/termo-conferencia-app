package com.gvproject.termo

import android.content.Context
import android.graphics.*
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlin.math.*

object Scan {
    fun load(ctx: Context, uri: Uri, maxSide: Int): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (max(o.outWidth, o.outHeight) / s > maxSide * 2) s *= 2
        val o2 = BitmapFactory.Options().apply { inSampleSize = s }
        var bmp = ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it, null, o2)!! }
        val ori = ctx.contentResolver.openInputStream(uri)!!.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }
        val m = Matrix()
        when (ori) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
        }
        val k = min(1f, maxSide.toFloat() / max(bmp.width, bmp.height))
        m.postScale(k, k)
        bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        return bmp
    }

    private fun gray(b: Bitmap): IntArray {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        for (i in px.indices) {
            val c = px[i]
            px[i] = (((c shr 16) and 255) * 299 + ((c shr 8) and 255) * 587 + (c and 255) * 114) / 1000
        }
        return px
    }

    private fun angulo(b: Bitmap): Float {
        val w = 500
        val h = max(1, b.height * w / b.width)
        val s = Bitmap.createScaledBitmap(b, w, h, true)
        val g = gray(s)
        val hist = IntArray(256); for (v in g) hist[v]++
        var acc = 0; var th = 0
        val alvo = g.size * 15 / 100
        for (i in 0..255) { acc += hist[i]; if (acc >= alvo) { th = i; break } }
        val xs = ArrayList<Int>(); val ys = ArrayList<Int>()
        for (y in 0 until h) for (x in 0 until w) if (g[y * w + x] <= th) { xs.add(x); ys.add(y) }
        fun score(deg: Double): Double {
            val r = Math.toRadians(deg); val c = cos(r); val sn = sin(r)
            val bins = IntArray(h + w + 2)
            for (i in xs.indices) {
                val yy = (ys[i] * c - xs[i] * sn).roundToInt() + w
                if (yy in bins.indices) bins[yy]++
            }
            val mean = bins.average()
            return bins.sumOf { (it - mean) * (it - mean) }
        }
        var best = 0.0; var bs = -1.0
        var d = -6.0
        while (d <= 6.01) { val sc = score(d); if (sc > bs) { bs = sc; best = d }; d += 0.5 }
        var fine = best; bs = -1.0
        d = best - 0.5
        while (d <= best + 0.51) { val sc = score(d); if (sc > bs) { bs = sc; fine = d }; d += 0.1 }
        return fine.toFloat()
    }

    /** Endireita, uniformiza a iluminação, deixa o fundo branco e recorta. */
    fun prep(src: Bitmap): Bitmap {
        val ang = angulo(src)
        val rot = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        Canvas(rot).apply {
            drawColor(Color.WHITE)
            rotate(-ang, src.width / 2f, src.height / 2f)
            drawBitmap(src, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        val w = rot.width; val h = rot.height
        val g = gray(rot)
        // fundo estimado: máximo por bloco, suavizado, interpolado
        val bs = 16
        val gw = (w + bs - 1) / bs; val gh = (h + bs - 1) / bs
        var grid = FloatArray(gw * gh)
        for (by in 0 until gh) for (bx in 0 until gw) {
            var mx = 0
            for (y in by * bs until min(h, by * bs + bs)) for (x in bx * bs until min(w, bx * bs + bs)) mx = max(mx, g[y * w + x])
            grid[by * gw + bx] = mx.toFloat()
        }
        repeat(2) {
            val ng = FloatArray(grid.size)
            for (by in 0 until gh) for (bx in 0 until gw) {
                var s = 0f; var n = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val yy = by + dy; val xx = bx + dx
                    if (yy in 0 until gh && xx in 0 until gw) { s += grid[yy * gw + xx]; n++ }
                }
                ng[by * gw + bx] = s / n
            }
            grid = ng
        }
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val fy = (y / bs.toFloat() - 0.5f).coerceIn(0f, gh - 1f)
            val y0 = fy.toInt(); val y1 = min(gh - 1, y0 + 1); val ty = fy - y0
            for (x in 0 until w) {
                val fx = (x / bs.toFloat() - 0.5f).coerceIn(0f, gw - 1f)
                val x0 = fx.toInt(); val x1 = min(gw - 1, x0 + 1); val tx = fx - x0
                val bg = (grid[y0 * gw + x0] * (1 - tx) + grid[y0 * gw + x1] * tx) * (1 - ty) +
                    (grid[y1 * gw + x0] * (1 - tx) + grid[y1 * gw + x1] * tx) * ty
                val a = g[y * w + x] / max(bg, 1f)
                out[y * w + x] = (((a - 0.38f) / 0.55f).coerceIn(0f, 1f) * 255).toInt()
            }
        }
        val m = 12
        for (y in 0 until h) for (x in 0 until w) if (y < m || y >= h - m || x < m || x >= w - m) out[y * w + x] = 255
        var x0 = w; var x1 = 0; var y0 = h; var y1 = 0
        for (y in 0 until h) for (x in 0 until w) if (out[y * w + x] < 160) {
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        if (x1 <= x0 || y1 <= y0) { x0 = 0; y0 = 0; x1 = w - 1; y1 = h - 1 }
        val p = 28
        x0 = max(0, x0 - p); y0 = max(0, y0 - p); x1 = min(w - 1, x1 + p); y1 = min(h - 1, y1 + p)
        val cw = x1 - x0 + 1; val ch = y1 - y0 + 1
        val px = IntArray(cw * ch)
        for (y in 0 until ch) for (x in 0 until cw) {
            val v = out[(y + y0) * w + (x + x0)]
            px[y * cw + x] = Color.rgb(v, v, v)
        }
        return Bitmap.createBitmap(px, cw, ch, Bitmap.Config.ARGB_8888)
    }
}
