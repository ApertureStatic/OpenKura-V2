package dev.dyzjct.kura.module.modules.crystal

import dev.dyzjct.kura.system.render.graphic.Render3DEngine
import dev.dyzjct.kura.system.render.pipeline.KuraRenderPipeline
import dev.dyzjct.kura.util.animation.Easing
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.awt.Color
import java.util.ArrayDeque
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Physics-driven liquid motion renderer for AutoCrystal.
 *
 * - Motion-only ripples: zero idle fake waves; all surface ripples are physically excited
 *   by velocity, acceleration, inertial recoil, and surface-tension snap-back, damping to a
 *   calm 1x1x1 water cube at rest.
 * - Velocity-dependent hydrodynamic drag: quadratic speed-scaled elongation, leading-edge
 *   compression, and trailing wake tapering.
 * - 3D Newtonian inertia: acceleration-driven lag on launch, outward centrifugal swing on
 *   sharp turns, and forward momentum surge + elastic rebound on braking.
 * - Surface-tension rupture & water tearing: high speed/acceleration pinches a trailing
 *   liquid neck that snaps into short-lived snapping filaments and torn water droplets
 *   with a capillary recoil wave across the whole silhouette.
 */
internal class CrystalWaterMotionRenderer {
    private class SurfaceVertex {
        var pos: Vec3 = Vec3.ZERO
        var color: Color = Color.WHITE
        var crest: Float = 0f
    }

    private class TornFragment(
        var pos: Vec3,
        var vel: Vec3,
        val birthSec: Double,
        val lifeSec: Double,
        val baseRadius: Double,
        val initialStretch: Double
    )

    private class SnapFilament(
        val fragment: TornFragment,
        val rearAnchorDir: Vec3,
        val birthSec: Double,
        val lifeSec: Double
    )

    private var initialized = false
    private var lastFrameNanos = 0L
    private var timeSec = 0.0
    private var wavePhase = 0.0

    // Crisp motion kinematics (zero sticky lag)
    private var startPos = Vec3.ZERO
    private var targetPos = Vec3.ZERO
    private var renderPos = Vec3.ZERO
    private var moveStartSec = 0.0

    private var vel = Vec3.ZERO
    private var accel = Vec3.ZERO
    private var flowDir = Vec3(1.0, 0.0, 0.0)

    // 3D Newtonian inertial oscillator (driven by -accel)
    private var inertiaX = 0.0
    private var inertiaY = 0.0
    private var inertiaZ = 0.0
    private var inertiaVelX = 0.0
    private var inertiaVelY = 0.0
    private var inertiaVelZ = 0.0

    // Motion-excited wave energy & rupture state
    private var waveEnergy = 0.0
    private var dragLevel = 0.0
    private var tearStress = 0.0
    private var lastRuptureSec = -10.0
    private var ruptureRecoilSec = -10.0
    private var ruptureDir = Vec3(1.0, 0.0, 0.0)
    private var ruptureStrength = 0.0
    private var spawnSeq = 0

    private var flowOffsetX = 0.0
    private var flowOffsetY = 0.0
    private var flowOffsetZ = 0.0

    private val tornFragments = ArrayDeque<TornFragment>()
    private val snapFilaments = ArrayDeque<SnapFilament>()
    private val faceGrid = Array(GRID + 1) { Array(GRID + 1) { SurfaceVertex() } }

    @Synchronized
    fun reset() {
        initialized = false
        lastFrameNanos = 0L
        wavePhase = 0.0
        startPos = Vec3.ZERO
        targetPos = Vec3.ZERO
        renderPos = Vec3.ZERO
        moveStartSec = 0.0
        vel = Vec3.ZERO
        accel = Vec3.ZERO
        flowDir = Vec3(1.0, 0.0, 0.0)
        inertiaX = 0.0
        inertiaY = 0.0
        inertiaZ = 0.0
        inertiaVelX = 0.0
        inertiaVelY = 0.0
        inertiaVelZ = 0.0
        waveEnergy = 0.0
        dragLevel = 0.0
        tearStress = 0.0
        lastRuptureSec = -10.0
        ruptureRecoilSec = -10.0
        ruptureStrength = 0.0
        flowOffsetX = 0.0
        flowOffsetY = 0.0
        flowOffsetZ = 0.0
        tornFragments.clear()
        snapFilaments.clear()
    }

    @Synchronized
    fun syncPosition(pos: Vec3) {
        startPos = pos
        targetPos = pos
        renderPos = pos
        moveStartSec = timeSec
        vel = Vec3.ZERO
        accel = Vec3.ZERO
        inertiaX = 0.0
        inertiaY = 0.0
        inertiaZ = 0.0
        inertiaVelX = 0.0
        inertiaVelY = 0.0
        inertiaVelZ = 0.0
        waveEnergy = 0.0
        dragLevel = 0.0
        tearStress = 0.0
        tornFragments.clear()
        snapFilaments.clear()
        initialized = true
        lastFrameNanos = System.nanoTime()
    }

