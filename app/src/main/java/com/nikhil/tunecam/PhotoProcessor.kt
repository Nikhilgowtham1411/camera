package com.nikhil.tunecam

import android.graphics.Bitmap
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/**
 * Full-resolution version of the preview shader.
 * Normal mode adds Google-Camera-style local tone mapping (shadow lift / highlight protection from a
 * heavily blurred luminance map), edge-gated sharpening and chroma denoise.
 */
object PhotoProcessor {

    private const val SMALL_W = 192

    private class Maps(val sw: Int, val sh: Int, val lum: FloatArray, val rgb: FloatArray)

    fun process(src: Bitmap, look: Look): Bitmap {
        val w = src.width
        val h = src.height
        val maps = buildMaps(src, look)
        val dst = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val d = if (w > 3000) 2 else 1
        val band = 128
        val grader = Grader(look, maps, w, h, d)
        val buf = IntArray(w * (band + 2 * d))
        val out = IntArray(w * band)
        var y0 = 0
        while (y0 < h) {
            val y1 = min(h, y0 + band)
            val top = max(0, y0 - d)
            val bot = min(h, y1 + d)
            src.getPixels(buf, 0, w, 0, top, w, bot - top)
            val ys = y0
            val tp = top
            IntStream.range(ys, y1).parallel().forEach { y ->
                grader.row(y, buf, tp, out, (y - ys) * w)
            }
            dst.setPixels(out, 0, w, 0, ys, w, y1 - ys)
            y0 = y1
        }
        return dst
    }

    private fun buildMaps(src: Bitmap, look: Look): Maps {
        val w = src.width
        val h = src.height
        val sw = SMALL_W
        val sh = max(2, Math.round(SMALL_W.toFloat() * h / w))
        val sums = FloatArray(sw * sh * 3)
        val cnt = IntArray(sw * sh)
        val band = 128
        val buf = IntArray(w * band)
        var y0 = 0
        while (y0 < h) {
            val rows = min(band, h - y0)
            src.getPixels(buf, 0, w, 0, y0, w, rows)
            var yy = 0
            while (yy < rows) {
                val sy = (y0 + yy) * sh / h
                var x = 0
                while (x < w) {
                    val idx = sy * sw + x * sw / w
                    val p = buf[yy * w + x]
                    sums[idx * 3] += ((p shr 16) and 255) / 255f
                    sums[idx * 3 + 1] += ((p shr 8) and 255) / 255f
                    sums[idx * 3 + 2] += (p and 255) / 255f
                    cnt[idx]++
                    x += 2
                }
                yy += 2
            }
            y0 += rows
        }
        val rgb = FloatArray(sw * sh * 3)
        val lum = FloatArray(sw * sh)
        for (i in 0 until sw * sh) {
            val c = max(1, cnt[i])
            val r = sums[i * 3] / c
            val g = sums[i * 3 + 1] / c
            val b = sums[i * 3 + 2] / c
            rgb[i * 3] = r
            rgb[i * 3 + 1] = g
            rgb[i * 3 + 2] = b
            lum[i] = 0.2126f * r + 0.7152f * g + 0.0722f * b
        }
        var rgbBlur = rgb
        if (look.bloom > 0f || look.soften > 0f) {
            rgbBlur = boxBlur(rgbBlur, sw, sh, 3, 2)
            rgbBlur = boxBlur(rgbBlur, sw, sh, 3, 2)
        }
        var lumBlur = lum
        if (look.localTone > 0f) {
            lumBlur = boxBlur(lumBlur, sw, sh, 1, 8)
            lumBlur = boxBlur(lumBlur, sw, sh, 1, 8)
            lumBlur = boxBlur(lumBlur, sw, sh, 1, 8)
        }
        return Maps(sw, sh, lumBlur, rgbBlur)
    }

    private fun boxBlur(src: FloatArray, w: Int, h: Int, nch: Int, r: Int): FloatArray {
        val tmp = FloatArray(src.size)
        val out = FloatArray(src.size)
        val n = (2 * r + 1).toFloat()
        for (y in 0 until h) {
            for (c in 0 until nch) {
                var acc = 0f
                for (k in -r..r) acc += src[(y * w + k.coerceIn(0, w - 1)) * nch + c]
                for (x in 0 until w) {
                    tmp[(y * w + x) * nch + c] = acc / n
                    val add = (x + r + 1).coerceAtMost(w - 1)
                    val sub = (x - r).coerceAtLeast(0)
                    acc += src[(y * w + add) * nch + c] - src[(y * w + sub) * nch + c]
                }
            }
        }
        for (x in 0 until w) {
            for (c in 0 until nch) {
                var acc = 0f
                for (k in -r..r) acc += tmp[(k.coerceIn(0, h - 1) * w + x) * nch + c]
                for (y in 0 until h) {
                    out[(y * w + x) * nch + c] = acc / n
                    val add = (y + r + 1).coerceAtMost(h - 1)
                    val sub = (y - r).coerceAtLeast(0)
                    acc += tmp[(add * w + x) * nch + c] - tmp[(sub * w + x) * nch + c]
                }
            }
        }
        return out
    }

