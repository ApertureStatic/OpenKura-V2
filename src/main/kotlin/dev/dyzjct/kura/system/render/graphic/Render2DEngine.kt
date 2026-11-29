package dev.dyzjct.kura.system.render.graphic

import dev.dyzjct.kura.util.math.vector.Vec2f
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import dev.dyzjct.kura.system.render.pipeline.KuraShaderPipelines
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.render.TextureSetup
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.client.renderer.state.gui.GuiElementRenderState
import com.mojang.blaze3d.platform.NativeImage
import net.minecraft.client.renderer.texture.DynamicTexture
import org.joml.Matrix3x2fStack
import com.mojang.blaze3d.vertex.VertexConsumer
import com.mojang.renderpearl.api.pipeline.RenderPipeline
import net.minecraft.resources.Identifier
import net.minecraft.util.Mth
import org.apache.commons.lang3.RandomStringUtils
import org.joml.Vector2f
import org.lwjgl.BufferUtils
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.util.*
import javax.imageio.ImageIO
import kotlin.math.*

object Render2DEngine : MinecraftWrapper {
    private var extractor: GuiGraphicsExtractor? = null
    private var openWindows = 0
    private data class GuiVertex(val x: Float, val y: Float, val color: Int, val u: Float = 0f, val v: Float = 0f)
    internal val isExtracting: Boolean get() = extractor != null

    fun extract(context: GuiGraphicsExtractor, action: Runnable) {
        val previous = extractor
        val previousWindows = openWindows
        if (previous !== context) openWindows = 0
        val clipDepth = openWindows
        extractor = context
        try {
            action.run()
        } finally {
            try {
                while (openWindows > clipDepth) popWindow()
            } finally {
                openWindows = previousWindows
                extractor = previous
            }
        }
    }

    private fun submit(
        matrices: Matrix3x2fStack,
        vertices: List<GuiVertex>,
        texture: TextureSetup? = null,
        renderPipeline: RenderPipeline = if (texture == null) RenderPipelines.GUI else RenderPipelines.GUI_TEXTURED,
        hasUv: Boolean = texture != null,
        vertexZ: Float = 0f,
        writeAttributes: ((VertexConsumer) -> Unit)? = null
    ) {
        val context = extractor ?: return
        val transformed = vertices.map { vertex ->
            val position = matrices.transformPosition(Vector2f(vertex.x, vertex.y))
            vertex.copy(x = position.x, y = position.y)
        }
        if (transformed.isEmpty() || transformed.any { !it.x.isFinite() || !it.y.isFinite() }) return
        val left = floor(transformed.minOf { it.x }).toInt()
        val top = floor(transformed.minOf { it.y }).toInt()
        val right = ceil(transformed.maxOf { it.x }).toInt()
        val bottom = ceil(transformed.maxOf { it.y }).toInt()
        val viewport = context.scissorStack.peek()
        val bounds = ScreenRectangle(left, top, right - left, bottom - top)
        val clippedBounds = if (viewport == null) bounds else viewport.intersection(bounds) ?: return
        context.guiRenderState.addGuiElement(object : GuiElementRenderState {
            override fun pipeline(): RenderPipeline = renderPipeline
            override fun textureSetup(): TextureSetup = texture ?: TextureSetup.noTexture()
            override fun scissorArea(): ScreenRectangle? = viewport
            override fun bounds(): ScreenRectangle = clippedBounds
            override fun buildVertices(consumer: VertexConsumer) {
                for (vertex in transformed) {
                    val item = consumer.addVertex(vertex.x, vertex.y, vertexZ).setColor(vertex.color)
                    if (hasUv) item.setUv(vertex.u, vertex.v)
                    writeAttributes?.invoke(item)
                }
            }
        })
    }

    internal fun drawSdfQuad(
        matrices: Matrix3x2fStack,
        centerX: Float, centerY: Float, extentX: Float, extentY: Float,
        topLeft: Float, topRight: Float, bottomRight: Float, bottomLeft: Float,
        fillArgb: Int, borderArgb: Int, softnessOrStroke: Float, opacity: Float
    ) {
        fun corner(localX: Float, localY: Float) = GuiVertex(centerX + localX, centerY + localY, fillArgb, localX, localY)
        val bottomRightHalf = java.lang.Float.floatToFloat16(bottomRight).toInt()
        val bottomLeftHalf = java.lang.Float.floatToFloat16(bottomLeft).toInt()
        submit(matrices, listOf(
            corner(-extentX, -extentY), corner(-extentX, extentY),
            corner(extentX, extentY), corner(extentX, -extentY)
        ), renderPipeline = KuraShaderPipelines.GUI_SDF_ROUND, hasUv = true, vertexZ = softnessOrStroke) { vertex ->
            vertex.setUv1(borderArgb and 0xffff, borderArgb ushr 16)
                .setUv2(bottomRightHalf, bottomLeftHalf)
                .setUv3(topLeft, topRight)
                .setLineWidth(opacity)
        }
    }