    @Synchronized
    fun render(
        targetPos: Vec3,
        hasTarget: Boolean,
        scale: Float,
        movingLengthMs: Int,
        fillColor: Color,
        outlineColor: Color,
        fallbackPos: Vec3?
    ): AABB? {
        val nowNanos = System.nanoTime()
        val dt = if (lastFrameNanos == 0L) 0.016 else ((nowNanos - lastFrameNanos) * 1e-9).coerceIn(0.0005, 0.05)
        lastFrameNanos = nowNanos
        timeSec += dt

        val clampedScale = scale.coerceIn(0f, 1f)
        if (!hasTarget && clampedScale <= 0.002f) {
            stepFragments(dt)
            if (tornFragments.isEmpty() && snapFilaments.isEmpty()) {
                reset()
                return null
            }
            val cameraPos = Render3DEngine.mc.gameRenderer.mainCamera().position()
            renderTornFragments(cameraPos, fillColor, outlineColor)
            return null
        }

        val filled = fillColor.alpha > 0
        val outlined = outlineColor.alpha > 0
        if (!filled && !outlined) return null

        val durationSec = (movingLengthMs.coerceAtLeast(1) / 1000.0)
        var snappedTeleport = false

        if (!initialized) {
            val start = fallbackPos?.takeIf { it.distanceTo(targetPos) <= MAX_SNAP_DIST } ?: targetPos
            this.startPos = start
            this.targetPos = targetPos
            this.renderPos = start
            this.moveStartSec = timeSec
            this.vel = Vec3.ZERO
            this.accel = Vec3.ZERO
            this.initialized = true
        } else if (hasTarget && this.targetPos.distanceToSqr(targetPos) > 1e-4) {
            if (renderPos.distanceTo(targetPos) > MAX_SNAP_DIST) {
                this.startPos = targetPos
                this.renderPos = targetPos
                this.vel = Vec3.ZERO
                this.accel = Vec3.ZERO
                this.waveEnergy = 0.0
                this.dragLevel = 0.0
                this.tearStress = 0.0
                snappedTeleport = true
            } else {
                this.startPos = renderPos
                // Launch impulse immediately excites inertial lag & initial ripple kick
                val jumpVec = targetPos.subtract(renderPos)
                val jumpDist = jumpVec.length()
                if (jumpDist > 0.08) {
                    val jumpDir = jumpVec.scale(1.0 / jumpDist)
                    val launchKick = (jumpDist / durationSec).coerceIn(0.0, 26.0)
                    inertiaVelX -= jumpDir.x * launchKick * 0.28
                    inertiaVelY -= jumpDir.y * launchKick * 0.28
                    inertiaVelZ -= jumpDir.z * launchKick * 0.28
                    waveEnergy = (waveEnergy + (launchKick / 16.0).coerceIn(0.12, 0.75)).coerceIn(0.0, 1.35)
                }
            }
            this.targetPos = targetPos
            this.moveStartSec = timeSec
        }

        // 1. Snappy OUT_QUART position update (direct & responsive, never sticky)
        val rawT = if (movingLengthMs <= 0) 1.0 else ((timeSec - moveStartSec) / durationSec).coerceIn(0.0, 1.0)
        val easedT = Easing.OUT_QUART.inc(rawT.toFloat()).toDouble()
        val prevPos = renderPos
        renderPos = startPos.add(this.targetPos.subtract(startPos).scale(easedT))

        // 2. Real kinematics: velocity, acceleration, drag, inertia, wave energy, and surface-tension rupture
        stepFluidKinematics(prevPos, dt, clampedScale, snappedTeleport)
        stepFragments(dt)

        val halfSize = 0.5 * clampedScale
        if (halfSize <= 0.002) return null

        val cameraPos = Render3DEngine.mc.gameRenderer.mainCamera().position()

        // Render main 6-face liquid body, snapping liquid filaments, and torn droplets
        val mainBox = renderLiquidBody(halfSize, clampedScale, cameraPos, fillColor, outlineColor)
        renderSnapFilaments(halfSize, fillColor, outlineColor)
        renderTornFragments(cameraPos, fillColor, outlineColor)

        return mainBox
    }

