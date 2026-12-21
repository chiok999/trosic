package app.trosic.ui.amll.graphics

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import app.trosic.ui.amll.model.BackgroundRendererMode
import app.trosic.ui.amll.model.LyricSettings
import app.trosic.ui.amll.model.PaletteColors
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Fullscreen OpenGL ES 2.0 background renderer matching AMLL's
 * Isolation, Titanium, and Mesh Gradient renderers exactly, plus the extra
 * gradient styles from [ExtraBackgroundShaders] driven by the same palette pipeline.
 */
@Composable
fun AmllBackgroundView(
    palette: PaletteColors,
    compositionKey: String,
    settings: LyricSettings,
    hasLyric: Boolean,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val rendererHolder = remember { mutableListOf<AmllGlRenderer>() }
    val viewRef = remember { mutableListOf<AmllGlSurfaceView>() }

    AndroidView(
        modifier = modifier,
        factory = { context: Context ->
            AmllGlSurfaceView(context).also { view ->
                rendererHolder.clear()
                rendererHolder.add(view.amllRenderer)
                viewRef.clear()
                viewRef.add(view)
                view.amllRenderer.updateTargetPalette(palette, compositionKey, immediate = true)
                view.amllRenderer.updateSettings(settings, hasLyric, isPlaying)
            }
        },
        update = { view ->
            view.amllRenderer.updateTargetPalette(palette, compositionKey, immediate = false)
            view.amllRenderer.updateSettings(settings, hasLyric, isPlaying)
        },
    )

    // Synchronize GLSurfaceView pause/resume with Android lifecycle
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            val v = viewRef.firstOrNull()
            when (event) {
                Lifecycle.Event.ON_RESUME -> v?.onResume()
                Lifecycle.Event.ON_PAUSE -> v?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(palette, compositionKey, settings, hasLyric, isPlaying) {
        rendererHolder.firstOrNull()?.let { r ->
            r.updateTargetPalette(palette, compositionKey, immediate = false)
            r.updateSettings(settings, hasLyric, isPlaying)
        }
    }
}

private class AmllGlSurfaceView(context: Context) : GLSurfaceView(context) {
    val amllRenderer = AmllGlRenderer()

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        setRenderer(amllRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }
}

private class AmllGlRenderer : GLSurfaceView.Renderer {

    private class CompiledProgram(
        val id: Int,
        val posAttr: Int,
    ) {
        private val uniformCache = HashMap<String, Int>()
        fun uniform(name: String): Int = uniformCache.getOrPut(name) {
            val loc = GLES20.glGetUniformLocation(id, name)
            if (loc == -1 && name.endsWith("[0]")) {
                GLES20.glGetUniformLocation(id, name.removeSuffix("[0]"))
            } else {
                loc
            }
        }
    }

    private var width = 1
    private var height = 1

    // Programs are compiled on first use (a dozen shaders up front would stall the first frame)
    // and dropped whenever the GL context is recreated.
    private val programs = HashMap<BackgroundRendererMode, CompiledProgram>()
    private val failedModes = HashSet<BackgroundRendererMode>()
    private var quadBuffer: FloatBuffer? = null

    private var lastFrameNanos = 0L
    private var frameTimeSec = 0.0
    private var flowTimeSec = 0.0
    private var lyricScrim = 1f

    // Exact OkLab palette transition state (1000ms cosine easing like AMLL)
    private val fromOkLab = FloatArray(12)
    private val toOkLab = FloatArray(12)
    private val curOkLab = FloatArray(12)
    private var transitionElapsedMs = 1000f
    private val transitionDurationMs = 1200f
    private var initializedPalette = false

    // The same palette ordered brightest -> deepest, cross-faded alongside the corner order.
    // Styles in LIGHTNESS_SORTED_MODES read this set, so they always know which stop is the
    // highlight and which is the deep tone, and a palette change still blends smoothly.
    private val fromSortedOkLab = FloatArray(12)
    private val toSortedOkLab = FloatArray(12)
    private val curSortedOkLab = FloatArray(12)

    // Composition seed for the extra styles. Kept constant so switching palettes never makes
    // their shapes jump; only the colours cross-fade.
    private val extraSeed = floatArrayOf(1.4f, 3.8f, 2.1f)

    // Random per-album composition params matching Isolation & Titanium renderers
    private val isoRandom = floatArrayOf(1.1f, 2.7f, 4.3f)
    private val isoFlowParams = floatArrayOf(5.0f, 25.0f, 0.75f, (-5.0 * PI / 180.0).toFloat())
    private var isoAngleJitter = 0.08f

    private val titSeed = floatArrayOf(1.4f, 3.8f, 2.1f)
    private val titGrainOffset = floatArrayOf(0.27f, 0.63f)
    private val titCrestFrom = FloatArray(3)
    private val titCrestTo = FloatArray(3)
    private val titCrestCur = FloatArray(3)
    private var crestShiftElapsedMs = 2000f
    private val crestShiftDurationMs = 2000f

    @Volatile private var targetMode = BackgroundRendererMode.ISOLATION
    @Volatile private var enableLightWave = false
    @Volatile private var enableDithering = true
    @Volatile private var metalGrain = 0.70f
    @Volatile private var metalSparkle = 0.75f
    @Volatile private var metalSheen = 0.50f
    @Volatile private var metalness = 0.35f
    @Volatile private var flowSpeed = 1.0f
    @Volatile private var hasLyric = true
    @Volatile private var isPlaying = true

    private val paletteLock = Any()
    private var pendingPalette: PaletteColors? = null
    private var pendingImmediate = false
    private var pendingCompositionKey = ""
    private var appliedCompositionKey: String? = null
    private var lastPaletteIdHash = 0

    /**
     * [compositionKey] names what the palette belongs to (track + preset). The flow / crest
     * composition is only re-rolled when that key changes, so fine-tuning the same palette
     * (brightness, saturation, editing a custom corner) just cross-fades colours in place.
     */
    fun updateTargetPalette(palette: PaletteColors, compositionKey: String, immediate: Boolean) {
        val hash = palette.hashCode() * 31 + compositionKey.hashCode()
        if (!immediate && hash == lastPaletteIdHash && initializedPalette) return
        lastPaletteIdHash = hash
        synchronized(paletteLock) {
            pendingPalette = palette
            pendingCompositionKey = compositionKey
            pendingImmediate = immediate || !initializedPalette
        }
    }

    fun updateSettings(settings: LyricSettings, lyricVisible: Boolean, playing: Boolean) {
        targetMode = settings.rendererMode
        enableLightWave = settings.enableLightWave
        enableDithering = settings.enableDithering
        metalGrain = settings.titaniumGrain
        metalSparkle = settings.titaniumSparkle
        metalSheen = settings.titaniumSheen
        metalness = settings.titaniumMetalness
        flowSpeed = settings.flowSpeed
        hasLyric = lyricVisible
        isPlaying = playing
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.055f, 0.055f, 0.067f, 1f)
        val quadCoords = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, -1f, 1f, 1f, -1f, 1f, 1f)
        quadBuffer = ByteBuffer.allocateDirect(quadCoords.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(quadCoords)
                position(0)
            }

        // A new surface means a new GL context: previously compiled program ids are gone
        programs.clear()
        failedModes.clear()
        lastFrameNanos = System.nanoTime()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        this.width = width.coerceAtLeast(1)
        this.height = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, this.width, this.height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val now = System.nanoTime()
        val deltaMs = if (lastFrameNanos == 0L) 16f else ((now - lastFrameNanos) / 1_000_000.0).toFloat().coerceIn(0f, 100f)
        lastFrameNanos = now

        val speedMul = flowSpeed * if (isPlaying) 1.0f else 0.35f
        frameTimeSec += (deltaMs / 1000.0) * speedMul
        flowTimeSec += (deltaMs / 1000.0) * speedMul

        val scrimTarget = if (hasLyric) 1f else 0f
        lyricScrim += (scrimTarget - lyricScrim) * (deltaMs / 350f).coerceAtMost(1f)

        applyPendingPalette()
        updateInterpolatedColors(deltaMs)
        updateCrestMotion(deltaMs)

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)

        val buf = quadBuffer ?: return
        // If a style fails to compile on some driver, fall back to Isolation instead of a blank screen
        var mode = targetMode
        var prog = programFor(mode)
        if (prog == null && mode != BackgroundRendererMode.ISOLATION) {
            mode = BackgroundRendererMode.ISOLATION
            prog = programFor(mode)
        }
        if (prog == null) return

        GLES20.glUseProgram(prog.id)
        buf.position(0)
        GLES20.glEnableVertexAttribArray(prog.posAttr)
        GLES20.glVertexAttribPointer(prog.posAttr, 2, GLES20.GL_FLOAT, false, 0, buf)

        when (mode) {
            BackgroundRendererMode.ISOLATION -> bindIsolationUniforms(prog)
            BackgroundRendererMode.TITANIUM -> bindTitaniumUniforms(prog)
            BackgroundRendererMode.MESH -> bindMeshUniforms(prog)
            else -> bindExtraUniforms(prog, mode)
        }

        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6)
        GLES20.glDisableVertexAttribArray(prog.posAttr)
    }

    private fun bindIsolationUniforms(p: CompiledProgram) {
        GLES20.glUniform2f(p.uniform("u_resolution"), width.toFloat(), height.toFloat())
        GLES20.glUniform1f(p.uniform("u_time"), frameTimeSec.toFloat())
        GLES20.glUniform3fv(p.uniform("u_colors[0]"), 4, curOkLab, 0)
        GLES20.glUniform3fv(p.uniform("u_random"), 1, isoRandom, 0)
        GLES20.glUniform4fv(p.uniform("u_flowParams"), 1, isoFlowParams, 0)
        GLES20.glUniform1f(p.uniform("u_angleJitter"), isoAngleJitter)
        GLES20.glUniform1i(p.uniform("u_enableLightWave"), if (enableLightWave) 1 else 0)
        GLES20.glUniform1i(p.uniform("u_enableDithering"), if (enableDithering) 1 else 0)
    }

    private fun bindTitaniumUniforms(p: CompiledProgram) {
        GLES20.glUniform2f(p.uniform("u_resolution"), width.toFloat(), height.toFloat())
        GLES20.glUniform1f(p.uniform("u_aspect"), width.toFloat() / height.toFloat().coerceAtLeast(1f))
        GLES20.glUniform1f(p.uniform("u_colorTime"), ((frameTimeSec / 8.0) % 1.0).toFloat())
        GLES20.glUniform1f(p.uniform("u_flowTime"), flowTimeSec.toFloat())
        GLES20.glUniform1f(p.uniform("u_flowSpeed"), 0.04f / 4.0f)
        GLES20.glUniform3fv(p.uniform("u_colors[0]"), 4, curOkLab, 0)
        GLES20.glUniform3fv(p.uniform("u_seed"), 1, titSeed, 0)
        GLES20.glUniform3fv(p.uniform("u_crestMotion"), 1, titCrestCur, 0)
        GLES20.glUniform2fv(p.uniform("u_grainOffset"), 1, titGrainOffset, 0)
        GLES20.glUniform4f(p.uniform("u_metal"), metalGrain, metalSparkle, metalSheen, metalness)
        GLES20.glUniform1f(p.uniform("u_lyricScrim"), lyricScrim)
        GLES20.glUniform1f(p.uniform("u_lowFreq"), if (isPlaying) (0.25f + 0.2f * sin(frameTimeSec * 2.2).toFloat()) else 0f)
        GLES20.glUniform1i(p.uniform("u_enableDithering"), if (enableDithering) 1 else 0)
    }

    private fun bindMeshUniforms(p: CompiledProgram) {
        GLES20.glUniform2f(p.uniform("u_resolution"), width.toFloat(), height.toFloat())
        GLES20.glUniform1f(p.uniform("u_time"), frameTimeSec.toFloat())
        GLES20.glUniform3fv(p.uniform("u_colors[0]"), 4, curOkLab, 0)
        val angle = (frameTimeSec * 0.14).toFloat()
        GLES20.glUniform1f(p.uniform("u_sinAngle"), sin(angle))
        GLES20.glUniform1f(p.uniform("u_cosAngle"), cos(angle))
        GLES20.glUniform1i(p.uniform("u_enableDithering"), if (enableDithering) 1 else 0)
    }

    private fun bindExtraUniforms(p: CompiledProgram, mode: BackgroundRendererMode) {
        val colors = if (mode in LIGHTNESS_SORTED_MODES) curSortedOkLab else curOkLab
        GLES20.glUniform2f(p.uniform("u_resolution"), width.toFloat(), height.toFloat())
        GLES20.glUniform1f(p.uniform("u_time"), frameTimeSec.toFloat())
        GLES20.glUniform3fv(p.uniform("u_colors[0]"), 4, colors, 0)
        GLES20.glUniform3fv(p.uniform("u_seed"), 1, extraSeed, 0)
        GLES20.glUniform1i(p.uniform("u_enableDithering"), if (enableDithering) 1 else 0)
    }

    private fun fragmentSourceFor(mode: BackgroundRendererMode): String = when (mode) {
        BackgroundRendererMode.ISOLATION -> AmllBackgroundShaders.ISOLATION_FRAGMENT
        BackgroundRendererMode.TITANIUM -> AmllBackgroundShaders.TITANIUM_FRAGMENT
        BackgroundRendererMode.MESH -> AmllBackgroundShaders.MESH_FRAGMENT
        BackgroundRendererMode.LINEAR -> ExtraBackgroundShaders.LINEAR_FRAGMENT
        BackgroundRendererMode.HALO -> ExtraBackgroundShaders.HALO_FRAGMENT
        BackgroundRendererMode.PRISM -> ExtraBackgroundShaders.PRISM_FRAGMENT
        BackgroundRendererMode.AURORA -> ExtraBackgroundShaders.AURORA_FRAGMENT
        BackgroundRendererMode.SILK -> ExtraBackgroundShaders.SILK_FRAGMENT
        BackgroundRendererMode.LIQUID -> ExtraBackgroundShaders.LIQUID_FRAGMENT
        BackgroundRendererMode.ORBS -> ExtraBackgroundShaders.ORBS_FRAGMENT
        BackgroundRendererMode.NEBULA -> ExtraBackgroundShaders.NEBULA_FRAGMENT
        BackgroundRendererMode.TIDES -> ExtraBackgroundShaders.TIDES_FRAGMENT
    }

    private fun programFor(mode: BackgroundRendererMode): CompiledProgram? {
        programs[mode]?.let { return it }
        if (mode in failedModes) return null
        val compiled = compileProgram(AmllBackgroundShaders.FULLSCREEN_VERTEX, fragmentSourceFor(mode))
        if (compiled == null) {
            failedModes.add(mode)
            Log.e(TAG, "Gradient style ${mode.name} failed to compile; falling back to Isolation")
        } else {
            programs[mode] = compiled
        }
        return compiled
    }

    /** Reorders a 4x3 OkLab array brightest -> deepest (stable for equal lightness). */
    private fun sortByLightness(lab: FloatArray): FloatArray {
        val order = (0 until 4).sortedByDescending { lab[it * 3] }
        val out = FloatArray(12)
        for (slot in 0 until 4) {
            System.arraycopy(lab, order[slot] * 3, out, slot * 3, 3)
        }
        return out
    }

    private fun applyPendingPalette() {
        val next: PaletteColors
        val immediate: Boolean
        val compositionKey: String
        synchronized(paletteLock) {
            next = pendingPalette ?: return
            immediate = pendingImmediate
            compositionKey = pendingCompositionKey
            pendingPalette = null
        }
        val isNewComposition = compositionKey != appliedCompositionKey
        appliedCompositionKey = compositionKey

        val nextLab = AmllColorUtilities.paletteToOkLabArray(next)
        val nextSortedLab = sortByLightness(nextLab)
        if (immediate || !initializedPalette) {
            System.arraycopy(nextLab, 0, fromOkLab, 0, 12)
            System.arraycopy(nextLab, 0, toOkLab, 0, 12)
            System.arraycopy(nextLab, 0, curOkLab, 0, 12)
            System.arraycopy(nextSortedLab, 0, fromSortedOkLab, 0, 12)
            System.arraycopy(nextSortedLab, 0, toSortedOkLab, 0, 12)
            System.arraycopy(nextSortedLab, 0, curSortedOkLab, 0, 12)
            transitionElapsedMs = transitionDurationMs
            initializedPalette = true
        } else {
            System.arraycopy(curOkLab, 0, fromOkLab, 0, 12)
            System.arraycopy(nextLab, 0, toOkLab, 0, 12)
            System.arraycopy(curSortedOkLab, 0, fromSortedOkLab, 0, 12)
            System.arraycopy(nextSortedLab, 0, toSortedOkLab, 0, 12)
            transitionElapsedMs = 0f
            if (!isNewComposition) return

            // Re-roll subtle flow variation and crest position on album change (just like AMLL)
            val rng = Random(next.hashCode())
            val dir = if (rng.nextBoolean()) 1f else -1f
            isoFlowParams[0] = 4.5f + rng.nextFloat() * 1.0f
            isoFlowParams[1] = 22f + rng.nextFloat() * 7f
            isoFlowParams[2] = (0.65f + rng.nextFloat() * 0.2f) * dir
            isoFlowParams[3] = ((-5f + (rng.nextFloat() - 0.5f) * 12f) * PI / 180.0).toFloat()
            isoAngleJitter = (rng.nextFloat() - 0.5f) * 0.3f

            System.arraycopy(titCrestCur, 0, titCrestFrom, 0, 3)
            val tau = (PI * 2.0).toFloat()
            for (i in 0..1) {
                val sweep = (0.25f + rng.nextFloat() * 0.6f) * tau
                titCrestTo[i] = titCrestCur[i] + if (rng.nextBoolean()) -sweep else sweep
            }
            titCrestTo[2] = (rng.nextFloat() - 0.5f) * 0.24f
            crestShiftElapsedMs = 0f
        }
    }

    private fun updateInterpolatedColors(deltaMs: Float) {
        if (transitionElapsedMs >= transitionDurationMs) {
            System.arraycopy(toOkLab, 0, curOkLab, 0, 12)
            System.arraycopy(toSortedOkLab, 0, curSortedOkLab, 0, 12)
            return
        }
        transitionElapsedMs = (transitionElapsedMs + deltaMs).coerceAtMost(transitionDurationMs)
        val t = transitionElapsedMs / transitionDurationMs
        // Cosine easing matching AMLL TitaniumRenderer
        val eased = (0.5 - 0.5 * cos(PI * t)).toFloat()
        for (i in 0 until 12) {
            curOkLab[i] = fromOkLab[i] + (toOkLab[i] - fromOkLab[i]) * eased
            curSortedOkLab[i] = fromSortedOkLab[i] + (toSortedOkLab[i] - fromSortedOkLab[i]) * eased
        }
    }

    private fun updateCrestMotion(deltaMs: Float) {
        if (crestShiftElapsedMs >= crestShiftDurationMs) {
            System.arraycopy(titCrestTo, 0, titCrestCur, 0, 3)
            return
        }
        crestShiftElapsedMs = (crestShiftElapsedMs + deltaMs).coerceAtMost(crestShiftDurationMs)
        val t = crestShiftElapsedMs / crestShiftDurationMs
        val eased = t * t * t * (t * (t * 6f - 15f) + 10f)
        for (i in 0..2) {
            titCrestCur[i] = titCrestFrom[i] + (titCrestTo[i] - titCrestFrom[i]) * eased
        }
    }

    private fun compileProgram(vertSrc: String, fragSrc: String): CompiledProgram? {
        val vert = loadShader(GLES20.GL_VERTEX_SHADER, vertSrc)
        val frag = loadShader(GLES20.GL_FRAGMENT_SHADER, fragSrc)
        if (vert == 0 || frag == 0) return null
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vert)
        GLES20.glAttachShader(program, frag)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        GLES20.glDeleteShader(vert)
        GLES20.glDeleteShader(frag)
        if (status[0] == 0) {
            GLES20.glDeleteProgram(program)
            return null
        }
        val posAttr = GLES20.glGetAttribLocation(program, "a_position")
        return CompiledProgram(program, posAttr)
    }

    private fun loadShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Shader compile error: ${GLES20.glGetShaderInfoLog(shader)}")
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private companion object {
        const val TAG = "AmllBackground"

        /** Styles whose shaders expect u_colors ordered brightest -> deepest. */
        val LIGHTNESS_SORTED_MODES = setOf(
            BackgroundRendererMode.HALO,
            BackgroundRendererMode.AURORA,
            BackgroundRendererMode.ORBS,
            BackgroundRendererMode.NEBULA,
        )
    }
}
