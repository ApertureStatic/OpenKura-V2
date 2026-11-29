package dev.dyzjct.kura.gui.clickgui

import dev.dyzjct.kura.module.AbstractModule
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3Shapes
import org.joml.Matrix3x2fStack
import dev.dyzjct.kura.util.math.vector.Vec2f
import java.awt.Color
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * High-performance batched 2D particle & ambient backdrop renderer for ClickGUI.
 *
 * Submits batched geometry through the GUI extraction pass.
 */
object ClickGuiParticleRenderer {
    private const val MAX_PARTICLES = 96

    private class Particle {
        var x = 0f
        var y = 0f
        var vx = 0f
        var vy = 0f
        var size = 2f
        var depth = 1f // 0.35..1.0 parallax & opacity layer
        var phase = 0f
        var rotSpeed = 0f
        var toneIndex = 0 // 0=primary, 1=secondary, 2=tertiary
        var shapeIndex = 0
    }

    private val pool = Array(MAX_PARTICLES) { Particle() }
    private var initialized = false
    private var lastW = 0f
    private var lastH = 0f
    private var lastTimeNanos = 0L

    private fun ensureInit(w: Float, h: Float) {
        if (initialized && lastW == w && lastH == h) return
        val rng = Random(4219)
        if (!initialized) {
            for (i in 0 until MAX_PARTICLES) {
                val p = pool[i]
                p.x = rng.nextFloat() * w
                p.y = rng.nextFloat() * h
                val angle = rng.nextFloat() * (PI * 2.0).toFloat()
                val speed = 10f + rng.nextFloat() * 24f
                p.vx = cos(angle) * speed
                p.vy = sin(angle) * speed
                p.depth = 0.35f + rng.nextFloat() * 0.65f
                p.size = 1.4f + p.depth * 2.4f
                p.phase = rng.nextFloat() * (PI * 2.0).toFloat()
                p.rotSpeed = (rng.nextFloat() - 0.5f) * 0.65f
                p.toneIndex = i % 3
                p.shapeIndex = i % 4
            }
            initialized = true
        } else if (lastW > 1f && lastH > 1f) {
            val sx = w / lastW
            val sy = h / lastH
            for (i in 0 until MAX_PARTICLES) {
                pool[i].x *= sx
                pool[i].y *= sy
            }
        }
        lastW = w
        lastH = h
    }

    fun render(matrices: Matrix3x2fStack, mouseX: Float, mouseY: Float) {
        val style = UiSetting.particleStyle
        val win = AbstractModule.mc.window ?: return
        val w = win.guiScaledWidth.toFloat()
        val h = win.guiScaledHeight.toFloat()
        if (w <= 1f || h <= 1f) return
        if (style == UiSetting.ParticleStyle.Shader) {
            Render2DEngine.drawParticleBackground(matrices, w, h, mouseX, mouseY, resolveToneColor(0, 0).rgb)
            return
        }

        ensureInit(w, h)

        val now = System.nanoTime()
        val rawDt = if (lastTimeNanos == 0L) 0.016f else ((now - lastTimeNanos) / 1_000_000_000.0).toFloat()
        lastTimeNanos = now
        val dt = if (rawDt > 0.25f) 0.016f else rawDt.coerceIn(0.0005f, 0.05f)
        val count = UiSetting.particleAmount.coerceIn(12, MAX_PARTICLES)

        when (style) {
            UiSetting.ParticleStyle.Constellation -> renderConstellation(matrices, w, h, mouseX, mouseY, dt, count)
            UiSetting.ParticleStyle.ExpressiveShapes -> renderExpressiveShapes(matrices, w, h, mouseX, mouseY, dt, (count / 2).coerceIn(10, 32))
            UiSetting.ParticleStyle.BokehSnow -> renderBokehSnow(matrices, w, h, mouseX, mouseY, dt, count)
            UiSetting.ParticleStyle.AuroraGlow -> renderAuroraGlow(matrices, w, h, mouseX, mouseY, now)
            UiSetting.ParticleStyle.Shader -> Unit
        }
    }

