package dev.dyzjct.kura.system.render.newfont

import org.joml.Matrix3x2fStack

interface FontAdapter {
    fun drawString(matrices: Matrix3x2fStack, text: String, x: Float, y: Float, color: Int)
    fun drawString(matrices: Matrix3x2fStack, text: String, x: Double, y: Double, color: Int)
    fun drawString(matrices: Matrix3x2fStack, text: String, x: Float, y: Float, r: Float, g: Float, b: Float, a: Float)
    fun drawGradientString(matrices: Matrix3x2fStack, s: String, x: Float, y: Float, offset: Int)
    fun drawCenteredString(matrices: Matrix3x2fStack, text: String, x: Double, y: Double, color: Int)
    fun drawCenteredString(
        matrices: Matrix3x2fStack,
        text: String,
        x: Double,
        y: Double,
        r: Float,
        g: Float,
        b: Float,
        a: Float
    )

    fun getStringWidth(text: String): Float
    val fontHeight: Float
    val visualHeight: Float
        get() = fontHeight
    fun getFontHeight(text: String): Float
    val marginHeight: Float
    fun drawString(matrices: Matrix3x2fStack, s: String, x: Float, y: Float, color: Int, dropShadow: Boolean)
    fun drawString(matrices: Matrix3x2fStack, s: String, x: Double, y: Double, color: Int, dropShadow: Boolean)
    fun drawString(
        matrices: Matrix3x2fStack,
        s: String,
        x: Float,
        y: Float,
        r: Float,
        g: Float,
        b: Float,
        a: Float,
        dropShadow: Boolean
    )

    fun trimStringToWidth(text: String, width: Double): String
    fun trimStringToWidth(text: String, width: Double, reverse: Boolean): String
}
