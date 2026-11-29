package dev.dyzjct.kura.system.render.m3

import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import org.joml.Matrix3x2fStack
import dev.dyzjct.kura.util.math.vector.Vec2f
import java.awt.Color
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * Material 3 Expressive 2D Geometry & Component Renderer.
 *
 * Submits geometry to the GUI extraction pass.
 */
object M3Shapes {
    @JvmField
    var globalAlpha: Float = 1f

    inline fun <T> withGlobalAlpha(factor: Float, block: () -> T): T {
        val prev = globalAlpha
        globalAlpha = (prev * factor.coerceIn(0f, 1f)).coerceIn(0f, 1f)
        return try {
            block()
        } finally {
            globalAlpha = prev
        }
    }

    enum class ExpressiveBadgeShape {
        SCALLOP,
        SQUIRCLE,
        SOFT_DIAMOND,
        SOFT_BURST,
        CIRCLE
    }

    private fun applyGlobal(color: Color): Int {
        val g = globalAlpha
        if (g >= 0.999f) return color.rgb
        val a = (color.alpha * g.coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
        return (a shl 24) or (color.rgb and 0x00FFFFFF)
    }

    private fun isVisible(color: Color): Boolean {
        return color.alpha * globalAlpha > 1.5f
    }

    fun withAlpha(color: Color, alpha: Int): Color =
        Color(color.red, color.green, color.blue, alpha.coerceIn(0, 255))

    fun scaleAlpha(color: Color, factor: Float): Color =
        Color(color.red, color.green, color.blue, (color.alpha * factor.coerceIn(0f, 1f)).toInt().coerceIn(0, 255))

    fun lerpColor(a: Color, b: Color, t: Float): Color {
        val f = t.coerceIn(0f, 1f)
        return Color(
            (a.red + (b.red - a.red) * f).toInt().coerceIn(0, 255),
            (a.green + (b.green - a.green) * f).toInt().coerceIn(0, 255),
            (a.blue + (b.blue - a.blue) * f).toInt().coerceIn(0, 255),
            (a.alpha + (b.alpha - a.alpha) * f).toInt().coerceIn(0, 255)
        )
    }

    fun drawRoundedRect(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        radius: Float,
        color: Color,
        samples: Int = 14
    ) {
        drawRoundedRect(matrices, x, y, width, height, radius, radius, radius, radius, color, samples)
    }

    fun drawRoundedRect(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        tl: Float,
        tr: Float,
        br: Float,
        bl: Float,
        color: Color,
        samples: Int = 14
    ) {
        if (width <= 0.05f || height <= 0.05f || !isVisible(color)) return
        val maxR = min(width, height) * 0.5f
        val rTL = tl.coerceIn(0f, maxR)
        val rTR = tr.coerceIn(0f, maxR)
        val rBR = br.coerceIn(0f, maxR)
        val rBL = bl.coerceIn(0f, maxR)

        if (rTL <= 0.25f && rTR <= 0.25f && rBR <= 0.25f && rBL <= 0.25f) {
            Render2DEngine.drawRect(matrices, x, y, width, height, applyGlobal(color))
            return
        }

        // Fast-path: Analytical SDF shader with subpixel fwidth anti-aliasing
        if (M3RoundShader.draw(matrices, x, y, width, height, rTL, rTR, rBR, rBL, color, null, 0f, 0f, globalAlpha)) {
            return
        }

        val pts = buildRoundedPerimeterCCW(x, y, width, height, rTL, rTR, rBR, rBL, samples.coerceIn(6, 24))
        val cx = x + width * 0.5f
        val cy = y + height * 0.5f
        val argb = applyGlobal(color)
        Render2DEngine.renderTriangles(matrices, buildList {
            add(Vec2f(cx, cy) to argb)
            for (i in pts.indices step 2) {
                add(Vec2f(pts[i], pts[i + 1]) to argb)
            }
            add(Vec2f(pts[0], pts[1]) to argb)
        })
    }

    fun drawPill(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        color: Color,
        samples: Int = 14
    ) {
        drawRoundedRect(matrices, x, y, width, height, min(width, height) * 0.5f, color, samples)
    }

    fun drawRoundedOutline(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        radius: Float,
        thickness: Float,
        color: Color,
        samples: Int = 14
    ) {
        drawRoundedOutline(matrices, x, y, width, height, radius, radius, radius, radius, thickness, color, samples)
    }

    fun drawRoundedOutline(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        tl: Float,
        tr: Float,
        br: Float,
        bl: Float,
        thickness: Float,
        color: Color,
        samples: Int = 14
    ) {
        if (width <= 0.1f || height <= 0.1f || thickness <= 0.05f || !isVisible(color)) return
        val maxR = min(width, height) * 0.5f
        val rTL = tl.coerceIn(0f, maxR)
        val rTR = tr.coerceIn(0f, maxR)
        val rBR = br.coerceIn(0f, maxR)
        val rBL = bl.coerceIn(0f, maxR)
        val t = thickness.coerceAtMost(min(width, height) * 0.5f)

        // Fast-path: Analytical SDF border ring (zero pixel dropouts at 0.75-1.5px stroke width)
        if (M3RoundShader.draw(matrices, x, y, width, height, rTL, rTR, rBR, rBL, null, color, t, 0f, globalAlpha)) {
            return
        }

        val steps = samples.coerceIn(6, 24)

        val outer = buildRoundedPerimeterCCW(x, y, width, height, rTL, rTR, rBR, rBL, steps)
        val inner = buildRoundedPerimeterCCW(
            x + t,
            y + t,
            (width - t * 2f).coerceAtLeast(0.01f),
            (height - t * 2f).coerceAtLeast(0.01f),
            (rTL - t).coerceAtLeast(0f),
            (rTR - t).coerceAtLeast(0f),
            (rBR - t).coerceAtLeast(0f),
            (rBL - t).coerceAtLeast(0f),
            steps
        )
        if (outer.size != inner.size || outer.size < 6) return

        val argb = applyGlobal(color)
        Render2DEngine.renderTriangles(matrices, buildList {
            for (i in outer.indices step 2) {
                add(Vec2f(inner[i], inner[i + 1]) to argb)
                add(Vec2f(outer[i], outer[i + 1]) to argb)
            }
            add(Vec2f(inner[0], inner[1]) to argb)
            add(Vec2f(outer[0], outer[1]) to argb)
        }, strip = true)
    }

    fun drawCircle(
        matrices: Matrix3x2fStack,
        cx: Float,
        cy: Float,
        radius: Float,
        color: Color,
        segments: Int = 24
    ) {
        if (radius <= 0.1f || !isVisible(color)) return
        if (M3RoundShader.draw(
                matrices,
                cx - radius,
                cy - radius,
                radius * 2f,
                radius * 2f,
                radius,
                radius,
                radius,
                radius,
                color,
                null,
                0f,
                0f,
                globalAlpha
            )
        ) {
            return
        }
        val segs = segments.coerceIn(10, 48)
        val argb = applyGlobal(color)
        Render2DEngine.renderTriangles(matrices, buildList {
            add(Vec2f(cx, cy) to argb)
            for (i in 0..segs) {
                // Screen-space CCW: (cos(a), -sin(a)) -> Right -> Top -> Left -> Bottom
                val angle = (i.toDouble() / segs * PI * 2.0)
                add(Vec2f(cx + cos(angle).toFloat() * radius, cy - sin(angle).toFloat() * radius) to argb)
            }
        })
    }

    fun drawExpressiveBadge(
        matrices: Matrix3x2fStack,
        cx: Float,
        cy: Float,
        radius: Float,
        shape: ExpressiveBadgeShape,
        color: Color,
        rotationRad: Float = 0f
    ) {
        if (radius <= 0.2f || !isVisible(color)) return
        if (shape == ExpressiveBadgeShape.CIRCLE) {
            drawCircle(matrices, cx, cy, radius, color)
            return
        }

        val segments = when (shape) {
            ExpressiveBadgeShape.SCALLOP -> 56
            ExpressiveBadgeShape.SOFT_BURST -> 64
            else -> 40
        }
        val argb = applyGlobal(color)
        val clearArgb = argb and 0x00FFFFFF
        val edgeX = FloatArray(segments + 1)
        val edgeY = FloatArray(segments + 1)

        for (i in 0..segments) {
            val theta = -(i.toFloat() / segments) * (PI * 2.0).toFloat()
            val px: Float
            val py: Float
            when (shape) {
                ExpressiveBadgeShape.SCALLOP -> {
                    val localR = radius * (0.90f + 0.10f * cos(8f * theta))
                    px = cos(theta + rotationRad) * localR
                    py = sin(theta + rotationRad) * localR
                }
                ExpressiveBadgeShape.SOFT_BURST -> {
                    val localR = radius * (0.88f + 0.12f * cos(10f * theta))
                    px = cos(theta + rotationRad) * localR
                    py = sin(theta + rotationRad) * localR
                }
                ExpressiveBadgeShape.SQUIRCLE -> {
                    val c = cos(theta)
                    val s = sin(theta)
                    val exp = 2f / 3.6f
                    val sx = sign(c) * abs(c).pow(exp) * radius
                    val sy = sign(s) * abs(s).pow(exp) * radius
                    val cr = cos(rotationRad)
                    val sr = sin(rotationRad)
                    px = sx * cr - sy * sr
                    py = sx * sr + sy * cr
                }
                ExpressiveBadgeShape.SOFT_DIAMOND -> {
                    val c = cos(theta)
                    val s = sin(theta)
                    val exp = 2f / 2.6f
                    val sx = sign(c) * abs(c).pow(exp) * radius
                    val sy = sign(s) * abs(s).pow(exp) * radius
                    val rot = rotationRad + (PI / 4.0).toFloat()
                    val cr = cos(rot)
                    val sr = sin(rot)
                    px = sx * cr - sy * sr
                    py = sx * sr + sy * cr
                }
                ExpressiveBadgeShape.CIRCLE -> {
                    px = cos(theta) * radius
                    py = sin(theta) * radius
                }
            }
            edgeX[i] = px
            edgeY[i] = py
        }

        Render2DEngine.renderTriangles(matrices, buildList {
            add(Vec2f(cx, cy) to argb)
            for (i in 0..segments) {
                add(Vec2f(cx + edgeX[i], cy + edgeY[i]) to argb)
            }
        })
        Render2DEngine.renderTriangles(matrices, buildList {
            val fringe = 0.75f
            for (i in 0..segments) {
                val px = edgeX[i]
                val py = edgeY[i]
                val len = kotlin.math.hypot(px.toDouble(), py.toDouble()).toFloat().coerceAtLeast(0.001f)
                val ox = px + (px / len) * fringe
                val oy = py + (py / len) * fringe
                add(Vec2f(cx + px, cy + py) to argb)
                add(Vec2f(cx + ox, cy + oy) to clearArgb)
            }
        }, strip = true)
    }

    fun drawElevationShadow(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        radius: Float,
        elevation: Float = 2f,
        alphaScale: Float = 1f
    ) {
        if (elevation <= 0f || alphaScale <= 0.02f || width <= 0.5f || height <= 0.5f) return
        val maxR = min(width, height) * 0.5f
        val r = radius.coerceIn(0f, maxR)
        val softness = (elevation * 2.4f).coerceIn(2f, 14f)
        val shadowAlpha = (82f * alphaScale).toInt().coerceIn(0, 110)
        if (shadowAlpha > 2 && M3RoundShader.draw(
                matrices = matrices,
                x = x,
                y = y + elevation * 0.55f,
                width = width,
                height = height,
                rTL = r,
                rTR = r,
                rBR = r,
                rBL = r,
                fillColor = Color(0, 0, 0, shadowAlpha),
                borderColor = null,
                borderWidth = 0f,
                softness = softness,
                globalAlpha = globalAlpha
            )
        ) {
            return
        }

        val layers = 3
        for (i in layers downTo 1) {
            val spread = i * elevation * 0.65f
            val yOffset = i * elevation * 0.45f
            val alpha = ((26f / i) * alphaScale).toInt().coerceIn(0, 72)
            if (alpha <= 1) continue
            drawRoundedRect(
                matrices,
                x - spread * 0.5f,
                y + yOffset - spread * 0.25f,
                width + spread,
                height + spread * 0.75f,
                radius + spread * 0.45f,
                Color(0, 0, 0, alpha),
                samples = 10
            )
        }
    }

    fun drawM3Card(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        radius: Float,
        fillColor: Color,
        outlineColor: Color? = null,
        outlineWidth: Float = 0.85f,
        elevation: Float = 2f,
        shadowAlpha: Float = 1f,
        tl: Float = radius,
        tr: Float = radius,
        br: Float = radius,
        bl: Float = radius
    ) {
        if (width <= 0.1f || height <= 0.1f) return
        val maxR = min(width, height) * 0.5f
        val rTL = tl.coerceIn(0f, maxR)
        val rTR = tr.coerceIn(0f, maxR)
        val rBR = br.coerceIn(0f, maxR)
        val rBL = bl.coerceIn(0f, maxR)

        if (elevation > 0f && fillColor.alpha > 20) {
            drawElevationShadow(
                matrices,
                x,
                y,
                width,
                height,
                max(max(rTL, rTR), max(rBR, rBL)),
                elevation,
                shadowAlpha * (fillColor.alpha / 255f)
            )
        }

        // Single-pass analytical SDF fill + border (zero seam between fill & stroke!)
        val effectiveBorder = if (outlineColor != null && outlineColor.alpha > 1 && outlineWidth > 0f) outlineColor else null
        if (M3RoundShader.draw(
                matrices,
                x,
                y,
                width,
                height,
                rTL,
                rTR,
                rBR,
                rBL,
                fillColor,
                effectiveBorder,
                if (effectiveBorder != null) outlineWidth else 0f,
                0f,
                globalAlpha
            )
        ) {
            return
        }

        drawRoundedRect(matrices, x, y, width, height, rTL, rTR, rBR, rBL, fillColor)
        if (effectiveBorder != null) {
            drawRoundedOutline(matrices, x, y, width, height, rTL, rTR, rBR, rBL, outlineWidth, effectiveBorder)
        }
    }

    fun drawProgressBar(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        progress: Float,
        activeColor: Color,
        trackColor: Color,
        showStopDot: Boolean = true,
        fromRight: Boolean = false
    ) {
        if (width <= 1f || height <= 0.5f) return
        val p = if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
        val strokeH = height.coerceAtLeast(2.5f)
        val centerY = y + strokeH * 0.5f
        val activeW = width * p
        val remainingW = width - activeW
        val gap = minOf(3.5f, activeW, remainingW * 0.5f)
        val endX = x + width
        val fillX = if (fromRight) endX - activeW else x

        val trackW = remainingW - gap
        val trackX = if (fromRight) x else x + activeW + gap
        drawPill(matrices, trackX, y, trackW, strokeH, trackColor)

        if (showStopDot && p < 0.96f && trackW > strokeH) {
            val dotR = (strokeH * 0.36f).coerceIn(1.1f, 2.2f)
            val dotX = if (fromRight) x + strokeH * 0.5f else endX - strokeH * 0.5f
            drawCircle(matrices, dotX, centerY, dotR, activeColor, 12)
        }

        drawPill(matrices, fillX, y, activeW, strokeH, activeColor)
    }

    fun drawChevron(
        matrices: Matrix3x2fStack,
        cx: Float,
        cy: Float,
        size: Float,
        openProgress: Float,
        color: Color,
        thickness: Float = 1.25f
    ) {
        val rot = openProgress * (PI * 0.5).toFloat()
        val cr = cos(rot)
        val sr = sin(rot)
        val s = size * 0.5f
        val p1x = -s * 0.5f; val p1y = -s
        val p2x = s * 0.55f; val p2y = 0f
        val p3x = -s * 0.5f; val p3y = s

        fun rx(px: Float, py: Float) = cx + px * cr - py * sr
        fun ry(px: Float, py: Float) = cy + px * sr + py * cr

        drawThickSegment(matrices, rx(p1x, p1y), ry(p1x, p1y), rx(p2x, p2y), ry(p2x, p2y), thickness, color)
        drawThickSegment(matrices, rx(p2x, p2y), ry(p2x, p2y), rx(p3x, p3y), ry(p3x, p3y), thickness, color)
    }

    fun drawCheckmark(
        matrices: Matrix3x2fStack,
        cx: Float,
        cy: Float,
        size: Float,
        color: Color,
        thickness: Float = 1.3f
    ) {
        val s = size * 0.5f
        val x1 = cx - s * 0.72f; val y1 = cy + s * 0.05f
        val x2 = cx - s * 0.16f; val y2 = cy + s * 0.62f
        val x3 = cx + s * 0.78f; val y3 = cy - s * 0.55f
        drawThickSegment(matrices, x1, y1, x2, y2, thickness, color)
        drawThickSegment(matrices, x2, y2, x3, y3, thickness, color)
    }

    fun drawCross(
        matrices: Matrix3x2fStack,
        cx: Float,
        cy: Float,
        size: Float,
        color: Color,
        thickness: Float = 1.3f
    ) {
        val s = size * 0.38f
        drawThickSegment(matrices, cx - s, cy - s, cx + s, cy + s, thickness, color)
        drawThickSegment(matrices, cx + s, cy - s, cx - s, cy + s, thickness, color)
    }

    fun drawSearchIcon(
        matrices: Matrix3x2fStack,
        cx: Float,
        cy: Float,
        radius: Float,
        color: Color,
        thickness: Float = 1.2f
    ) {
        val r = radius * 0.65f
        val lensX = cx - radius * 0.18f
        val lensY = cy - radius * 0.18f
        drawRoundedOutline(matrices, lensX - r, lensY - r, r * 2f, r * 2f, r, thickness, color, 12)
        val offset = r * 0.68f
        drawThickSegment(
            matrices,
            lensX + offset,
            lensY + offset,
            cx + radius * 0.82f,
            cy + radius * 0.82f,
            thickness * 1.1f,
            color
        )
    }

    fun drawThickSegment(
        matrices: Matrix3x2fStack,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        thickness: Float,
        color: Color
    ) {
        if (!isVisible(color) || thickness <= 0.05f) return
        val dx = x2 - x1
        val dy = y2 - y1
        val len = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len <= 0.001f) return

        // Analytical SDF round-capped capsule via M3RoundShader (crisp subpixel AA on all diagonal icons)
        if (M3RoundShader.isAvailable()) {
            val midX = (x1 + x2) * 0.5f
            val midY = (y1 + y2) * 0.5f
            val angle = atan2(dy.toDouble(), dx.toDouble()).toFloat()
            val capW = len + thickness
            val rad = thickness * 0.5f
            matrices.pushMatrix()
            try {
                matrices.translate(midX, midY)
                matrices.rotate(angle)
                if (M3RoundShader.draw(
                        matrices,
                        -capW * 0.5f,
                        -rad,
                        capW,
                        thickness,
                        rad,
                        rad,
                        rad,
                        rad,
                        color,
                        null,
                        0f,
                        0f,
                        globalAlpha
                    )
                ) {
                    return
                }
            } finally {
                matrices.popMatrix()
            }
        }

        val argb = applyGlobal(color)
        Render2DEngine.renderLine(matrices, x1, y1, x2, y2, thickness, argb, argb)
    }

