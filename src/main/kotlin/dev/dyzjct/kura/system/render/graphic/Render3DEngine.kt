package dev.dyzjct.kura.system.render.graphic

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.blaze3d.vertex.VertexConsumer
import dev.dyzjct.kura.system.render.graphic.mask.DirectionMask
import dev.dyzjct.kura.system.render.pipeline.KuraRenderPipeline
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import dev.dyzjct.kura.util.interfaces.tickDelta
import net.minecraft.client.Minecraft
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3f
import org.joml.Vector4f
import java.awt.Color
import kotlin.math.cos
import kotlin.math.sin

object Render3DEngine : MinecraftWrapper {
    var lastProjMat = Matrix4f()
    var lastModMat = Matrix4f()
    var lastWorldSpaceMatrix = Matrix4f()

    fun appendFilledBox(
        bufferBuilder: VertexConsumer,
        stack: PoseStack,
        box: AABB,
        c: Color,
        sides: Int = DirectionMask.ALL,
        cameraPos: Vec3 = mc.gameRenderer.mainCamera().position()
    ) {
        if (sides and DirectionMask.ALL == 0 || c.alpha == 0) return
        val minX = (box.minX - cameraPos.x).toFloat()
        val minY = (box.minY - cameraPos.y).toFloat()
        val minZ = (box.minZ - cameraPos.z).toFloat()
        val maxX = (box.maxX - cameraPos.x).toFloat()
        val maxY = (box.maxY - cameraPos.y).toFloat()
        val maxZ = (box.maxZ - cameraPos.z).toFloat()
        val matrix = stack.last().pose()
        val rgb = c.rgb
        if (sides and DirectionMask.DOWN != 0) {
            bufferBuilder.addVertex(matrix, minX, minY, minZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, maxX, minY, minZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, maxX, minY, maxZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, minX, minY, maxZ).setColor(rgb)
        }
        if (sides and DirectionMask.NORTH != 0) {
            bufferBuilder.addVertex(matrix, minX, minY, minZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, minX, maxY, minZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, maxX, maxY, minZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, maxX, minY, minZ).setColor(rgb)
        }
        if (sides and DirectionMask.EAST != 0) {
            bufferBuilder.addVertex(matrix, maxX, minY, minZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, maxX, maxY, minZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, maxX, maxY, maxZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, maxX, minY, maxZ).setColor(rgb)
        }
        if (sides and DirectionMask.SOUTH != 0) {
            bufferBuilder.addVertex(matrix, minX, minY, maxZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, maxX, minY, maxZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, maxX, maxY, maxZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, minX, maxY, maxZ).setColor(rgb)
        }
        if (sides and DirectionMask.WEST != 0) {
            bufferBuilder.addVertex(matrix, minX, minY, minZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, minX, minY, maxZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, minX, maxY, maxZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, minX, maxY, minZ).setColor(rgb)
        }
        if (sides and DirectionMask.UP != 0) {
            bufferBuilder.addVertex(matrix, minX, maxY, minZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, minX, maxY, maxZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, maxX, maxY, maxZ).setColor(rgb)
            bufferBuilder.addVertex(matrix, maxX, maxY, minZ).setColor(rgb)
        }
    }

    fun drawFilledBox(stack: PoseStack, box: AABB, c: Color, sides: Int = DirectionMask.ALL, through: Boolean = true) {
        KuraRenderPipeline.submitFilledBox(box, c, sides, through)
    }

    fun drawTextIn3D(text: String, pos: Vec3, offX: Double, offY: Double, textOffset: Double, color: Color) {
        KuraRenderPipeline.submitLabel(text, pos, Vec3(offX, offY - 0.1, -0.01), textOffset.toFloat(), color)
    }

    fun worldSpaceToScreenSpace(pos: Vec3): Vec3 {
        val camera = ProjectionUtils.projectPos
        val clip = Vector4f((pos.x - camera.x).toFloat(), (pos.y - camera.y).toFloat(), (pos.z - camera.z).toFloat(), 1f)
        lastWorldSpaceMatrix.transform(clip)
        lastModMat.transform(clip)
        lastProjMat.transform(clip)
        if (!clip.isFinite || clip.w <= 0f) return Vec3(0.0, 0.0, -1.0)
        return Vec3(
            (clip.x / clip.w + 1f) * 0.5 * mc.window.width / mc.window.guiScale,
            (1f - clip.y / clip.w) * 0.5 * mc.window.height / mc.window.guiScale,
            (clip.z / clip.w + 1f) * 0.5
        )
    }

    fun drawFilledFadeBox(stack: PoseStack, box: AABB, c: Color, c1: Color, through: Boolean = true) {
        KuraRenderPipeline.submitFadeBox(box, c, c1, through)
    }

