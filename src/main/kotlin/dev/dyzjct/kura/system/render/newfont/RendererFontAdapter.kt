package dev.dyzjct.kura.system.render.newfont

import org.joml.Matrix3x2fStack
import java.awt.Font

class RendererFontAdapter(fnt: Font, var size: Float) : FontAdapter {
    private val fontRenderer = FontRenderer(fnt, size.toInt())

    override fun drawString(matrices: Matrix3x2fStack, text: String, x: Float, y: Float, color: Int) {
        val color1 = color
        val a = (color1 shr 24 and 255).toFloat() / 255.0f
        val r = (color1 shr 16 and 255).toFloat() / 255.0f
        val g = (color1 shr 8 and 255).toFloat() / 255.0f
        val b = (color1 and 255).toFloat() / 255.0f
        drawString(matrices, text, x, y, r, g, b, a)
    }

    override fun drawString(matrices: Matrix3x2fStack, text: String, x: Double, y: Double, color: Int) {
        drawString(matrices, text, x.toFloat(), y.toFloat(), color)
    }

    override fun drawString(
        matrices: Matrix3x2fStack,
        text: String,
        x: Float,
        y: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float
    ) {
        val v = (a * 255f).toInt() / 255f
        fontRenderer.drawString(matrices, text, x, y - 3, r, g, b, v)
    }

    override fun drawGradientString(matrices: Matrix3x2fStack, s: String, x: Float, y: Float, offset: Int) {
        fontRenderer.drawGradientString(matrices, s, x, y - 3, offset)
    }

    override fun drawCenteredString(matrices: Matrix3x2fStack, text: String, x: Double, y: Double, color: Int) {
        val color1 = color
        val a = (color1 shr 24 and 255).toFloat() / 255.0f
        val r = (color1 shr 16 and 255).toFloat() / 255.0f
        val g = (color1 shr 8 and 255).toFloat() / 255.0f
        val b = (color1 and 255).toFloat() / 255.0f
        drawCenteredString(matrices, text, x, y, r, g, b, a)
    }

    override fun drawCenteredString(
        matrices: Matrix3x2fStack,
        text: String,
        x: Double,
        y: Double,
        r: Float,
        g: Float,
        b: Float,
        a: Float
    ) {
        fontRenderer.drawCenteredString(matrices, text, x.toFloat(), y.toFloat(), r, g, b, a)
    }

    override fun getStringWidth(text: String): Float {
        return fontRenderer.getStringWidth(text)
    }

    override val fontHeight: Float
        get() = fontRenderer.fontHeight

    override val visualHeight: Float
        get() = fontRenderer.visualHeight

    override fun getFontHeight(text: String): Float {
        return fontHeight
    }

    override val marginHeight: Float
        get() = fontHeight

    override fun drawString(matrices: Matrix3x2fStack, s: String, x: Float, y: Float, color: Int, dropShadow: Boolean) {
        drawString(matrices, s, x, y, color)
    }

    override fun drawString(matrices: Matrix3x2fStack, s: String, x: Double, y: Double, color: Int, dropShadow: Boolean) {
        drawString(matrices, s, x, y, color)
    }

    override fun drawString(
        matrices: Matrix3x2fStack,
        s: String,
        x: Float,
        y: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
        dropShadow: Boolean
    ) {
        drawString(matrices, s, x, y, r, g, b, a)
    }

    override fun trimStringToWidth(`in`: String, width: Double): String {
        val sb = StringBuilder()
        for (c in `in`.toCharArray()) {
            if (getStringWidth(sb.toString() + c) >= width) {
                return sb.toString()
            }
            sb.append(c)
        }
        return sb.toString()
    }

    override fun trimStringToWidth(`in`: String, width: Double, reverse: Boolean): String {
        return trimStringToWidth(`in`, width)
    }
}
