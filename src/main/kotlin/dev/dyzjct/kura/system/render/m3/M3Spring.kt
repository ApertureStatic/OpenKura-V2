package dev.dyzjct.kura.system.render.m3

import dev.dyzjct.kura.module.modules.client.UiSetting
import java.awt.Color
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Material 3 Expressive Motion Physics (damped harmonic oscillator springs).
 *
 * Spatial tokens feature lively overshoot (underdamped) when Expressive motion is active;
 * Effects tokens are critically damped (dampingRatio = 1.0) so opacity & color never overshoot.
 */
data class SpringSpec(
    val dampingRatio: Float,
    val stiffness: Float
) {
    companion object {
        // Material 3 Expressive Spatial tokens (playful bounce / overshoot)
        val ExpressiveBounceSpatial = SpringSpec(dampingRatio = 0.48f, stiffness = 640f)
        val ExpressiveFastSpatial = SpringSpec(dampingRatio = 0.54f, stiffness = 780f)
        val ExpressiveDefaultSpatial = SpringSpec(dampingRatio = 0.58f, stiffness = 410f)
        val ExpressiveSlowSpatial = SpringSpec(dampingRatio = 0.65f, stiffness = 220f)

        // Material 3 Expressive Effects tokens (zero overshoot)
        val ExpressiveFastEffects = SpringSpec(dampingRatio = 1.0f, stiffness = 2800f)
        val ExpressiveDefaultEffects = SpringSpec(dampingRatio = 1.0f, stiffness = 1350f)
        val ExpressiveSlowEffects = SpringSpec(dampingRatio = 1.0f, stiffness = 680f)

        // Material 3 Standard Spatial tokens (restrained / minimal overshoot)
        val StandardFastSpatial = SpringSpec(dampingRatio = 0.88f, stiffness = 900f)
        val StandardDefaultSpatial = SpringSpec(dampingRatio = 0.88f, stiffness = 500f)
        val StandardSlowSpatial = SpringSpec(dampingRatio = 0.90f, stiffness = 280f)

        fun spatialBounce(): SpringSpec =
            if (UiSetting.isExpressiveMotion) ExpressiveBounceSpatial else StandardFastSpatial

        fun spatialFast(): SpringSpec =
            if (UiSetting.isExpressiveMotion) ExpressiveFastSpatial else StandardFastSpatial

        fun spatialDefault(): SpringSpec =
            if (UiSetting.isExpressiveMotion) ExpressiveDefaultSpatial else StandardDefaultSpatial

        fun spatialSlow(): SpringSpec =
            if (UiSetting.isExpressiveMotion) ExpressiveSlowSpatial else StandardSlowSpatial

        fun effectsFast(): SpringSpec = ExpressiveFastEffects
        fun effectsDefault(): SpringSpec = ExpressiveDefaultEffects
    }
}

class SpringValue(
    initial: Float = 0f,
    private val specProvider: () -> SpringSpec = { SpringSpec.spatialDefault() },
    private val epsilon: Float = 0.001f
) {
    constructor(initial: Float, spec: SpringSpec, epsilon: Float = 0.001f) :
        this(initial, { spec }, epsilon)

    var value: Float = initial
        private set
    var velocity: Float = 0f
        private set
    var target: Float = initial
        private set

    private var lastTimeNanos: Long = System.nanoTime()

    val isSettled: Boolean
        get() = abs(target - value) <= epsilon && abs(velocity) <= epsilon * 10f

    fun snapTo(newValue: Float) {
        value = newValue
        target = newValue
        velocity = 0f
        lastTimeNanos = System.nanoTime()
    }

    fun impulse(deltaVelocity: Float) {
        update()
        velocity += deltaVelocity
    }

    fun animateTo(newTarget: Float): Float {
        val current = update()
        target = newTarget
        return current
    }

    fun update(): Float {
        val now = System.nanoTime()
        val elapsed = (now - lastTimeNanos) / 1_000_000_000.0
        lastTimeNanos = now
        if (elapsed <= 0.0) return value

        if (isSettled) {
            value = target
            velocity = 0f
            return value
        }

        val spec = specProvider()
        val frequency = sqrt(spec.stiffness.coerceAtLeast(1f).toDouble())
        val ratio = spec.dampingRatio.coerceAtLeast(0f).toDouble()
        val displacement = (value - target).toDouble()
        val initialVelocity = velocity.toDouble()
        val nextDisplacement: Double
        val nextVelocity: Double

        when {
            ratio < 1.0 -> {
                val decayRate = ratio * frequency
                val dampedFrequency = frequency * sqrt(1.0 - ratio * ratio)
                val decay = exp(-decayRate * elapsed)
                val cosine = cos(dampedFrequency * elapsed)
                val sine = sin(dampedFrequency * elapsed)
                nextDisplacement = decay * (displacement * cosine +
                    (initialVelocity + decayRate * displacement) / dampedFrequency * sine)
                nextVelocity = decay * (initialVelocity * cosine -
                    (decayRate * initialVelocity + frequency * frequency * displacement) / dampedFrequency * sine)
            }
            ratio == 1.0 -> {
                val decay = exp(-frequency * elapsed)
                val coefficient = initialVelocity + frequency * displacement
                nextDisplacement = decay * (displacement + coefficient * elapsed)
                nextVelocity = decay * (initialVelocity - frequency * coefficient * elapsed)
            }
            else -> {
                val root = ratio + sqrt(ratio * ratio - 1.0)
                val slowRate = -frequency / root
                val fastRate = -frequency * root
                val slowCoefficient = (initialVelocity - fastRate * displacement) / (slowRate - fastRate)
                val fastCoefficient = displacement - slowCoefficient
                val slow = slowCoefficient * exp(slowRate * elapsed)
                val fast = fastCoefficient * exp(fastRate * elapsed)
                nextDisplacement = slow + fast
                nextVelocity = slowRate * slow + fastRate * fast
            }
        }

        value = (target + nextDisplacement).toFloat()
        velocity = nextVelocity.toFloat()
        if (!value.isFinite() || !velocity.isFinite() || isSettled) {
            value = target
            velocity = 0f
        }
        return value
    }
}

class SpringColor(
    initial: Color,
    private val spec: SpringSpec = SpringSpec.ExpressiveDefaultEffects
) {
    private val r = SpringValue(initial.red.toFloat(), spec, 0.25f)
    private val g = SpringValue(initial.green.toFloat(), spec, 0.25f)
    private val b = SpringValue(initial.blue.toFloat(), spec, 0.25f)
    private val a = SpringValue(initial.alpha.toFloat(), spec, 0.25f)

    fun snapTo(color: Color) {
        r.snapTo(color.red.toFloat())
        g.snapTo(color.green.toFloat())
        b.snapTo(color.blue.toFloat())
        a.snapTo(color.alpha.toFloat())
    }

    fun animateTo(target: Color): Color {
        return Color(
            r.animateTo(target.red.toFloat()).toInt().coerceIn(0, 255),
            g.animateTo(target.green.toFloat()).toInt().coerceIn(0, 255),
            b.animateTo(target.blue.toFloat()).toInt().coerceIn(0, 255),
            a.animateTo(target.alpha.toFloat()).toInt().coerceIn(0, 255)
        )
    }
}
