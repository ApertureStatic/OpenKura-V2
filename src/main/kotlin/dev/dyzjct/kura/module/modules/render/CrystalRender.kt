package dev.dyzjct.kura.module.modules.render

import dev.dyzjct.kura.system.render.pipeline.KuraRenderPipeline
import net.minecraft.world.phys.Vec3
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.animation.Easing
import dev.dyzjct.kura.util.extension.sq
import dev.dyzjct.kura.util.math.distanceSqTo
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import java.awt.Color
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedDeque
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

object CrystalRender : Module(
    name = "CrystalRender",
    description = "Renders expanding water ripple waves around end crystals.",
    category = Category.RENDER
) {
    private val range by isetting("Range", 16, 1, 48)
    private val trigger = msetting("Trigger", Trigger.Both)
    private val radius by fsetting("Radius", 2.2f, 0.5f, 5.0f)
    private val duration by isetting("Duration", 950, 200, 2500)
    private val color by csetting("Color", Color(85, 210, 255, 210))
    private val through by bsetting("Through", true)

    private const val MAX_RIPPLES = 64
    private const val WAVE_COUNT = 3
    private const val WAVE_ATTENUATION = 0.72f
    private const val BREAK_RADIUS_BOOST = 1.18f
    private const val START_RADIUS = 0.18f
    private const val WAVE_HEIGHT = 0.06f
    private const val Y_OFFSET = 0.03f
    private const val LINE_WIDTH = 1.8f
    private const val SEGMENTS = 64

    private val ripples = ConcurrentLinkedDeque<RippleBurst>()
    private val trackedCrystals = ConcurrentHashMap<Int, Long>()

    private val cosTable = FloatArray(SEGMENTS + 1).apply {
        val step = (Math.PI * 2.0) / SEGMENTS
        for (i in 0 until SEGMENTS) this[i] = cos(i * step).toFloat()
        this[SEGMENTS] = this[0]
    }
    private val sinTable = FloatArray(SEGMENTS + 1).apply {
        val step = (Math.PI * 2.0) / SEGMENTS
        for (i in 0 until SEGMENTS) this[i] = sin(i * step).toFloat()
        this[SEGMENTS] = this[0]
    }

    override fun onEnable() {
        clearState()
    }

    override fun onDisable() {
        clearState()
    }

    private fun clearState() {
        ripples.clear()
        trackedCrystals.clear()
    }

    init {
        listener<WorldEvent.Unload> {
            clearState()
        }

        listener<ConnectionEvent.Disconnect> {
            clearState()
        }

        safeEventListener<WorldEvent.Entity.Add> { event ->
            if (!isEnabled) return@safeEventListener
            val crystal = event.entity as? EndCrystal ?: return@safeEventListener
            if (player.distanceSqTo(crystal.x, crystal.y, crystal.z) > range.sq) return@safeEventListener

            val now = System.currentTimeMillis()
            if (trackedCrystals.putIfAbsent(crystal.id, now) != null) return@safeEventListener

            when (trigger.value) {
                Trigger.Spawn, Trigger.Both -> emitBurst(crystal.x, crystal.y, crystal.z, now, WAVE_COUNT, 1.0f, splash = true)
                Trigger.Loop -> emitBurst(crystal.x, crystal.y, crystal.z, now, 1, 1.0f, splash = false)
                Trigger.Break -> Unit
            }
        }

        safeEventListener<WorldEvent.Entity.Remove> { event ->
            if (!isEnabled) return@safeEventListener
            val crystal = event.entity as? EndCrystal ?: return@safeEventListener
            trackedCrystals.remove(crystal.id)
            if (player.distanceSqTo(crystal.x, crystal.y, crystal.z) > range.sq) return@safeEventListener

            val now = System.currentTimeMillis()
            when (trigger.value) {
                Trigger.Break -> emitBurst(crystal.x, crystal.y, crystal.z, now, WAVE_COUNT, 1.0f, splash = true)
                Trigger.Both -> emitBurst(crystal.x, crystal.y, crystal.z, now, WAVE_COUNT, BREAK_RADIUS_BOOST, splash = true)
                Trigger.Spawn, Trigger.Loop -> Unit
            }
        }

        safeEventListener<TickEvent.Pre> {
            if (!isEnabled) return@safeEventListener

            val now = System.currentTimeMillis()
            val rangeSq = range.sq
            val loopIntervalMs = (duration * 0.65f).toLong().coerceIn(220L, 1200L)
            val aliveIds = HashSet<Int>()

            for (entity in world.entitiesForRendering()) {
                if (entity !is EndCrystal) continue
                aliveIds.add(entity.id)
                if (player.distanceSqTo(entity.x, entity.y, entity.z) > rangeSq) continue

                val lastEmit = trackedCrystals[entity.id]
                if (lastEmit == null) {
                    trackedCrystals[entity.id] = now
                    when (trigger.value) {
                        Trigger.Spawn, Trigger.Both -> emitBurst(entity.x, entity.y, entity.z, now, WAVE_COUNT, 1.0f, splash = true)
                        Trigger.Loop -> emitBurst(entity.x, entity.y, entity.z, now, 1, 1.0f, splash = false)
                        Trigger.Break -> Unit
                    }
                } else if (trigger.value == Trigger.Loop && now - lastEmit >= loopIntervalMs) {
                    trackedCrystals[entity.id] = now
                    emitBurst(entity.x, entity.y, entity.z, now, 1, 1.0f, splash = false)
                }
            }

            if (trackedCrystals.isNotEmpty()) {
                val iter = trackedCrystals.keys.iterator()
                while (iter.hasNext()) {
                    if (!aliveIds.contains(iter.next())) {
                        iter.remove()
                    }
                }
            }
        }

        onRender3D { _ ->
            if (ripples.isEmpty()) return@onRender3D

            val baseColor = color
            if (baseColor.alpha <= 1) return@onRender3D

            val now = System.currentTimeMillis()
            val durationMs = duration.coerceAtLeast(1).toLong()
            val intervalMs = (durationMs * 0.14f).toLong().coerceIn(60L, 220L)
            val rangeSq = (range + radius + 2f).sq.toDouble()

            val activeBursts = ArrayList<RippleBurst>(ripples.size)
            val iter = ripples.iterator()
            while (iter.hasNext()) {
                val burst = iter.next()
                val totalLife = durationMs + (burst.waveCount - 1).coerceAtLeast(0) * intervalMs
                if (now - burst.startTimeMs > totalLife) {
                    iter.remove()
                    continue
                }
                if (player.distanceSqTo(burst.x, burst.y, burst.z) <= rangeSq) {
                    activeBursts.add(burst)
                }
            }

            if (activeBursts.isEmpty()) return@onRender3D


            val outerR = lerpInt(baseColor.red, 255, 0.55f)
            val outerG = lerpInt(baseColor.green, 255, 0.55f)
            val outerB = lerpInt(baseColor.blue, 255, 0.55f)
            val bandPeakAlpha = baseColor.alpha * 0.65f
            val crestPeakAlpha = baseColor.alpha.toFloat()
            val baseBandWidth = (radius * 0.155f).coerceIn(0.18f, 0.48f)




            for (burst in activeBursts) {
                val cx = (burst.x).toDouble()
                val baseY = (burst.y + Y_OFFSET).toDouble()
                val cz = (burst.z).toDouble()
                val burstMaxR = (radius * burst.radiusScale).coerceAtLeast(START_RADIUS + 0.1f)

                if (burst.splash) {
                    val splashAge = (now - burst.startTimeMs).toFloat() / (durationMs * 0.28f)
                    if (splashAge in 0f..1f) {
                        val splashFade = (1f - splashAge).pow(2f)
                        val splashAlpha = (bandPeakAlpha * 0.42f * splashFade).roundToInt().coerceIn(0, 255)
                        if (splashAlpha > 1) {
                            val splashRadius = START_RADIUS * 0.6f + Easing.OUT_QUAD.inc(splashAge) * burstMaxR * 0.32f
                            appendSplashDisc(

                                cx,
                                baseY,
                                cz,
                                splashRadius,
                                baseColor.red,
                                baseColor.green,
                                baseColor.blue,
                                splashAlpha
                            )
                        }
                    }
                }

                for (w in 0 until burst.waveCount) {
                    val elapsed = now - (burst.startTimeMs + w * intervalMs)
                    if (elapsed < 0L || elapsed >= durationMs) continue

                    val t = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    val easedR = Easing.OUT_CUBIC.inc(t)
                    val rCrest = START_RADIUS + (burstMaxR - START_RADIUS) * easedR

                    val atten = WAVE_ATTENUATION.pow(w)
                    val fadeIn = (t / 0.10f).coerceIn(0f, 1f)
                    val fadeOut = (1f - t).pow(1.55f)
                    val envelope = fadeIn * fadeOut * atten

                    val peakAlpha = (bandPeakAlpha * envelope).roundToInt().coerceIn(0, 255)
                    if (peakAlpha <= 1) continue

                    val r = lerpInt(baseColor.red, outerR, easedR)
                    val g = lerpInt(baseColor.green, outerG, easedR)
                    val b = lerpInt(baseColor.blue, outerB, easedR)

                    val currentBand = baseBandWidth * (0.65f + 0.55f * easedR)
                    val innerTrail = min(currentBand * 0.72f, rCrest * 0.92f)
                    val outerLead = currentBand * 0.28f

                    val rInner = (rCrest - innerTrail).coerceAtLeast(0.005f)
                    val rMidInner = (rCrest - innerTrail * 0.42f).coerceAtLeast(rInner)
                    val rOuter = rCrest + outerLead

                    val crestH = WAVE_HEIGHT * fadeIn * (1f - t).pow(1.2f) * atten
                    val midAlpha = (peakAlpha * 0.42f).roundToInt().coerceIn(0, 255)

                    val crestR = lerpInt(r, 255, 0.18f)
                    val crestG = lerpInt(g, 255, 0.18f)
                    val crestB = lerpInt(b, 255, 0.18f)

                    appendRingStrip(

                                cx, cz,
                        rInner, baseY, r, g, b, 0,
                        rMidInner, baseY + crestH * 0.45f, r, g, b, midAlpha
                    )
                    appendRingStrip(

                                cx, cz,
                        rMidInner, baseY + crestH * 0.45f, r, g, b, midAlpha,
                        rCrest, baseY + crestH, crestR, crestG, crestB, peakAlpha
                    )
                    appendRingStrip(

                                cx, cz,
                        rCrest, baseY + crestH, crestR, crestG, crestB, peakAlpha,
                        rOuter, baseY, r, g, b, 0
                    )
                }
            }





            for (burst in activeBursts) {
                val cx = (burst.x).toDouble()
                val baseY = (burst.y + Y_OFFSET).toDouble()
                val cz = (burst.z).toDouble()
                val burstMaxR = (radius * burst.radiusScale).coerceAtLeast(START_RADIUS + 0.1f)

                for (w in 0 until burst.waveCount) {
                    val elapsed = now - (burst.startTimeMs + w * intervalMs)
                    if (elapsed < 0L || elapsed >= durationMs) continue

                    val t = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    val easedR = Easing.OUT_CUBIC.inc(t)
                    val rCrest = START_RADIUS + (burstMaxR - START_RADIUS) * easedR

                    val atten = WAVE_ATTENUATION.pow(w)
                    val fadeIn = (t / 0.08f).coerceIn(0f, 1f)
                    val fadeOut = (1f - t).pow(1.45f)
                    val envelope = fadeIn * fadeOut * atten

                    val alpha = (crestPeakAlpha * envelope).roundToInt().coerceIn(0, 255)
                    if (alpha <= 1) continue

                    val baseR = lerpInt(baseColor.red, outerR, easedR)
                    val baseG = lerpInt(baseColor.green, outerG, easedR)
                    val baseB = lerpInt(baseColor.blue, outerB, easedR)
                    val lineR = lerpInt(baseR, 255, 0.25f)
                    val lineG = lerpInt(baseG, 255, 0.25f)
                    val lineB = lerpInt(baseB, 255, 0.25f)

                    val crestY = baseY + WAVE_HEIGHT * fadeIn * (1f - t).pow(1.2f) * atten
                    appendCrestLine(

                                cx,
                        crestY,
                        cz,
                        rCrest,
                        lineR,
                        lineG,
                        lineB,
                        alpha
                    )
                }
            }

        }
    }

    private fun emitBurst(
        x: Double,
        y: Double,
        z: Double,
        now: Long,
        waveCount: Int,
        radiusScale: Float,
        splash: Boolean
    ) {
        while (ripples.size >= MAX_RIPPLES) {
            ripples.pollFirst() ?: break
        }
        ripples.addLast(RippleBurst(x, y, z, now, waveCount.coerceAtLeast(1), radiusScale, splash))
    }

    private fun appendRingStrip(
        cx: Double,
        cz: Double,
        r0: Float,
        y0: Double,
        cr0: Int,
        cg0: Int,
        cb0: Int,
        ca0: Int,
        r1: Float,
        y1: Double,
        cr1: Int,
        cg1: Int,
        cb1: Int,
        ca1: Int
    ) {
        for (i in 0 until SEGMENTS) {
            val c0 = cosTable[i]
            val s0 = sinTable[i]
            val c1 = cosTable[i + 1]
            val s1 = sinTable[i + 1]

            KuraRenderPipeline.submitQuad(

                Vec3(cx + r0 * c0, y0, cz + r0 * s0), Vec3(cx + r0 * c1, y0, cz + r0 * s1),

                Vec3(cx + r1 * c1, y1, cz + r1 * s1), Vec3(cx + r1 * c0, y1, cz + r1 * s0),

                Color(cr0, cg0, cb0, ca0), Color(cr1, cg1, cb1, ca1),

                through

            )
        }
    }

    private fun appendSplashDisc(
        cx: Double,
        baseY: Double,
        cz: Double,
        outerRadius: Float,
        r: Int,
        g: Int,
        b: Int,
        centerAlpha: Int
    ) {
        val innerR = 0.005f
        for (i in 0 until SEGMENTS) {
            val c0 = cosTable[i]
            val s0 = sinTable[i]
            val c1 = cosTable[i + 1]
            val s1 = sinTable[i + 1]

            KuraRenderPipeline.submitQuad(

                Vec3(cx + innerR * c0, baseY, cz + innerR * s0), Vec3(cx + innerR * c1, baseY, cz + innerR * s1),

                Vec3(cx + outerRadius * c1, baseY, cz + outerRadius * s1), Vec3(cx + outerRadius * c0, baseY, cz + outerRadius * s0),

                Color(r, g, b, centerAlpha), Color(r, g, b, 0),

                through

            )
        }
    }

    private fun appendCrestLine(
        cx: Double,
        y: Double,
        cz: Double,
        radius: Float,
        r: Int,
        g: Int,
        b: Int,
        alpha: Int
    ) {
        val color = Color(r, g, b, alpha)
        for (index in 0 until SEGMENTS) {
            val start = Vec3(cx + radius * cosTable[index], y, cz + radius * sinTable[index])
            val end = Vec3(cx + radius * cosTable[index + 1], y, cz + radius * sinTable[index + 1])
            KuraRenderPipeline.submitLine(start, end, color, through, LINE_WIDTH)
        }
    }

    private fun lerpInt(a: Int, b: Int, t: Float): Int =
        (a + (b - a) * t).roundToInt().coerceIn(0, 255)

    enum class Trigger {
        Spawn, Break, Both, Loop
    }

    private class RippleBurst(
        val x: Double,
        val y: Double,
        val z: Double,
        val startTimeMs: Long,
        val waveCount: Int,
        val radiusScale: Float,
        val splash: Boolean
    )
}
