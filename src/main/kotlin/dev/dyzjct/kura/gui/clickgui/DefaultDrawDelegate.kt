package dev.dyzjct.kura.gui.clickgui

import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.module.modules.client.ClickGui
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import org.joml.Matrix3x2fStack
import java.awt.Color

object DefaultDrawDelegate : DrawDelegate {
    override val textHeight: Float
        get() = FontRenderers.ui.fontHeight

    override fun drawRoundRect(
        matrixStack: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        radius: Float,
        color: Color
    ) {
        M3Shapes.drawRoundedRect(matrixStack, x, y, width, height, radius, color)
    }

    override fun drawOutlineRect(
        matrixStack: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        lineWidth: Float,
        color: Color
    ) {
        M3Shapes.drawRoundedOutline(matrixStack, x, y, width, height, 0f, lineWidth, color)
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
        M3Shapes.drawRoundedOutline(matrixStack, x, y, width, height, radius, lineWidth, color, sample.toInt().coerceIn(8, 20))
    }

    override fun drawReact(matrixStack: Matrix3x2fStack, x: Float, y: Float, width: Float, height: Float, color: Color) {
        val effective = if (M3Shapes.globalAlpha < 0.999f) M3Shapes.scaleAlpha(color, M3Shapes.globalAlpha) else color
        if (effective.alpha <= 1) return
        Render2DEngine.drawRect(matrixStack, x, y, width, height, effective)
    }

    override fun drawText(matrixStack: Matrix3x2fStack, text: String, x: Float, y: Float, color: Color) {
        val alphaFactor = (color.alpha / 255f) * M3Shapes.globalAlpha.coerceIn(0f, 1f)
        if (alphaFactor <= 0.01f) return
        val yOffset = 3f
        FontRenderers.ui.drawString(
            matrixStack, text, x, y + yOffset, color.red / 255f, color.green / 255f, color.blue / 255f, alphaFactor
        )
    }

    override fun getStringWidth(text: String): Float {
        return FontRenderers.ui.getStringWidth(text)
    }
}
