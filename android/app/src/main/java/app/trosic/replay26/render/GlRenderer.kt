package app.trosic.replay26.render

import android.opengl.GLES30
import app.trosic.replay26.engine.Camera
import app.trosic.replay26.engine.Look
import app.trosic.replay26.engine.Mesh
import app.trosic.replay26.engine.Tile
import app.trosic.replay26.engine.V3
import app.trosic.replay26.engine.columnMajor
import app.trosic.replay26.engine.lookAt
import app.trosic.replay26.engine.multiply
import app.trosic.replay26.engine.normalize
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

private const val FLOATS = 20                    // per instance
private const val MAX_INSTANCES = 4096

/**
 * Instanced 3D renderer: rounded box, sphere, vinyl record and shadow-catching floor,
 * Up to 2x MSAA, soft shadows, rim light, depth fog, beat punch and RGB split.
 * Must be created and used on a thread with a current OpenGL ES 3.0 context.
 *
 * @param textures RGBA pixels, [textureSize] square, rows bottom-up, in TextureCatalog order.
 */
class GlRenderer(val width: Int, val height: Int, private val shadowSize: Int, textureSize: Int, textures: List<ByteBuffer>) {
    private val scene = program(Shaders.VERTEX, Shaders.FRAGMENT)
    private val shadow = program(Shaders.VERTEX, Shaders.SHADOW_FRAGMENT)
    private val background = program(Shaders.SCREEN_VERTEX, Shaders.BACKGROUND)
    private val post = program(Shaders.SCREEN_VERTEX, Shaders.POST)
    private val overlay = program(Shaders.SCREEN_VERTEX, Shaders.OVERLAY)
    private val uniforms = HashMap<Long, Int>()

    private class GpuMesh(val vao: Int, val instances: Int, val vertexCount: Int)

    private val meshes: List<GpuMesh>
    private val screenVao = gen { GLES30.glGenVertexArrays(1, it, 0) }
    private val art = gen { GLES30.glGenTextures(1, it, 0) }
    private val shadowTex = gen { GLES30.glGenTextures(1, it, 0) }
    private val sceneTex = gen { GLES30.glGenTextures(1, it, 0) }
    private val overlayTex = gen { GLES30.glGenTextures(1, it, 0) }
    private val shadowFbo = gen { GLES30.glGenFramebuffers(1, it, 0) }
    private val msaaFbo = gen { GLES30.glGenFramebuffers(1, it, 0) }
    private val sceneFbo = gen { GLES30.glGenFramebuffers(1, it, 0) }
    private val instanceData: FloatBuffer = ByteBuffer.allocateDirect(MAX_INSTANCES * FLOATS * 4)
        .order(ByteOrder.nativeOrder()).asFloatBuffer()

    init {
        // Order: box, box_hd, sphere, vinyl, floor.
        meshes = listOf(Meshes.roundedBox(1), Meshes.roundedBox(4), Meshes.sphere(), Meshes.disc(), Meshes.floor())
            .map { upload(it) }
        loadTextures(textureSize, textures)
        createTargets()
    }

    private fun gen(block: (IntArray) -> Unit): Int = IntArray(1).also(block)[0]

