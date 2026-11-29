package dev.dyzjct.kura.util.combat.crystal

import dev.dyzjct.kura.system.render.graphic.Render3DEngine
import dev.dyzjct.kura.util.animation.Easing
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.world.entity.player.Player
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.awt.Color
import java.util.ArrayDeque
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

class CrystalRender {
    enum class RenderMode {
        AboveBase,
        Zealot
    }

    private class Ring(val start: Long, val radius: Double)
    private class Popup(val start: Long, val amount: Float, val drift: Double)

    private var current: BlockPos? = null
    private var previous: BlockPos? = null
    private var appearAt = 0L
    private var vanishAt = 0L
    private var hitAt = 0L

    private var predictedDamage = 0.0
    private var hitDamage = 0.0

    private var targetHealth = -1.0f
    private var shownHealth = -1.0f
    private var trailHealth = -1.0f

    private val rings = ArrayDeque<Ring>()
    private val popups = ArrayDeque<Popup>()

    private var paletteFill = Color(20, 225, 219)
    private var paletteLine = Color(20, 225, 219)
    private var textVisible = true

    private var mode = RenderMode.AboveBase
    private var aboveWidth = 0.85
    private var aboveHeight = 1.0
    private var aboveOffsetY = 0.0

    fun setPalette(fill: Color?, line: Color?) {
        if (fill != null) paletteFill = fill
        if (line != null) paletteLine = line
    }

    fun setTextVisible(visible: Boolean) {
        textVisible = visible
    }

    fun setMode(mode: RenderMode?) {
        this.mode = mode ?: RenderMode.AboveBase
    }

    fun setAboveBase(width: Double, height: Double, offsetY: Double) {
        aboveWidth = max(0.05, width)
        aboveHeight = max(0.05, height)
        aboveOffsetY = offsetY
    }

    fun update(base: BlockPos?, predicted: Double, hit: Double, target: Player?) {
        val now = System.currentTimeMillis()

        if (base != null) {
            if (current == null || current != base) {
                val cur = current
                if (cur != null) {
                    previous = cur
                    vanishAt = now
                }
                current = base
                appearAt = now
                spawnRing()
            }
        } else if (current != null) {
            previous = current
            vanishAt = now
            current = null
        }

        predictedDamage = predicted

        if (hit > 0.0) {
            hitDamage = hit
            hitAt = now
            if ((base ?: current) != null) rings.addLast(Ring(now, 0.15))
        }

        if (target != null) {
            val hp = target.health + target.absorptionAmount
            if (targetHealth >= 0.0f && hp < targetHealth - 0.05f) {
                val drop = targetHealth - hp
                popups.addLast(Popup(now, drop, (Math.random() - 0.5) * 0.25))
                if (popups.size > 12) popups.pollFirst()
            }
            targetHealth = hp
            if (shownHealth < 0.0f) {
                shownHealth = hp
                trailHealth = hp
            }
        } else {
            targetHealth = -1.0f
            shownHealth = -1.0f
            trailHealth = -1.0f
        }

        rings.removeIf { now - it.start > RING_MS }
        popups.removeIf { now - it.start > POPUP_MS }
    }

    private fun spawnRing() {
        rings.addLast(Ring(System.currentTimeMillis(), 0.25))
        if (rings.size > 6) rings.pollFirst()
    }

    fun tickSmoothing() {
        if (shownHealth >= 0.0f && targetHealth >= 0.0f) {
            shownHealth += (targetHealth - shownHealth) * 0.25f
            trailHealth += (targetHealth - trailHealth) * 0.08f
        }
    }

    fun hasTarget(): Boolean = current != null

    fun render(matrices: PoseStack) {
        when (mode) {
            RenderMode.AboveBase -> renderAboveBase(matrices)
            RenderMode.Zealot -> {}
        }
    }

    private fun renderAboveBase(matrices: PoseStack) {
        val cur = current ?: return

        val cx = cur.x + 0.5
        val cz = cur.z + 0.5
        val bottom = cur.y + 1.0 + aboveOffsetY

        val box = AABB(
            cx - aboveWidth / 2, bottom, cz - aboveWidth / 2,
            cx + aboveWidth / 2, bottom + aboveHeight, cz + aboveWidth / 2
        )

        Render3DEngine.drawFilledBox(matrices, box, withAlpha(paletteFill, paletteFill.alpha))
        Render3DEngine.drawBoxOutline(box, withAlpha(paletteLine, paletteLine.alpha), 1.5f)

        if (textVisible) {
            val center = Vec3(cx, bottom + aboveHeight * 0.5, cz)
            renderCenterText(center, box, 1.0f, false)
            if (targetHealth >= 0.0f) renderHealth(matrices, center, box, 1.0f)
        }
    }

