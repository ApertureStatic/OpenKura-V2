package dev.dyzjct.kura.gui.clickgui.render

import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.m3.M3Shapes
import net.minecraft.client.gui.GuiGraphicsExtractor
import org.joml.Matrix3x2fStack
import java.awt.Color

class DrawScope(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val drawDelegate: DrawDelegate,
    val context: GuiGraphicsExtractor,
    val matrixStack: Matrix3x2fStack = context.pose()
) {
    val textHeight = drawDelegate.textHeight

    fun getTextWidth(text: String): Float {
        return drawDelegate.getStringWidth(text)
    }

    fun clipText(text: String, maxWidth: Float): String {
        if (maxWidth <= 2f || getTextWidth(text) <= maxWidth) return text
        val dotsW = getTextWidth("..")
        val sb = StringBuilder()
        for (c in text) {
            if (getTextWidth(sb.toString() + c) + dotsW > maxWidth) break
            sb.append(c)
        }
        return "$sb.."
    }

    fun drawRect(
        x: Float, y: Float, width: Float, height: Float, color: Color, padding: Padding = Padding.Empty
    ) {
        drawDelegate.drawReact(
            matrixStack,
            x + padding.left,
            y + padding.top,
            (width - padding.left - padding.right).coerceAtLeast(0f),
            (height - padding.top - padding.bottom).coerceAtLeast(0f),
            color
        )
    }

    fun drawRoundRect(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        radius: Float,
        color: Color,
        padding: Padding = Padding.Empty
    ) {
        drawDelegate.drawRoundRect(
            matrixStack,
            x + padding.left,
            y + padding.top,
            (width - padding.left - padding.right).coerceAtLeast(0f),
            (height - padding.top - padding.bottom).coerceAtLeast(0f),
            radius,
            color
        )
    }

    fun drawRoundRect(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        color: Color,
        padding: Padding = Padding.Empty
    ) {
        drawRoundRect(x, y, width, height, 4f, color, padding)
    }

    fun drawPill(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        color: Color,
        padding: Padding = Padding.Empty
    ) {
        val w = (width - padding.left - padding.right).coerceAtLeast(0f)
        val h = (height - padding.top - padding.bottom).coerceAtLeast(0f)
        if (w <= 0f || h <= 0f) return
        val r = if (UiSetting.roundedUi) minOf(w, h) * 0.5f else 0f
        if (r > 0.5f) {
            drawDelegate.drawRoundRect(matrixStack, x + padding.left, y + padding.top, w, h, r, color)
        } else {
            drawDelegate.drawReact(matrixStack, x + padding.left, y + padding.top, w, h, color)
        }
    }

    fun drawThemedRect(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        color: Color,
        padding: Padding = Padding.Empty,
        maxRadius: Float = UiSetting.cornerRadius
    ) {
        val w = (width - padding.left - padding.right).coerceAtLeast(0f)
        val h = (height - padding.top - padding.bottom).coerceAtLeast(0f)
        if (w <= 0f || h <= 0f) return
        val r = UiSetting.effectiveRadius(maxRadius).coerceAtMost(minOf(w, h) * 0.5f)
        if (r > 0.5f) {
            drawRoundRect(x, y, width, height, r, color, padding)
        } else {
            drawRect(x, y, width, height, color, padding)
        }
    }

    fun drawThemedCard(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        fillColor: Color,
        outlineColor: Color? = null,
        maxRadius: Float = UiSetting.expressiveRadius(UiSetting.ShapeToken.MEDIUM),
        shadow: Boolean = UiSetting.uiShadow
    ) {
        if (width <= 0f || height <= 0f) return
        val r = if (UiSetting.roundedUi) maxRadius.coerceAtMost(minOf(width, height) * 0.5f) else 0f
        if (shadow && fillColor.alpha > 20) {
            M3Shapes.drawElevationShadow(matrixStack, x, y, width, height, r, 2.2f, fillColor.alpha / 255f)
        }
        if (r > 0.5f) {
            drawDelegate.drawRoundRect(matrixStack, x, y, width, height, r, fillColor)
            if (outlineColor != null && outlineColor.alpha > 1) {
                drawDelegate.drawOutlineRoundRect(matrixStack, x, y, width, height, r, 14f, 0.9f, outlineColor)
            }
        } else {
            drawDelegate.drawReact(matrixStack, x, y, width, height, fillColor)
            if (outlineColor != null && outlineColor.alpha > 1) {
                drawDelegate.drawOutlineRect(matrixStack, x, y, width, height, 0.9f, outlineColor)
            }
        }
    }

    fun drawThemedOutlineRect(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        color: Color,
        lineWidth: Float = 1f,
        padding: Padding = Padding.Empty,
        maxRadius: Float = UiSetting.cornerRadius
    ) {
        val w = (width - padding.left - padding.right).coerceAtLeast(0f)
        val h = (height - padding.top - padding.bottom).coerceAtLeast(0f)
        if (w <= 0f || h <= 0f) return
        val r = UiSetting.effectiveRadius(maxRadius).coerceAtMost(minOf(w, h) * 0.5f)
        if (r > 0.5f) {
            drawDelegate.drawOutlineRoundRect(
                matrixStack,
                x + padding.left,
                y + padding.top,
                w,
                h,
                r,
                14f,
                lineWidth,
                color
            )
        } else {
            drawOutlineRect(x, y, width, height, color, padding)
        }
    }

    fun drawCircle(cx: Float, cy: Float, radius: Float, color: Color) {
        M3Shapes.drawCircle(matrixStack, cx, cy, radius, color)
    }

    fun drawChevron(cx: Float, cy: Float, size: Float, openProgress: Float, color: Color, thickness: Float = 1.15f) {
        M3Shapes.drawChevron(matrixStack, cx, cy, size, openProgress, color, thickness)
    }

    fun drawCheckmark(cx: Float, cy: Float, size: Float, color: Color, thickness: Float = 1.15f) {
        M3Shapes.drawCheckmark(matrixStack, cx, cy, size, color, thickness)
    }

    fun drawText(
        text: String,
        x: Float,
        y: Float,
        color: Color,
        padding: Padding = Padding.Empty,
        verticalAlignment: Alignment = Alignment.START,
        horizontalAlignment: Alignment = Alignment.START,
        containerHeight: Float = height,
        containerWidth: Float = width
    ) {
        val offsetX = when (horizontalAlignment) {
            Alignment.START -> padding.left
            Alignment.CENTER -> ((containerWidth - drawDelegate.getStringWidth(text)) / 2) + padding.left
            Alignment.END -> containerWidth - drawDelegate.getStringWidth(text) - padding.right
        }

        val offsetY = when (verticalAlignment) {
            Alignment.START -> padding.top
            Alignment.CENTER -> ((containerHeight - textHeight) / 2) + padding.top
            Alignment.END -> containerHeight - textHeight - padding.top
        }

        drawDelegate.drawText(matrixStack, text, x + offsetX, y + offsetY, color)
    }

    fun drawText(
        text: String,
        color: Color,
        padding: Padding = Padding.Empty,
        verticalAlignment: Alignment = Alignment.START,
        horizontalAlignment: Alignment = Alignment.START,
        containerHeight: Float = height,
        containerWidth: Float = width
    ) {
        drawText(text, x, y, color, padding, verticalAlignment, horizontalAlignment, containerHeight, containerWidth)
    }

    fun drawOutlineRectBySetting(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        color: Color,
        padding: Padding = Padding.Empty
    ) {
        drawOutlineRect(x, y, width, height, color, padding)
    }

    fun drawOutlineRect(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        color: Color,
        padding: Padding = Padding.Empty
    ) {
        drawDelegate.drawOutlineRect(
            matrixStack,
            x + padding.left,
            y + padding.top,
            (width - padding.left - padding.right).coerceAtLeast(0f),
            (height - padding.top - padding.bottom).coerceAtLeast(0f),
            1f,
            color
        )
    }

    fun drawOutlineRoundRect(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        color: Color,
        lineWidth: Float = 1f,
        padding: Padding = Padding.Empty
    ) {
        drawDelegate.drawOutlineRoundRect(
            matrixStack,
            x + padding.left,
            y + padding.top,
            (width - padding.left - padding.right).coerceAtLeast(0f),
            (height - padding.top - padding.bottom).coerceAtLeast(0f),
            2f,
            14f,
            lineWidth,
            color
        )
    }
}
