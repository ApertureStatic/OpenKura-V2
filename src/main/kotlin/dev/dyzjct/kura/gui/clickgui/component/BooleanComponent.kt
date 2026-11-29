package dev.dyzjct.kura.gui.clickgui.component

import dev.dyzjct.kura.gui.clickgui.render.Alignment
import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.setting.BooleanSetting
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import kotlin.math.abs

class BooleanComponent(
    val booleanSetting: BooleanSetting,
    private val parentComponent: Component,
    override var x: Float,
    override var y: Float,
    override var width: Float,
    override var height: Float,
    override var drawDelegate: DrawDelegate
) : Component, Visible {
    private val toggleSpring = SpringValue(if (booleanSetting.value) 1f else 0f, { SpringSpec.spatialBounce() }, epsilon = 0.001f)
    private val hoverSpring = SpringValue(0f, { SpringSpec.effectsFast() })

    override fun isVisible(): Boolean {
        return booleanSetting.isVisible()
    }

    override fun DrawScope.render(mouseX: Float, mouseY: Float) {
        val scheme = UiSetting.getM3Scheme()
        val hovering = isHovering(mouseX, mouseY)
        val t = toggleSpring.animateTo(if (booleanSetting.value) 1f else 0f)
        val clampedT = t.coerceIn(0f, 1f)
        val hover = hoverSpring.animateTo(if (hovering) 1f else 0f).coerceIn(0f, 1f)

        if (hover > 0.02f) {
            drawThemedRect(
                x - 1f,
                y + 0.5f,
                width + 2f,
                height - 1f,
                M3Shapes.withAlpha(scheme.onSurface, (14 * hover).toInt()),
                maxRadius = 4f
            )
        }

        // Minimalist fluid capsule switch with velocity squash-and-stretch thumb
        val trackW = 17.5f
        val trackH = 9.2f
        val trackX = x + width - trackW - 0.5f
        val trackY = y + (height - trackH) * 0.5f

        val offTrack = M3Shapes.withAlpha(scheme.surfaceContainerHighest, 210)
        val trackFill = M3Shapes.lerpColor(offTrack, scheme.primary, clampedT)
        drawPill(trackX, trackY, trackW, trackH, trackFill)

        val stretch = (abs(toggleSpring.velocity) * 0.36f).coerceIn(0f, 3.4f)
        val thumbD = (5.4f + 1.1f * clampedT + 0.35f * hover).coerceIn(4.8f, 7.2f)
        val thumbW = (thumbD + stretch).coerceAtMost(trackW - 2.4f)
        val travelMin = trackX + 1.4f
        val travelMax = trackX + trackW - 1.4f - thumbW
        val thumbX = travelMin + (travelMax - travelMin) * t.coerceIn(-0.06f, 1.06f)
        val thumbY = trackY + (trackH - thumbD) * 0.5f
        val thumbColor = M3Shapes.lerpColor(scheme.onSurfaceVariant, scheme.onPrimary, clampedT)

        drawPill(thumbX, thumbY, thumbW, thumbD, thumbColor)

        val labelColor = M3Shapes.lerpColor(scheme.onSurfaceVariant, scheme.onSurface, 0.45f + 0.55f * clampedT)
        val maxLabelW = (width - trackW - 4f).coerceAtLeast(16f)
        drawText(
            clipText(booleanSetting.name, maxLabelW),
            x + 0.5f + hover * 1.0f,
            y,
            labelColor,
            horizontalAlignment = Alignment.START,
            verticalAlignment = Alignment.CENTER,
            containerWidth = maxLabelW,
            containerHeight = height
        )
    }

    override fun mouseClicked(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (isHovering(mouseX, mouseY) && button == 0) {
            booleanSetting.value = !booleanSetting.value
            toggleSpring.impulse(if (booleanSetting.value) 2.2f else -2.2f)
            parentComponent.rearrange()
            return true
        }
        return false
    }
}
