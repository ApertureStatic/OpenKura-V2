package dev.dyzjct.kura.gui.clickgui

import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.module.modules.client.ClickGui
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import dev.dyzjct.kura.util.animation.Easing
import org.joml.Matrix3x2fStack
import java.awt.Color

class AlphaAnimationDrawDelegate : DrawDelegate {
    private var startTime = System.currentTimeMillis()
    private val alphaPercent
        get() = Easing.IN_QUAD.inc(Easing.toDelta(startTime, UiSetting.animationLength))

    var isReverse = false

    val isAnimationFinished
        get() = startTime + UiSetting.animationLength < System.currentTimeMillis()

    override val textHeight: Float
        get() = FontRenderers.ui.fontHeight

    fun resetAnimation() {
        startTime = System.currentTimeMillis()
    }

    val currentAlphaFactor: Float
        get() = (if (isReverse) (1f - alphaPercent) else alphaPercent).coerceIn(0f, 1f)

    private fun calculateColorAlpha(color: Color): Color {
        val factor = currentAlphaFactor
        val alpha = (color.alpha * factor).toInt().coerceIn(0, 255)
        return Color(color.red, color.green, color.blue, alpha)
    }

    override fun drawRoundRect(
        matrixStack: Matrix3x2fStack, x: Float, y: Float, width: Float, height: Float, radius: Float, color: Color
    ) {
        M3Shapes.drawRoundedRect(matrixStack, x, y, width, height, radius, calculateColorAlpha(color))
    }

    override fun drawOutlineRect(
        matrixStack: Matrix3x2fStack, x: Float, y: Float, width: Float, height: Float, lineWidth: Float, color: Color
    ) {
        M3Shapes.drawRoundedOutline(matrixStack, x, y, width, height, 0f, lineWidth, calculateColorAlpha(color))
    }

    override fun drawOutlineRoundRect(
        matrixStack: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        radius: Float,
        sample: Float,
        lineWidth: Float,
        color: Color
    ) {
        M3Shapes.drawRoundedOutline(
            matrixStack, x, y, width, height, radius, lineWidth, calculateColorAlpha(color), sample.toInt().coerceIn(8, 20)
        )
    }

    override fun drawReact(matrixStack: Matrix3x2fStack, x: Float, y: Float, width: Float, height: Float, color: Color) {
        Render2DEngine.drawRect(matrixStack, x, y, width, height, calculateColorAlpha(color))
    }

    override fun drawText(matrixStack: Matrix3x2fStack, text: String, x: Float, y: Float, color: Color) {
        val calculatedColor = calculateColorAlpha(color)
        val yOffset = 3f
        FontRenderers.ui.drawString(
            matrixStack,
            text,
            x,
            y + yOffset,
            calculatedColor.red / 255f,
            calculatedColor.green / 255f,
            calculatedColor.blue / 255f,
            calculatedColor.alpha / 255f
        )
    }

    override fun getStringWidth(text: String): Float {
        return FontRenderers.ui.getStringWidth(text)
    }
}