    private class Grader(val look: Look, val maps: Maps, val w: Int, val h: Int, val d: Int) {
        private val gR = 1f + 0.10f * look.temp + 0.04f * look.tint
        private val gG = 1f - 0.06f * look.tint
        private val gB = 1f - 0.10f * look.temp + 0.04f * look.tint
        private val evg = Math.pow(2.0, look.ev.toDouble()).toFloat()
        private val xi0 = IntArray(w)
        private val xi1 = IntArray(w)
        private val xf = FloatArray(w)
        private val sw = maps.sw
        private val sh = maps.sh
        private val useBloom = look.bloom > 0f || look.soften > 0f
        private val useLocal = look.localTone > 0f
        private val LN2 = 0.6931472f

        init {
            for (x in 0 until w) {
                val fx = ((x + 0.5f) * sw / w - 0.5f).coerceIn(0f, (sw - 1).toFloat())
                val i0 = floor(fx).toInt()
                xi0[x] = i0
                xi1[x] = min(i0 + 1, sw - 1)
                xf[x] = fx - i0
            }
        }

        private fun smooth(e0: Float, e1: Float, x: Float): Float {
            val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        private fun tone(x: Float): Float {
            val hh = look.highlightRoll
            val x1 = x * (1f + hh) / (1f + hh * x)
            val xc = x1.coerceIn(0f, 1f)
            val x3 = x1 + look.contrast * (xc * xc * (3f - 2f * xc) - xc)
            return look.blackLift + x3 * (1f - look.blackLift)
        }

        fun row(y: Int, buf: IntArray, top: Int, out: IntArray, outBase: Int) {
            val fy = ((y + 0.5f) * sh / h - 0.5f).coerceIn(0f, (sh - 1).toFloat())
            val yi0 = floor(fy).toInt()
            val yi1 = min(yi0 + 1, sh - 1)
            val wy = fy - yi0
            val rowC = (y - top) * w
            val rowU = (max(0, y - d) - top) * w
            val rowD = (min(h - 1, y + d) - top) * w

            val neighbours = IntArray(8)
            for (x in 0 until w) {
                val p = buf[rowC + x]
                val xl = max(0, x - d)
                val xr = min(w - 1, x + d)
                val pl = buf[rowC + xl]
                val pr = buf[rowC + xr]
                val pu = buf[rowU + x]
                val pd = buf[rowD + x]

                val r0 = ((p shr 16) and 255) / 255f
                val g0 = ((p shr 8) and 255) / 255f
                val b0 = (p and 255) / 255f
                // Eight-neighbour chroma estimate. Luma similarity gates each sample so
                // colour noise is reduced in flat areas without averaging across strong edges.
                val pDiag1 = buf[rowU + xl]
                val pDiag2 = buf[rowU + xr]
                val pDiag3 = buf[rowD + xl]
                val pDiag4 = buf[rowD + xr]
                neighbours[0] = pl
                neighbours[1] = pr
                neighbours[2] = pu
                neighbours[3] = pd
                neighbours[4] = pDiag1
                neighbours[5] = pDiag2
                neighbours[6] = pDiag3
                neighbours[7] = pDiag4

                val l0 = 0.2126f * r0 + 0.7152f * g0 + 0.0722f * b0
                var sumR = 0f
                var sumG = 0f
                var sumB = 0f
                var sumW = 0f
                for (np in neighbours) {
                    val nr0 = ((np shr 16) and 255) / 255f
                    val ng0 = ((np shr 8) and 255) / 255f
                    val nb0 = (np and 255) / 255f
                    val nl = 0.2126f * nr0 + 0.7152f * ng0 + 0.0722f * nb0
                    val edge = smooth(0.012f, 0.075f, abs(l0 - nl))
                    val weight = 1f - edge
                    sumR += nr0 * weight
                    sumG += ng0 * weight
                    sumB += nb0 * weight
                    sumW += weight
                }
                val invW = 1f / max(sumW, 0.001f)
                val nr = sumR * invW
                val ng = sumG * invW
                val nb = sumB * invW
                val ln = 0.2126f * nr + 0.7152f * ng + 0.0722f * nb

                // Chroma-only, edge-aware denoise: preserve centre luminance and fine hair/texture.
                var r = r0
                var g = g0
                var b = b0
                if (look.denoise > 0f) {
                    val wgt = look.denoise * (1f - smooth(0.02f, 0.10f, abs(l0 - ln)))
                    r = l0 + (r0 - l0) * (1f - wgt) + (nr - ln) * wgt
                    g = l0 + (g0 - l0) * (1f - wgt) + (ng - ln) * wgt
                    b = l0 + (b0 - l0) * (1f - wgt) + (nb - ln) * wgt
                }

                val x0 = xi0[x]
                val x1 = xi1[x]
                val wx = xf[x]

                // soften + bloom from blurred map
                if (useBloom) {
                    val a = maps.rgb
                    val i00 = (yi0 * sw + x0) * 3
                    val i10 = (yi0 * sw + x1) * 3
                    val i01 = (yi1 * sw + x0) * 3
                    val i11 = (yi1 * sw + x1) * 3
                    val rr = bil(a[i00], a[i10], a[i01], a[i11], wx, wy)
                    val rg = bil(a[i00 + 1], a[i10 + 1], a[i01 + 1], a[i11 + 1], wx, wy)
                    val rb = bil(a[i00 + 2], a[i10 + 2], a[i01 + 2], a[i11 + 2], wx, wy)
                    val s = look.soften
                    r += (rr - r) * s
                    g += (rg - g) * s
                    b += (rb - b) * s
                    val k = look.bloom * 2f
                    val thr = look.bloomThreshold
                    r += max(rr - thr, 0f) * look.bloomColor[0] * k
                    g += max(rg - thr, 0f) * look.bloomColor[1] * k
                    b += max(rb - thr, 0f) * look.bloomColor[2] * k
                }

                // edge-gated sharpening
                if (look.sharpen > 0f) {
                    val dl = l0 - ln
                    val cored = dl * smooth(0.004f, 0.03f, abs(dl))
                    val add = cored * look.sharpen * 1.5f
                    r += add
                    g += add
                    b += add
                }

                // white balance + exposure
                r *= gR * evg
                g *= gG * evg
                b *= gB * evg

                // local tone mapping
                if (useLocal) {
                    val a = maps.lum
                    val base = bil(
                        a[yi0 * sw + x0], a[yi0 * sw + x1], a[yi1 * sw + x0], a[yi1 * sw + x1], wx, wy
                    ) * evg
                    val lg = look.localTone * (0.9f * max(0.42f - base, 0f) - 0.55f * max(base - 0.60f, 0f))
                    val gain = exp(lg * LN2)
                    r *= gain
                    g *= gain
                    b *= gain
                }

                // global tone
                val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val lt = tone(l)
                val tg = (lt / max(l, 0.002f)).coerceIn(0f, 4f)
                r *= tg
                g *= tg
                b *= tg

                // saturation / vibrance with skin protection
                val l2 = 0.2126f * r + 0.7152f * g + 0.0722f * b
                val mx = max(r, max(g, b))
                val mn = min(r, min(g, b))
                val sat0 = (mx - mn) / max(mx, 0.001f)
                var skin = 0f
                if (r > g && g > b) {
                    val t = (g - b) / max(r - b, 0.001f)
                    skin = smooth(0.2f, 0.4f, t) * (1f - smooth(0.65f, 0.85f, t))
                }
                val f = look.saturation * (1f + look.vibrance * (1f - sat0) * (1f - 0.6f * skin))
                r = l2 + (r - l2) * f
                g = l2 + (g - l2) * f
                b = l2 + (b - l2) * f

                // split toning
                val l3 = (0.2126f * r + 0.7152f * g + 0.0722f * b).coerceIn(0f, 1f)
                val sw2 = (1f - l3) * (1f - l3)
                val hw = l3 * l3
                r += look.shadowTint[0] * sw2 + look.highlightTint[0] * hw
                g += look.shadowTint[1] * sw2 + look.highlightTint[1] * hw
                b += look.shadowTint[2] * sw2 + look.highlightTint[2] * hw

                // vignette
                if (look.vignette > 0f) {
                    val nx = (x + 0.5f) / w * 2f - 1f
                    val ny = (y + 0.5f) / h * 2f - 1f
                    val v = 1f - look.vignette * (nx * nx + ny * ny) * 0.5f
                    r *= v
                    g *= v
                    b *= v
                }

                // dither + pack
                var hs = x * 374761393 + y * 668265263
                hs = (hs xor (hs ushr 13)) * 1274126177
                val dn = ((hs ushr 24) / 255f - 0.5f) * 0.8f
                // Deterministic fine monochrome grain; kept subtle to avoid destroying real texture.
                val grainNoise = (((hs ushr 16) and 0xFFFF) / 65535f - 0.5f) * look.grain * 255f
                val noise = dn + grainNoise
                val ri = (r.coerceIn(0f, 1f) * 255f + 0.5f + noise).toInt().coerceIn(0, 255)
                val gi = (g.coerceIn(0f, 1f) * 255f + 0.5f + noise).toInt().coerceIn(0, 255)
                val bi = (b.coerceIn(0f, 1f) * 255f + 0.5f + noise).toInt().coerceIn(0, 255)
                out[outBase + x] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }

        private fun bil(a: Float, b: Float, c: Float, d2: Float, wx: Float, wy: Float): Float {
            val top = a + (b - a) * wx
            val bot = c + (d2 - c) * wx
            return top + (bot - top) * wy
        }
    }
}
