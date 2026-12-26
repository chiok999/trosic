package app.trosic.replay26.render

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Meshes: every vertex is (corner sign xyz, direction xyz). */
internal object Meshes {
    private class Builder {
        private var data = FloatArray(4096)
        private var size = 0
        fun add(vararg values: Double) {
            if (size + values.size > data.size) data = data.copyOf(data.size * 2)
            for (x in values) data[size++] = x.toFloat()
        }
        fun build() = data.copyOf(size)
    }

    private val QUAD_CCW = intArrayOf(0, 1, 2, 0, 2, 3)
    private val QUAD_CW = intArrayOf(0, 2, 1, 0, 3, 2)

    fun roundedBox(segments: Int): FloatArray {
        val bevel = List(segments + 1) { tan(PI / 4 * it / segments) }
        val line = bevel.reversed().map { -1.0 to it } + bevel.map { 1.0 to it }
        val out = Builder()
        for (axis in 0 until 3) {
            val u = (axis + 1) % 3
            val w = (axis + 2) % 3
            for (side in intArrayOf(-1, 1)) {
                fun vert(a: Pair<Double, Double>, b: Pair<Double, Double>): DoubleArray {
                    val r = DoubleArray(6)
                    r[axis] = side.toDouble(); r[u] = a.first; r[w] = b.first
                    r[3 + axis] = side.toDouble(); r[3 + u] = a.first * a.second; r[3 + w] = b.first * b.second
                    val n = sqrt(r[3] * r[3] + r[4] * r[4] + r[5] * r[5])
                    for (i in 3..5) r[i] /= n
                    return r
                }
                for (i in 0 until line.size - 1) for (j in 0 until line.size - 1) {
                    val q = arrayOf(vert(line[i], line[j]), vert(line[i + 1], line[j]),
                        vert(line[i + 1], line[j + 1]), vert(line[i], line[j + 1]))
                    for (k in if (side > 0) QUAD_CCW else QUAD_CW) out.add(*q[k])
                }
            }
        }
        return out.build()
    }

    fun sphere(rings: Int = 20, sectors: Int = 36): FloatArray {
        fun vert(i: Int, j: Int): DoubleArray {
            val a = PI * i / rings - PI / 2
            val b = 2 * PI * j / sectors
            return doubleArrayOf(0.0, 0.0, 0.0, cos(a) * sin(b), sin(a), cos(a) * cos(b))
        }
        val out = Builder()
        for (i in 0 until rings) for (j in 0 until sectors) {
            val q = arrayOf(vert(i, j), vert(i, j + 1), vert(i + 1, j + 1), vert(i + 1, j))
            for (k in QUAD_CCW) out.add(*q[k])
        }
        return out.build()
    }

    /** Cylinder along Z: "corner" carries the position, "direction" the normal. */
    fun disc(sectors: Int = 96): FloatArray {
        val out = Builder()
        for (j in 0 until sectors) {
            val a = 2 * PI * j / sectors
            val b = 2 * PI * (j + 1) / sectors
            val px = cos(a); val py = sin(a); val qx = cos(b); val qy = sin(b)
            out.add(0.0, 0.0, 1.0, 0.0, 0.0, 1.0); out.add(px, py, 1.0, 0.0, 0.0, 1.0); out.add(qx, qy, 1.0, 0.0, 0.0, 1.0)
            out.add(0.0, 0.0, -1.0, 0.0, 0.0, -1.0); out.add(qx, qy, -1.0, 0.0, 0.0, -1.0); out.add(px, py, -1.0, 0.0, 0.0, -1.0)
            out.add(px, py, 1.0, px, py, 0.0); out.add(px, py, -1.0, px, py, 0.0); out.add(qx, qy, -1.0, qx, qy, 0.0)
            out.add(px, py, 1.0, px, py, 0.0); out.add(qx, qy, -1.0, qx, qy, 0.0); out.add(qx, qy, 1.0, qx, qy, 0.0)
        }
        return out.build()
    }

    fun floor(): FloatArray {
        val q = arrayOf(doubleArrayOf(-1.0, 0.0, 1.0), doubleArrayOf(1.0, 0.0, 1.0),
            doubleArrayOf(1.0, 0.0, -1.0), doubleArrayOf(-1.0, 0.0, -1.0))
        val out = Builder()
        for (k in QUAD_CCW) out.add(q[k][0], q[k][1], q[k][2], 0.0, 1.0, 0.0)
        return out.build()
    }
}
