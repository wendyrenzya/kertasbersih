package kertasbersih

import kotlin.math.abs
import kotlin.math.pow

/**
 * Filter halaman. [label] nama untuk ditampilkan, sesuai urutan di sini: yang umum, lalu yang
 * untuk tugas tertentu.
 */
enum class Filter(val label: String) {
    CERAH("Jernih"), STEMPEL("Cap & TTD"), PUDAR("Nota pudar"), KARTU("Kartu ID"), KREM("Krem"),
    HITAM("Teks tegas"), TAJAM("Warna hidup"), PAPAN("Whiteboard"), RATA("Brosur"), ALAMI("Lembut"),
    FOTOKOPI("Siap cetak"), ASLI("Tanpa filter")
}

/** Olah piksel ARGB murni (tanpa kelas Android), jalan di Android maupun komputer. */
object KertasBersih {

    /** Selisih kanal terbesar-terkecil di atas ini dianggap warna, bukan kertas atau tinta hitam. */
    private const val COLORED = 30

    /** [color] > 1 membuat warna lebih pekat. */
    private class Style(
        val black: Int, val white: Int, val gamma: Double, val sharpen: Float,
        val gray: Boolean = false, val color: Float = 1f
    )

    private fun style(filter: Filter) = when (filter) {
        Filter.CERAH -> Style(30, 240, 1.4, 0.7f)
        Filter.ALAMI -> Style(10, 250, 1.1, 0.4f)
        Filter.TAJAM -> Style(35, 235, 1.3, 1.0f, color = 1.5f)
        // Tulisan hitamnya seperti fotokopi, hanya cap dan tanda tangan yang tetap berwarna.
        Filter.STEMPEL -> Style(110, 225, 1.0, 0.7f, color = 1.5f)
        // Tulisan struk termal atau pensil yang tipis ditarik jadi gelap.
        Filter.PUDAR -> Style(150, 244, 1.3, 1.0f, gray = true)
        Filter.KREM -> Style(20, 245, 1.2, 0.5f)
        Filter.FOTOKOPI -> Style(130, 215, 1.0, 0.9f, gray = true)
        Filter.PAPAN -> Style(45, 215, 1.2, 0.8f, color = 1.9f)
        Filter.ASLI, Filter.RATA, Filter.HITAM, Filter.KARTU -> error("Tidak memakai level")
    }

    /**
     * Kertas jadi putih dan tinta pekat: tiap channel dibagi perkiraan warna
     * latar (kertas + bayangan), lalu level diatur dan tepi dipertajam.
     * Mengubah [pixels] di tempat.
     */
    fun apply(pixels: IntArray, w: Int, h: Int, filter: Filter) {
        if (filter == Filter.ASLI) return
        // Kartu punya latar berwarna: diratakan jadi putih justru menghapus desainnya.
        if (filter == Filter.KARTU) return card(pixels, w, h)
        flatten(pixels, w, h)
        // "Anti bayang" cukup sampai di sini: warna dan foto dibiarkan apa adanya.
        if (filter == Filter.RATA) return
        deepenPaleInk(pixels, w, h)
        if (filter == Filter.HITAM) return binarize(pixels, w, h)
        val s = style(filter)
        val lut = IntArray(256) { i ->
            val t = ((i - s.black).toDouble() / (s.white - s.black)).coerceIn(0.0, 1.0)
            (255 * t.pow(s.gamma)).toInt()
        }
        val color = (s.color * 256).toInt()
        // "Nota pudar" hanya menggelapkan yang lebih gelap dari sekelilingnya, supaya sisa bayangan tidak ikut pekat.
        val around = if (filter == Filter.PUDAR) boxBlur(grays(pixels), w, h, maxOf(4, minOf(w, h) / 40)) else null
        for (i in pixels.indices) {
            val p = pixels[i]
            var r = (p shr 16) and 0xFF
            var g = (p shr 8) and 0xFF
            var b = p and 0xFF
            val gray = luma(r, g, b)
            val chroma = maxOf(r, g, b) - minOf(r, g, b)
            if (around != null && gray > 170 && around[i] - gray < 9) {
                pixels[i] = rgb(255, 255, 255)
                continue
            }
            if (s.gray) {
                r = gray; g = gray; b = gray
            } else if (color != 256) {
                r = (gray + (r - gray) * color / 256).coerceIn(0, 255)
                g = (gray + (g - gray) * color / 256).coerceIn(0, 255)
                b = (gray + (b - gray) * color / 256).coerceIn(0, 255)
            }
            if (filter == Filter.STEMPEL) {
                // Peralihan halus supaya tepi huruf hitam tidak jadi bintik warna.
                val keep = ((chroma - COLORED) * 256 / 30).coerceIn(0, 256)
                val ink = lut[gray] * (256 - keep)
                pixels[i] = rgb((ink + r * keep) shr 8, (ink + g * keep) shr 8, (ink + b * keep) shr 8)
            } else {
                pixels[i] = rgb(lut[r], lut[g], lut[b])
            }
        }
        sharpen(pixels, w, h, s.sharpen)
        if (filter == Filter.KREM) tint(pixels, 0xFFEFC4)
    }