    fun drawParticleBackground(matrices: Matrix3x2fStack, width: Float, height: Float, mouseX: Float, mouseY: Float, color: Int) {
        if (width <= 0f || height <= 0f) return
        val u = (mouseX / width).coerceIn(0f, 1f)
        val v = (mouseY / height).coerceIn(0f, 1f)
        submit(
            matrices,
            listOf(GuiVertex(0f, 0f, color, u, v), GuiVertex(0f, height, color, u, v),
                GuiVertex(width, height, color, u, v), GuiVertex(width, 0f, color, u, v)),
            renderPipeline = KuraShaderPipelines.GUI_PARTICLES,
            hasUv = true
        )
    }

    fun renderTriangles(matrices: Matrix3x2fStack, vertices: List<Pair<Vec2f, Int>>, strip: Boolean = false) {
        if (vertices.size < 3) return
        submit(matrices, buildList {
            fun addVertex(index: Int) {
                val (position, color) = vertices[index]
                add(GuiVertex(position.x, position.y, color))
            }
            for (index in 1 until vertices.lastIndex) {
                addVertex(if (strip && index % 2 == 0) index else if (strip) index - 1 else 0)
                addVertex(if (strip && index % 2 == 0) index - 1 else index)
                addVertex(index + 1)
                addVertex(index + 1)
            }
        })
    }

    fun renderQuads(matrices: Matrix3x2fStack, vertices: List<Pair<Vec2f, Int>>) {
        if (vertices.isEmpty() || vertices.size % 4 != 0) return
        submit(matrices, vertices.map { (position, color) -> GuiVertex(position.x, position.y, color) })
    }

    fun addWindow(stack: Matrix3x2fStack, r1: Rectangle) {
        val context = extractor ?: return
        val corners = listOf(
            Vector2f(r1.x, r1.y), Vector2f(r1.x1, r1.y),
            Vector2f(r1.x, r1.y1), Vector2f(r1.x1, r1.y1)
        ).map { stack.transformPosition(it) }
        context.pose().pushMatrix()
        try {
            context.pose().identity()
            context.enableScissor(
                floor(corners.minOf { it.x }).toInt(), floor(corners.minOf { it.y }).toInt(),
                ceil(corners.maxOf { it.x }).toInt(), ceil(corners.maxOf { it.y }).toInt()
            )
            openWindows++
        } finally {
            context.pose().popMatrix()
        }
    }

    @JvmStatic
    fun popWindow() {
        val context = extractor ?: return
        check(openWindows > 0)
        openWindows--
        context.disableScissor()
    }

    @JvmStatic
    fun addWindow(stack: Matrix3x2fStack, x: Float, y: Float, x1: Float, y1: Float, animationFactor: Double) {
        val h = max(0f, y1 - y)
        val h2 = (h * 0.5 * (1.0 - animationFactor.coerceIn(0.0, 1.0))).toFloat()
        val y3 = y + h2
        var x4 = x1
        var y4 = y1 - h2
        if (x4 < x) {
            x4 = x
        }
        if (y4 < y3) {
            y4 = y3
        }
        addWindow(stack, Rectangle(x, y3, x4, y4))
    }

    fun drawTexture(context: GuiGraphicsExtractor, icon: Identifier, x: Int, y: Int, width: Int, height: Int) {
        context.blit(RenderPipelines.GUI_TEXTURED, icon, x, y, 0f, 0f, width, height, width, height)
    }

    fun drawQuad(matrices: Matrix3x2fStack, left: Float, top: Float, right: Float, bottom: Float, color: Int) {
        renderQuad(matrices, left, top, right, bottom, color, color, color, color)
    }

    fun drawQuad(matrices: Matrix3x2fStack, left: Float, top: Float, right: Float, bottom: Float, color: Color) {
        drawQuad(matrices, left, top, right, bottom, color.rgb)
    }

    fun drawRect(matrices: Matrix3x2fStack, x: Float, y: Float, width: Float, height: Float, color: Int) {
        drawQuad(matrices, x, y, x + width, y + height, color)
    }

    fun drawRect(matrices: Matrix3x2fStack, x: Float, y: Float, width: Float, height: Float, color: Color) {
        drawRect(matrices, x, y, width, height, color.rgb)
    }

    fun drawQuadHorizontalGradient(
        matrices: Matrix3x2fStack,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        startColor: Color,
        endColor: Color
    ) {
        drawQuadHorizontalGradient(
            matrices,
            left.toFloat(),
            top.toFloat(),
            right.toFloat(),
            bottom.toFloat(),
            startColor,
            endColor
        )
    }

    fun drawQuadHorizontalGradient(
        matrices: Matrix3x2fStack,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        startColor: Int,
        endColor: Int
    ) {
        drawQuadHorizontalGradient(
            matrices,
            left.toFloat(),
            top.toFloat(),
            right.toFloat(),
            bottom.toFloat(),
            Color(startColor, true),
            Color(endColor, true)
        )
    }

    fun drawQuadHorizontalGradient(
        matrices: Matrix3x2fStack,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        startColor: Color,
        endColor: Color
    ) {
        drawQuadHorizontalGradient(matrices, left, top, right, bottom, startColor.rgb, endColor.rgb)
    }