    fun drawDashedLine(
        matrices: Matrix3x2fStack,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        dashLen: Float = 4f,
        gapLen: Float = 3f,
        thickness: Float = 1f,
        color: Color
    ) {
        val dx = x2 - x1
        val dy = y2 - y1
        val total = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (total <= 0.5f) return
        val ux = dx / total
        val uy = dy / total
        var dist = 0f
        while (dist < total) {
            val end = min(dist + dashLen, total)
            drawThickSegment(
                matrices,
                x1 + ux * dist,
                y1 + uy * dist,
                x1 + ux * end,
                y1 + uy * end,
                thickness,
                color
            )
            dist += dashLen + gapLen
        }
    }

    /**
     * Emits rounded-rect perimeter in screen-space COUNTER-CLOCKWISE order
     * (Bottom-Right -> Top-Right -> Top-Left -> Bottom-Left), matching OpenGL front-face CCW in NDC.
     */
    private fun buildRoundedPerimeterCCW(
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        rTL: Float,
        rTR: Float,
        rBR: Float,
        rBL: Float,
        steps: Int
    ): FloatArray {
        val out = FloatArray(4 * (steps + 1) * 2)
        var idx = 0

        // Corner 0: Bottom-Right (0 -> 90 deg using (sin, cos): bottom -> right)
        val brCx = x + width - rBR
        val brCy = y + height - rBR
        for (i in 0..steps) {
            val a = (PI * 0.5) * i / steps
            out[idx++] = brCx + sin(a).toFloat() * rBR
            out[idx++] = brCy + cos(a).toFloat() * rBR
        }

        // Corner 1: Top-Right (90 -> 180 deg using (sin, cos): right -> top)
        val trCx = x + width - rTR
        val trCy = y + rTR
        for (i in 0..steps) {
            val a = PI * 0.5 + (PI * 0.5) * i / steps
            out[idx++] = trCx + sin(a).toFloat() * rTR
            out[idx++] = trCy + cos(a).toFloat() * rTR
        }

        // Corner 2: Top-Left (180 -> 270 deg using (sin, cos): top -> left)
        val tlCx = x + rTL
        val tlCy = y + rTL
        for (i in 0..steps) {
            val a = PI + (PI * 0.5) * i / steps
            out[idx++] = tlCx + sin(a).toFloat() * rTL
            out[idx++] = tlCy + cos(a).toFloat() * rTL
        }

        // Corner 3: Bottom-Left (270 -> 360 deg using (sin, cos): left -> bottom)
        val blCx = x + rBL
        val blCy = y + height - rBL
        for (i in 0..steps) {
            val a = PI * 1.5 + (PI * 0.5) * i / steps
            out[idx++] = blCx + sin(a).toFloat() * rBL
            out[idx++] = blCy + cos(a).toFloat() * rBL
        }

        return out
    }
}