    private fun resolveToneColor(toneIndex: Int, indexOffset: Int): Color {
        val themeMeta = UiSetting.getThemeSetting()
        if (UiSetting.particleRainbow) {
            return Render2DEngine.astolfo(true, indexOffset * 28)
        }
        if (UiSetting.particleCustomColor) {
            return themeMeta.pColor
        }
        val scheme = UiSetting.getM3Scheme()
        return when (toneIndex) {
            0 -> scheme.primary
            1 -> scheme.tertiary
            else -> scheme.secondary
        }
    }

    private fun packArgb(c: Color, alpha: Int): Int {
        val a = alpha.coerceIn(0, 255)
        return (a shl 24) or (c.red shl 16) or (c.green shl 8) or c.blue
    }

    /**
     * Style 1: Ultra-fast batched Constellation network (replaces heavy GLSL fragment shader).
     * Draws all connecting segments in 1 batched QUADS call and all particle nodes in 1 batched QUADS call.
     */
    private fun renderConstellation(
        matrices: Matrix3x2fStack,
        w: Float,
        h: Float,
        mouseX: Float,
        mouseY: Float,
        dt: Float,
        count: Int
    ) {
        val mouseRadiusSq = 115f * 115f
        val linkDist = 86f
        val linkDistSq = linkDist * linkDist
        val mouseLinkDist = 118f
        val mouseLinkDistSq = mouseLinkDist * mouseLinkDist

        // Update particle positions
        for (i in 0 until count) {
            val p = pool[i]
            p.x += p.vx * p.depth * dt
            p.y += p.vy * p.depth * dt

            // Gentle magnetic drift toward mouse when nearby
            val mdx = mouseX - p.x
            val mdy = mouseY - p.y
            val mdSq = mdx * mdx + mdy * mdy
            if (mdSq > 16f && mdSq < mouseRadiusSq) {
                val inv = 1f / sqrt(mdSq)
                val pull = (1f - sqrt(mdSq) / 115f) * 14f * dt
                p.x += mdx * inv * pull
                p.y += mdy * inv * pull
            }

            if (p.x < -12f) p.x = w + 12f
            else if (p.x > w + 12f) p.x = -12f
            if (p.y < -12f) p.y = h + 12f
            else if (p.y > h + 12f) p.y = -12f
        }

        val vertices = buildList {

            // 1. Batched connection lines (quad strips of width 0.85f)
            for (i in 0 until count) {
                val a = pool[i]
                val colA = resolveToneColor(a.toneIndex, i)
                var links = 0
                for (j in i + 1 until count) {
                    if (links >= 4) break
                    val b = pool[j]
                    val dx = b.x - a.x
                    val dy = b.y - a.y
                    val dSq = dx * dx + dy * dy
                    if (dSq < linkDistSq && dSq > 0.25f) {
                        val dist = sqrt(dSq)
                        val alpha = ((1f - dist / linkDist) * 82f * minOf(a.depth, b.depth)).toInt()
                        if (alpha > 3) {
                            emitQuadSegment(this, a.x, a.y, b.x, b.y, 0.85f, packArgb(colA, alpha))
                            links++
                        }
                    }
                }

                // Mouse constellation links
                val mdx = mouseX - a.x
                val mdy = mouseY - a.y
                val mdSq = mdx * mdx + mdy * mdy
                if (mdSq < mouseLinkDistSq && mdSq > 1f) {
                    val dist = sqrt(mdSq)
                    val alpha = ((1f - dist / mouseLinkDist) * 125f * a.depth).toInt()
                    if (alpha > 3) {
                        emitQuadSegment(this, a.x, a.y, mouseX, mouseY, 1.0f, packArgb(colA, alpha))
                    }
                }
            }

            // 2. Batched soft glow halos + crisp cores (diamond/square quads in the exact same draw call!)
            for (i in 0 until count) {
                val p = pool[i]
                val col = resolveToneColor(p.toneIndex, i)
                val haloR = p.size * 1.9f
                val coreR = p.size * 0.72f
                emitDiamondQuad(this, p.x, p.y, haloR, packArgb(col, (48f * p.depth).toInt()))
                emitDiamondQuad(this, p.x, p.y, coreR, packArgb(col, (185f * p.depth).toInt()))
            }
        }
        Render2DEngine.renderQuads(matrices, vertices)
    }

