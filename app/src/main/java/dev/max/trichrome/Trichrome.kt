package dev.max.trichrome

/** A single 8-bit channel plane. */
class Plane(val w: Int, val h: Int, val d: ByteArray)

/**
 * Channel alignment and composition. Pure logic, no Android APIs, so it can be
 * exercised by JVM unit tests.
 */
object Trichrome {

    /** Reads a plane pixel, clamping to the edges. */
    fun sample(p: Plane, x: Int, y: Int): Int {
        val cx = if (x < 0) 0 else if (x >= p.w) p.w - 1 else x
        val cy = if (y < 0) 0 else if (y >= p.h) p.h - 1 else y
        return p.d[cy * p.w + cx].toInt() and 255
    }

    /** Averages 2x2 blocks into a half-size plane. */
    fun half(p: Plane): Plane {
        val w = p.w / 2
        val h = p.h / 2
        val d = ByteArray(w * h)
        for (y in 0 until h) {
            val a = (2 * y) * p.w
            val b = a + p.w
            for (x in 0 until w) {
                val i = 2 * x
                val s = (p.d[a + i].toInt() and 255) + (p.d[a + i + 1].toInt() and 255) +
                    (p.d[b + i].toInt() and 255) + (p.d[b + i + 1].toInt() and 255)
                d[y * w + x] = (s shr 2).toByte()
            }
        }
        return Plane(w, h, d)
    }

    /** Mean-subtracted SSD over a subsampled inner crop; lower is better. */
    fun cost(ref: Plane, mov: Plane, dx: Int, dy: Int): Double {
        val x0 = ref.w / 10
        val y0 = ref.h / 10
        val x1 = ref.w - x0
        val y1 = ref.h - y0
        val step = maxOf(1, minOf(x1 - x0, y1 - y0) / 200)
        var n = 0L
        var sum = 0L
        var sumSq = 0L
        var y = y0
        while (y < y1) {
            val my = y + dy
            if (my in 0 until mov.h) {
                var x = x0
                while (x < x1) {
                    val mx = x + dx
                    if (mx in 0 until mov.w) {
                        val diff = (ref.d[y * ref.w + x].toInt() and 255) -
                            (mov.d[my * mov.w + mx].toInt() and 255)
                        sum += diff
                        sumSq += (diff * diff).toLong()
                        n++
                    }
                    x += step
                }
            }
            y += step
        }
        if (n == 0L) return Double.MAX_VALUE
        return (sumSq - sum * sum / n).toDouble() / n
    }

    /**
     * Coarse-to-fine translation-only search. Returns the (dx, dy) to add to mov's
     * coordinates so that it lines up with ref.
     */
    fun align(ref: Plane, mov: Plane): IntArray {
        val pr = arrayListOf(ref)
        val pm = arrayListOf(mov)
        while (pr.last().w > 512 && pr.last().h > 512 && pm.last().w > 2 && pm.last().h > 2) {
            pr.add(half(pr.last()))
            pm.add(half(pm.last()))
        }
        var dx = 0
        var dy = 0
        for (i in pr.indices.reversed()) {
            val r: Int
            if (i == pr.size - 1) {
                r = 16
            } else {
                r = 2
                dx *= 2
                dy *= 2
            }
            var best = Double.MAX_VALUE
            var bx = dx
            var by = dy
            for (y in dy - r..dy + r) {
                for (x in dx - r..dx + r) {
                    val c = cost(pr[i], pm[i], x, y)
                    if (c < best) {
                        best = c
                        bx = x
                        by = y
                    }
                }
            }
            dx = bx
            dy = by
        }
        return intArrayOf(dx, dy)
    }

    /** Output size is the smallest common size of the three planes. */
    fun outWidth(planes: Array<Plane>) = planes.minOf { it.w }

    fun outHeight(planes: Array<Plane>) = planes.minOf { it.h }

    /** Fills one row of ARGB pixels from the three planes at their offsets. */
    fun composeRow(planes: Array<Plane>, offs: Array<IntArray>, y: Int, row: IntArray) {
        for (x in row.indices) {
            var px = 0xFF shl 24
            for (i in 0..2) {
                px = px or (sample(planes[i], x + offs[i][0], y + offs[i][1]) shl (16 - 8 * i))
            }
            row[x] = px
        }
    }
}
