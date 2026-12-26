package app.trosic.replay26.engine

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Right handed: X right, Y up, Z toward the camera. */
data class V3(val x: Double, val y: Double, val z: Double)

fun v(x: Double, y: Double, z: Double) = V3(x, y, z)

class Camera(
    val eye: V3 = V3(0.0, 0.0, 25.0),
    val target: V3 = V3(0.0, 0.0, 0.0),
    val fov: Double = 42.0,
    val shiftX: Double = 0.0,                    // lens shift in NDC; -y moves the scene down
    val shiftY: Double = 0.0,
) {
    /** projection * view, column major (as OpenGL expects). */
    fun matrix(aspect: Double = 9.0 / 16.0, near: Double = .5, far: Double = 250.0): FloatArray {
        val f = 1 / tan(Math.toRadians(fov) / 2)
        val proj = DoubleArray(16)               // row major
        proj[0] = f / aspect
        proj[5] = f
        proj[2] = -shiftX
        proj[6] = -shiftY
        proj[10] = (far + near) / (near - far)
        proj[11] = 2 * far * near / (near - far)
        proj[14] = -1.0
        return columnMajor(multiply(proj, lookAt(eye, target)))
    }

    /** World point -> pixel position on the 1080 x 1920 layout grid. */
    fun project(point: V3, width: Double = 1080.0, height: Double = 1920.0): Pair<Double, Double> {
        val m = matrix(width / height)
        fun row(i: Int) = m[i] * point.x + m[4 + i] * point.y + m[8 + i] * point.z + m[12 + i]
        val w = row(3)
        return (row(0) / w + 1) / 2 * width to (1 - row(1) / w) / 2 * height
    }
}

/** Layout pixel -> world position: 100 px of the 1080 x 1920 frame is one world unit. */
fun at(px: Double, py: Double, z: Double = 0.0) = v((px - 540) / 100, (960 - py) / 100, z)

/** A camera on an orbit around the origin, framed so that z = 0 matches the layout grid. */
fun front(fov: Double = 30.0, yaw: Double = 0.0, pitch: Double = 0.0, zoom: Double = 1.0): Camera {
    val d = 9.6 / tan(Math.toRadians(fov) / 2) / zoom
    return Camera(eye = v(d * sin(yaw) * cos(pitch), d * sin(pitch), d * cos(yaw) * cos(pitch)), fov = fov)
}

fun orbit(target: V3, distance: Double, yaw: Double, pitch: Double, fov: Double = 30.0, shiftY: Double = 0.0) =
    Camera(
        eye = v(target.x + distance * sin(yaw) * cos(pitch), target.y + distance * sin(pitch),
            target.z + distance * cos(yaw) * cos(pitch)),
        target = target, fov = fov, shiftY = shiftY,
    )

private fun sub(a: V3, b: V3) = V3(a.x - b.x, a.y - b.y, a.z - b.z)
private fun dot(a: V3, b: V3) = a.x * b.x + a.y * b.y + a.z * b.z
private fun cross(a: V3, b: V3) = V3(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)

fun normalize(a: V3): V3 {
    val n = sqrt(dot(a, a))
    return V3(a.x / n, a.y / n, a.z / n)
}

fun lookAt(eye: V3, target: V3): DoubleArray {
    val z = normalize(sub(eye, target))
    val x = normalize(cross(V3(0.0, 1.0, 0.0), z))
    val y = cross(z, x)
    return doubleArrayOf(
        x.x, x.y, x.z, -dot(x, eye),
        y.x, y.y, y.z, -dot(y, eye),
        z.x, z.y, z.z, -dot(z, eye),
        0.0, 0.0, 0.0, 1.0,
    )
}

fun multiply(a: DoubleArray, b: DoubleArray) = DoubleArray(16) { i ->
    val r = i / 4
    val c = i % 4
    a[r * 4] * b[c] + a[r * 4 + 1] * b[4 + c] + a[r * 4 + 2] * b[8 + c] + a[r * 4 + 3] * b[12 + c]
}

fun columnMajor(m: DoubleArray) = FloatArray(16) { m[it % 4 * 4 + it / 4].toFloat() }