    /**
     * Style 2: Material 3 Expressive floating geometric shapes (Scallops, Squircles, Soft Diamonds, Circles)
     * drifting organically with gentle depth parallax reacting to the cursor.
     */
    private fun renderExpressiveShapes(
        matrices: Matrix3x2fStack,
        w: Float,
        h: Float,
        mouseX: Float,
        mouseY: Float,
        dt: Float,
        count: Int
    ) {
        val normMx = (mouseX / w - 0.5f) * 18f
        val normMy = (mouseY / h - 0.5f) * 18f

        for (i in 0 until count) {
            val p = pool[i]
            p.x += p.vx * 0.42f * p.depth * dt
            p.y += p.vy * 0.42f * p.depth * dt
            p.phase += p.rotSpeed * dt

            val margin = 28f
            if (p.x < -margin) p.x = w + margin
            else if (p.x > w + margin) p.x = -margin
            if (p.y < -margin) p.y = h + margin
            else if (p.y > h + margin) p.y = -margin

            val drawX = p.x - normMx * p.depth
            val drawY = p.y - normMy * p.depth
            val radius = (6.5f + p.depth * 11f)
            val col = resolveToneColor(p.toneIndex, i)
            val alpha = (26f + p.depth * 34f).toInt().coerceIn(14, 64)

            val shape = when (p.shapeIndex) {
                0 -> M3Shapes.ExpressiveBadgeShape.SCALLOP
                1 -> M3Shapes.ExpressiveBadgeShape.SQUIRCLE
                2 -> M3Shapes.ExpressiveBadgeShape.SOFT_DIAMOND
                else -> M3Shapes.ExpressiveBadgeShape.CIRCLE
            }
            M3Shapes.drawExpressiveBadge(
                matrices = matrices,
                cx = drawX,
                cy = drawY,
                radius = radius,
                shape = shape,
                color = M3Shapes.withAlpha(col, alpha),
                rotationRad = p.phase
            )
        }
    }

    /**
     * Style 3: Soft multi-depth floating Snow / Bokeh orbs drifting downward with wind sway.
     * Fully batched in 1 single draw call.
     */
    private fun renderBokehSnow(
        matrices: Matrix3x2fStack,
        w: Float,
        h: Float,
        mouseX: Float,
        mouseY: Float,
        dt: Float,
        count: Int
    ) {
        val timeSec = (System.currentTimeMillis() % 100000L) / 1000f
        val vertices = buildList {

            for (i in 0 until count) {
                val p = pool[i]
                val fallSpeed = 14f + p.depth * 32f
                val sway = sin(timeSec * (0.8f + p.depth) + p.phase) * 14f * p.depth
                p.y += fallSpeed * dt
                p.x += sway * dt

                // Subtle breeze push away from cursor
                val dx = p.x - mouseX
                val dy = p.y - mouseY
                val dSq = dx * dx + dy * dy
                if (dSq > 1f && dSq < 70f * 70f) {
                    val dist = sqrt(dSq)
                    val push = (1f - dist / 70f) * 32f * dt
                    p.x += (dx / dist) * push
                    p.y += (dy / dist) * push * 0.5f
                }

                if (p.y > h + 10f) {
                    p.y = -10f
                    p.x = (p.x + w * 0.37f) % w
                }
                if (p.x < -10f) p.x = w + 10f
                else if (p.x > w + 10f) p.x = -10f

                val col = resolveToneColor(p.toneIndex, i)
                val r = 1.6f + p.depth * 3.4f
                // Soft outer bokeh ring + inner bright core
                emitOctagonQuads(this, p.x, p.y, r * 1.55f, packArgb(col, (34f * p.depth).toInt()))
                emitOctagonQuads(this, p.x, p.y, r * 0.78f, packArgb(col, (140f * p.depth).toInt()))
            }
        }
        Render2DEngine.renderQuads(matrices, vertices)
    }

