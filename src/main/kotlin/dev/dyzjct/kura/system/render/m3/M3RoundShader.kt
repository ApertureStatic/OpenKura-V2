package dev.dyzjct.kura.system.render.m3

import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import org.joml.Matrix3x2fStack
import java.awt.Color

object M3RoundShader {
    fun isAvailable(): Boolean = Render2DEngine.isExtracting

    fun draw(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        rTL: Float,
        rTR: Float,
        rBR: Float,
        rBL: Float,
        fillColor: Color?,
        borderColor: Color?,
        borderWidth: Float,
        softness: Float = 0f,
        globalAlpha: Float = 1f
    ): Boolean {
        if (!isAvailable()) return false
        if (width <= 0.05f || height <= 0.05f) return true
        val opacity = globalAlpha.coerceIn(0f, 1f)
        if (maxOf(fillColor?.alpha ?: 0, borderColor?.alpha ?: 0) * opacity <= 0.002f * 255f) return true

        val halfWidth = width * 0.5f
        val halfHeight = height * 0.5f
        val shadow = softness > 0.01f
        val padding = if (shadow) softness + 2f else 1.5f
        Render2DEngine.drawSdfQuad(
            matrices, x + halfWidth, y + halfHeight, halfWidth + padding, halfHeight + padding,
            rTL, rTR, rBR, rBL, fillColor?.rgb ?: 0, borderColor?.rgb ?: 0,
            if (shadow) softness else -borderWidth.coerceAtLeast(0f), opacity
        )
        return true
    }
}