    private fun stepFluidKinematics(prevPos: Vec3, dt: Double, scale: Float, snapped: Boolean) {
        if (snapped) return

        val instVel = renderPos.subtract(prevPos).scale(1.0 / dt)
        val prevVel = vel
        val velAlpha = (1.0 - exp(-dt * 34.0)).coerceIn(0.0, 1.0)
        vel = vel.add(instVel.subtract(vel).scale(velAlpha))

        val rawAccel = vel.subtract(prevVel).scale(1.0 / dt)
        val clampedAccel = clampMagnitude(rawAccel, 95.0)
        val accelAlpha = (1.0 - exp(-dt * 26.0)).coerceIn(0.0, 1.0)
        accel = accel.add(clampedAccel.subtract(accel).scale(accelAlpha))

        val speed = vel.length()
        val accelMag = accel.length()
        if (speed > 0.08) {
            val targetDir = vel.scale(1.0 / speed)
            val dirBlend = (1.0 - exp(-dt * 28.0)).coerceIn(0.0, 1.0)
            flowDir = normalizeSafe(flowDir.add(targetDir.subtract(flowDir).scale(dirBlend)))
        }

        // Sub-stepped 3D Newtonian inertial oscillator driven by -accel
        val omega = 15.2
        val zeta = 0.34
        val k = omega * omega
        val c = 2.0 * zeta * omega
        val driveX = (-accel.x * 0.0115).coerceIn(-0.55, 0.55)
        val driveY = (-accel.y * 0.0115).coerceIn(-0.55, 0.55)
        val driveZ = (-accel.z * 0.0115).coerceIn(-0.55, 0.55)

        val steps = ceil(dt / 0.006).toInt().coerceIn(1, 8)
        val subDt = dt / steps
        for (s in 0 until steps) {
            val ax = k * (driveX - inertiaX) - c * inertiaVelX
            val ay = k * (driveY - inertiaY) - c * inertiaVelY
            val az = k * (driveZ - inertiaZ) - c * inertiaVelZ
            inertiaVelX += ax * subDt
            inertiaVelY += ay * subDt
            inertiaVelZ += az * subDt
            inertiaX = (inertiaX + inertiaVelX * subDt).coerceIn(-0.65, 0.65)
            inertiaY = (inertiaY + inertiaVelY * subDt).coerceIn(-0.65, 0.65)
            inertiaZ = (inertiaZ + inertiaVelZ * subDt).coerceIn(-0.65, 0.65)
        }

        val inertiaMag = sqrt(inertiaX * inertiaX + inertiaY * inertiaY + inertiaZ * inertiaZ)
        val inertiaSpeed = sqrt(inertiaVelX * inertiaVelX + inertiaVelY * inertiaVelY + inertiaVelZ * inertiaVelZ)

        // Velocity-dependent hydrodynamic drag (scales smoothly with speed + speed^2, zero at rest)
        val speedNorm = (speed / 9.0).coerceIn(0.0, 1.45)
        val targetDrag = (speedNorm * speedNorm * 0.65 + speedNorm * 0.35).coerceIn(0.0, 1.15)
        val dragRate = if (targetDrag > dragLevel) 26.0 else 16.0
        dragLevel += (targetDrag - dragLevel) * (1.0 - exp(-dt * dragRate))
        if (dragLevel < 0.001 && targetDrag < 0.001) dragLevel = 0.0

        // Motion-only wave energy: excited strictly by velocity, acceleration, and active inertia;
        // decays cleanly to 0 when the cube comes to rest!
        val motionExcite = (speed * 0.16 + accelMag * 0.024 + inertiaSpeed * 0.09) * dt
        waveEnergy = (waveEnergy * exp(-dt * 4.4) + motionExcite).coerceIn(0.0, 1.35)
        if (waveEnergy < 0.002 && speed < 0.03 && inertiaMag < 0.004) {
            waveEnergy = 0.0
        }

        // Advance wave phase ONLY in proportion to active motion/inertia energy (zero drift when still!)
        val activeMotion = max(waveEnergy, inertiaMag * 1.8)
        if (activeMotion > 0.002) {
            wavePhase += dt * (2.6 + speed * 0.48 + activeMotion * 2.2)
        }
        flowOffsetX -= vel.x * dt * 0.72
        flowOffsetY -= vel.y * dt * 0.72
        flowOffsetZ -= vel.z * dt * 0.72

        // Surface-tension stress (Weber-like criterion: velocity shear + inertial pull)
        val rawStress = (speed / 5.4).pow(1.65) * 0.62 + (accelMag / 30.0) * 0.48 + inertiaMag * 0.75
        val stressRate = if (rawStress > tearStress) 24.0 else 14.0
        tearStress += (rawStress - tearStress) * (1.0 - exp(-dt * stressRate))
        if (tearStress < 0.002 && rawStress < 0.002) tearStress = 0.0

        // Surface-tension rupture: tear liquid droplets & snapping filaments off the stretched wake/flanks
        if (scale > 0.25f && tearStress >= RUPTURE_THRESHOLD && speed > 2.4 && timeSec - lastRuptureSec >= RUPTURE_COOLDOWN_SEC) {
            triggerSurfaceTensionRupture(speed, scale)
        }
    }

    private fun triggerSurfaceTensionRupture(speed: Double, scale: Float) {
        lastRuptureSec = timeSec
        ruptureRecoilSec = timeSec
        ruptureDir = flowDir
        ruptureStrength = ((tearStress - RUPTURE_THRESHOLD) * 0.8 + 0.55).coerceIn(0.45, 1.25)

        // Snap-back capillary energy kick on the main water volume
        waveEnergy = (waveEnergy + 0.32 * ruptureStrength).coerceIn(0.0, 1.35)

        val right = if (abs(flowDir.y) < 0.9) normalizeSafe(Vec3(-flowDir.z, 0.0, flowDir.x)) else Vec3(1.0, 0.0, 0.0)
        val up = normalizeSafe(right.cross(flowDir))
        val half = 0.5 * scale
        val count = if (tearStress > 1.55) 4 else 2

        for (i in 0 until count) {
            spawnSeq++
            val angle = (spawnSeq * 2.399963) + i * (PI * 2.0 / count)
            val ca = cos(angle)
            val sa = sin(angle)
            val radialDir = right.scale(ca).add(up.scale(sa))

            // Detach right from the pinched trailing cusp / sheared flanks
            val rearDist = half * (0.72 + 0.35 * dragLevel.coerceAtMost(1.0))
            val flankOffset = half * (if (i == 0) 0.14 else 0.42)
            val origin = renderPos
                .subtract(flowDir.scale(rearDist))
                .add(radialDir.scale(flankOffset))

            // Inherited partial momentum (trails behind faster main body) + outward shear spray
            val tearVel = vel.scale(0.32)
                .subtract(flowDir.scale(0.65 + 0.18 * speed.coerceAtMost(10.0)))
                .add(radialDir.scale(1.05 + 0.55 * ruptureStrength))
                .add(0.0, 0.45 + 0.35 * abs(sa), 0.0)

            val radius = (0.048 + 0.024 * ((spawnSeq % 3) / 2.0)) * scale
            val life = 0.21 + 0.08 * ((spawnSeq % 2))
            val frag = TornFragment(
                pos = origin,
                vel = tearVel,
                birthSec = timeSec,
                lifeSec = life,
                baseRadius = radius,
                initialStretch = (1.65 + 0.75 * ruptureStrength).coerceIn(1.5, 2.8)
            )

            while (tornFragments.size >= MAX_FRAGMENTS) {
                tornFragments.pollFirst()
            }
            tornFragments.addLast(frag)

            // Attach a short-lived snapping liquid ligament to the first 2 torn fragments
            if (i < 2) {
                val anchorDir = normalizeSafe(flowDir.scale(-1.0).add(radialDir.scale(if (i == 0) 0.12 else 0.38)))
                while (snapFilaments.size >= MAX_FILAMENTS) {
                    snapFilaments.pollFirst()
                }
                snapFilaments.addLast(SnapFilament(frag, anchorDir, timeSec, FILAMENT_SNAP_SEC))
            }
        }
    }

