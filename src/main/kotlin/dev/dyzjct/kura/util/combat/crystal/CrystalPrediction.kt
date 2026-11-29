package dev.dyzjct.kura.util.combat.crystal

import dev.dyzjct.kura.manager.EnemyBehaviorManager
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

object CrystalPrediction {
    class TickBox(
        private val tickV: Int,
        private val posV: Vec3,
        private val boxV: AABB
    ) {
        fun tick(): Int = tickV
        fun pos(): Vec3 = posV
        fun box(): AABB = boxV
    }

    class Curve(
        private val damageV: FloatArray,
        private val selfV: FloatArray,
        private val bestV: Float,
        private val bestTickV: Int,
        private val atBreakV: Float,
        private val coverV: Float
    ) {
        fun damage(): FloatArray = damageV
        fun self(): FloatArray = selfV
        fun best(): Float = bestV
        fun bestTick(): Int = bestTickV
        fun atBreak(): Float = atBreakV
        fun cover(): Float = coverV

        fun valid(): Boolean = bestV > 0f

        fun drift(): Float = abs(bestV - atBreakV)

        companion object {
            @JvmField
            val NONE = Curve(FloatArray(0), FloatArray(0), 0f, -1, 0f, 0f)
        }
    }

    @JvmStatic
    fun predictPos(entity: Player, ticks: Int): Vec3 {
        if (ticks <= 0) return entity.position()
        return EnemyBehaviorManager.predictPos(entity, ticks)
    }

    @JvmStatic
    fun projectStatic(target: Player, horizon: Int): List<TickBox> {
        if (horizon < 0) return emptyList()
        val pos = target.position()
        val box = target.boundingBox
        return List(horizon + 1) { i -> TickBox(i, pos, box) }
    }

    @JvmStatic
    fun project(target: Player, rewind: Int, horizon: Int): List<TickBox> =
        project(target, rewind, horizon, 0.0, 0.0f)

    @JvmStatic
    fun project(
        target: Player,
        rewind: Int,
        horizon: Int,
        speedWeight: Double,
        yaw: Float
    ): List<TickBox> {
        if (horizon < 0) return emptyList()

        val ticks = max(0, horizon)
        val start = target.position()
        val baseBox = target.boundingBox
        val out = ArrayList<TickBox>(ticks + 1)

        for (i in 0..ticks) {
            val step = i + max(0, rewind)
            val pos = if (step <= 0) start else EnemyBehaviorManager.predictPos(target, step)
            val box = baseBox.move(pos.subtract(start))
            out.add(TickBox(i, pos, box))
        }
        return out
    }

    @JvmStatic
    fun evaluate(
        snapshot: CrystalBlockSnapshot,
        defense: CrystalDamageEngine.Defense,
        selfDefense: CrystalDamageEngine.Defense,
        selfBox: AABB,
        selfPos: Vec3,
        model: List<TickBox>,
        explosion: Vec3,
        breakTick: Int,
        coverTick: Int
    ): Curve {
        if (model.isEmpty()) return Curve.NONE

        val n = model.size
        val dmg = FloatArray(n)
        val self = FloatArray(n)

        var best = 0.0f
        var bestTick = -1

        for (i in 0 until n) {
            val tb = model[i]
            dmg[i] = CrystalDamageEngine.damage(snapshot, defense, tb.box(), tb.pos(), explosion)
            self[i] = CrystalDamageEngine.damage(snapshot, selfDefense, selfBox, selfPos, explosion)
            if (dmg[i] > best) {
                best = dmg[i]
                bestTick = tb.tick()
            }
        }

        return Curve(
            dmg, self, best, bestTick,
            sample(dmg, breakTick),
            sample(dmg, coverTick)
        )
    }

    @JvmStatic
    fun score(
        curve: Curve?,
        selfDamage: Float,
        explosion: Vec3?,
        targetAtBreak: Vec3?,
        motion: Vec3?,
        coverHigh: Float,
        coverLow: Float,
        selfWeight: Double
    ): Double {
        if (curve == null || !curve.valid()) return Double.NEGATIVE_INFINITY

        val base = curve.atBreak().toDouble()

        var consistency = 1.0
        if (targetAtBreak != null && explosion != null && motion != null) {
            val toTarget = explosion.subtract(targetAtBreak)
            val len = toTarget.length()
            val motionLen = motion.length()
            if (len > 1.0e-4 && motionLen > 1.0e-4) {
                val dot = toTarget.scale(1.0 / len).dot(motion.scale(1.0 / motionLen))
                consistency = 1.0 + 0.15 * dot
            }
        }

        val coverBonus = when {
            curve.cover() >= coverHigh -> 1.5
            curve.cover() >= coverLow -> 0.0
            else -> -1.0
        }

        var rangeFactor = 1.0
        if (targetAtBreak != null && explosion != null) {
            val dist = explosion.distanceTo(targetAtBreak)
            rangeFactor = 1.0 / (1.0 + 0.18 * max(0.0, dist - 1.0))
        }

        return base * consistency * rangeFactor + coverBonus - selfDamage * selfWeight
    }

    @JvmStatic
    fun samplePos(model: List<TickBox>, tick: Int): Vec3? {
        if (model.isEmpty()) return null
        val i = if (tick < 0) 0 else min(tick, model.size - 1)
        return model[i].pos()
    }

    @JvmStatic
    fun sample(values: FloatArray, tick: Int): Float {
        if (values.isEmpty()) return 0.0f
        val i = if (tick < 0) 0 else min(tick, values.size - 1)
        return values[i]
    }
}