    /**
     * Style 4: Material You / M3 Expressive Ambient Aurora Glow.
     * 5 large radial gradient light orbs gliding slowly behind ClickGUI panels.
     */
    private fun renderAuroraGlow(
        matrices: Matrix3x2fStack,
        w: Float,
        h: Float,
        mouseX: Float,
        mouseY: Float,
        nowNanos: Long
    ) {
        val t = (nowNanos / 1_000_000_000.0).toFloat() * 0.35f
        val baseR = minOf(w, h) * 0.42f
        val orbSpecs = arrayOf(
                floatArrayOf(w * (0.24f + 0.14f * sin(t * 0.8f)), h * (0.28f + 0.14f * cos(t * 0.65f)), baseR * 1.05f, 0f),
                floatArrayOf(w * (0.76f + 0.12f * cos(t * 0.7f)), h * (0.30f + 0.15f * sin(t * 0.9f)), baseR * 0.95f, 1f),
                floatArrayOf(w * (0.50f + 0.16f * sin(t * 0.55f + 1.5f)), h * (0.74f + 0.12f * cos(t * 0.75f)), baseR * 1.10f, 2f),
                floatArrayOf(mouseX, mouseY, baseR * 0.62f, 0f)
        )
        val segs = 28
        for ((idx, orb) in orbSpecs.withIndex()) {
            val cx = orb[0]
            val cy = orb[1]
            val r = orb[2]
            val col = resolveToneColor(orb[3].toInt(), idx)
            val centerArgb = packArgb(col, if (idx == 3) 44 else 58)
            val edgeArgb = packArgb(col, 0)
            Render2DEngine.renderTriangles(matrices, buildList {
                add(Vec2f(cx, cy) to centerArgb)
                for (s in 0..segs) {
                    val a = (s.toDouble() / segs * PI * 2.0)
                    add(Vec2f(cx + cos(a).toFloat() * r, cy - sin(a).toFloat() * r) to edgeArgb)
                }
            })
        }
    }

    private fun emitQuadSegment(
        vertices: MutableList<Pair<Vec2f, Int>>,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        thickness: Float,
        argb: Int
    ) {
        val dx = x2 - x1
        val dy = y2 - y1
        val len = hypot(dx.toDouble(), dy.toDouble()).toFloat()
        if (len <= 0.001f) return
        val nx = -dy / len * (thickness * 0.5f)
        val ny = dx / len * (thickness * 0.5f)
        vertices.add(Vec2f(x1 - nx, y1 - ny) to argb)
        vertices.add(Vec2f(x1 + nx, y1 + ny) to argb)
        vertices.add(Vec2f(x2 + nx, y2 + ny) to argb)
        vertices.add(Vec2f(x2 - nx, y2 - ny) to argb)
    }

    private fun emitDiamondQuad(
        vertices: MutableList<Pair<Vec2f, Int>>,
        cx: Float,
        cy: Float,
        r: Float,
        argb: Int
    ) {
        // CCW diamond: Top -> Left -> Bottom -> Right
        vertices.add(Vec2f(cx, cy - r) to argb)
        vertices.add(Vec2f(cx - r, cy) to argb)
        vertices.add(Vec2f(cx, cy + r) to argb)
        vertices.add(Vec2f(cx + r, cy) to argb)
    }

    private fun emitOctagonQuads(
        vertices: MutableList<Pair<Vec2f, Int>>,
        cx: Float,
        cy: Float,
        r: Float,
        argb: Int
    ) {
        // Two overlapping quads (axis-aligned + 45deg rotated) approximate a smooth circle in just 8 vertices
        val h = r * 0.76f
        vertices.add(Vec2f(cx - h, cy - h) to argb)
        vertices.add(Vec2f(cx - h, cy + h) to argb)
        vertices.add(Vec2f(cx + h, cy + h) to argb)
        vertices.add(Vec2f(cx + h, cy - h) to argb)
        emitDiamondQuad(vertices, cx, cy, r, argb)
    }
}