    private fun stepFragments(dt: Double) {
        val airDrag = exp(-dt * 4.8)
        val fragIter = tornFragments.iterator()
        while (fragIter.hasNext()) {
            val f = fragIter.next()
            if (timeSec - f.birthSec >= f.lifeSec) {
                fragIter.remove()
                continue
            }
            f.pos = f.pos.add(f.vel.scale(dt))
            f.vel = Vec3(
                f.vel.x * airDrag,
                (f.vel.y - DROPLET_GRAVITY * dt) * airDrag,
                f.vel.z * airDrag
            )
        }

        while (snapFilaments.isNotEmpty() && timeSec - snapFilaments.peekFirst().birthSec >= snapFilaments.peekFirst().lifeSec) {
            snapFilaments.pollFirst()
        }
    }

    private fun renderLiquidBody(
        halfSize: Double,
        scale: Float,
        cameraPos: Vec3,
        fillColor: Color,
        outlineColor: Color
    ): AABB {
        val filled = fillColor.alpha > 0
        val outlined = outlineColor.alpha > 0

        val inertiaMag = sqrt(inertiaX * inertiaX + inertiaY * inertiaY + inertiaZ * inertiaZ)
        val activeEnergy = max(waveEnergy, inertiaMag * 1.75).coerceIn(0.0, 1.35)
        val recoilAge = (timeSec - ruptureRecoilSec).coerceAtLeast(0.0)
        val recoilEnv = if (recoilAge < 0.36) exp(-recoilAge * 8.0) * ruptureStrength else 0.0

        // Pinch intensity on trailing liquid neck right as surface tension strains/tears
        val pinchStrength = ((tearStress - 0.45) / 0.95).coerceIn(0.0, 1.0)
        val dragClamped = dragLevel.coerceIn(0.0, 1.15)

        val baseFillAlpha = effectiveFillAlpha(fillColor) * scale
        val deepColor = deepenWaterColor(fillColor)
        val crestColor = brightenColor(fillColor, 0.62f)
        val lineCrestColor = brightenColor(outlineColor, 0.48f)
        val baseLineAlpha = (outlineColor.alpha * scale).roundToInt().coerceIn(0, 255)

        // Seamless 6-face watertight mesh
        for (face in 0 until 6) {
            for (ia in 0..GRID) {
                val a = (ia.toDouble() / GRID) * 2.0 - 1.0
                for (ib in 0..GRID) {
                    val b = (ib.toDouble() / GRID) * 2.0 - 1.0
                    val u: Double
                    val v: Double
                    val w: Double
                    when (face) {
                        0 -> { u = a; v = 1.0; w = b }    // +Y Top
                        1 -> { u = a; v = -1.0; w = b }   // -Y Bottom
                        2 -> { u = a; v = b; w = 1.0 }    // +Z South
                        3 -> { u = a; v = b; w = -1.0 }   // -Z North
                        4 -> { u = 1.0; v = b; w = a }    // +X East
                        else -> { u = -1.0; v = b; w = a } // -X West
                    }

                    evaluateLiquidVertex(
                        out = faceGrid[ia][ib],
                        u = u, v = v, w = w,
                        halfSize = halfSize,
                        scale = scale,
                        drag = dragClamped,
                        pinch = pinchStrength,
                        activeEnergy = activeEnergy,
                        recoilAge = recoilAge,
                        recoilEnv = recoilEnv,
                        cameraPos = cameraPos,
                        fillColor = fillColor,
                        deepColor = deepColor,
                        crestColor = crestColor,
                        baseFillAlpha = baseFillAlpha
                    )
                }
            }

            if (filled) {
                for (ia in 0 until GRID) {
                    for (ib in 0 until GRID) {
                        val v00 = faceGrid[ia][ib]
                        val v10 = faceGrid[ia + 1][ib]
                        val v11 = faceGrid[ia + 1][ib + 1]
                        val v01 = faceGrid[ia][ib + 1]
                        KuraRenderPipeline.submitQuad(
                            v00.pos, v10.pos, v11.pos, v01.pos,
                            averageColor(v00.color, v10.color),
                            averageColor(v01.color, v11.color),
                            true
                        )
                    }
                }
            }

            if (outlined && baseLineAlpha > 2) {
                val edgeSoften = (1.0 - dragClamped * 0.28).coerceIn(0.65, 1.0).toFloat()
                when (face) {
                    0 -> {
                        emitLiquidEdge(0, true, outlineColor, lineCrestColor, baseLineAlpha, 1.75f, 1.0f * edgeSoften)
                        emitLiquidEdge(GRID, true, outlineColor, lineCrestColor, baseLineAlpha, 1.75f, 1.0f * edgeSoften)
                        emitLiquidEdge(0, false, outlineColor, lineCrestColor, baseLineAlpha, 1.75f, 1.0f * edgeSoften)
                        emitLiquidEdge(GRID, false, outlineColor, lineCrestColor, baseLineAlpha, 1.75f, 1.0f * edgeSoften)
                    }
                    1 -> {
                        emitLiquidEdge(0, true, outlineColor, lineCrestColor, baseLineAlpha, 1.45f, 0.72f * edgeSoften)
                        emitLiquidEdge(GRID, true, outlineColor, lineCrestColor, baseLineAlpha, 1.45f, 0.72f * edgeSoften)
                        emitLiquidEdge(0, false, outlineColor, lineCrestColor, baseLineAlpha, 1.45f, 0.72f * edgeSoften)
                        emitLiquidEdge(GRID, false, outlineColor, lineCrestColor, baseLineAlpha, 1.45f, 0.72f * edgeSoften)
                    }
                    2, 3 -> {
                        emitLiquidEdge(0, false, outlineColor, lineCrestColor, baseLineAlpha, 1.55f, 0.84f * edgeSoften)
                        emitLiquidEdge(GRID, false, outlineColor, lineCrestColor, baseLineAlpha, 1.55f, 0.84f * edgeSoften)
                    }
                }
            }
        }

        return AABB(
            renderPos.x - halfSize,
            renderPos.y - halfSize,
            renderPos.z - halfSize,
            renderPos.x + halfSize,
            renderPos.y + halfSize,
            renderPos.z + halfSize
        )
    }