    fun drawQuadHorizontalGradient(
        matrices: Matrix3x2fStack,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        startColor: Int,
        endColor: Int
    ) {
        renderQuad(matrices, left, top, right, bottom, startColor, startColor, endColor, endColor)
    }

    fun drawQuadVerticalGradient(
        matrices: Matrix3x2fStack,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        startColor: Color,
        endColor: Color
    ) {
        drawQuadVerticalGradient(
            matrices,
            left.toFloat(),
            top.toFloat(),
            right.toFloat(),
            bottom.toFloat(),
            startColor.rgb,
            endColor.rgb
        )
    }

    fun drawQuadVerticalGradient(
        matrices: Matrix3x2fStack,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        startColor: Int,
        endColor: Int
    ) {
        drawQuadVerticalGradient(
            matrices,
            left.toFloat(),
            top.toFloat(),
            right.toFloat(),
            bottom.toFloat(),
            startColor,
            endColor
        )
    }

    fun drawQuadVerticalGradient(
        matrices: Matrix3x2fStack,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        startColor: Color,
        endColor: Color
    ) {
        drawQuadVerticalGradient(matrices, left, top, right, bottom, startColor.rgb, endColor.rgb)
    }

    fun drawQuadVerticalGradient(
        matrices: Matrix3x2fStack,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        startColor: Int,
        endColor: Int
    ) {
        renderQuad(matrices, left, top, right, bottom, startColor, endColor, startColor, endColor)
    }

    fun drawRectBlurredShadow(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        blurRadius: Int,
        color: Int
    ) {
        renderRectBlurredShadow(matrices, x, y, width, height, blurRadius, color, color, color, color)
    }

    fun drawRectBlurredShadow(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        blurRadius: Int,
        color: Color
    ) {
        drawRectBlurredShadow(matrices, x, y, width, height, blurRadius, color.rgb)
    }

    fun drawRectGradientBlurredShadow(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        blurRadius: Int,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        renderRectBlurredShadow(
            matrices,
            x,
            y,
            width,
            height,
            blurRadius,
            leftTopColor,
            leftBottomColor,
            rightTopColor,
            rightBottomColor
        )
    }

    fun drawRectGradientBlurredShadow(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        blurRadius: Int,
        leftTopColor: Color,
        leftBottomColor: Color,
        rightTopColor: Color,
        rightBottomColor: Color
    ) {
        renderRectBlurredShadow(
            matrices,
            x,
            y,
            width,
            height,
            blurRadius,
            leftTopColor.rgb,
            leftBottomColor.rgb,
            rightTopColor.rgb,
            rightBottomColor.rgb
        )
    }

    fun horizontalGradient(
        matrices: Matrix3x2fStack,
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double,
        startColor: Int,
        endColor: Int
    ) {
        drawQuadHorizontalGradient(matrices, x1, y1, x2, y2, startColor, endColor)
    }

    fun verticalGradient(
        matrices: Matrix3x2fStack,
        left: Double,
        top: Double,
        right: Double,
        bottom: Double,
        startColor: Int,
        endColor: Int
    ) {
        drawQuadVerticalGradient(matrices, left, top, right, bottom, startColor, endColor)
    }

    fun drawRectDumbWay(
        matrices: Matrix3x2fStack, x: Float, y: Float, x1: Float, y1: Float, c1: Color, c2: Color, c3: Color, c4: Color
    ) {
        renderQuad(matrices, x, y, x1, y1, c4.rgb, c1.rgb, c3.rgb, c2.rgb)
    }