    /** Warna kartu dipertahankan: hanya rentang terang-gelapnya direntangkan lalu dipertajam. */
    private fun card(pixels: IntArray, w: Int, h: Int) {
        evenLight(pixels, w, h)
        val count = IntArray(256)
        for (p in pixels) count[luma((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)]++
        fun level(part: Float): Int {
            var seen = 0
            return count.indices.first { seen += count[it]; seen >= pixels.size * part }
        }
        val black = minOf(level(0.02f), 90)
        val white = maxOf(level(0.97f), 170)
        val lut = IntArray(256) { ((it - black) * 255 / (white - black)).coerceIn(0, 255) }
        for (i in pixels.indices) {
            val p = pixels[i]
            pixels[i] = rgb(lut[(p shr 16) and 0xFF], lut[(p shr 8) and 0xFF], lut[p and 0xFF])
        }
        sharpen(pixels, w, h, 1.0f)
    }

    /**
     * Ratakan cahaya tanpa memutihkan latar: tiap piksel dikali satu angka (warnanya tetap),
     * sampai sisi yang berbayang seterang bagian kartu pada umumnya.
     */
    private fun evenLight(pixels: IntArray, w: Int, h: Int) {
        val scale = minOf(1f, 240f / maxOf(w, h))
        val sw = maxOf(1, (w * scale).toInt())
        val sh = maxOf(1, (h * scale).toInt())
        val small = Array(3) { IntArray(sw * sh) }
        shrink(pixels, w, h, small, sw, sh)
        val radius = maxOf(1, minOf(sw, sh) / 4)
        var light = IntArray(sw * sh) { luma(small[0][it], small[1][it], small[2][it]) }
        light = extreme(extreme(light, sw, sh, radius, max = true), sw, sh, radius, max = false)
        repeat(3) { light = boxBlur(light, sw, sh, maxOf(1, radius / 2)) }
        val usual = light.copyOf().apply { sort() }[light.size / 2]
        val gain = IntArray(light.size) { (usual * 256 / maxOf(1, light[it])).coerceIn(205, 440) }
        for (y in 0 until h) {
            val row = (y * sh / h) * sw
            for (x in 0 until w) {
                val i = y * w + x
                val p = pixels[i]
                val k = gain[row + x * sw / w]
                fun lift(shift: Int) = minOf(255, (((p shr shift) and 0xFF) * k) shr 8)
                pixels[i] = rgb(lift(16), lift(8), lift(0))
            }
        }
    }

    /** Terang-gelap tiap piksel. */
    private fun grays(pixels: IntArray) = IntArray(pixels.size) {
        val p = pixels[it]
        luma((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
    }

    /** Putih menjadi warna [paper], hitam tetap hitam. */
    private fun tint(pixels: IntArray, paper: Int) {
        for (i in pixels.indices) {
            val p = pixels[i]
            fun mix(shift: Int) = ((p shr shift) and 0xFF) * ((paper shr shift) and 0xFF) / 255
            pixels[i] = rgb(mix(16), mix(8), mix(0))
        }
    }

    /** Hitam atau putih saja: gelap kalau pekat, atau jelas lebih gelap dari sekelilingnya. */
    private fun binarize(pixels: IntArray, w: Int, h: Int) {
        val gray = grays(pixels)
        val around = boxBlur(gray, w, h, maxOf(4, minOf(w, h) / 40))
        for (i in pixels.indices) {
            val limit = maxOf(150, around[i] - 28)
            // Tepi dibuat sedikit bergradasi supaya huruf tidak bergerigi.
            val v = ((gray[i] - limit + 10) * 255 / 20).coerceIn(0, 255)
            pixels[i] = rgb(v, v, v)
        }
    }

    /** Campur hasil filter [pixels] dengan [original]; [amount] 0..1 = porsi filter. */
    fun blend(pixels: IntArray, original: IntArray, amount: Float) {
        val t = (amount * 256).toInt().coerceIn(0, 256)
        for (i in pixels.indices) {
            val a = original[i]
            val b = pixels[i]
            fun mix(shift: Int) = (((a shr shift) and 0xFF) * (256 - t) + ((b shr shift) and 0xFF) * t) shr 8
            pixels[i] = rgb(mix(16), mix(8), mix(0))
        }
    }

    /** Bagi tiap piksel dengan warna latar di posisinya (latar jadi putih). */
    fun flatten(pixels: IntArray, w: Int, h: Int) {
        val scale = minOf(1f, 240f / maxOf(w, h))
        val sw = maxOf(1, (w * scale).toInt())
        val sh = maxOf(1, (h * scale).toInt())
        val small = Array(3) { IntArray(sw * sh) }
        shrink(pixels, w, h, small, sw, sh)

        // Closing dengan kernel besar: blok gelap (banner) tidak dianggap latar.
        val radius = maxOf(1, minOf(sw, sh) / 6)
        for (c in 0 until 3) {
            var plane = extreme(small[c], sw, sh, radius, max = true)
            plane = extreme(plane, sw, sh, radius, max = false)
            repeat(3) { plane = boxBlur(plane, sw, sh, maxOf(1, radius / 2)) }
            small[c] = plane
        }

        // Interpolasi bilinear latar kecil ke ukuran penuh (bobot 8 bit).
        val x0 = IntArray(w)
        val x1 = IntArray(w)
        val fx = IntArray(w)
        for (x in 0 until w) {
            val pos = ((x + 0.5f) * sw / w - 0.5f).coerceIn(0f, sw - 1f)
            x0[x] = pos.toInt(); x1[x] = minOf(sw - 1, x0[x] + 1); fx[x] = ((pos - x0[x]) * 256).toInt()
        }
        val rows = Array(3) { IntArray(sw) }
        for (y in 0 until h) {
            val pos = ((y + 0.5f) * sh / h - 0.5f).coerceIn(0f, sh - 1f)
            val y0 = pos.toInt()
            val y1 = minOf(sh - 1, y0 + 1)
            val fy = ((pos - y0) * 256).toInt()
            for (c in 0 until 3) {
                val plane = small[c]
                for (x in 0 until sw) rows[c][x] = plane[y0 * sw + x] * (256 - fy) + plane[y1 * sw + x] * fy
            }
            for (x in 0 until w) {
                val i = y * w + x
                val p = pixels[i]
                val a = x0[x]
                val b = x1[x]
                val f = fx[x]
                val bgR = (rows[0][a] * (256 - f) + rows[0][b] * f) shr 16
                val bgG = (rows[1][a] * (256 - f) + rows[1][b] * f) shr 16
                val bgB = (rows[2][a] * (256 - f) + rows[2][b] * f) shr 16
                pixels[i] = rgb(
                    minOf(255, ((p shr 16) and 0xFF) * 255 / maxOf(1, bgR)),
                    minOf(255, ((p shr 8) and 0xFF) * 255 / maxOf(1, bgG)),
                    minOf(255, (p and 0xFF) * 255 / maxOf(1, bgB))
                )
            }
        }
    }

    /**
     * Tinta emas atau kuning muda terangnya hampir sama dengan kertas sehingga hilang,
     * jadi dipekatkan. Hanya goresan (huruf, garis lambang): bidang berwarna yang lebar
     * (pasfoto, pita) dan warna sangat pekat (stabilo) dibiarkan.
     */
    private fun deepenPaleInk(pixels: IntArray, w: Int, h: Int) {
        val filled = IntArray(pixels.size) {
            val p = pixels[it]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            if (maxOf(r, g, b) - minOf(r, g, b) > COLORED || luma(r, g, b) < 170) 255 else 0
        }
        // Bidang lebar = dekat dengan titik yang sekelilingnya terisi penuh.
        val radius = maxOf(3, minOf(w, h) / 80)
        val core = boxBlur(filled, w, h, radius)
        for (i in core.indices) core[i] = if (core[i] >= 250) 1 shl 20 else 0
        val wide = boxBlur(core, w, h, radius + 2)
        for (i in pixels.indices) {
            if (wide[i] > 0) continue
            val p = pixels[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val chroma = maxOf(r, g, b) - minOf(r, g, b)
            if (chroma <= COLORED) continue
            val strength = maxOf(0, minOf(chroma - COLORED, 55, 140 - chroma))
            val pale = (luma(r, g, b) - 170).coerceIn(0, 60)
            val keep = 255 - strength * pale / 60
            pixels[i] = rgb(r * keep / 255, g * keep / 255, b * keep / 255)
        }
    }

    /** Unsharp mask pada terang-gelap saja, supaya tepi teks tidak berwarna. */
    private fun sharpen(pixels: IntArray, w: Int, h: Int, amount: Float) {
        val luma = IntArray(pixels.size) {
            val p = pixels[it]
            luma((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
        }
        val soft = boxBlur(boxBlur(luma, w, h, 1), w, h, 1)
        for (i in pixels.indices) {
            val diff = luma[i] - soft[i]
            if (abs(diff) < 3) continue // jangan ikut mempertajam bintik halus
            val d = (diff * amount).toInt()
            val p = pixels[i]
            pixels[i] = rgb(
                (((p shr 16) and 0xFF) + d).coerceIn(0, 255),
                (((p shr 8) and 0xFF) + d).coerceIn(0, 255),
                ((p and 0xFF) + d).coerceIn(0, 255)
            )
        }
    }

    private fun luma(r: Int, g: Int, b: Int) = (r * 299 + g * 587 + b * 114) / 1000

    private fun rgb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun shrink(src: IntArray, w: Int, h: Int, out: Array<IntArray>, sw: Int, sh: Int) {
        val count = IntArray(sw * sh)
        val column = IntArray(w) { it * sw / w }
        for (y in 0 until h) {
            val row = (y * sh / h) * sw
            for (x in 0 until w) {
                val p = src[y * w + x]
                val i = row + column[x]
                out[0][i] += (p shr 16) and 0xFF
                out[1][i] += (p shr 8) and 0xFF
                out[2][i] += p and 0xFF
                count[i]++
            }
        }
        for (i in count.indices) for (c in 0 until 3) out[c][i] /= maxOf(1, count[i])
    }

    /** Filter maksimum/minimum kotak (dipisah mendatar lalu tegak). */
    private fun extreme(src: IntArray, w: Int, h: Int, r: Int, max: Boolean): IntArray {
        fun pass(input: IntArray, horizontal: Boolean): IntArray {
            val out = IntArray(input.size)
            for (y in 0 until h) for (x in 0 until w) {
                var best = input[y * w + x]
                for (d in -r..r) {
                    val xx = if (horizontal) (x + d).coerceIn(0, w - 1) else x
                    val yy = if (horizontal) y else (y + d).coerceIn(0, h - 1)
                    val v = input[yy * w + xx]
                    if (if (max) v > best else v < best) best = v
                }
                out[y * w + x] = best
            }
            return out
        }
        return pass(pass(src, true), false)
    }

    /** Rata-rata kotak (2r+1) dengan jumlah berjalan, tepi diulang. */
    private fun boxBlur(src: IntArray, w: Int, h: Int, r: Int): IntArray {
        val size = 2 * r + 1
        val tmp = IntArray(src.size)
        for (y in 0 until h) {
            val row = y * w
            var sum = 0
            for (d in -r..r) sum += src[row + d.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                tmp[row + x] = sum / size
                sum += src[row + minOf(w - 1, x + r + 1)] - src[row + maxOf(0, x - r)]
            }
        }
        val out = IntArray(src.size)
        val sums = IntArray(w)
        for (d in -r..r) {
            val row = d.coerceIn(0, h - 1) * w
            for (x in 0 until w) sums[x] += tmp[row + x]
        }
        for (y in 0 until h) {
            val add = minOf(h - 1, y + r + 1) * w
            val drop = maxOf(0, y - r) * w
            for (x in 0 until w) {
                out[y * w + x] = sums[x] / size
                sums[x] += tmp[add + x] - tmp[drop + x]
            }
        }
        return out
    }
}