    /**
     * Pure shared surface mapping for all 6 faces:
     * - Calm exact 1x1x1 cube when activeEnergy == 0 & drag == 0 & inertia == 0
     * - Velocity-scaled hydrodynamic drag + Rayleigh-Plateau rear neck pinch
     * - 3D Newtonian inertial lag/surge/swing
     * - Motion-excited & rupture-excited whole-silhouette 3D ripples
     */
    private fun evaluateLiquidVertex(
        out: SurfaceVertex,
        u: Double,
        v: Double,
        w: Double,
        halfSize: Double,
        scale: Float,
        drag: Double,
        pinch: Double,
        activeEnergy: Double,
        recoilAge: Double,
        recoilEnv: Double,
        cameraPos: Vec3,
        fillColor: Color,
        deepColor: Color,
        crestColor: Color,
        baseFillAlpha: Float
    ) {
        val au = abs(u)
        val av = abs(v)
        val aw = abs(w)

        // 1. Base shape: exact cube at rest, rounding smoothly into fluid proportional to speed drag
        var lx = u
        var ly = v
        var lz = w
        val roundBlend = (drag * 0.78).coerceIn(0.0, 0.85)
        if (roundBlend > 0.001) {
            val pRound = 2.5
            val normRound = (au.pow(pRound) + av.pow(pRound) + aw.pow(pRound)).pow(1.0 / pRound).coerceAtLeast(1e-6)
            lx = u + (u / normRound - u) * roundBlend
            ly = v + (v / normRound - v) * roundBlend
            lz = w + (w / normRound - w) * roundBlend
        }

        // Smooth C1-continuous outward normal across all faces, edges, and corners
        val pNorm = 6.5 - roundBlend * 3.8
        val pm1 = (pNorm - 1.0).coerceAtLeast(1.0)
        val normal = normalizeSafe(
            Vec3(
                sign(u) * au.pow(pm1),
                sign(v) * av.pow(pm1),
                sign(w) * aw.pow(pm1)
            )
        )

        // 2. Velocity-dependent hydrodynamic drag + surface-tension necking & tearing cusp at rear
        if (drag > 0.001 || pinch > 0.001) {
            val parallel = lx * flowDir.x + ly * flowDir.y + lz * flowDir.z
            var perpX = lx - flowDir.x * parallel
            var perpY = ly - flowDir.y * parallel
            var perpZ = lz - flowDir.z * parallel

            // Front compresses/flares slightly against drag; back pulls out proportionally to speed^2 drag
            val pScaled = if (parallel >= 0.0) {
                parallel * (1.0 + 0.14 * drag)
            } else {
                // Trailing wake stretches strongly with velocity + sharp tearing cusp when surface tension strains
                val cuspPull = if (pinch > 0.01) (-parallel).pow(2.4) * 0.42 * pinch else 0.0
                parallel * (1.0 + 0.58 * drag) - cuspPull
            }

            // Volume conservation + Rayleigh-Plateau waist pinch right behind the main body before rupture
            val invSqrt = 1.0 / sqrt(1.0 + 0.36 * drag)
            val shoulderFlare = if (parallel > 0.0) 1.0 + 0.11 * drag * (1.0 - parallel) else 1.0
            val wakeTaper = if (parallel < 0.0) (1.0 + parallel * 0.36 * drag).coerceIn(0.45, 1.0) else 1.0
            val neckPinch = if (pinch > 0.01 && parallel < -0.15) {
                // Gaussian waist squeeze centered near parallel = -0.62 -> visible liquid neck tearing
                val dNeck = (parallel + 0.62) / 0.30
                1.0 - 0.34 * pinch * exp(-dNeck * dNeck)
            } else {
                1.0
            }

            val perpScale = invSqrt * shoulderFlare * wakeTaper * neckPinch
            perpX *= perpScale
            perpY *= perpScale
            perpZ *= perpScale

            lx = flowDir.x * pScaled + perpX
            ly = flowDir.y * pScaled + perpY
            lz = flowDir.z * pScaled + perpZ
        }

        // 3. 3D Newtonian inertia: launch lag, corner centrifugal swing, braking forward surge & bulge
        val inertiaDot = lx * inertiaX + ly * inertiaY + lz * inertiaZ
        val inertiaMagSq = inertiaX * inertiaX + inertiaY * inertiaY + inertiaZ * inertiaZ
        if (inertiaMagSq > 1e-6) {
            val shearWeight = 0.32 + 0.24 * ly
            // Front-of-inertia bulges slightly outward while opposite side compresses (momentum shift)
            val surgeBulge = 1.0 + (inertiaDot * 0.26).coerceIn(-0.18, 0.22)
            lx = lx * surgeBulge + inertiaX * shearWeight
            ly = ly * surgeBulge + inertiaY * 0.34 + (lx * inertiaX + lz * inertiaZ) * 0.15
            lz = lz * surgeBulge + inertiaZ * shearWeight
        }

        val baseX = renderPos.x + lx * halfSize
        val baseY = renderPos.y + ly * halfSize
        val baseZ = renderPos.z + lz * halfSize

        // 4. Motion-ONLY whole-silhouette 3D ripples (exactly 0 when calm!)
        var normalDisp = 0.0
        var swayX = 0.0
        var swayY = 0.0
        var swayZ = 0.0
        var rippleCrest = 0f

        if (activeEnergy > 0.002 || recoilEnv > 0.002) {
            val fx = baseX + flowOffsetX
            val fy = baseY + flowOffsetY
            val fz = baseZ + flowOffsetZ

            val alongFlow = lx * flowDir.x + ly * flowDir.y + lz * flowDir.z
            // Waves stream physically from nose to tail along motion direction + cross-interference
            val wFlow = sin(alongFlow * 5.2 + wavePhase * 4.6)
            val wCross1 = cos(fx * 3.8 - fz * 4.2 + fy * 2.5 - wavePhase * 3.6)
            val wCross2 = sin((fx + fz) * 4.6 - fy * 3.2 - wavePhase * 4.1)
            val motionWave = wFlow * 0.48 + wCross1 * 0.32 + wCross2 * 0.20

            // Sharp capillary snap-back wave shooting forward from rear cusp upon surface-tension rupture
            val recoilWave = if (recoilEnv > 0.002) {
                val alongRupture = lx * ruptureDir.x + ly * ruptureDir.y + lz * ruptureDir.z
                // Travels from rear (-1) -> front (+1) rapidly
                val waveFront = -1.0 + recoilAge * 8.5
                val distFromFront = (alongRupture - waveFront) * 3.2
                cos(distFromFront * 3.0) * exp(-distFromFront * distFromFront * 0.45) * recoilEnv
            } else {
                0.0
            }

            val energyClamped = activeEnergy.coerceIn(0.0, 1.25)
            normalDisp = (motionWave * 0.044 * energyClamped + recoilWave * 0.056) * scale

            // Whole-silhouette wave sway driven strictly by motion energy
            val swayAmp = 0.020 * energyClamped * scale
            swayX = sin(fy * 5.0 + fz * 2.6 - wavePhase * 4.0) * swayAmp
            swayY = sin(fx * 4.5 + fz * 4.5 - wavePhase * 4.4) * swayAmp
            swayZ = cos(fy * 5.0 - fx * 2.6 - wavePhase * 3.8) * swayAmp

            val rawCrest = ((motionWave * 0.5 + 0.5) * energyClamped.coerceAtMost(1.0) + abs(recoilWave) * 0.85)
                .coerceIn(0.0, 1.0)
            rippleCrest = rawCrest.pow(1.75).toFloat()
        }

        val px = baseX + normal.x * normalDisp + swayX
        val py = baseY + normal.y * normalDisp + swayY
        val pz = baseZ + normal.z * normalDisp + swayZ
        val finalPos = Vec3(px, py, pz)

        // 5. Crisp translucent water shading: calm glassy cube at rest, glistening wave crests during motion
        val view = normalizeSafe(cameraPos.subtract(finalPos))
        val ndotv = abs(normal.dot(view)).coerceIn(0.0, 1.0)
        val fresnel = (1.0 - ndotv).pow(1.85).toFloat()

        val upGrad = ((normal.y + 1.0) * 0.5).toFloat()
        val bodyRgb = blendColor(deepColor, fillColor, 0.25f + upGrad * 0.75f)
        val highlight = (rippleCrest * 0.62f + fresnel * 0.34f).coerceIn(0f, 0.94f)
        val litRgb = blendColor(bodyRgb, crestColor, highlight)

        val alphaMod = 0.52f + rippleCrest * 0.48f + fresnel * 0.50f
        val alpha = (baseFillAlpha * alphaMod).roundToInt().coerceIn(0, 255)

        out.pos = finalPos
        out.crest = rippleCrest
        out.color = withAlpha(litRgb, alpha)
    }