    fun appendBoxOutline(
        buffer: VertexConsumer,
        matrices: PoseStack,
        box: AABB,
        color: Color,
        cameraPos: Vec3 = mc.gameRenderer.mainCamera().position()
    ) {
        if (color.alpha == 0) return
        val x1 = (box.minX - cameraPos.x).toFloat()
        val y1 = (box.minY - cameraPos.y).toFloat()
        val z1 = (box.minZ - cameraPos.z).toFloat()
        val x2 = (box.maxX - cameraPos.x).toFloat()
        val y2 = (box.maxY - cameraPos.y).toFloat()
        val z2 = (box.maxZ - cameraPos.z).toFloat()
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
    }

    fun appendLine(
        buffer: VertexConsumer,
        stack: PoseStack,
        start: Vec3,
        end: Vec3,
        color: Color,
        cameraPos: Vec3 = mc.gameRenderer.mainCamera().position()
    ) {
        if (color.alpha == 0 || start == end) return
        vertexLine(
            stack,
            buffer,
            (start.x - cameraPos.x).toFloat(), (start.y - cameraPos.y).toFloat(), (start.z - cameraPos.z).toFloat(),
            (end.x - cameraPos.x).toFloat(), (end.y - cameraPos.y).toFloat(), (end.z - cameraPos.z).toFloat(),
            color
        )
    }

    fun drawBoxOutline(box0: AABB, color: Color, lineWidth: Float, through: Boolean = true) {
        if (lineWidth <= 0f || color.alpha == 0) return
        KuraRenderPipeline.submitBoxOutline(box0, color, through, lineWidth)
    }

    fun drawBottomOutline(box0: AABB, color: Color, lineWidth: Float, through: Boolean = true) {
        if (lineWidth <= 0f || color.alpha == 0) return
        val y = box0.minY
        KuraRenderPipeline.submitLine(Vec3(box0.minX, y, box0.minZ), Vec3(box0.maxX, y, box0.minZ), color, through, lineWidth)
        KuraRenderPipeline.submitLine(Vec3(box0.maxX, y, box0.minZ), Vec3(box0.maxX, y, box0.maxZ), color, through, lineWidth)
        KuraRenderPipeline.submitLine(Vec3(box0.maxX, y, box0.maxZ), Vec3(box0.minX, y, box0.maxZ), color, through, lineWidth)
        KuraRenderPipeline.submitLine(Vec3(box0.minX, y, box0.maxZ), Vec3(box0.minX, y, box0.minZ), color, through, lineWidth)
    }

    fun vertexLine(
        matrices: PoseStack,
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
        val model = matrices.last().pose()
        val normalVec = getNormal(x1, y1, z1, x2, y2, z2)
        vertexConsumer.addVertex(model, x1, y1, z1)
            .setColor(lineColor.red, lineColor.green, lineColor.blue, lineColor.alpha)
            .setNormal(matrices.last(), normalVec.x(), normalVec.y(), normalVec.z())
        vertexConsumer.addVertex(model, x2, y2, z2)
            .setColor(lineColor.red, lineColor.green, lineColor.blue, lineColor.alpha)
            .setNormal(matrices.last(), normalVec.x(), normalVec.y(), normalVec.z())
    }

    fun drawLine(stack: PoseStack, start: Vec3, end: Vec3, color: Color, lineWidth: Float, through: Boolean = true) {
        if (lineWidth <= 0f || color.alpha == 0 || start == end) return
        KuraRenderPipeline.submitLine(start, end, color, through, lineWidth)
    }

    fun getNormal(x1: Float, y1: Float, z1: Float, x2: Float, y2: Float, z2: Float): Vector3f {
        val xNormal = x2 - x1
        val yNormal = y2 - y1
        val zNormal = z2 - z1
        val normalSqrt = Mth.sqrt(xNormal * xNormal + yNormal * yNormal + zNormal * zNormal)
        return if (normalSqrt > 0f) Vector3f(xNormal / normalSqrt, yNormal / normalSqrt, zNormal / normalSqrt) else Vector3f(0f, 1f, 0f)
    }

    fun matrixFrom(x: Double, y: Double, z: Double): PoseStack {
        val matrices = PoseStack()
        val camera = Minecraft.getInstance().gameRenderer.mainCamera()
        matrices.rotate(camera.rotation().conjugate(Quaternionf()))
        matrices.translate(x - camera.position().x, y - camera.position().y, z - camera.position().z)
        return matrices
    }

    fun drawSphere(matrix: PoseStack, entity: Entity, radius: Float, height: Float, lineWidth: Float, color: Color) {
        if (!radius.isFinite() || radius <= 0f || lineWidth <= 0f || color.alpha == 0) return
        val x = Mth.lerp(mc.tickDelta.toDouble(), entity.xOld, entity.x)
        val y = Mth.lerp(mc.tickDelta.toDouble(), entity.yOld, entity.y) + height
        val z = Mth.lerp(mc.tickDelta.toDouble(), entity.zOld, entity.z)
        val pix2 = Math.PI * 2.0
        var prev = Vec3(x + radius, y, z)
        for (i in 1..90) {
            val angle = i * pix2 / 90.0
            val next = Vec3(x + radius * cos(angle), y, z + radius * sin(angle))
            KuraRenderPipeline.submitLine(prev, next, color, width = lineWidth)
            prev = next
        }
    }
}
