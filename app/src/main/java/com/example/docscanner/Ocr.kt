package com.example.docscanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

class Word(val text: String, val rect: Rect)
class OcrResult(val text: String, val words: List<Word>, val w: Int, val h: Int)

object Ocr {
    private var api: TessBaseAPI? = null
    private var curLang = ""

    private fun copyData(context: Context) {
        val dir = File(context.filesDir, "tessdata")
        dir.mkdirs()
        for (name in context.assets.list("tessdata") ?: emptyArray()) {
            val out = File(dir, name)
            if (!out.exists()) {
                context.assets.open("tessdata/$name").use { i ->
                    out.outputStream().use { o -> i.copyTo(o) }
                }
            }
        }
    }

    private fun clean(s: String) = s.filter { it != '\u200e' && it != '\u200f' }

    @Synchronized
    fun read(context: Context, bmp: Bitmap, lang: String = "eng+urd"): OcrResult {
        if (api == null || curLang != lang) {
            api?.recycle()
            copyData(context)
            val a = TessBaseAPI()
            if (!a.init(context.filesDir.absolutePath, lang)) {
                a.recycle()
                return OcrResult("OCR init failed (language files missing?)", emptyList(), 0, 0)
            }
            a.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO)
            api = a
            curLang = lang
        }
        val a = api!!
        a.setImage(bmp)
        val text = clean(a.utF8Text ?: "")
        val words = ArrayList<Word>()
        val iter = a.resultIterator
        if (iter != null) {
            iter.begin()
            do {
                val s = iter.getUTF8Text(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                val r = iter.getBoundingRect(TessBaseAPI.PageIteratorLevel.RIL_WORD)
                if (!s.isNullOrBlank()) words.add(Word(clean(s).trim(), r))
            } while (iter.next(TessBaseAPI.PageIteratorLevel.RIL_WORD))
            iter.delete()
        }
        a.clear()
        return OcrResult(text, words, bmp.width, bmp.height)
    }
}