    private fun emitLiquidEdge(
        fixedIndex: Int,
        varyFirstAxis: Boolean,
        outlineColor: Color,
        crestColor: Color,
        baseAlpha: Int,
        width: Float,
        alphaScale: Float
    ) {
        for (i in 0 until GRID) {
            val a = if (varyFirstAxis) faceGrid[i][fixedIndex] else faceGrid[fixedIndex][i]
            val b = if (varyFirstAxis) faceGrid[i + 1][fixedIndex] else faceGrid[fixedIndex][i + 1]
            val crest = (a.crest + b.crest) * 0.5f
            val rgb = blendColor(outlineColor, crestColor, crest * 0.68f)
            val alpha = (baseAlpha * alphaScale * (0.74f + crest * 0.26f)).roundToInt().coerceIn(0, 255)
            if (alpha > 2) {
                KuraRenderPipeline.submitLine(a.pos, b.pos, withAlpha(rgb, alpha), true, width)
            }
        }
    }

    /**
     * Renders ultra-brief snapping liquid ligaments (~85ms) right as surface tension ruptures
     * between the trailing water cusp and freshly detached droplets.
     */
    private fun renderSnapFilaments(halfSize: Double, fillColor: Color, outlineColor: Color) {
        if (snapFilaments.isEmpty()) return
        val baseCol = if (fillColor.alpha > 0) fillColor else outlineColor
        if (baseCol.alpha <= 1) return

        val bright = brightenColor(baseCol, 0.55f)
        val baseFillA = effectiveFillAlpha(baseCol) * 0.95f

        for (fil in snapFilaments) {
            val t = ((timeSec - fil.birthSec) / fil.lifeSec).coerceIn(0.0, 1.0)
            if (t >= 1.0) continue

            // Pinch rapidly thins at the midpoint and snaps cleanly before fading
            val remain = (1.0 - t).pow(1.4)
            val anchor = renderPos.add(fil.rearAnchorDir.scale(halfSize * 0.92))
            val tip = fil.fragment.pos
            val span = tip.subtract(anchor)
            val len = span.length()
            if (len < 0.04 || len > 2.2) continue

            val dir = span.scale(1.0 / len)
            val right = if (abs(dir.y) < 0.9) normalizeSafe(Vec3(-dir.z, 0.0, dir.x)) else Vec3(1.0, 0.0, 0.0)
            val up = normalizeSafe(right.cross(dir))

            // Midpoint pinches down to razor-thin neck just before snapping
            val mid = anchor.add(tip).scale(0.5)
            val endR = 0.042 * remain
            val midR = (0.012 * remain * remain).coerceAtLeast(0.002)

            val endCol = withAlpha(baseCol, (baseFillA * remain).roundToInt().coerceIn(0, 255))
            val pinchCol = withAlpha(bright, (baseFillA * 1.15 * remain).roundToInt().coerceIn(0, 255))

            if (fillColor.alpha > 0 && endCol.alpha > 2) {
                emitFilamentHalf(anchor, mid, right, up, endR, midR, endCol, pinchCol)
                emitFilamentHalf(mid, tip, right, up, midR, endR * 0.75, pinchCol, endCol)
            }
            if (outlineColor.alpha > 0) {
                val lineA = (outlineColor.alpha * 0.78 * remain).roundToInt().coerceIn(0, 255)
                if (lineA > 2) {
                    KuraRenderPipeline.submitLine(anchor, tip, withAlpha(bright, lineA), true, (1.5 * remain).toFloat().coerceAtLeast(0.6f))
                }
            }
        }
    }