    private fun renderCenterText(center: Vec3, box: AABB, alpha: Float, animated: Boolean) {
        val midY = (box.minY + box.maxY) * 0.5

        val calc = formatDamage(predictedDamage)
        val calcColor = withAlpha(brighten(paletteLine, 0.55), (255 * alpha).toInt())
        Render3DEngine.drawTextIn3D(calc, Vec3(center.x, midY + 0.14, center.z), 0.0, 0.0, 0.0, calcColor)

        if (animated && hitDamage > 0.0) {
            val age = System.currentTimeMillis() - hitAt
            var fade = if (age > 900) 1.0 - (age - 900).toDouble() / 600.0 else 1.0
            fade = clamp01(fade)
            if (fade > 0.02) {
                val hit = formatDamage(hitDamage)
                val hitColor = withAlpha(Color(255, 190, 90), (230 * alpha * fade).toInt())
                Render3DEngine.drawTextIn3D(hit, Vec3(center.x, midY - 0.12, center.z), 0.0, 0.0, 0.0, hitColor)
            }
        }
    }

    private fun renderHealth(matrices: PoseStack, center: Vec3, box: AABB, alpha: Float) {
        val topY = box.maxY + 0.42
        val maxHp = max(targetHealth.toDouble(), 20.0)

        val text = String.format("%.1f", shownHealth)
        val red = withAlpha(Color(255, 70, 70), (255 * alpha).toInt())
        Render3DEngine.drawTextIn3D(text, Vec3(center.x, topY + 0.16, center.z), 0.0, 0.0, 0.0, red)

        val barWidth = 0.9
        val barHeight = 0.045
        val gap = 0.04

        val trailRatio = clamp01(trailHealth / maxHp)
        val shownRatio = clamp01(shownHealth / maxHp)

        drawBar(
            matrices, center.x - barWidth / 2, topY, center.z,
            barWidth, barHeight, Color(30, 30, 34), (180 * alpha).toInt()
        )
        drawBar(
            matrices, center.x - barWidth / 2, topY + gap, center.z,
            barWidth * trailRatio, barHeight, Color(180, 40, 40), (170 * alpha).toInt()
        )
        drawBar(
            matrices, center.x - barWidth / 2, topY + gap, center.z,
            barWidth * shownRatio, barHeight, Color(80, 230, 180), (230 * alpha).toInt()
        )

        val now = System.currentTimeMillis()
        var index = 0
        for (popup in popups) {
            val age = (now - popup.start).toDouble() / POPUP_MS
            if (age > 1.0) continue

            val eased = Easing.OUT_CUBIC.inc(age.toFloat()).toDouble()
            val y = topY + 0.55 + eased * 0.65
            val x = center.x + popup.drift + eased * popup.drift
            val a = ((1.0 - eased) * 255 * alpha).toInt()
            if (a <= 3) continue

            Render3DEngine.drawTextIn3D(
                "-" + formatDamage(popup.amount.toDouble()),
                Vec3(x, y, center.z),
                0.0, 0.0, 0.0,
                withAlpha(Color(255, 60, 60), a)
            )
            index++
            if (index > 6) break
        }
    }

    private fun drawBar(
        matrices: PoseStack,
        x: Double, y: Double, z: Double,
        width: Double, height: Double,
        color: Color, alpha: Int
    ) {
        if (width <= 0.0 || alpha <= 3) return
        val bar = AABB(x, y, z - 0.012, x + width, y + height, z + 0.012)
        Render3DEngine.drawFilledBox(matrices, bar, withAlpha(color, alpha))
    }

    fun reset() {
        current = null
        previous = null
        appearAt = 0
        vanishAt = 0
        hitAt = 0
        predictedDamage = 0.0
        hitDamage = 0.0
        targetHealth = -1.0f
        shownHealth = -1.0f
        trailHealth = -1.0f
        rings.clear()
        popups.clear()
    }

    companion object {
        private const val RING_MS = 900L
        private const val POPUP_MS = 1100L

        private fun formatDamage(value: Double): String =
            if (value >= 100.0) value.roundToInt().toString() else String.format("%.1f", value)

        private fun withAlpha(color: Color, alpha: Int): Color =
            Color(color.red, color.green, color.blue, clamp(alpha, 0, 255))

        private fun brighten(base: Color, amount: Double): Color = blend(base, Color.WHITE, amount)

        private fun blend(a: Color, b: Color, t: Double): Color {
            val k = clamp01(t)
            return Color(
                (a.red + (b.red - a.red) * k).toInt(),
                (a.green + (b.green - a.green) * k).toInt(),
                (a.blue + (b.blue - a.blue) * k).toInt()
            )
        }

        private fun clamp01(v: Double): Double = min(1.0, max(0.0, v))
        private fun clamp(v: Int, minVal: Int, maxVal: Int): Int = min(maxVal, max(minVal, v))
    }
}
