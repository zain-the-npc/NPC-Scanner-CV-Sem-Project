package com.example.docscanner

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

object PdfMaker {
    /** Long edge of the picture inside the PDF. 1754 px = A4 at 150 dpi. Lower = smaller file. */
    private const val PDF_EDGE_PX = 1754
    private const val PAGE_LONG_PT = 842f

    /** Returns true if the PDF was saved. */
    suspend fun export(
        context: Context,
        pages: List<Page>,
        doOcr: Boolean,
        lang: String,
        onProgress: (Int) -> Unit
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            Toast.makeText(context, "PDF export needs Android 10+", Toast.LENGTH_LONG).show()
            return false
        }
        val doc = PdfDocument()
        try {
            for ((i, pg) in pages.withIndex()) {
                val bmp = BitmapFactory.decodeByteArray(pg.jpeg, 0, pg.jpeg.size)
                var words: List<Word> = emptyList()
                var f = 1f
                val sc = PAGE_LONG_PT / max(bmp.width, bmp.height).toFloat()
                if (doOcr) {
                    onProgress(i + 1)
                    val res = withContext(Dispatchers.Default) {
                        val ob = CvScanner.ocrImage(bmp)
                        Pair(Ocr.read(context, ob, lang), ob.width)
                    }
                    words = res.first.words
                    f = (bmp.width.toFloat() / res.second) * sc
                } else {
                    f = sc
                }
                val small = withContext(Dispatchers.Default) { shrinkForPdf(bmp) }
                addPage(doc, i + 1, bmp.width, bmp.height, small, words, f, sc)
                small.recycle()
                bmp.recycle()
            }

            val name = "NPC_Scan_" +
                    SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date()) + ".pdf"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/NPC Scanner")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri == null) {
                Toast.makeText(context, "Could not save PDF", Toast.LENGTH_LONG).show()
                return false
            }
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri)?.use { doc.writeTo(it) }
            }
            return true
        } catch (e: Exception) {
            Toast.makeText(context, "PDF failed: ${e.message}", Toast.LENGTH_LONG).show()
            return false
        } finally {
            doc.close()
        }
    }

    /** Shrink to PDF_EDGE_PX, snap near-white to pure white, drop low colour bits: much smaller PDF. */
    private fun shrinkForPdf(src: Bitmap): Bitmap {
        val long = max(src.width, src.height)
        val k = if (long > PDF_EDGE_PX) PDF_EDGE_PX.toFloat() / long else 1f
        val w = (src.width * k).toInt().coerceAtLeast(1)
        val h = (src.height * k).toInt().coerceAtLeast(1)
        val img = if (k < 1f) Bitmap.createScaledBitmap(src, w, h, true)
        else src.copy(Bitmap.Config.ARGB_8888, true)
        val px = IntArray(w * h)
        img.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) {
            val v = px[i]
            val r = (v shr 16) and 0xFF
            val g = (v shr 8) and 0xFF
            val b = v and 0xFF
            px[i] = if (r > 238 && g > 238 && b > 238) -1
            else (0xFF shl 24) or ((r and 0xF8) shl 16) or ((g and 0xF8) shl 8) or (b and 0xF8)
        }
        img.setPixels(px, 0, w, 0, 0, w, h)
        return img
    }

    private fun addPage(
        doc: PdfDocument, number: Int, bw: Int, bh: Int, img: Bitmap,
        words: List<Word>, f: Float, sc: Float
    ) {
        val wPt = (bw * sc).toInt().coerceAtLeast(1)
        val hPt = (bh * sc).toInt().coerceAtLeast(1)
        val page = doc.startPage(PdfDocument.PageInfo.Builder(wPt, hPt, number).create())
        val c = page.canvas
        c.drawBitmap(img, null, RectF(0f, 0f, wPt.toFloat(), hPt.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))

        // hidden text layer: nearly invisible words placed over the real words
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(1, 0, 0, 0) }
        for (word in words) {
            val r = word.rect
            val left = r.left * f
            val bottom = r.bottom * f
            val ww = (r.right - r.left) * f
            val hh = (r.bottom - r.top) * f
            if (ww < 1f || hh < 1f) continue
            p.textSize = hh * 0.8f
            val tw = p.measureText(word.text)
            if (tw <= 0f) continue
            c.save()
            c.translate(left, bottom - hh * 0.2f)
            c.scale(ww / tw, 1f)
            c.drawText(word.text, 0f, 0f, p)
            c.restore()
        }
        doc.finishPage(page)
    }
}