    fun registerBufferedImageTexture(identifier: Identifier, image: BufferedImage) {
        try {
            val baos = ByteArrayOutputStream()
            ImageIO.write(image, "png", baos)
            val bytes = baos.toByteArray()
            registerTexture(identifier, bytes)
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun registerTexture(identifier: Identifier, content: ByteArray) {
        try {
            val data = BufferUtils.createByteBuffer(content.size).put(content).also { it.flip() }
            val image = NativeImage.read(data)
            mc.execute { mc.textureManager.register(identifier, DynamicTexture({ identifier.toString() }, image)) }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun renderTexture(
        matrices: Matrix3x2fStack,
        texture: Identifier,
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        u: Float,
        v: Float,
        regionWidth: Double,
        regionHeight: Double,
        textureWidth: Double,
        textureHeight: Double
    ) {
        renderTextureRect(
            matrices,
            texture,
            x.toFloat(),
            y.toFloat(),
            width.toFloat(),
            height.toFloat(),
            u,
            v,
            regionWidth.toFloat(),
            regionHeight.toFloat(),
            textureWidth.toFloat(),
            textureHeight.toFloat(),
        )
    }

    fun drawElipse(x: Float, y: Float, rx: Float, ry: Float, start: Float, end: Float, radius: Float, color: Color) {
        if (rx == 0f || ry == 0f || !start.isFinite() || !end.isFinite()) return
        val first = min(start, end)
        val last = max(start, end)
        val steps = ceil((last - first) / 4f).toInt().coerceIn(1, 360)
        val vertices = (0..steps).map { index ->
            val angle = Math.toRadians((first + (last - first) * index / steps).toDouble())
            Vec2f(x + cos(angle).toFloat() * radius / ry, y + sin(angle).toFloat() * radius / rx) to color.rgb
        }
        renderLineStrip(Matrix3x2fStack(16), vertices, 1f)
    }

    fun drawElipseSync(
        x: Float, y: Float, rx: Float, ry: Float, start0: Float, end0: Float, radius: Float, color: Color
    ) {
        drawElipse(x, y, rx, ry, start0, end0, radius, color)
    }

    fun drawRound(matrices: Matrix3x2fStack, x: Float, y: Float, width: Float, height: Float, radius: Float, color: Color) {
        renderRoundedQuad(
            matrices,
            color,
            x.toDouble(),
            y.toDouble(),
            (width + x).toDouble(),
            (height + y).toDouble(),
            radius.toDouble(),
            14.0
        )
    }

    fun drawRoundD(
        matrices: Matrix3x2fStack,
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        radius: Float,
        color: Color
    ) {
        renderRoundedQuad(matrices, color, x, y, width + x, height + y, radius.toDouble(), 14.0)
    }

    fun drawRoundDoubleColor(
        matrices: Matrix3x2fStack,
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        radius: Float,
        color: Color,
        color2: Color
    ) {
        renderRoundedQuad(matrices, color, color2, x, y, width + x, height + y, radius.toDouble(), 14.0)
    }

    fun renderRoundedQuad(
        matrices: Matrix3x2fStack,
        c: Color,
        fromX: Double,
        fromY: Double,
        toX: Double,
        toY: Double,
        radius: Double,
        samples: Double
    ) {
        renderQuadRound(
            matrices,
            fromX.toFloat(),
            fromY.toFloat(),
            toX.toFloat(),
            toY.toFloat(),
            radius.toFloat(),
            samples.toInt(),
            c.rgb,
            c.rgb,
            c.rgb,
            c.rgb
        )
    }

    fun renderRoundedQuad(
        matrices: Matrix3x2fStack,
        c: Color,
        c2: Color,
        fromX: Double,
        fromY: Double,
        toX: Double,
        toY: Double,
        radius: Double,
        samples: Double
    ) {
        renderQuadRound(
            matrices,
            fromX.toFloat(),
            fromY.toFloat(),
            toX.toFloat(),
            toY.toFloat(),
            radius.toFloat(),
            samples.toInt(),
            c.rgb,
            c.rgb,
            c2.rgb,
            c2.rgb
        )
    }

    // -------------------- Render --------------------
    fun renderQuad(
        matrices: Matrix3x2fStack,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        submit(matrices, listOf(
            GuiVertex(left, top, leftTopColor), GuiVertex(left, bottom, leftBottomColor),
            GuiVertex(right, bottom, rightBottomColor), GuiVertex(right, top, rightTopColor)
        ))
    }

    fun renderRect(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        renderQuad(
            matrices,
            x,
            y,
            x + width,
            y + height,
            leftTopColor,
            leftBottomColor,
            rightTopColor,
            rightBottomColor
        )
    }

    fun renderQuadRound(
        matrices: Matrix3x2fStack,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Int,
        samples: Int,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        renderQuadRound(
            matrices,
            left,
            top,
            right,
            bottom,
            radius.toFloat(),
            samples,
            leftTopColor,
            leftBottomColor,
            rightTopColor,
            rightBottomColor
        )
    }

    fun renderQuadRound(
        matrices: Matrix3x2fStack,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        samples: Int,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        if (right <= left || bottom <= top) return
        if (leftTopColor == leftBottomColor && leftTopColor == rightTopColor && leftTopColor == rightBottomColor) {
            dev.dyzjct.kura.system.render.m3.M3Shapes.drawRoundedRect(
                matrices,
                left,
                top,
                right - left,
                bottom - top,
                radius,
                Color(leftTopColor, true),
                samples
            )
            return
        }
        val radius = radius.coerceIn(0f, min(right - left, bottom - top) * 0.5f)
        val steps = samples.coerceIn(1, 90)
        val vertices = ArrayList<Pair<Vec2f, Int>>(4 * (steps + 1))
        val map = arrayOf(
            floatArrayOf(right - radius, bottom - radius),
            floatArrayOf(right - radius, top + radius),
            floatArrayOf(left + radius, top + radius),
            floatArrayOf(left + radius, bottom - radius)
        )
        val colorMap = intArrayOf(rightBottomColor, rightTopColor, leftTopColor, leftBottomColor)
        for (i in 0..3) {
            val current = map[i]
            val currentColor = colorMap[i]
            for (step in 0..steps) {
                val angle = Math.toRadians(i * 90.0 + step * 90.0 / steps).toFloat()
                vertices.add(Vec2f(current[0] + sin(angle) * radius, current[1] + cos(angle) * radius) to currentColor)
            }
        }

        renderTriangles(matrices, vertices)
    }

    fun renderRectRound(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        radius: Int,
        samples: Int,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        renderQuadRound(
            matrices,
            x,
            y,
            x + width,
            y + height,
            radius,
            samples,
            leftTopColor,
            leftBottomColor,
            rightTopColor,
            rightBottomColor
        )
    }

    private val shadowCache = LinkedHashMap<Triple<Int, Int, Int>, BlurredShadow>(16, 0.75f, true)

    fun renderQuadBlurredShadow(
        matrices: Matrix3x2fStack,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        blurRadius: Int,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        if (right <= left || bottom <= top) return
        val blurRadius = blurRadius.coerceAtLeast(0)
        val width = ceil(right - left).toInt() + blurRadius * 2
        val height = ceil(bottom - top).toInt() + blurRadius * 2
        val identifier = Triple(width, height, blurRadius)
        val shadow = shadowCache.getOrPut(identifier) {
            val bufferedImage = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
            bufferedImage.createGraphics().let {
                it.color = Color.WHITE
                it.fillRect(blurRadius, blurRadius, width - blurRadius * 2, height - blurRadius * 2)
                it.dispose()
            }
            BlurredShadow(if (blurRadius == 0) bufferedImage else GaussianFilter(blurRadius).filter(bufferedImage, null))
        }
        if (shadowCache.size > 128) {
            val iterator = shadowCache.entries.iterator()
            retiredShadows.add(iterator.next().value.id)
            iterator.remove()
        }
        renderTextureQuad(
            matrices,
            shadow.id,
            left - blurRadius,
            top - blurRadius,
            right + blurRadius,
            bottom + blurRadius,
            0f,
            0f,
            width.toFloat(),
            height.toFloat(),
            width.toFloat(),
            height.toFloat(),
            leftTopColor,
            leftBottomColor,
            rightTopColor,
            rightBottomColor
        )
    }

    private val retiredShadows = ArrayList<Identifier>()

    fun endFrame() {
        retiredShadows.forEach(mc.textureManager::release)
        retiredShadows.clear()
    }

    fun renderRectBlurredShadow(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        blurRadius: Int,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        renderQuadBlurredShadow(
            matrices,
            x,
            y,
            x + width,
            y + height,
            blurRadius,
            leftTopColor,
            leftBottomColor,
            rightTopColor,
            rightBottomColor
        )
    }

    fun renderLine(
        matrices: Matrix3x2fStack,
        fromX: Float,
        fromY: Float,
        toX: Float,
        toY: Float,
        lineWidth: Float,
        fromColor: Int,
        toColor: Int
    ) {
        renderLineStrip(matrices, listOf(Vec2f(fromX, fromY) to fromColor, Vec2f(toX, toY) to toColor), lineWidth)
    }

    fun renderLineStrip(matrices: Matrix3x2fStack, positionsAndColors: Map<Vec2f, Int>, lineWidth: Float) {
        renderLineStrip(matrices, positionsAndColors.entries.map { it.key to it.value }, lineWidth)
    }

    fun renderLineStrip(matrices: Matrix3x2fStack, positionsAndColors: List<Pair<Vec2f, Int>>, lineWidth: Float) {
        if (positionsAndColors.size < 2 || !lineWidth.isFinite() || lineWidth <= 0f) return
        submit(matrices, buildList {
            for (index in 1 until positionsAndColors.size) {
                val (start, startColor) = positionsAndColors[index - 1]
                val (end, endColor) = positionsAndColors[index]
                val dx = end.x - start.x
                val dy = end.y - start.y
                val length = hypot(dx, dy)
                if (!length.isFinite() || length == 0f) continue
                val normalX = -dy / length * lineWidth * 0.5f
                val normalY = dx / length * lineWidth * 0.5f
                add(GuiVertex(start.x - normalX, start.y - normalY, startColor))
                add(GuiVertex(start.x + normalX, start.y + normalY, startColor))
                add(GuiVertex(end.x + normalX, end.y + normalY, endColor))
                add(GuiVertex(end.x - normalX, end.y - normalY, endColor))
            }
        })
    }

    fun renderQuadLine(
        matrices: Matrix3x2fStack,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        lineWidth: Float,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        val arrayQuad = listOf(
            Vec2f(left, top) to leftTopColor,
            Vec2f(left, bottom) to leftBottomColor,
            Vec2f(right, bottom) to rightBottomColor,
            Vec2f(right, top) to rightTopColor,
            Vec2f(left, top) to leftTopColor,
        )
        renderLineStrip(matrices, arrayQuad, lineWidth)
    }

    fun renderRectLine(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        hight: Float,
        lineWidth: Float,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        renderQuadLine(
            matrices,
            x,
            y,
            x + width,
            y + hight,
            lineWidth,
            leftTopColor,
            leftBottomColor,
            rightTopColor,
            rightBottomColor
        )
    }

    fun renderQuadRoundLine(
        matrices: Matrix3x2fStack,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        lineWidth: Float,
        radius: Float,
        samples: Float,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        if (right <= left || bottom <= top || !samples.isFinite()) return
        val radius = radius.coerceIn(0f, min(right - left, bottom - top) * 0.5f)
        val steps = samples.toInt().coerceIn(1, 90)
        val renderPoints = ArrayList<Pair<Vec2f, Int>>(4 * (steps + 1) + 1)
        val map = arrayOf(
            floatArrayOf(right - radius, bottom - radius),
            floatArrayOf(right - radius, top + radius),
            floatArrayOf(left + radius, top + radius),
            floatArrayOf(left + radius, bottom - radius)
        )
        val colorMap = intArrayOf(rightBottomColor, rightTopColor, leftTopColor, leftBottomColor)
        for (i in 0..3) {
            val current = map[i]
            val currentColor = colorMap[i]

            for (step in 0..steps) {
                val angle = Math.toRadians(i * 90.0 + step * 90.0 / steps).toFloat()
                renderPoints.add(Vec2f(current[0] + sin(angle) * radius, current[1] + cos(angle) * radius) to currentColor)
            }
        }
        renderPoints.add(renderPoints.first())

        renderLineStrip(matrices, renderPoints, lineWidth)
    }

    fun renderRectRoundLine(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        lineWidth: Float,
        radius: Float,
        samples: Float,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        renderQuadRoundLine(
            matrices,
            x,
            y,
            x + width,
            y + height,
            lineWidth,
            radius,
            samples,
            leftTopColor,
            leftBottomColor,
            rightTopColor,
            rightBottomColor
        )
    }

    fun renderTextureQuad(
        matrices: Matrix3x2fStack,
        texture: Identifier,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        u: Float,
        v: Float,
        regionWidth: Float,
        regionHeight: Float,
        textureWidth: Float,
        textureHeight: Float,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        if (extractor == null || textureWidth <= 0f || textureHeight <= 0f) return
        val atlas = mc.textureManager.getTexture(texture)
        val u0 = u / textureWidth
        val u1 = (u + regionWidth) / textureWidth
        val v0 = v / textureHeight
        val v1 = (v + regionHeight) / textureHeight
        submit(matrices, listOf(
            GuiVertex(left, top, leftTopColor, u0, v0), GuiVertex(left, bottom, leftBottomColor, u0, v1),
            GuiVertex(right, bottom, rightBottomColor, u1, v1), GuiVertex(right, top, rightTopColor, u1, v0)
        ), TextureSetup.singleTexture(atlas.textureView, atlas.sampler))
    }

    fun renderTextureQuad(
        matrices: Matrix3x2fStack,
        texture: Identifier,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        u: Float,
        v: Float,
        regionWidth: Float,
        regionHeight: Float,
        textureWidth: Float,
        textureHeight: Float
    ) {
        val white = Color.WHITE.rgb
        renderTextureQuad(
            matrices,
            texture,
            left,
            top,
            right,
            bottom,
            u,
            v,
            regionWidth,
            regionHeight,
            textureWidth,
            textureHeight,
            white,
            white,
            white,
            white
        )
    }

    fun renderTextureRect(
        matrices: Matrix3x2fStack,
        texture: Identifier,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        u: Float,
        v: Float,
        regionWidth: Float,
        regionHeight: Float,
        textureWidth: Float,
        textureHeight: Float,
        leftTopColor: Int,
        leftBottomColor: Int,
        rightTopColor: Int,
        rightBottomColor: Int
    ) {
        renderTextureQuad(
            matrices,
            texture,
            x,
            y,
            x + width,
            y + height,
            u,
            v,
            regionWidth,
            regionHeight,
            textureWidth,
            textureHeight,
            leftTopColor,
            leftBottomColor,
            rightTopColor,
            rightBottomColor
        )
    }

    fun renderTextureRect(
        matrices: Matrix3x2fStack,
        texture: Identifier,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        u: Float,
        v: Float,
        regionWidth: Float,
        regionHeight: Float,
        textureWidth: Float,
        textureHeight: Float
    ) {
        renderTextureQuad(
            matrices,
            texture,
            x,
            y,
            x + width,
            y + height,
            u,
            v,
            regionWidth,
            regionHeight,
            textureWidth,
            textureHeight
        )
    }

    // -------------------- Utils --------------------


    fun isHovered(mouseX: Double, mouseY: Double, x: Double, y: Double, width: Double, height: Double): Boolean {
        return mouseX >= x && mouseX - width <= x && mouseY >= y && mouseY - height <= y
    }

    fun scrollAnimate(endPoint: Float, current: Float, speed0: Float): Float {
        var speed = speed0
        val shouldContinueAnimation = endPoint > current
        if (speed < 0.0f) {
            speed = 0.0f
        } else if (speed > 1.0f) {
            speed = 1.0f
        }
        val dif = max(endPoint, current) - min(endPoint, current)
        val factor = dif * speed
        return current + if (shouldContinueAnimation) factor else -factor
    }

    fun injectAlpha(color: Color, alpha: Int): Color {
        return Color(color.red, color.green, color.blue, alpha.coerceIn(0, 255))
    }

    fun TwoColoreffect(cl1: Color, cl2: Color, speed: Double): Color {
        val thing = speed / 4.0 % 1.0
        val `val` = Mth.clamp(sin(Math.PI * 6 * thing).toFloat() / 2.0f + 0.5f, 0.0f, 1.0f)
        return Color(
            lerp(cl1.red.toFloat() / 255.0f, cl2.red.toFloat() / 255.0f, `val`),
            lerp(cl1.green.toFloat() / 255.0f, cl2.green.toFloat() / 255.0f, `val`),
            lerp(cl1.blue.toFloat() / 255.0f, cl2.blue.toFloat() / 255.0f, `val`)
        )
    }

    fun lerp(a: Float, b: Float, f: Float): Float {
        return a + f * (b - a)
    }

    fun astolfo(yDist: Float, yTotal: Float, saturation: Float, speedt: Float): Color {
        var hue: Float
        val speed = 1800.0f
        hue = (System.currentTimeMillis() % speed.toInt().toLong()).toFloat() + (yTotal - yDist) * speedt
        while (hue > speed) {
            hue -= speed
        }
        if (speed.let { hue /= it; hue }.toDouble() > 0.5) {
            hue = 0.5f - (hue - 0.5f)
        }
        return Color.getHSBColor(0.5f.let { hue += it; hue }, saturation, 1.0f)
    }

    fun astolfo(clickgui: Boolean, yOffset: Int): Color {
        val speed = (if (clickgui) 35 * 100 else 30 * 100).toFloat()
        var hue = (System.currentTimeMillis() % speed.toInt() + yOffset).toFloat()
        if (hue > speed) {
            hue -= speed
        }
        hue /= speed
        if (hue > 0.5f) {
            hue = 0.5f - (hue - 0.5f)
        }
        hue += 0.5f
        return Color.getHSBColor(hue, 0.4f, 1f)
    }


    fun getColor2(hex: Int, alpha: Int): Color {
        val f1 = (hex shr 16 and 255).toFloat() / 255.0f
        val f2 = (hex shr 8 and 255).toFloat() / 255.0f
        val f3 = (hex and 255).toFloat() / 255.0f
        return Color((f1 * 255f).toInt(), (f2 * 255f).toInt(), (f3 * 255f).toInt(), alpha)
    }

    fun rainbow(delay: Int, saturation: Float, brightness: Float): Color {
        var rainbow = ceil(((System.currentTimeMillis() + delay) / 16f).toDouble())
        rainbow %= 360.0
        return Color.getHSBColor((rainbow / 360).toFloat(), saturation, brightness)
    }

    fun fadeColor(startColor: Int, endColor: Int, progress: Float): Int {
        var progress = progress
        if (progress > 1) {
            progress = 1 - progress % 1
        }
        return fade(startColor, endColor, progress)
    }

    fun fade(startColor: Int, endColor: Int, progress: Float): Int {
        val invert = 1.0f - progress
        val r = ((startColor shr 16 and 0xFF) * invert + (endColor shr 16 and 0xFF) * progress).toInt()
        val g = ((startColor shr 8 and 0xFF) * invert + (endColor shr 8 and 0xFF) * progress).toInt()
        val b = ((startColor and 0xFF) * invert + (endColor and 0xFF) * progress).toInt()
        val a = ((startColor shr 24 and 0xFF) * invert + (endColor shr 24 and 0xFF) * progress).toInt()
        return a and 0xFF shl 24 or (r and 0xFF shl 16) or (g and 0xFF shl 8) or (b and 0xFF)
    }

    fun skyRainbow(speed: Int, index: Int): Color {
        var angle = ((System.currentTimeMillis() / speed + index) % 360).toInt()
        val hue = angle / 360f
        return Color.getHSBColor(if ((360.0.also { angle %= it.toInt() } / 360.0).toFloat()
                .toDouble() < 0.5) -(angle / 360.0).toFloat() else (angle / 360.0).toFloat(), 0.5f, 1.0f)
    }

    fun fade(color: Color, delay: Int): Int {
        val hsb = FloatArray(3)
        Color.RGBtoHSB(color.red, color.green, color.blue, hsb)
        var brightness = abs((System.currentTimeMillis() % 2000L + delay).toFloat() / 1000.0f % 2f - 1.0f)
        brightness = 0.5f + 0.5f * brightness
        hsb[2] = brightness % 2.0f
        return Color.HSBtoRGB(hsb[0], hsb[1], hsb[2])
    }

    fun fade(speed: Int, index: Int, color: Color, alpha: Float): Color {
        val hsb = Color.RGBtoHSB(color.red, color.green, color.blue, null)
        var angle = ((System.currentTimeMillis() / speed + index) % 360).toInt()
        angle = (if (angle > 180) 360 - angle else angle) + 180
        val colorHSB = Color(Color.HSBtoRGB(hsb[0], hsb[1], angle / 360f))
        return Color(colorHSB.red, colorHSB.green, colorHSB.blue, max(0, min(255, (alpha * 255).toInt())))
    }

    fun getColor(color: Color, alpha: Int): Color {
        return Color(color.red, color.green, color.blue, alpha)
    }

    fun getAnalogousColor(color: Color): Color {
        val hsb = Color.RGBtoHSB(color.red, color.green, color.blue, null)
        val degree = 0.84f
        val newHueSubtracted = hsb[0] - degree
        return Color(Color.HSBtoRGB(newHueSubtracted, hsb[1], hsb[2]))
    }

    fun applyOpacity(color: Color, opacity: Float): Color {
        var opacity = opacity
        opacity = min(1f, max(0f, opacity))
        return Color(color.red, color.green, color.blue, (color.alpha * opacity).toInt())
    }

    fun applyOpacity(color_int: Int, opacity: Float): Int {
        var opacity = opacity
        opacity = min(1f, max(0f, opacity))
        val color = Color(color_int, true)
        return Color(color.red, color.green, color.blue, (color.alpha * opacity).toInt()).rgb
    }

    fun darker(color: Color, FACTOR: Float): Color {
        return Color(
            max((color.red * FACTOR).toInt(), 0),
            max((color.green * FACTOR).toInt(), 0),
            max((color.blue * FACTOR).toInt(), 0),
            color.alpha
        )
    }

    fun rainbow(speed: Int, index: Int, saturation: Float, brightness: Float, opacity: Float): Color {
        val angle = ((System.currentTimeMillis() / speed + index) % 360).toInt()
        val hue = angle / 360f
        val color = Color(Color.HSBtoRGB(hue, saturation, brightness))
        return Color(
            color.red, color.green, color.blue, 0.coerceAtLeast(255.coerceAtMost((opacity * 255).toInt()))
        )
    }

    fun interpolateColorsBackAndForth(speed: Int, index: Int, start: Color, end: Color, trueColor: Boolean): Color {
        var angle = ((System.currentTimeMillis() / speed + index) % 360).toInt()
        angle = (if (angle >= 180) 360 - angle else angle) * 2
        return if (trueColor) interpolateColorHue(start, end, angle / 360f) else interpolateColorC(
            start, end, angle / 360f
        )
    }

    fun interpolateColor(color1: Color, color2: Color, amount: Float): Int {
        var amount = amount
        amount = min(1f, max(0f, amount))
        return interpolateColorC(color1, color2, amount).rgb
    }

    fun interpolateColor(color1: Int, color2: Int, amount: Float): Int {
        var amount = amount
        amount = min(1f, max(0f, amount))
        val cColor1 = Color(color1, true)
        val cColor2 = Color(color2, true)
        return interpolateColorC(cColor1, cColor2, amount).rgb
    }

    fun interpolateColorC(color1: Color, color2: Color, amount: Float): Color {
        var amount = amount
        amount = min(1f, max(0f, amount))
        return Color(
            interpolateInt(color1.red, color2.red, amount.toDouble()),
            interpolateInt(color1.green, color2.green, amount.toDouble()),
            interpolateInt(color1.blue, color2.blue, amount.toDouble()),
            interpolateInt(color1.alpha, color2.alpha, amount.toDouble())
        )
    }

    fun interpolateColorHue(color1: Color, color2: Color, amount: Float): Color {
        var amount = amount
        amount = min(1f, max(0f, amount))
        val color1HSB = Color.RGBtoHSB(color1.red, color1.green, color1.blue, null)
        val color2HSB = Color.RGBtoHSB(color2.red, color2.green, color2.blue, null)
        val resultColor = Color.getHSBColor(
            interpolateFloat(color1HSB[0], color2HSB[0], amount.toDouble()),
            interpolateFloat(color1HSB[1], color2HSB[1], amount.toDouble()),
            interpolateFloat(color1HSB[2], color2HSB[2], amount.toDouble())
        )
        return Color(
            resultColor.red,
            resultColor.green,
            resultColor.blue,
            interpolateInt(color1.alpha, color2.alpha, amount.toDouble())
        )
    }

    fun interpolate(oldValue: Double, newValue: Double, interpolationValue: Double): Double {
        return oldValue + (newValue - oldValue) * interpolationValue
    }

    fun interpolateFloat(oldValue: Float, newValue: Float, interpolationValue: Double): Float {
        return interpolate(oldValue.toDouble(), newValue.toDouble(), interpolationValue.toFloat().toDouble()).toFloat()
    }

    fun interpolateInt(oldValue: Int, newValue: Int, interpolationValue: Double): Int {
        return interpolate(oldValue.toDouble(), newValue.toDouble(), interpolationValue.toFloat().toDouble()).toInt()
    }

    class Rectangle(var x: Float, var y: Float, var x1: Float, var y1: Float) {

        fun contains(x: Float, y: Float): Boolean {
            return x in this.x..this.x1 && y in this.y..this.y1
        }

        fun contains(x: Double, y: Double): Boolean {
            return contains(x.toFloat(), y.toFloat())
        }
    }

    fun drawRectGradient(
        matrices: Matrix3x2fStack,
        x: Float,
        y: Float,
        width: Float,
        height: Float,
        leftBottomColor: Color,
        leftTopColor: Color,
        rightBottomColor: Color,
        rightTopColor: Color
    ) {
        renderRect(matrices, x, y, width, height, leftTopColor.rgb, leftBottomColor.rgb, rightTopColor.rgb, rightBottomColor.rgb)
    }

    class BlurredShadow(bufferedImage: BufferedImage) {
        val id = Texture("texture/remote/" + RandomStringUtils.randomAlphanumeric(16))

        init {
            registerBufferedImageTexture(id, bufferedImage)
        }

    }
}
