package app.trosic.ui.amll.graphics

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Exact port of AMLL packages/core/src/utils/spring.ts
 * and packages/core/src/lyric-player/base/spring.ts
 */
data class AmllSpringParams(
    val mass: Float = 1.0f,
    val damping: Float = 10.0f,
    val stiffness: Float = 100.0f,
    val soft: Boolean = false,
)

class AmllSpring(initialPosition: Float = 0f) {
    private var currentPosition: Float = initialPosition
    private var targetPosition: Float = initialPosition
    private var currentTime: Float = 0f
    private var params: AmllSpringParams = AmllSpringParams()
    private var solver: (Float) -> Float = { targetPosition }
    private var queueParams: Pair<AmllSpringParams, Float>? = null
    private var queuePosition: Pair<Float, Float>? = null

    fun setPosition(position: Float) {
        targetPosition = position
        currentPosition = position
        currentTime = 0f
        queuePosition = null
        solver = { targetPosition }
    }

    fun getCurrentPosition(): Float = currentPosition

    fun getTargetPosition(): Float = targetPosition

    fun updateParams(newParams: AmllSpringParams) {
        if (params == newParams) return
        val curV = velocity(currentTime)
        params = newParams
        currentTime = 0f
        solver = solveSpring(currentPosition, curV, targetPosition, params)
    }

    fun setTargetPosition(target: Float, delaySeconds: Float = 0f) {
        if (delaySeconds <= 0f && abs(targetPosition - target) < 0.05f) {
            queuePosition = null
            return
        }
        if (delaySeconds > 0f) {
            queuePosition = target to delaySeconds
        } else {
            queuePosition = null
            val curV = velocity(currentTime)
            targetPosition = target
            currentTime = 0f
            solver = solveSpring(currentPosition, curV, targetPosition, params)
        }
    }

    fun update(dtSeconds: Float) {
        if (dtSeconds <= 0f) return
        val dt = dtSeconds.coerceAtMost(0.05f)
        queueParams?.let { (qp, remaining) ->
            val nextRem = remaining - dt
            if (nextRem <= 0f) {
                queueParams = null
                updateParams(qp)
            } else {
                queueParams = qp to nextRem
            }
        }
        queuePosition?.let { (target, remaining) ->
            val nextRem = remaining - dt
            if (nextRem <= 0f) {
                queuePosition = null
                setTargetPosition(target, 0f)
            } else {
                queuePosition = target to nextRem
            }
        }
        currentTime += dt
        currentPosition = solver(currentTime)
        if (isArrived()) {
            currentPosition = targetPosition
            solver = { targetPosition }
        }
    }

    fun isArrived(): Boolean {
        if (queuePosition != null || queueParams != null) return false
        return abs(targetPosition - currentPosition) < 0.2f && abs(velocity(currentTime)) < 0.5f
    }

    private fun velocity(t: Float): Float {
        val h = 0.001f
        return (solver(t + h) - solver(t)) / h
    }

    private fun solveSpring(
        from: Float,
        velocity: Float,
        to: Float,
        p: AmllSpringParams,
    ): (Float) -> Float {
        val delta = to - from
        val zeta = p.damping / (2f * sqrt(p.stiffness * p.mass))
        return if (p.soft || zeta >= 1f) {
            val omega = -sqrt(p.stiffness / p.mass)
            val leftover = -omega * delta - velocity
            { t: Float ->
                to - (delta + t * leftover) * exp(t * omega)
            }
        } else {
            val dampFreq = sqrt(4f * p.mass * p.stiffness - p.damping * p.damping)
            val leftover = (p.damping * delta - 2f * p.mass * velocity) / dampFreq
            val dfm = 0.5f * dampFreq / p.mass
            val dm = -0.5f * p.damping / p.mass
            { t: Float ->
                to - (cos(t * dfm) * delta + sin(t * dfm) * leftover) * exp(t * dm)
            }
        }
    }
}

/**
 * Exact spring policy constants from AMLL packages/core/src/lyric-player/base/spring.ts
 */
object AmllSpringPolicy {
    private const val SLOW_STIFFNESS = 90f
    private const val SLOW_DAMPING = 15f

    private const val MEDIUM_STIFFNESS = 140f
    private const val MEDIUM_DAMPING = 22f

    private const val MIN_INTERVAL = 100f
    private const val MAX_INTERVAL = 800f
    private const val MIN_STIFFNESS = 170f
    private const val MAX_STIFFNESS = 220f
    private const val DAMPING_MULTIPLIER = 2.2f
    private const val INTERVAL_EXPONENT = 0.2f

    val defaultPosY = AmllSpringParams(mass = 0.9f, damping = SLOW_DAMPING, stiffness = SLOW_STIFFNESS)
    val defaultScale = AmllSpringParams(mass = 2.0f, damping = 25f, stiffness = 100f)
    val defaultBgScale = AmllSpringParams(mass = 1.0f, damping = 20f, stiffness = 50f)

    fun getPosYSpringParams(
        isSeeking: Boolean,
        isInterludeActive: Boolean,
        intervalMs: Float?,
        isEndOfSong: Boolean = false,
    ): AmllSpringParams {
        if (isSeeking || isInterludeActive) {
            return AmllSpringParams(mass = 0.9f, stiffness = SLOW_STIFFNESS, damping = SLOW_DAMPING)
        }
        if (isEndOfSong) {
            return AmllSpringParams(mass = 0.9f, stiffness = MEDIUM_STIFFNESS, damping = MEDIUM_DAMPING)
        }
        if (intervalMs == null) {
            return AmllSpringParams(mass = 0.9f, stiffness = SLOW_STIFFNESS, damping = SLOW_DAMPING)
        }
        val clamped = intervalMs.coerceIn(MIN_INTERVAL, MAX_INTERVAL)
        var ratio = 1f - (clamped - MIN_INTERVAL) / (MAX_INTERVAL - MIN_INTERVAL)
        ratio = ratio.pow(INTERVAL_EXPONENT)
        val stiffness = MIN_STIFFNESS + ratio * (MAX_STIFFNESS - MIN_STIFFNESS)
        val damping = sqrt(stiffness) * DAMPING_MULTIPLIER
        return AmllSpringParams(mass = 0.9f, stiffness = stiffness, damping = damping)
    }
}