    private fun emitFilamentHalf(
        p0: Vec3,
        p1: Vec3,
        right: Vec3,
        up: Vec3,
        r0: Double,
        r1: Double,
        c0: Color,
        c1: Color
    ) {
        val a0 = p0.add(right.scale(r0))
        val b0 = p0.subtract(right.scale(r0))
        val a1 = p1.add(right.scale(r1))
        val b1 = p1.subtract(right.scale(r1))
        KuraRenderPipeline.submitQuad(a0, b0, b1, a1, c0, c1, true)

        val u0 = p0.add(up.scale(r0))
        val d0 = p0.subtract(up.scale(r0))
        val u1 = p1.add(up.scale(r1))
        val d1 = p1.subtract(up.scale(r1))
        KuraRenderPipeline.submitQuad(u0, d0, d1, u1, c0, c1, true)
    }

    /**
     * Renders torn 3D liquid slivers that rip off at high shear, then contract into glistening
     * beads via surface tension and vanish crisply (zero lingering afterimages).
     */
    private fun renderTornFragments(cameraPos: Vec3, fillColor: Color, outlineColor: Color) {
        if (tornFragments.isEmpty()) return
        val baseColor = if (fillColor.alpha > 0) fillColor else outlineColor
        if (baseColor.alpha <= 1) return

        val bright = brightenColor(baseColor, 0.58f)
        val deep = deepenWaterColor(baseColor)
        val baseAlpha = effectiveFillAlpha(baseColor) * 1.15f

        for (frag in tornFragments) {
            val age = timeSec - frag.birthSec
            val t = (age / frag.lifeSec).coerceIn(0.0, 1.0)
            if (t >= 1.0) continue

            val fade = (1.0 - t).pow(1.35).toFloat()
            // Radius contracts smoothly; elongation relaxes from sharp torn sliver -> round bead via surface tension
            val r = frag.baseRadius * (0.30 + 0.70 * (1.0 - t * 0.85))
            val stretch = 1.0 + (frag.initialStretch - 1.0) * (1.0 - t).pow(1.6)

            val axis = normalizeSafe(frag.vel)
            val right = if (abs(axis.y) < 0.9) normalizeSafe(Vec3(-axis.z, 0.0, axis.x)) else Vec3(1.0, 0.0, 0.0)
            val up = normalizeSafe(right.cross(axis))

            val view = normalizeSafe(cameraPos.subtract(frag.pos))
            val glint = (1.0 - abs(axis.dot(view))).pow(1.2).toFloat()

            val tipCol = withAlpha(blendColor(baseColor, bright, 0.45f + glint * 0.45f), (baseAlpha * fade).roundToInt().coerceIn(0, 255))
            val midCol = withAlpha(baseColor, (baseAlpha * 0.86f * fade).roundToInt().coerceIn(0, 255))
            val tailCol = withAlpha(deep, (baseAlpha * 0.58f * fade).roundToInt().coerceIn(0, 255))
            if (tipCol.alpha <= 2) continue

            val front = frag.pos.add(axis.scale(r * stretch))
            val back = frag.pos.subtract(axis.scale(r * stretch * 1.15))
            val pR = frag.pos.add(right.scale(r))
            val nR = frag.pos.subtract(right.scale(r))
            val pU = frag.pos.add(up.scale(r))
            val nU = frag.pos.subtract(up.scale(r))

            if (fillColor.alpha > 0) {
                KuraRenderPipeline.submitQuad(front, front, pR, pU, tipCol, midCol, true)
                KuraRenderPipeline.submitQuad(front, front, pU, nR, tipCol, midCol, true)
                KuraRenderPipeline.submitQuad(front, front, nR, nU, tipCol, midCol, true)
                KuraRenderPipeline.submitQuad(front, front, nU, pR, tipCol, midCol, true)

                KuraRenderPipeline.submitQuad(pR, pU, back, back, midCol, tailCol, true)
                KuraRenderPipeline.submitQuad(pU, nR, back, back, midCol, tailCol, true)
                KuraRenderPipeline.submitQuad(nR, nU, back, back, midCol, tailCol, true)
                KuraRenderPipeline.submitQuad(nU, pR, back, back, midCol, tailCol, true)
            }
            if (outlineColor.alpha > 0) {
                val edgeA = (outlineColor.alpha * 0.65f * fade).roundToInt().coerceIn(0, 255)
                if (edgeA > 2) {
                    KuraRenderPipeline.submitLine(back, front, withAlpha(bright, edgeA), true, 1.15f)
                }
            }
        }
    }

