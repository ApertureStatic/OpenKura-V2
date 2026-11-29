package dev.dyzjct.kura.gui.clickgui.render

import dev.dyzjct.kura.gui.clickgui.DefaultDrawDelegate
import org.joml.Matrix3x2fStack
import java.awt.Color

interface DrawDelegate {
    fun drawReact(
        matrixStack: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        color: Color
    )

    fun drawRoundRect(
        matrixStack: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        radius: Float,
        color: Color
    )

    fun drawOutlineRect(
        matrixStack: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        lineWidth: Float,
        color: Color
    )

    fun drawOutlineRoundRect(
        matrixStack: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        radius: Float,
        sample: Float,
        lineWidth: Float,
        color: Color
    )

    fun drawText(
        matrixStack: Matrix3x2fStack,
        text: String,
        x: Float,
        y: Float,
        color: Color
    )

    val textHeight: Float

    fun getStringWidth(text: String): Float

    companion object {
        @JvmStatic
        val defaultDrawDelegate = DefaultDrawDelegate
    }
}
