package com.example.docscanner
import org.opencv.photo.Photo
import android.graphics.PointF
import android.graphics.Bitmap
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object CvScanner {
    class Out(
        val debug: Bitmap,
        val scan: Bitmap,
        val found: Boolean,
        val ms: Long,
        val warped: Mat
    )

    /** How the saved page looks. MAGIC = white paper, real ink colours (default). */
    enum class Look { MAGIC, GRAY, BW }

    @Volatile
    var look = Look.MAGIC

    /** Long edge (pixels) of every saved page. Keeps pages the same size and files small. */
    private const val PAGE_MAX_EDGE = 2400

    private var ready = false
    fun ensureInit() {
        if (!ready) ready = OpenCVLoader.initLocal()
    }

    /** Fast detection for the live preview: 4 corners as 0..1 fractions (tl, tr, br, bl), or null. */
    fun live(bmp: Bitmap): List<PointF>? {
        ensureInit()
        val rgba = Mat(); Utils.bitmapToMat(bmp, rgba)
        val rgb = Mat(); Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        val (c, found) = findCorners(rgb)
        if (!found) return null
        return c.map { PointF((it.x / rgb.cols()).toFloat(), (it.y / rgb.rows()).toFloat()) }
    }

    /** Median height of letter-sized blobs. Ignores specks, so a loose crop cannot fool it. */
    private fun medianCharHeight(gray: Mat): Double? {
        val b = Mat()
        Imgproc.threshold(gray, b, 0.0, 255.0, Imgproc.THRESH_BINARY_INV + Imgproc.THRESH_OTSU)
        val o = Mat()
        Imgproc.morphologyEx(b, o, Imgproc.MORPH_OPEN, Mat.ones(2, 2, CvType.CV_8U))
        val labels = Mat();
        val stats = Mat();
        val cents = Mat()
        val n = Imgproc.connectedComponentsWithStats(o, labels, stats, cents)
        val st = IntArray(stats.rows() * stats.cols()); stats.get(0, 0, st)
        val hs = ArrayList<Double>()
        val maxH = 0.15 * gray.rows()
        for (i in 1 until n) {
            val hgt = st[i * 5 + 3];
            val area = st[i * 5 + 4]
            if (area >= 25 && hgt >= 6 && hgt <= maxH) hs.add(hgt.toDouble())
        }
        if (hs.size < 40) return null
        hs.sort()
        return hs[hs.size / 2]
    }

    /** Gray, high-contrast image made only for the OCR engine. Never shown to the user. */
    fun prepForOcr(rgb: Mat, targetH: Double = 24.0): Bitmap {
        val src = if (isDim(rgb)) logBoost(rgb) else rgb
        var g = cleanGray(src)
        val ls = max(g.rows(), g.cols())
        if (ls > 2400) {
            val f = 2400.0 / ls
            val r = Mat(); Imgproc.resize(g, r, Size(), f, f, Imgproc.INTER_AREA); g = r
        }
        val mh = medianCharHeight(g)
        if (mh != null) {
            val f = max(0.5, min(2.0, targetH / mh))
            if (f < 0.8 || f > 1.25) {
                val r = Mat()
                Imgproc.resize(
                    g,
                    r,
                    Size(),
                    f,
                    f,
                    if (f > 1) Imgproc.INTER_CUBIC else Imgproc.INTER_AREA
                )
                g = r
            }
        }
        val ls2 = max(g.rows(), g.cols())
        if (ls2 > 3200) {
            val f = 3200.0 / ls2
            val r = Mat(); Imgproc.resize(g, r, Size(), f, f, Imgproc.INTER_AREA); g = r
        }
        return toBitmap(enhance(g))
    }

    /** OCR image made from an already saved page. Word boxes must be scaled back by page.width / result.width. */
    fun ocrImage(page: Bitmap): Bitmap {
        ensureInit()
        val rgba = Mat(); Utils.bitmapToMat(page, rgba)
        val rgb = Mat(); Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        val out = prepForOcr(rgb)
        rgb.release(); rgba.release()
        return out
    }

    private fun expand(c: List<Point>, w: Int, h: Int, k: Double): List<Point> {
        val cx = c.sumOf { it.x } / 4
        val cy = c.sumOf { it.y } / 4
        return c.map {
            Point(
                (cx + (it.x - cx) * k).coerceIn(0.0, w - 1.0),
                (cy + (it.y - cy) * k).coerceIn(0.0, h - 1.0)
            )
        }
    }

    /**
     * Page corners as 0..1 fractions (tl, tr, br, bl).
     * If the live box is given, it is snapped again to the real paper edges on the full photo.
     * A tiny 1.5% margin is added so no text touches the border.
     */
    fun detectCorners(bmp: Bitmap, hint: List<PointF>?): List<PointF> {
        ensureInit()
        val rgba = Mat(); Utils.bitmapToMat(bmp, rgba)
        val rgb = Mat(); Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        val base: List<PointF> = if (hint != null && hint.size == 4) {
            val f = 800.0 / rgb.rows()
            val small = Mat(); Imgproc.resize(rgb, small, Size(), f, f, Imgproc.INTER_AREA)
            val g = Mat(); Imgproc.cvtColor(small, g, Imgproc.COLOR_RGB2GRAY)
            val sw = small.cols().toDouble();
            val sh = small.rows().toDouble()
            val q0 = hint.map { Point(it.x * sw, it.y * sh) }
            val q1 = refineQuad(g, q0, 0.03, 14.0)
            val a0 = polyArea(q0);
            val a1 = polyArea(q1)
            val ok = anglesOk(q1) && a1 > 0.8 * a0 && a1 < 1.25 * a0
            (if (ok) q1 else q0).map { PointF((it.x / sw).toFloat(), (it.y / sh).toFloat()) }
        } else {
            val (c, _) = findCorners(rgb)
            c.map { PointF((it.x / rgb.cols()).toFloat(), (it.y / rgb.rows()).toFloat()) }
        }
        val cx = base.map { it.x }.sum() / 4f
        val cy = base.map { it.y }.sum() / 4f
        return base.map {
            PointF(
                (cx + (it.x - cx) * 1.015f).coerceIn(0f, 1f),
                (cy + (it.y - cy) * 1.015f).coerceIn(0f, 1f)
            )
        }
    }

    /** Flatten + clean one page from fractional corners. Returns the page image that goes into the PDF. */
    fun renderPage(photo: Bitmap, c: List<PointF>): Bitmap {
        ensureInit()
        val rgba = Mat(); Utils.bitmapToMat(photo, rgba)
        val rgb = Mat(); Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        val pts = c.map { Point(it.x * rgb.cols().toDouble(), it.y * rgb.rows().toDouble()) }
        val warped = warp(rgb, pts)
        val capped = trimEdges(deskew(capSize(warped)))
        val out: Mat = when (look) {
            Look.MAGIC -> magic(capped)
            Look.GRAY -> softGray(capped)
            Look.BW -> enhance(cleanGray(capped))
        }
        val bmp = toBitmap(out)
        warped.release(); rgb.release(); rgba.release()
        return bmp
    }

    /** Cuts 1.5% off every side: removes desk and paper-edge smudges. */
    private fun trimEdges(m: Mat, frac: Double = 0.015): Mat {
        val dx = (m.cols() * frac).toInt();
        val dy = (m.rows() * frac).toInt()
        return Mat(m, Rect(dx, dy, m.cols() - 2 * dx, m.rows() - 2 * dy)).clone()
    }

    /** Angle (degrees) that makes the text lines level. */
    private fun estimateSkew(gray: Mat): Double {
        val f = 700.0 / max(gray.cols(), gray.rows())
        val small = Mat()
        if (f < 1.0) Imgproc.resize(gray, small, Size(), f, f, Imgproc.INTER_AREA) else gray.copyTo(
            small
        )
        val bl = Mat(); Imgproc.GaussianBlur(small, bl, Size(3.0, 3.0), 0.0)
        val b = Mat()
        Imgproc.adaptiveThreshold(
            bl,
            b,
            255.0,
            Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
            Imgproc.THRESH_BINARY_INV,
            31,
            12.0
        )
        val o = Mat(); Imgproc.morphologyEx(b, o, Imgproc.MORPH_OPEN, Mat.ones(2, 2, CvType.CV_8U))
        val pad = (0.25 * max(o.cols(), o.rows())).toInt()
        val p = Mat(); Core.copyMakeBorder(
            o,
            p,
            pad,
            pad,
            pad,
            pad,
            Core.BORDER_CONSTANT,
            Scalar(0.0)
        )
        val c = Point(p.cols() / 2.0, p.rows() / 2.0)
        fun score(a: Double): Double {
            val m = Imgproc.getRotationMatrix2D(c, a, 1.0)
            val r = Mat(); Imgproc.warpAffine(p, r, m, p.size(), Imgproc.INTER_NEAREST)
            val s = Mat(); Core.reduce(r, s, 1, Core.REDUCE_SUM, CvType.CV_32S)
            val v = IntArray(s.rows()); s.get(0, 0, v)
            var t = 0.0
            for (i in 1 until v.size) {
                val d = (v[i] - v[i - 1]).toDouble(); t += d * d
            }
            return t
        }

        var best = 0.0;
        var bs = -1.0
        var a = -8.0
        while (a <= 8.0) {
            val s = score(a); if (s > bs) {
                bs = s; best = a
            }; a += 1.0
        }
        var fine = best; bs = -1.0
        a = best - 1.0
        while (a <= best + 1.0 + 1e-9) {
            val s = score(a); if (s > bs) {
                bs = s; fine = a
            }; a += 0.2
        }
        return fine
    }

    /** Rotates the page so text lines are level. Skips tiny angles. */
    private fun deskew(rgb: Mat): Mat {
        val g = Mat(); Imgproc.cvtColor(rgb, g, Imgproc.COLOR_RGB2GRAY)
        val a = estimateSkew(g)
        if (abs(a) < 0.4) return rgb
        val m = Imgproc.getRotationMatrix2D(Point(rgb.cols() / 2.0, rgb.rows() / 2.0), a, 1.0)
        val out = Mat()
        Imgproc.warpAffine(rgb, out, m, rgb.size(), Imgproc.INTER_CUBIC, Core.BORDER_REPLICATE)
        return out
    }

    private fun capSize(m: Mat): Mat {
        val ls = max(m.rows(), m.cols())
        if (ls <= PAGE_MAX_EDGE) return m
        val f = PAGE_MAX_EDGE.toDouble() / ls
        val r = Mat(); Imgproc.resize(m, r, Size(), f, f, Imgproc.INTER_AREA)
        return r
    }

    private fun gammaLut(g: Double): Mat {
        val arr = ByteArray(256) { i ->
            (255.0 * Math.pow(i / 255.0, g)).roundToInt().coerceIn(0, 255).toByte()
        }
        val lut = Mat(1, 256, CvType.CV_8U); lut.put(0, 0, arr)
        return lut
    }

    /**
     * Magic look: paper becomes white, ink keeps its real colour, shadows and uneven light disappear.
     * Method: estimate the paper colour at low resolution (dilate removes ink, blur smooths),
     * divide the photo by it, apply a soft curve, lift saturation a little, sharpen lightly.
     */
    fun magic(rgb: Mat): Mat {
        val w = rgb.cols();
        val h = rgb.rows()
        val f = 600.0 / max(w, h)
        val sm = Mat(); Imgproc.resize(rgb, sm, Size(), f, f, Imgproc.INTER_AREA)
        val sml = max(sm.cols(), sm.rows())
        val k = max(5, (0.012 * sml).toInt() or 1)
        val bg = Mat(); Imgproc.dilate(sm, bg, Mat.ones(k, k, CvType.CV_8U))
        Imgproc.GaussianBlur(bg, bg, Size(0.0, 0.0), max(6.0, 0.03 * sml))
        val bgBig = Mat(); Imgproc.resize(
            bg,
            bgBig,
            Size(w.toDouble(), h.toDouble()),
            0.0,
            0.0,
            Imgproc.INTER_LINEAR
        )
        val flat = Mat(); Core.divide(rgb, bgBig, flat, 255.0 * 1.04)       // paper -> white
        val curved = Mat(); Core.LUT(
            flat,
            gammaLut(1.35),
            curved
        )           // keep ink colourful, not black
        val hsv = Mat(); Imgproc.cvtColor(curved, hsv, Imgproc.COLOR_RGB2HSV)
        val ch = ArrayList<Mat>(); Core.split(hsv, ch)
        ch[1].convertTo(ch[1], CvType.CV_8U, 1.25)                           // a little more colour
        Core.merge(ch, hsv)
        val col = Mat(); Imgproc.cvtColor(hsv, col, Imgproc.COLOR_HSV2RGB)
        val bl = Mat(); Imgproc.GaussianBlur(col, bl, Size(0.0, 0.0), 1.4)
        val out = Mat(); Core.addWeighted(col, 1.5, bl, -0.5, 0.0, out)      // light unsharp mask
        sm.release(); bg.release(); bgBig.release(); flat.release(); curved.release()
        hsv.release(); col.release(); bl.release()
        return out
    }

    /** Soft gray look: even light, no hard black. */
    fun softGray(rgb: Mat): Mat {
        val g = cleanGray(rgb)
        val c = Mat(); Core.LUT(g, gammaLut(1.15), c)
        val bl = Mat(); Imgproc.GaussianBlur(c, bl, Size(0.0, 0.0), 1.4)
        val out = Mat(); Core.addWeighted(c, 1.4, bl, -0.4, 0.0, out)
        return out
    }

    fun process(bmp: Bitmap, hint: List<PointF>? = null): Out {
        if (!ready) ready = OpenCVLoader.initLocal()
        val t0 = System.currentTimeMillis()
        val rgba = Mat()
        Utils.bitmapToMat(bmp, rgba)
        val rgb = Mat()
        Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)

        val (corners0, found) = if (hint != null)
            Pair(
                hint.map { Point(it.x * rgb.cols().toDouble(), it.y * rgb.rows().toDouble()) },
                true
            )
        else findCorners(rgb)
        val corners = expand(corners0, rgb.cols(), rgb.rows(), 1.03)
        val scan = warp(rgb, corners)

        val dbg = rgb.clone()
        Imgproc.polylines(
            dbg,
            listOf(MatOfPoint(*corners.toTypedArray())),
            true,
            Scalar(0.0, 255.0, 0.0),
            8
        )
        return Out(
            toBitmap(dbg),
            toBitmap(cleanGray(scan)),
            found,
            System.currentTimeMillis() - t0,
            scan
        )
    }

    private fun toBitmap(m: Mat): Bitmap {
        val b = Bitmap.createBitmap(m.cols(), m.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(m, b)
        return b
    }

    private fun order(p: List<Point>): List<Point> {
        val tl = p.minByOrNull { it.x + it.y }!!
        val br = p.maxByOrNull { it.x + it.y }!!
        val tr = p.minByOrNull { it.y - it.x }!!
        val bl = p.maxByOrNull { it.y - it.x }!!
        return listOf(tl, tr, br, bl)
    }

    @Volatile
    var splitSpread = true

    private fun polyArea(p: List<Point>): Double {
        var s = 0.0
        for (i in p.indices) {
            val a = p[i];
            val b = p[(i + 1) % p.size]
            s += a.x * b.y - b.x * a.y
        }
        return abs(s) / 2
    }

    private fun anglesOk(q: List<Point>): Boolean {
        for (i in 0..3) {
            val a = q[(i + 3) % 4];
            val b = q[i];
            val c = q[(i + 1) % 4]
            val v1x = a.x - b.x;
            val v1y = a.y - b.y
            val v2x = c.x - b.x;
            val v2y = c.y - b.y
            val cos = (v1x * v2x + v1y * v2y) /
                    (sqrt(v1x * v1x + v1y * v1y) * sqrt(v2x * v2x + v2y * v2y) + 1e-9)
            val ang = Math.toDegrees(Math.acos(cos.coerceIn(-1.0, 1.0)))
            if (ang < 55 || ang > 125) return false
        }
        return true
    }

    private fun lerp(a: Point, b: Point, t: Double) =
        Point(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

    private fun toQuad(hullPts: List<Point>): List<Point>? {
        if (hullPts.size < 4) return null
        val h2 = MatOfPoint2f(*hullPts.toTypedArray())
        val peri = Imgproc.arcLength(h2, true)
        for (eps in doubleArrayOf(0.015, 0.025, 0.04, 0.06, 0.08)) {
            val ap = MatOfPoint2f()
            Imgproc.approxPolyDP(h2, ap, eps * peri, true)
            if (ap.total() == 4L) return order(ap.toList())
        }
        val r = Imgproc.minAreaRect(h2)
        val box = arrayOfNulls<Point>(4)
        r.points(box)
        return order(box.filterNotNull())
    }

    private fun edgeSupport(q: List<Point>, edges: Mat): Double {
        var hit = 0;
        var tot = 0
        for (i in 0..3) {
            val a = q[i];
            val b = q[(i + 1) % 4]
            for (k in 0 until 30) {
                val t = k / 30.0
                val x = (a.x + (b.x - a.x) * t).toInt().coerceIn(0, edges.cols() - 1)
                val y = (a.y + (b.y - a.y) * t).toInt().coerceIn(0, edges.rows() - 1)
                tot++
                if (edges.get(y, x)[0] > 0) hit++
            }
        }
        return hit.toDouble() / tot
    }

    private fun scoreQuad(q: List<Point>, hullArea: Double, sw: Int, sh: Int, edges: Mat): Double {
        val qa = polyArea(q)
        val af = qa / (sw.toDouble() * sh)
        if (af < 0.08 || af > 0.9) return 0.0
        if (!anglesOk(q)) return 0.0
        val rect = (hullArea / qa).coerceAtMost(1.0)
        val m = 0.015
        val border =
            q.count { it.x < sw * m || it.x > sw * (1 - m) || it.y < sh * m || it.y > sh * (1 - m) }
        val borderW = if (border >= 3) 0.2 else if (border == 2) 0.6 else 1.0
        val cx = q.sumOf { it.x } / 4 / sw - 0.5
        val cy = q.sumOf { it.y } / 4 / sh - 0.5
        val d = sqrt(cx * cx + cy * cy) / 0.5
        val centerW = Math.exp(-d * d)
        val es = edgeSupport(q, edges)
        return sqrt(af) * rect * rect * borderW * centerW * (0.4 + 0.6 * es)
    }

    private fun collect(
        mask: Mat,
        sw: Int,
        sh: Int,
        edges: Mat,
        out: MutableList<Pair<Double, List<Point>>>
    ) {
        val cnts = ArrayList<MatOfPoint>()
        Imgproc.findContours(
            mask.clone(),
            cnts,
            Mat(),
            Imgproc.RETR_EXTERNAL,
            Imgproc.CHAIN_APPROX_SIMPLE
        )
        for (c in cnts.sortedByDescending { Imgproc.contourArea(it) }.take(5)) {
            if (Imgproc.contourArea(c) < 0.06 * sw * sh) break
            val hull = MatOfInt()
            Imgproc.convexHull(c, hull)
            val pts = c.toArray()
            val hp = hull.toArray().map { pts[it] }
            val q = toQuad(hp) ?: continue
            val s = scoreQuad(q, polyArea(hp), sw, sh, edges)
            if (s > 0) out.add(Pair(s, q))
        }
    }

    /**
     * Snaps each side of a rough quad onto the real paper edge.
     * For 32 points along a side it looks across the side (a little inwards and outwards) for the
     * strongest bright-to-dark step, fits a robust line through those points, then re-intersects
     * neighbouring lines to get the new corners. A side with too few good points stays as it was.
     * gray0 = plain gray image (no blur needed), q = ordered corners (tl, tr, br, bl) in its pixels.
     */
    private fun refineQuad(
        gray0: Mat,
        q: List<Point>,
        bwFrac: Double = 0.05,
        thr: Double = 14.0
    ): List<Point> {
        val w = gray0.cols();
        val h = gray0.rows()
        val bl = Mat(); Imgproc.GaussianBlur(gray0, bl, Size(0.0, 0.0), 1.6)
        val px = ByteArray(w * h); bl.get(0, 0, px)
        fun at(x: Double, y: Double): Int {
            if (x < 2 || y < 2 || x > w - 3 || y > h - 3) return -1
            return px[y.roundToInt() * w + x.roundToInt()].toInt() and 0xFF
        }

        val cx = q.sumOf { it.x } / 4;
        val cy = q.sumOf { it.y } / 4
        val bw = max(6, (bwFrac * h).toInt())
        val lines = ArrayList<DoubleArray>()          // each line = vx, vy, x0, y0
        for (i in 0..3) {
            val a = q[i];
            val b = q[(i + 1) % 4]
            var dx = b.x - a.x;
            var dy = b.y - a.y
            val len = sqrt(dx * dx + dy * dy)
            if (len < 1e-6) {
                lines.add(doubleArrayOf(1.0, 0.0, a.x, a.y)); continue
            }
            dx /= len; dy /= len
            var nx = dy;
            var ny = -dx                  // outward normal of this side
            val mx = (a.x + b.x) / 2;
            val my = (a.y + b.y) / 2
            if (nx * (mx - cx) + ny * (my - cy) < 0) {
                nx = -nx; ny = -ny
            }
            val pts = ArrayList<Point>()
            for (k in 0 until 32) {
                val t = 0.08 + 0.84 * k / 31.0
                val p0x = a.x + (b.x - a.x) * t;
                val p0y = a.y + (b.y - a.y) * t
                var bestG = -1e9;
                var bx = 0.0;
                var by = 0.0;
                var ok = false
                for (s in -bw..bw) {
                    var ins = 0;
                    var out = 0;
                    var good = true
                    for (o in 2..4) {
                        val vi = at(p0x + nx * (s - o), p0y + ny * (s - o))
                        val vo = at(p0x + nx * (s + o), p0y + ny * (s + o))
                        if (vi < 0 || vo < 0) {
                            good = false; break
                        }
                        ins += vi; out += vo
                    }
                    if (!good) continue
                    val g = (ins - out) / 3.0 - 0.25 * abs(s)
                    if (g > bestG) {
                        bestG = g; bx = p0x + nx * s; by = p0y + ny * s; ok = true
                    }
                }
                if (ok && bestG > thr) pts.add(Point(bx, by))
            }
            if (pts.size >= 8) {
                val ln = Mat()
                Imgproc.fitLine(
                    MatOfPoint2f(*pts.toTypedArray()),
                    ln,
                    Imgproc.DIST_HUBER,
                    0.0,
                    0.01,
                    0.01
                )
                val v = FloatArray(4); ln.get(0, 0, v)
                lines.add(
                    doubleArrayOf(
                        v[0].toDouble(),
                        v[1].toDouble(),
                        v[2].toDouble(),
                        v[3].toDouble()
                    )
                )
            } else {
                lines.add(doubleArrayOf(dx, dy, a.x, a.y))
            }
        }
        val diag = sqrt((w.toDouble() * w + h.toDouble() * h))
        val res = ArrayList<Point>()
        for (i in 0..3) {
            val l1 = lines[(i + 3) % 4];
            val l2 = lines[i]
            val d = l1[0] * l2[1] - l1[1] * l2[0]
            var c = q[i]
            if (abs(d) > 1e-6) {
                val t = ((l2[2] - l1[2]) * l2[1] - (l2[3] - l1[3]) * l2[0]) / d
                val p = Point(l1[2] + l1[0] * t, l1[3] + l1[1] * t)
                val ex = p.x - q[i].x;
                val ey = p.y - q[i].y
                if (sqrt(ex * ex + ey * ey) <= 0.10 * diag) {
                    c = Point(p.x.coerceIn(0.0, w - 1.0), p.y.coerceIn(0.0, h - 1.0))
                }
            }
            res.add(c)
        }
        return res
    }

    /**
     * Book gutter: a dark vertical valley that shows up on MANY rows (text and ruled lines only
     * make random dips, a real fold is dark on almost every row). Returns x as a 0..1 fraction or null.
     */
    private fun findGutter(gray: Mat): Double? {
        val w = gray.cols();
        val h = gray.rows()
        if (w < 40 || h < 40) return null
        val bl = Mat(); Imgproc.GaussianBlur(gray, bl, Size(0.0, 0.0), 1.5)
        val px = ByteArray(w * h); bl.get(0, 0, px)
        var total = 0.0
        for (v in px) total += (v.toInt() and 0xFF)
        val mean = (total / px.size).coerceAtLeast(1.0)
        val side = max(4, (0.07 * w).toInt())
        val y0 = (0.08 * h).toInt();
        val y1 = (0.92 * h).toInt()
        val rows = (y1 - y0).toDouble()
        val sc = DoubleArray(w);
        val dep = DoubleArray(w)
        for (x in (0.2 * w).toInt() until (0.8 * w).toInt()) {
            if (x - side < 0 || x + side >= w) continue
            var cnt = 0;
            var sum = 0.0
            for (y in y0 until y1) {
                val d =
                    ((px[y * w + x - side].toInt() and 0xFF) + (px[y * w + x + side].toInt() and 0xFF)) / 2.0 -
                            (px[y * w + x].toInt() and 0xFF)
                if (d > 6.0) cnt++
                sum += d
            }
            sc[x] = cnt / rows
            dep[x] = sum / rows / mean
        }
        var bestX = -1;
        var best = 0.0
        for (x in sc.indices) if (sc[x] > best) {
            best = sc[x]; bestX = x
        }
        if (bestX < 0) return null
        val far = (0.06 * w).toInt()
        var second = 0.0
        for (x in sc.indices) if (abs(x - bestX) > far && sc[x] > second) second = sc[x]
        if (best < 0.5 || best < 1.35 * second || dep[bestX] < 0.02) return null
        return bestX.toDouble() / w
    }

    private fun maybeSplit(small: Mat, q: List<Point>, sw: Int, sh: Int): List<Point> {
        val flat = warp(small, q)
        val g = Mat(); Imgproc.cvtColor(flat, g, Imgproc.COLOR_RGB2GRAY)
        val f = 240.0 / max(g.cols(), g.rows())
        val gs = Mat(); Imgproc.resize(g, gs, Size(), f, f, Imgproc.INTER_AREA)
        val gv = findGutter(gs) ?: return q

        val top = lerp(q[0], q[1], gv);
        val bot = lerp(q[3], q[2], gv)
        val halves = listOf(
            listOf(q[0], top, bot, q[3]),
            listOf(top, q[1], q[2], bot)
        )
        val fx = sw / 2.0;
        val fy = sh / 2.0
        val pick = halves.minByOrNull { hq ->
            val cx = hq.sumOf { it.x } / 4 - fx
            val cy = hq.sumOf { it.y } / 4 - fy
            cx * cx + cy * cy
        }!!
        return if (polyArea(pick) < 0.05 * sw * sh) q else pick
    }

    fun findCorners(rgb: Mat): Pair<List<Point>, Boolean> {
        val h = rgb.rows();
        val w = rgb.cols()
        val scale = 500.0 / h
        val small = Mat()
        Imgproc.resize(rgb, small, Size(), scale, scale, Imgproc.INTER_AREA)
        val sh = small.rows();
        val sw = small.cols()

        val gray0 = Mat(); Imgproc.cvtColor(small, gray0, Imgproc.COLOR_RGB2GRAY)
        val gray = Mat(); Imgproc.GaussianBlur(gray0, gray, Size(5.0, 5.0), 0.0)
        val edges = Mat(); Imgproc.Canny(gray, edges, 50.0, 150.0)
        Imgproc.dilate(edges, edges, Mat.ones(3, 3, CvType.CV_8U), Point(-1.0, -1.0), 2)

        val hsv = Mat(); Imgproc.cvtColor(small, hsv, Imgproc.COLOR_RGB2HSV)
        // paper brightness, estimated from the middle of the frame
        val vch = Mat(); Core.extractChannel(hsv, vch, 2)
        val mid = Mat(vch, Rect(sw * 3 / 10, sh * 3 / 10, sw * 4 / 10, sh * 4 / 10)).clone()
        val vb = ByteArray(mid.rows() * mid.cols()); mid.get(0, 0, vb)
        val vs = vb.map { it.toInt() and 0xFF }.sorted()
        val p80 = vs[(vs.size * 0.8).toInt().coerceAtMost(vs.size - 1)]

        fun hsvMask(vMin: Double, sMax: Double): Mat {
            val m = Mat()
            Core.inRange(hsv, Scalar(0.0, 0.0, vMin), Scalar(180.0, sMax, 255.0), m)
            return m
        }

        val bases = ArrayList<Mat>()
        bases.add(hsvMask(150.0, 55.0))
        bases.add(hsvMask(120.0, 70.0))
        bases.add(hsvMask(max(60.0, 0.8 * p80), 90.0))
        val ot = Mat()
        Imgproc.threshold(gray, ot, 0.0, 255.0, Imgproc.THRESH_BINARY + Imgproc.THRESH_OTSU)
        bases.add(ot)

        val cands = ArrayList<Pair<Double, List<Point>>>()
        for (b in bases) {
            val closed = Mat()
            Imgproc.morphologyEx(b, closed, Imgproc.MORPH_CLOSE, Mat.ones(25, 25, CvType.CV_8U))
            for (k in intArrayOf(15, 31)) {
                val o = Mat()
                Imgproc.morphologyEx(closed, o, Imgproc.MORPH_OPEN, Mat.ones(k, k, CvType.CV_8U))
                collect(o, sw, sh, edges, cands)
            }
        }
        val best = cands.maxByOrNull { it.first }
        if (best == null || best.first < 0.08) {
            return Pair(
                listOf(
                    Point(0.0, 0.0),
                    Point(w - 1.0, 0.0),
                    Point(w - 1.0, h - 1.0),
                    Point(0.0, h - 1.0)
                ),
                false
            )
        }
        var q = best.second
        // snap the rough blob quad onto the real paper edges
        val rq = refineQuad(gray0, q)
        val a0 = polyArea(q);
        val a1 = polyArea(rq)
        if (anglesOk(rq) && a1 > 0.6 * a0 && a1 < 1.4 * a0) q = rq
        if (splitSpread) q = maybeSplit(small, q, sw, sh)
        return Pair(q.map { Point(it.x / scale, it.y / scale) }, true)
    }

    /** Keeps the live box steady: stays on one page, only jumps after several frames agree. */
    class BoxTracker {
        private var cur: List<PointF>? = null
        private var miss = 0
        private var diff = 0

        private fun dist(a: List<PointF>, b: List<PointF>): Float {
            var s = 0f
            for (i in 0..3) {
                val dx = a[i].x - b[i].x;
                val dy = a[i].y - b[i].y
                s += kotlin.math.sqrt(dx * dx + dy * dy)
            }
            return s / 4
        }

        fun update(n: List<PointF>?): List<PointF>? {
            val c = cur
            if (n == null) {
                miss++
                if (miss > 8) {
                    cur = null; diff = 0
                }
                return cur
            }
            miss = 0
            if (c == null) {
                cur = n; diff = 0; return cur
            }
            if (dist(c, n) < 0.10f) {
                cur = c.mapIndexed { i, p ->
                    PointF(
                        p.x * 0.6f + n[i].x * 0.4f,
                        p.y * 0.6f + n[i].y * 0.4f
                    )
                }
                diff = 0
            } else {
                diff++
                if (diff >= 4) {
                    cur = n; diff = 0
                }
            }
            return cur
        }
    }

    fun cleanGray(rgb: Mat): Mat {
        val gray = Mat()
        Imgproc.cvtColor(rgb, gray, Imgproc.COLOR_RGB2GRAY)
        val k = max(31, (min(gray.rows(), gray.cols()) / 20) or 1)
        val bg = Mat()
        Imgproc.dilate(gray, bg, Mat.ones(7, 7, CvType.CV_8U))
        Imgproc.medianBlur(bg, bg, if (k % 2 == 0) k + 1 else k)
        val flat = Mat()
        Core.divide(gray, bg, flat, 255.0)
        Core.normalize(flat, flat, 0.0, 255.0, Core.NORM_MINMAX)
        return flat
    }

    private fun isDim(rgb: Mat): Boolean {
        val g = Mat(); Imgproc.cvtColor(rgb, g, Imgproc.COLOR_RGB2GRAY)
        return Core.mean(g).`val`[0] < 90.0
    }

    /** Log transform s = c*log(1+r): lifts dark photos. */
    private fun logBoost(rgb: Mat): Mat {
        val c = 255.0 / kotlin.math.ln(256.0)
        val arr =
            ByteArray(256) { i -> (c * kotlin.math.ln(1.0 + i)).toInt().coerceIn(0, 255).toByte() }
        val lut = Mat(1, 256, CvType.CV_8U); lut.put(0, 0, arr)
        val out = Mat(); Core.LUT(rgb, lut, out)
        return out
    }

    /** Contrast stretch: loP percentile -> black, hiP percentile -> pure white. */
    private fun levels(g: Mat, loP: Double, hiP: Double): Mat {
        val hist = Mat()
        Imgproc.calcHist(listOf(g), MatOfInt(0), Mat(), hist, MatOfInt(256), MatOfFloat(0f, 256f))
        val h = FloatArray(256); hist.get(0, 0, h)
        val total = g.total().toDouble()
        fun pct(p: Double): Int {
            var c = 0.0
            for (i in 0..255) {
                c += h[i]; if (c >= total * p) return i
            }
            return 255
        }

        val lo = pct(loP).toDouble()
        val hi = max(max(lo + 30.0, pct(hiP).toDouble()), 140.0)
        val out = Mat()
        g.convertTo(out, CvType.CV_8U, 255.0 / (hi - lo), -lo * 255.0 / (hi - lo))
        return out
    }

    /** Scanner look for OCR and the B&W look: median -> levels -> gamma -> sharpen. Input = flat gray page. */
    fun enhance(flat: Mat): Mat {
        val a = Mat(); Imgproc.medianBlur(flat, a, 3)               // salt & pepper noise
        val b = levels(a, 0.005, 0.25)                               // paper -> white
        val gam = ByteArray(256) { i ->
            (255.0 * Math.pow(i / 255.0, 1.25)).toInt().coerceIn(0, 255).toByte()
        }
        val lut = Mat(1, 256, CvType.CV_8U); lut.put(0, 0, gam)
        val c = Mat(); Core.LUT(b, lut, c)                           // gamma (power-law)
        val k = Mat(3, 3, CvType.CV_32F)
        k.put(0, 0, floatArrayOf(0f, -0.5f, 0f, -0.5f, 3f, -0.5f, 0f, -0.5f, 0f))
        val d = Mat(); Imgproc.filter2D(c, d, -1, k)                 // sharpening kernel
        return d
    }

    fun warp(rgb: Mat, c: List<Point>): Mat {
        fun d(a: Point, b: Point) = sqrt((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y))
        val (tl, tr, br, bl) = c
        val wd = max(d(br, bl), d(tr, tl)).toInt()
        val ht = max(d(tr, br), d(tl, bl)).toInt()
        val dst = MatOfPoint2f(
            Point(0.0, 0.0),
            Point(wd - 1.0, 0.0),
            Point(wd - 1.0, ht - 1.0),
            Point(0.0, ht - 1.0)
        )
        val m = Imgproc.getPerspectiveTransform(MatOfPoint2f(*c.toTypedArray()), dst)
        val out = Mat()
        Imgproc.warpPerspective(rgb, out, m, Size(wd.toDouble(), ht.toDouble()))
        return out
    }
}