    private fun upload(data: FloatArray): GpuMesh {
        val vao = gen { GLES30.glGenVertexArrays(1, it, 0) }
        GLES30.glBindVertexArray(vao)
        val vbo = gen { GLES30.glGenBuffers(1, it, 0) }
        val buffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(data).position(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buffer, GLES30.GL_STATIC_DRAW)
        // Attribute locations are bound identically in both programs (see program()).
        for (i in 0..1) {
            GLES30.glEnableVertexAttribArray(i)
            GLES30.glVertexAttribPointer(i, 3, GLES30.GL_FLOAT, false, 24, i * 12)
        }
        val instances = gen { GLES30.glGenBuffers(1, it, 0) }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instances)
        val sizes = intArrayOf(3, 3, 3, 3, 1, 4, 3)
        var offset = 0
        for ((i, n) in sizes.withIndex()) {
            GLES30.glEnableVertexAttribArray(2 + i)
            GLES30.glVertexAttribPointer(2 + i, n, GLES30.GL_FLOAT, false, FLOATS * 4, offset * 4)
            GLES30.glVertexAttribDivisor(2 + i, 1)
            offset += n
        }
        GLES30.glBindVertexArray(0)
        return GpuMesh(vao, instances, data.size / 6)
    }

    private fun loadTextures(size: Int, textures: List<ByteBuffer>) {
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, art)
        var levels = 1
        while (size shr levels > 0) levels++
        GLES30.glTexStorage3D(GLES30.GL_TEXTURE_2D_ARRAY, levels, GLES30.GL_RGBA8, size, size, textures.size)
        textures.forEachIndexed { layer, pixels ->
            pixels.position(0)
            GLES30.glTexSubImage3D(GLES30.GL_TEXTURE_2D_ARRAY, 0, 0, 0, layer, size, size, 1,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
        }
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D_ARRAY)
        params(GLES30.GL_TEXTURE_2D_ARRAY, GLES30.GL_LINEAR_MIPMAP_LINEAR, GLES30.GL_LINEAR)
        if (GLES30.glGetString(GLES30.GL_EXTENSIONS)?.contains("GL_EXT_texture_filter_anisotropic") == true) {
            GLES30.glTexParameterf(GLES30.GL_TEXTURE_2D_ARRAY, 0x84FE /* MAX_ANISOTROPY_EXT */, 8f)
        }
    }

    private fun params(target: Int, min: Int, mag: Int) {
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, min)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, mag)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    }

    private fun createTargets() {
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_DEPTH_COMPONENT24, shadowSize, shadowSize)
        params(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_MODE, GLES30.GL_COMPARE_REF_TO_TEXTURE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_COMPARE_FUNC, GLES30.GL_LEQUAL)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_TEXTURE_2D, shadowTex, 0)
        GLES30.glDrawBuffers(1, intArrayOf(GLES30.GL_NONE), 0)
        GLES30.glReadBuffer(GLES30.GL_NONE)
        check("shadow")

        val max = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_SAMPLES, max, 0)
        val samples = minOf(2, max[0])
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, msaaFbo)
        for ((format, attachment) in listOf(GLES30.GL_RGBA8 to GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_DEPTH_COMPONENT24 to GLES30.GL_DEPTH_ATTACHMENT)) {
            val rb = gen { GLES30.glGenRenderbuffers(1, it, 0) }
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, rb)
            GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, samples, format, width, height)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, attachment, GLES30.GL_RENDERBUFFER, rb)
        }
        check("msaa")

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneTex)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, width, height)
        params(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR, GLES30.GL_LINEAR)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, sceneFbo)
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, sceneTex, 0)
        check("scene")

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, overlayTex)
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, width, height)
        params(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR, GLES30.GL_LINEAR)
    }

    private fun check(name: String) {
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        check(status == GLES30.GL_FRAMEBUFFER_COMPLETE) { "Framebuffer '$name' incomplete: $status" }
    }

    private fun program(vertex: String, fragment: String): Int {
        fun compile(type: Int, source: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, source)
            GLES30.glCompileShader(shader)
            val ok = IntArray(1)
            GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, ok, 0)
            check(ok[0] != 0) { "Shader: " + GLES30.glGetShaderInfoLog(shader) }
            return shader
        }
        val program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, compile(GLES30.GL_VERTEX_SHADER, vertex))
        GLES30.glAttachShader(program, compile(GLES30.GL_FRAGMENT_SHADER, fragment))
        listOf("in_corner", "in_dir", "i_pos", "i_scale", "i_rot", "i_tint", "i_tex", "i_uv", "i_mat")
            .forEachIndexed { i, name -> GLES30.glBindAttribLocation(program, i, name) }
        GLES30.glLinkProgram(program)
        val ok = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, ok, 0)
        check(ok[0] != 0) { "Link: " + GLES30.glGetProgramInfoLog(program) }
        return program
    }

    private fun loc(program: Int, name: String): Int =
        uniforms.getOrPut((program.toLong() shl 32) or name.hashCode().toLong().and(0xffffffffL)) {
            GLES30.glGetUniformLocation(program, name)
        }

    private fun set(p: Int, name: String, x: Float) = GLES30.glUniform1f(loc(p, name), x)
    private fun set(p: Int, name: String, x: Int) = GLES30.glUniform1i(loc(p, name), x)
    private fun set(p: Int, name: String, x: Float, y: Float) = GLES30.glUniform2f(loc(p, name), x, y)
    private fun set(p: Int, name: String, v: V3) =
        GLES30.glUniform3f(loc(p, name), v.x.toFloat(), v.y.toFloat(), v.z.toFloat())
    private fun set(p: Int, name: String, m: FloatArray) = GLES30.glUniformMatrix4fv(loc(p, name), 1, false, m, 0)

    private fun meshOf(t: Tile) = when (t.mesh) {
        Mesh.BOX -> if (t.radius > .12) 1 else 0
        Mesh.SPHERE -> 2
        Mesh.VINYL -> 3
        Mesh.FLOOR -> 4
    }

    private fun kindOf(mesh: Int) = if (mesh < 2) 0 else mesh - 1

    /** Fills the per-mesh instance buffers and returns the instance counts. */
    private fun batch(tiles: List<Tile>): IntArray {
        val groups = Array(meshes.size) { ArrayList<Tile>() }
        for (t in tiles) if (minOf(t.s.x, t.s.y) > .002) groups[meshOf(t)].add(t)
        return IntArray(meshes.size) { i ->
            val list = groups[i]
            val n = minOf(list.size, MAX_INSTANCES)
            if (n > 0) {
                instanceData.clear()
                for (k in 0 until n) {
                    val t = list[k]
                    fun put(x: Double) { instanceData.put(x.toFloat()) }
                    put(t.p.x); put(t.p.y); put(t.p.z); put(t.s.x); put(t.s.y); put(t.s.z)
                    put(t.r.x); put(t.r.y); put(t.r.z); put(t.tint.r); put(t.tint.g); put(t.tint.b)
                    put(t.tex.toDouble()); put(t.uvOffsetX); put(t.uvOffsetY); put(t.uvScale); put(t.uvScale)
                    put(t.radius); put(t.glow); put(t.gloss)
                }
                instanceData.flip()
                GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, meshes[i].instances)
                GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, n * FLOATS * 4, instanceData, GLES30.GL_STREAM_DRAW)
            }
            n
        }
    }

    private fun drawScreen(p: Int) {
        GLES30.glBindVertexArray(screenVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
    }

    /**
     * Draws one frame into [targetFbo] (0 = the window).
     * [layer] is the premultiplied RGBA 2D overlay, width x height, rows top-down.
     */
    fun render(
        tiles: List<Tile>,
        camera: Camera,
        look: Look,
        layer: ByteBuffer,
        uploadOverlay: Boolean = true,
        targetFbo: Int = 0,
    ) {
        val counts = batch(tiles)
        val direction = normalize(look.light)
        val tg = camera.target
        val e = look.shadowExtent
        val ortho = doubleArrayOf(
            1 / e, 0.0, 0.0, 0.0,
            0.0, 1 / e, 0.0, 0.0,
            0.0, 0.0, -2 / (120 - .1), -(120 + .1) / (120 - .1),
            0.0, 0.0, 0.0, 1.0,
        )
        val lightEye = V3(tg.x - direction.x * 45, tg.y - direction.y * 45, tg.z - direction.z * 45)
        val lightVp = columnMajor(multiply(ortho, lookAt(lightEye, tg)))

        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_DITHER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, shadowFbo)
        GLES30.glViewport(0, 0, shadowSize, shadowSize)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(true)
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glUseProgram(shadow)
        set(shadow, "light_vp", lightVp)
        set(shadow, "view_proj", lightVp)
        // The shadow pass never samples, but the unused samplers must not alias the depth target.
        for (i in meshes.indices) {
            if (i == 4 || counts[i] == 0) continue
            set(shadow, "kind", kindOf(i))
            GLES30.glBindVertexArray(meshes[i].vao)
            GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, meshes[i].vertexCount, counts[i])
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, msaaFbo)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        for (p in intArrayOf(background, scene)) {
            GLES30.glUseProgram(p)
            set(p, "bg_top", V3(look.top.r, look.top.g, look.top.b))
            set(p, "bg_bottom", V3(look.bottom.r, look.bottom.g, look.bottom.b))
            set(p, "resolution", width.toFloat(), height.toFloat())
            set(p, "vignette", look.vignette.toFloat())
        }
        GLES30.glUseProgram(background)
        drawScreen(background)

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D_ARRAY, art)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowTex)
        GLES30.glUseProgram(scene)
        set(scene, "art", 0)
        set(scene, "shadow_map", 1)
        set(scene, "view_proj", camera.matrix(width.toDouble() / height))
        set(scene, "light_vp", lightVp)
        set(scene, "eye", camera.eye)
        set(scene, "light_dir", direction)
        set(scene, "ambient", look.ambient.toFloat())
        set(scene, "shadow_strength", look.shadowStrength.toFloat())
        set(scene, "fog", look.fogStart.toFloat(), look.fogEnd.toFloat())
        for (i in meshes.indices) {
            if (counts[i] == 0) continue
            set(scene, "kind", kindOf(i))
            GLES30.glBindVertexArray(meshes[i].vao)
            GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, meshes[i].vertexCount, counts[i])
        }
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)

        GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, msaaFbo)
        GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, sceneFbo)
        GLES30.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST)

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, sceneTex)
        GLES30.glUseProgram(post)
        set(post, "scene", 0)
        set(post, "resolution", width.toFloat(), height.toFloat())
        set(post, "punch", look.punch.toFloat())
        set(post, "aberration", look.aberration.toFloat())
        drawScreen(post)

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, overlayTex)
        if (uploadOverlay) {
            layer.position(0)
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, layer)
        }
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA)   // premultiplied
        GLES30.glUseProgram(overlay)
        set(overlay, "layer", 0)
        set(overlay, "resolution", width.toFloat(), height.toFloat())
        drawScreen(overlay)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glBindVertexArray(0)
    }
}
