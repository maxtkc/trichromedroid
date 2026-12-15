package dev.max.trichrome

import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private const val W = 640
private const val H = 480

/** A textured test scene, sampled with an integer shift. */
private fun scene(dx: Int, dy: Int, w: Int = W, h: Int = H): Plane {
    val rnd = Random(7)
    val d = ByteArray(w * h)
    for (y in 0 until h) {
        for (x in 0 until w) {
            val sx = x + dx
            val sy = y + dy
            val v = 128 + 90 * sin(sx * 0.09) * sin(sy * 0.07) +
                (if ((sx / 37 + sy / 41) % 2 == 0) 25 else -25) + rnd.nextInt(-4, 5)
            d[y * w + x] = v.coerceIn(0.0, 255.0).toInt().toByte()
        }
    }
    return Plane(w, h, d)
}

class TrichromeTest {

    @Test
    fun sampleClampsToEdges() {
        val p = Plane(2, 2, byteArrayOf(1, 2, 3, 4))
        assertEquals(1, Trichrome.sample(p, 0, 0))
        assertEquals(4, Trichrome.sample(p, 1, 1))
        assertEquals(1, Trichrome.sample(p, -5, -5))
        assertEquals(4, Trichrome.sample(p, 99, 99))
    }

    @Test
    fun halfAveragesBlocks() {
        val p = Plane(4, 2, byteArrayOf(0, 10, 100, 110, 20, 30, 120, 126))
        val h = Trichrome.half(p)
        assertEquals(2, h.w)
        assertEquals(1, h.h)
        assertContentEquals(byteArrayOf(15, 114), h.d)
    }

    @Test
    fun costIsMinimalAtTheTrueOffset() {
        val ref = scene(0, 0)
        val mov = scene(3, -2)
        val truth = Trichrome.cost(ref, mov, -3, 2)
        for (dy in -4..4) {
            for (dx in -4..4) {
                if (dx == -3 && dy == 2) continue
                assertTrue(truth < Trichrome.cost(ref, mov, dx, dy), "beaten at $dx,$dy")
            }
        }
    }

    @Test
    fun costIgnoresAConstantBrightnessOffset() {
        // Values stay in 50..199 so subtracting 40 cannot clip at either end.
        val ref = Plane(W, H, ByteArray(W * H) { (50 + (it * 37) % 150).toByte() })
        val dim = Plane(W, H, ByteArray(W * H) { (ref.d[it] - 40).toByte() })
        assertEquals(0.0, Trichrome.cost(ref, ref, 0, 0), 1e-6)
        assertEquals(0.0, Trichrome.cost(ref, dim, 0, 0), 1e-6)
    }

    @Test
    fun alignRecoversKnownShifts() {
        val ref = scene(0, 0, 1600, 1200)
        for ((dx, dy) in listOf(0 to 0, 5 to -7, -13 to 11, 30 to 24, -41 to -33)) {
            val mov = scene(-dx, -dy, 1600, 1200)
            assertContentEquals(intArrayOf(dx, dy), Trichrome.align(ref, mov), "shift $dx,$dy")
        }
    }

    @Test
    fun alignHandlesSmallImagesWithoutAPyramid() {
        val ref = scene(0, 0, 300, 200)
        val mov = scene(-6, 4, 300, 200)
        assertContentEquals(intArrayOf(6, -4), Trichrome.align(ref, mov))
    }

    @Test
    fun composeRowPacksChannelsInRgbOrder() {
        val planes = arrayOf(
            Plane(2, 1, byteArrayOf(0x11, 0x22)),
            Plane(2, 1, byteArrayOf(0x33, 0x44)),
            Plane(2, 1, byteArrayOf(0x55, 0x66)),
        )
        val offs = Array(3) { intArrayOf(0, 0) }
        val row = IntArray(2)
        Trichrome.composeRow(planes, offs, 0, row)
        assertEquals(0xFF113355.toInt(), row[0])
        assertEquals(0xFF224466.toInt(), row[1])
    }

    @Test
    fun composeRowAppliesPerChannelOffsets() {
        val flat = { v: Byte -> Plane(3, 1, byteArrayOf(v, v, v)) }
        val planes = arrayOf(Plane(3, 1, byteArrayOf(1, 2, 3)), flat(0), flat(0))
        // Red shifted by +1 reads index 1 at x=0.
        val row = IntArray(3)
        Trichrome.composeRow(planes, arrayOf(intArrayOf(1, 0), intArrayOf(0, 0), intArrayOf(0, 0)), 0, row)
        assertEquals(2, (row[0] shr 16) and 255)
        // Past the right edge, the sample clamps to the last pixel.
        assertEquals(3, (row[2] shr 16) and 255)
    }

    @Test
    fun outputSizeIsTheSmallestCommonSize() {
        val planes = arrayOf(Plane(10, 8, ByteArray(80)), Plane(9, 9, ByteArray(81)), Plane(12, 7, ByteArray(84)))
        assertEquals(9, Trichrome.outWidth(planes))
        assertEquals(7, Trichrome.outHeight(planes))
    }

    @Test
    fun mismatchedSizesComposeWithoutOutOfBounds() {
        val planes = arrayOf(scene(0, 0, 40, 30), scene(0, 0, 37, 33), scene(0, 0, 45, 28))
        val w = Trichrome.outWidth(planes)
        val row = IntArray(w)
        val offs = arrayOf(intArrayOf(9, 9), intArrayOf(-9, -9), intArrayOf(0, 0))
        for (y in 0 until Trichrome.outHeight(planes)) Trichrome.composeRow(planes, offs, y, row)
    }
}