    private fun effectiveFillAlpha(color: Color): Float {
        if (color.alpha <= 0) return 0f
        return (color.alpha.toFloat() * 1.12f).coerceIn(30f, 125f)
    }

    private fun deepenWaterColor(color: Color): Color {
        val r = (color.red * 0.58f).roundToInt().coerceIn(0, 255)
        val g = (color.green * 0.78f).roundToInt().coerceIn(0, 255)
        val b = (color.blue * 0.98f).roundToInt().coerceIn(0, 255)
        return Color(r, g, b, color.alpha)
    }

    private fun brightenColor(color: Color, amount: Float): Color = blendColor(color, Color.WHITE, amount)

    private fun blendColor(a: Color, b: Color, t: Float): Color {
        val k = t.coerceIn(0f, 1f)
        return Color(
            (a.red + (b.red - a.red) * k).roundToInt().coerceIn(0, 255),
            (a.green + (b.green - a.green) * k).roundToInt().coerceIn(0, 255),
            (a.blue + (b.blue - a.blue) * k).roundToInt().coerceIn(0, 255)
        )
    }

    private fun averageColor(a: Color, b: Color): Color = Color(
        (a.red + b.red) ushr 1,
        (a.green + b.green) ushr 1,
        (a.blue + b.blue) ushr 1,
        (a.alpha + b.alpha) ushr 1
    )

    private fun withAlpha(color: Color, alpha: Int): Color =
        Color(color.red, color.green, color.blue, alpha.coerceIn(0, 255))

    private fun clampMagnitude(v: Vec3, maxMag: Double): Vec3 {
        val len = v.length()
        return if (len > maxMag && len > 1e-6) v.scale(maxMag / len) else v
    }

    private fun normalizeSafe(v: Vec3): Vec3 {
        val len = v.length()
        return if (len > 1e-6) v.scale(1.0 / len) else Vec3(1.0, 0.0, 0.0)
    }

    companion object {
        private const val GRID = 6
        private const val MAX_SNAP_DIST = 12.0
        private const val RUPTURE_THRESHOLD = 0.92
        private const val RUPTURE_COOLDOWN_SEC = 0.09
        private const val FILAMENT_SNAP_SEC = 0.085
        private const val MAX_FRAGMENTS = 14
        private const val MAX_FILAMENTS = 4
        private const val DROPLET_GRAVITY = 4.8
    }
}
