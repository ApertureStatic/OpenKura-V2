package dev.dyzjct.kura.system.render.graphic

import com.mojang.blaze3d.systems.RenderSystem
import dev.dyzjct.kura.system.render.graphic.mask.DirectionMask
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import dev.dyzjct.kura.util.interfaces.tickDelta
import net.minecraft.client.MinecraftClient
import net.minecraft.client.render.*
import net.minecraft.client.util.math.MatrixStack
import net.minecraft.entity.Entity
import net.minecraft.util.math.Box
import net.minecraft.util.math.MathHelper
import net.minecraft.util.math.Vec3d
import org.joml.Quaternionf
import org.joml.Matrix4f
import org.joml.Vector3f
import org.joml.Vector4f
import org.lwjgl.opengl.GL11
import java.awt.Color
import kotlin.math.cos
import kotlin.math.sin

object Render3DEngine : MinecraftWrapper {
    var lastProjMat = Matrix4f()
    var lastModMat = Matrix4f()
    var lastWorldSpaceMatrix = Matrix4f()
    fun drawFilledBox(stack: MatrixStack, box: Box, c: Color, sides: Int = DirectionMask.ALL, through: Boolean = true) = withRenderState(through) {
        if (sides and DirectionMask.ALL == 0 || c.alpha == 0) return@withRenderState
        val minX = (box.minX - mc.gameRenderer.camera.pos.getX()).toFloat()
        val minY = (box.minY - mc.gameRenderer.camera.pos.getY()).toFloat()
        val minZ = (box.minZ - mc.gameRenderer.camera.pos.getZ()).toFloat()
        val maxX = (box.maxX - mc.gameRenderer.camera.pos.getX()).toFloat()
        val maxY = (box.maxY - mc.gameRenderer.camera.pos.getY()).toFloat()
        val maxZ = (box.maxZ - mc.gameRenderer.camera.pos.getZ()).toFloat()
        RenderSystem.enableBlend()
        RenderSystem.defaultBlendFunc()
        RenderSystem.setShader { GameRenderer.getPositionColorProgram() }
        val bufferBuilder = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR)
        if (sides and DirectionMask.DOWN != 0) {
            bufferBuilder.vertex(stack.peek().positionMatrix, minX, minY, minZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, maxX, minY, minZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, maxX, minY, maxZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, minX, minY, maxZ).color(c.rgb)
        }
        if (sides and DirectionMask.NORTH != 0) {
            bufferBuilder.vertex(stack.peek().positionMatrix, minX, minY, minZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, minX, maxY, minZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, maxX, maxY, minZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, maxX, minY, minZ).color(c.rgb)
        }
        if (sides and DirectionMask.EAST != 0) {
            bufferBuilder.vertex(stack.peek().positionMatrix, maxX, minY, minZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, maxX, maxY, minZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, maxX, maxY, maxZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, maxX, minY, maxZ).color(c.rgb)
        }
        if (sides and DirectionMask.SOUTH != 0) {
            bufferBuilder.vertex(stack.peek().positionMatrix, minX, minY, maxZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, maxX, minY, maxZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, maxX, maxY, maxZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, minX, maxY, maxZ).color(c.rgb)
        }
        if (sides and DirectionMask.WEST != 0) {
            bufferBuilder.vertex(stack.peek().positionMatrix, minX, minY, minZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, minX, minY, maxZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, minX, maxY, maxZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, minX, maxY, minZ).color(c.rgb)
        }
        if (sides and DirectionMask.UP != 0) {
            bufferBuilder.vertex(stack.peek().positionMatrix, minX, maxY, minZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, minX, maxY, maxZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, maxX, maxY, maxZ).color(c.rgb)
            bufferBuilder.vertex(stack.peek().positionMatrix, maxX, maxY, minZ).color(c.rgb)
        }
        BufferRenderer.drawWithGlobalProgram(bufferBuilder.end())
        RenderSystem.disableBlend()
    }

    fun drawTextIn3D(text: String, pos: Vec3d, offX: Double, offY: Double, textOffset: Double, color: Color) = withRenderState {
        val matrices = matrixFrom(pos.x, pos.y, pos.z)
        matrices.multiply(mc.gameRenderer.camera.rotation)
        matrices.translate(offX, offY - 0.1, -0.01)
        matrices.scale(0.025f, -0.025f, 0.025f)
        FontRenderers.default.drawCenteredString(matrices, text, textOffset, 0.0, color.rgb)
    }

    fun worldSpaceToScreenSpace(pos: Vec3d): Vec3d {
        val camera = ProjectionUtils.projectPos
        val clip = Vector4f((pos.x - camera.x).toFloat(), (pos.y - camera.y).toFloat(), (pos.z - camera.z).toFloat(), 1f)
        lastWorldSpaceMatrix.transform(clip)
        lastModMat.transform(clip)
        lastProjMat.transform(clip)
        if (!clip.isFinite || clip.w <= 0f) return Vec3d(0.0, 0.0, -1.0)
        return Vec3d(
            (clip.x / clip.w + 1f) * 0.5 * mc.window.framebufferWidth / mc.window.scaleFactor,
            (1f - clip.y / clip.w) * 0.5 * mc.window.framebufferHeight / mc.window.scaleFactor,
            (clip.z / clip.w + 1f) * 0.5
        )
    }

    fun drawFilledFadeBox(stack: MatrixStack, box: Box, c: Color, c1: Color) = withRenderState {
        val minX = (box.minX - mc.gameRenderer.camera.pos.getX()).toFloat()
        val minY = (box.minY - mc.gameRenderer.camera.pos.getY()).toFloat()
        val minZ = (box.minZ - mc.gameRenderer.camera.pos.getZ()).toFloat()
        val maxX = (box.maxX - mc.gameRenderer.camera.pos.getX()).toFloat()
        val maxY = (box.maxY - mc.gameRenderer.camera.pos.getY()).toFloat()
        val maxZ = (box.maxZ - mc.gameRenderer.camera.pos.getZ()).toFloat()
        RenderSystem.enableBlend()
        RenderSystem.defaultBlendFunc()
        RenderSystem.setShader { GameRenderer.getPositionColorProgram() }
        val bufferBuilder = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR)
        bufferBuilder.vertex(stack.peek().positionMatrix, minX, minY, minZ).color(c.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, minX, maxY, minZ).color(c1.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, maxX, maxY, minZ).color(c1.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, maxX, minY, minZ).color(c.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, maxX, minY, minZ).color(c.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, maxX, maxY, minZ).color(c1.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, maxX, maxY, maxZ).color(c1.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, maxX, minY, maxZ).color(c.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, minX, minY, maxZ).color(c.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, maxX, minY, maxZ).color(c.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, maxX, maxY, maxZ).color(c1.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, minX, maxY, maxZ).color(c1.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, minX, minY, minZ).color(c.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, minX, minY, maxZ).color(c.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, minX, maxY, maxZ).color(c1.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, minX, maxY, minZ).color(c1.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, minX, maxY, minZ).color(c1.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, minX, maxY, maxZ).color(c1.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, maxX, maxY, maxZ).color(c1.rgb)
        bufferBuilder.vertex(stack.peek().positionMatrix, maxX, maxY, minZ).color(c1.rgb)
        BufferRenderer.drawWithGlobalProgram(bufferBuilder.end())
        RenderSystem.disableBlend()
    }

    fun drawBoxOutline(box0: Box, color: Color, lineWidth: Float, through: Boolean = true) = withRenderState(through) {
        if (lineWidth <= 0f || color.alpha == 0) return@withRenderState
        var box = box0
        setup()
        val matrices = matrixFrom(box.minX, box.minY, box.minZ)
        val tessellator = Tessellator.getInstance()
        RenderSystem.disableCull()
        RenderSystem.setShader { GameRenderer.getRenderTypeLinesProgram() }
        RenderSystem.lineWidth(lineWidth)
        val buffer = tessellator.begin(VertexFormat.DrawMode.LINES, VertexFormats.LINES)
        box = box.offset(Vec3d(box.minX, box.minY, box.minZ).negate())
        val x1 = box.minX.toFloat()
        val y1 = box.minY.toFloat()
        val z1 = box.minZ.toFloat()
        val x2 = box.maxX.toFloat()
        val y2 = box.maxY.toFloat()
        val z2 = box.maxZ.toFloat()
        vertexLine(matrices, buffer, x1, y1, z1, x2, y1, z1, color)
        vertexLine(matrices, buffer, x2, y1, z1, x2, y1, z2, color)
        vertexLine(matrices, buffer, x2, y1, z2, x1, y1, z2, color)
        vertexLine(matrices, buffer, x1, y1, z2, x1, y1, z1, color)
        vertexLine(matrices, buffer, x1, y1, z2, x1, y2, z2, color)
        vertexLine(matrices, buffer, x1, y1, z1, x1, y2, z1, color)
        vertexLine(matrices, buffer, x2, y1, z2, x2, y2, z2, color)
        vertexLine(matrices, buffer, x2, y1, z1, x2, y2, z1, color)
        vertexLine(matrices, buffer, x1, y2, z1, x2, y2, z1, color)
        vertexLine(matrices, buffer, x2, y2, z1, x2, y2, z2, color)
        vertexLine(matrices, buffer, x2, y2, z2, x1, y2, z2, color)
        vertexLine(matrices, buffer, x1, y2, z2, x1, y2, z1, color)
        buffer.endNullable()?.let(BufferRenderer::drawWithGlobalProgram)
        RenderSystem.enableCull()
        cleanup()
    }

    fun drawBottomOutline(box0: Box, color: Color, lineWidth: Float) = withRenderState {
        if (lineWidth <= 0f || color.alpha == 0) return@withRenderState
        var box = box0
        setup()
        val matrices = matrixFrom(box.minX, box.minY, box.minZ)
        val tessellator = Tessellator.getInstance()
        RenderSystem.disableCull()
        RenderSystem.setShader { GameRenderer.getRenderTypeLinesProgram() }
        RenderSystem.lineWidth(lineWidth)
        val buffer = tessellator.begin(VertexFormat.DrawMode.LINES, VertexFormats.LINES)
        box = box.offset(Vec3d(box.minX, box.minY, box.minZ).negate())
        val x1 = box.minX.toFloat()
        val y1 = box.minY.toFloat()
        val z1 = box.minZ.toFloat()
        val x2 = box.maxX.toFloat()
        val z2 = box.maxZ.toFloat()
        vertexLine(matrices, buffer, x1, y1, z1, x2, y1, z1, color)
        vertexLine(matrices, buffer, x2, y1, z1, x2, y1, z2, color)
        vertexLine(matrices, buffer, x2, y1, z2, x1, y1, z2, color)
        vertexLine(matrices, buffer, x1, y1, z2, x1, y1, z1, color)
        buffer.endNullable()?.let(BufferRenderer::drawWithGlobalProgram)
        RenderSystem.enableCull()
        cleanup()
    }

    fun vertexLine(
        matrices: MatrixStack,
        vertexConsumer: VertexConsumer,
        x1: Float,
        y1: Float,
        z1: Float,
        x2: Float,
        y2: Float,
        z2: Float,
        lineColor: Color
    ) {
        if (x1 == x2 && y1 == y2 && z1 == z2) return
        val model = matrices.peek().positionMatrix
        val normalVec = getNormal(x1, y1, z1, x2, y2, z2)
        vertexConsumer.vertex(model, x1, y1, z1).color(lineColor.red, lineColor.green, lineColor.blue, lineColor.alpha)
            .normal(matrices.peek(), normalVec.x(), normalVec.y(), normalVec.z())
        vertexConsumer.vertex(model, x2, y2, z2).color(lineColor.red, lineColor.green, lineColor.blue, lineColor.alpha)
            .normal(matrices.peek(), normalVec.x(), normalVec.y(), normalVec.z())
    }

    fun drawLine(stack: MatrixStack, start: Vec3d, end: Vec3d, color: Color, lineWidth: Float, through: Boolean = true) = withRenderState(through) {
        if (lineWidth <= 0f || color.alpha == 0 || start == end) return@withRenderState
        val camera = mc.gameRenderer.camera.pos
        RenderSystem.setShader { GameRenderer.getRenderTypeLinesProgram() }
        RenderSystem.lineWidth(lineWidth)
        val buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.LINES, VertexFormats.LINES)
        vertexLine(stack, buffer,
            (start.x - camera.x).toFloat(), (start.y - camera.y).toFloat(), (start.z - camera.z).toFloat(),
            (end.x - camera.x).toFloat(), (end.y - camera.y).toFloat(), (end.z - camera.z).toFloat(), color)
        buffer.endNullable()?.let(BufferRenderer::drawWithGlobalProgram)
    }

    fun getNormal(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float): Vector3f {
        val xNormal = x2 - x1
        val yNormal = y2 - y1
        val zNormal = z2 - z1
        val normalSqrt = MathHelper.sqrt(xNormal * xNormal + yNormal * yNormal + zNormal * zNormal)
        return if (normalSqrt > 0f) Vector3f(xNormal / normalSqrt, yNormal / normalSqrt, zNormal / normalSqrt) else Vector3f(0f, 1f, 0f)
    }

    fun matrixFrom(x: Double, y: Double, z: Double): MatrixStack {
        val matrices = MatrixStack()
        val camera = MinecraftClient.getInstance().gameRenderer.camera
        matrices.multiply(camera.rotation.conjugate(Quaternionf()))
        matrices.translate(x - camera.pos.x, y - camera.pos.y, z - camera.pos.z)
        return matrices
    }

    fun setup() {
        RenderSystem.enableBlend()
        RenderSystem.defaultBlendFunc()
    }

    fun cleanup() {
        RenderSystem.disableBlend()
    }

    fun drawSphere(matrix: MatrixStack, entity: Entity, radius: Float, height: Float, lineWidth: Float, color: Color) = withRenderState {
        if (!radius.isFinite() || radius <= 0f || lineWidth <= 0f || color.alpha == 0) return@withRenderState
        setup()
        val x = entity.lastRenderX + (entity.x - entity.lastRenderX) * mc.tickDelta - mc.gameRenderer.camera.pos.x
        val y = entity.lastRenderY + (entity.y - entity.lastRenderY) * mc.tickDelta - mc.gameRenderer.camera.pos.y
        val z = entity.lastRenderZ + (entity.z - entity.lastRenderZ) * mc.tickDelta - mc.gameRenderer.camera.pos.z
        val pix2 = Math.PI * 2.0
        val tessellator = Tessellator.getInstance()
        RenderSystem.setShader { GameRenderer.getPositionColorProgram() }
        RenderSystem.lineWidth(lineWidth)
        val bufferBuilder = tessellator.begin(VertexFormat.DrawMode.DEBUG_LINE_STRIP, VertexFormats.POSITION_COLOR)
        for (i in 0..180) {
            bufferBuilder.vertex(
                matrix.peek().positionMatrix,
                (x + radius * cos(i * pix2 / 180)).toFloat(),
                (y + height).toFloat(),
                (z + radius * sin(i * pix2 / 180)).toFloat()
            ).color(color.red, color.green, color.blue, color.alpha)
        }
        BufferRenderer.drawWithGlobalProgram(bufferBuilder.end())
        cleanup()
    }

    private inline fun withRenderState(through: Boolean = true, block: () -> Unit) {
        val depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST)
        val blend = GL11.glIsEnabled(GL11.GL_BLEND)
        val cull = GL11.glIsEnabled(GL11.GL_CULL_FACE)
        val depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)
        val lineWidth = RenderSystem.getShaderLineWidth()
        val shaderColor = RenderSystem.getShaderColor().copyOf()
        try {
            if (through) RenderSystem.disableDepthTest() else RenderSystem.enableDepthTest()
            RenderSystem.depthMask(false)
            RenderSystem.disableCull()
            RenderSystem.enableBlend()
            RenderSystem.defaultBlendFunc()
            RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
            block()
        } finally {
            if (depth) RenderSystem.enableDepthTest() else RenderSystem.disableDepthTest()
            if (blend) RenderSystem.enableBlend() else RenderSystem.disableBlend()
            if (cull) RenderSystem.enableCull() else RenderSystem.disableCull()
            RenderSystem.depthMask(depthMask)
            RenderSystem.lineWidth(lineWidth)
            RenderSystem.setShaderColor(shaderColor[0], shaderColor[1], shaderColor[2], shaderColor[3])
        }
    }

}
