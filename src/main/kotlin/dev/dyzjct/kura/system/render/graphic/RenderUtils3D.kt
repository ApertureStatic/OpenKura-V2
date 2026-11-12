package dev.dyzjct.kura.system.render.graphic

import com.mojang.blaze3d.platform.GlStateManager
import com.mojang.blaze3d.systems.RenderSystem
import dev.dyzjct.kura.KuraIdentifier
import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.RunGameLoopEvent
import dev.dyzjct.kura.event.events.render.Render3DEvent
import dev.dyzjct.kura.graphics.shaders.DrawShader
import dev.dyzjct.kura.graphics.shaders.DynamicVAO
import dev.dyzjct.kura.graphics.use
import dev.dyzjct.kura.system.render.graphic.mask.DirectionMask
import dev.dyzjct.kura.util.color.ColorRGB
import dev.dyzjct.kura.util.interfaces.tickDelta
import net.minecraft.client.render.BufferRenderer
import net.minecraft.client.render.Tessellator
import net.minecraft.client.render.VertexFormat
import net.minecraft.client.render.VertexFormats
import net.minecraft.client.util.math.MatrixStack
import net.minecraft.util.math.Box
import net.minecraft.util.math.Vec3d
import org.lwjgl.opengl.GL11.*
import org.lwjgl.opengl.GL11C.glDrawArrays
import org.lwjgl.opengl.GL32

object RenderUtils3D : AlwaysListening {
    var vertexSize = 0
    var translationX = 0.0
        private set
    var translationY = 0.0
        private set
    var translationZ = 0.0
        private set

    fun setTranslation(x: Double, y: Double, z: Double) {
        translationX = x
        translationY = y
        translationZ = z
    }

    fun resetTranslation() {
        translationX = 0.0
        translationY = 0.0
        translationZ = 0.0
    }

    fun drawBox(box: Box, color: ColorRGB, sides: Int) {
        if (sides and DirectionMask.DOWN != 0) {
            putVertex(box.minX, box.minY, box.maxZ, color)
            putVertex(box.minX, box.minY, box.minZ, color)
            putVertex(box.maxX, box.minY, box.minZ, color)
            putVertex(box.maxX, box.minY, box.maxZ, color)
        }

        if (sides and DirectionMask.UP != 0) {
            putVertex(box.minX, box.maxY, box.minZ, color)
            putVertex(box.minX, box.maxY, box.maxZ, color)
            putVertex(box.maxX, box.maxY, box.maxZ, color)
            putVertex(box.maxX, box.maxY, box.minZ, color)
        }

        if (sides and DirectionMask.NORTH != 0) {
            putVertex(box.minX, box.minY, box.minZ, color)
            putVertex(box.minX, box.maxY, box.minZ, color)
            putVertex(box.maxX, box.maxY, box.minZ, color)
            putVertex(box.maxX, box.minY, box.minZ, color)
        }

        if (sides and DirectionMask.SOUTH != 0) {
            putVertex(box.maxX, box.minY, box.maxZ, color)
            putVertex(box.maxX, box.maxY, box.maxZ, color)
            putVertex(box.minX, box.maxY, box.maxZ, color)
            putVertex(box.minX, box.minY, box.maxZ, color)
        }

        if (sides and DirectionMask.WEST != 0) {
            putVertex(box.minX, box.minY, box.maxZ, color)
            putVertex(box.minX, box.maxY, box.maxZ, color)
            putVertex(box.minX, box.maxY, box.minZ, color)
            putVertex(box.minX, box.minY, box.minZ, color)
        }

        if (sides and DirectionMask.EAST != 0) {
            putVertex(box.maxX, box.minY, box.minZ, color)
            putVertex(box.maxX, box.maxY, box.minZ, color)
            putVertex(box.maxX, box.maxY, box.maxZ, color)
            putVertex(box.maxX, box.minY, box.maxZ, color)
        }
    }

    fun drawLineTo(position: Vec3d, color: ColorRGB) {
        putVertex(camPos.x, camPos.y, camPos.z, color)
        putVertex(position.x, position.y, position.z, color)
    }

    fun drawOutline(box: Box, color: ColorRGB) {
        putVertex(box.minX, box.maxY, box.minZ, color)
        putVertex(box.maxX, box.maxY, box.minZ, color)
        putVertex(box.maxX, box.maxY, box.minZ, color)
        putVertex(box.maxX, box.maxY, box.maxZ, color)
        putVertex(box.maxX, box.maxY, box.maxZ, color)
        putVertex(box.minX, box.maxY, box.maxZ, color)
        putVertex(box.minX, box.maxY, box.maxZ, color)
        putVertex(box.minX, box.maxY, box.minZ, color)

        putVertex(box.minX, box.minY, box.minZ, color)
        putVertex(box.maxX, box.minY, box.minZ, color)
        putVertex(box.maxX, box.minY, box.minZ, color)
        putVertex(box.maxX, box.minY, box.maxZ, color)
        putVertex(box.maxX, box.minY, box.maxZ, color)
        putVertex(box.minX, box.minY, box.maxZ, color)
        putVertex(box.minX, box.minY, box.maxZ, color)
        putVertex(box.minX, box.minY, box.minZ, color)

        putVertex(box.minX, box.minY, box.minZ, color)
        putVertex(box.minX, box.maxY, box.minZ, color)
        putVertex(box.maxX, box.minY, box.minZ, color)
        putVertex(box.maxX, box.maxY, box.minZ, color)
        putVertex(box.maxX, box.minY, box.maxZ, color)
        putVertex(box.maxX, box.maxY, box.maxZ, color)
        putVertex(box.minX, box.minY, box.maxZ, color)
        putVertex(box.minX, box.maxY, box.maxZ, color)
    }

    fun putVertex(posX: Double, posY: Double, posZ: Double, color: ColorRGB) {
        DynamicVAO.buffer.apply {
            putFloat((posX + translationX).toFloat())
            putFloat((posY + translationY).toFloat())
            putFloat((posZ + translationZ).toFloat())
            put(color.r.toByte())
            put(color.g.toByte())
            put(color.b.toByte())
            put(color.a.toByte())
        }
        vertexSize++
    }

    fun draw(mode: Int) {
        if (vertexSize == 0) return

        NiggerShader.use {
            updateProjectionMatrix(Render3DEngine.lastProjMat)
            updateModelViewMatrix(org.joml.Matrix4f(Render3DEngine.lastModMat).mul(Render3DEngine.lastWorldSpaceMatrix))
            try {
                DynamicVAO.POS3_COLOR.upload(vertexSize)
                DynamicVAO.POS3_COLOR.useVao {
                    if (mode == GL_QUADS) {
                        for (start in 0 until vertexSize step 4) glDrawArrays(GL_TRIANGLE_FAN, start, 4)
                    } else {
                        glDrawArrays(mode, 0, vertexSize)
                    }
                }
            } finally {
                vertexSize = 0
                DynamicVAO.buffer.clear()
            }
        }
    }

    object NiggerShader : DrawShader(
        KuraIdentifier("shaders/pos3color.vsh"), KuraIdentifier("shaders/pos3color.fsh")
    ) {

        fun drawBox(stack: MatrixStack, box: Box, color: ColorRGB, sides: Int) = use {
            updateMatrix()
            Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION_COLOR).apply {
                if (sides and DirectionMask.DOWN != 0) {
                    vertex(
                        stack.peek().positionMatrix, box.minX.toFloat(), box.minY.toFloat(), box.maxZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.minX.toFloat(), box.minY.toFloat(), box.minZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.maxX.toFloat(), box.minY.toFloat(), box.minZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.maxX.toFloat(), box.minY.toFloat(), box.maxZ.toFloat()
                    ).color(color.toArgb())
                }

                if (sides and DirectionMask.UP != 0) {
                    vertex(
                        stack.peek().positionMatrix, box.minX.toFloat(), box.maxY.toFloat(), box.minZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.minX.toFloat(), box.maxY.toFloat(), box.maxZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.maxX.toFloat(), box.maxY.toFloat(), box.maxZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.maxX.toFloat(), box.maxY.toFloat(), box.minZ.toFloat()
                    ).color(color.toArgb())
                }

                if (sides and DirectionMask.NORTH != 0) {
                    vertex(
                        stack.peek().positionMatrix, box.minX.toFloat(), box.minY.toFloat(), box.minZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.minX.toFloat(), box.maxY.toFloat(), box.minZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.maxX.toFloat(), box.maxY.toFloat(), box.minZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.maxX.toFloat(), box.minY.toFloat(), box.minZ.toFloat()
                    ).color(color.toArgb())
                }

                if (sides and DirectionMask.SOUTH != 0) {
                    vertex(
                        stack.peek().positionMatrix, box.maxX.toFloat(), box.minY.toFloat(), box.maxZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.maxX.toFloat(), box.maxY.toFloat(), box.maxZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.minX.toFloat(), box.maxY.toFloat(), box.maxZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.minX.toFloat(), box.minY.toFloat(), box.maxZ.toFloat()
                    ).color(color.toArgb())
                }

                if (sides and DirectionMask.WEST != 0) {
                    vertex(
                        stack.peek().positionMatrix, box.minX.toFloat(), box.minY.toFloat(), box.maxZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.minX.toFloat(), box.maxY.toFloat(), box.maxZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.minX.toFloat(), box.maxY.toFloat(), box.minZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.minX.toFloat(), box.minY.toFloat(), box.minZ.toFloat()
                    ).color(color.toArgb())
                }

                if (sides and DirectionMask.EAST != 0) {
                    vertex(
                        stack.peek().positionMatrix, box.maxX.toFloat(), box.minY.toFloat(), box.minZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.maxX.toFloat(), box.maxY.toFloat(), box.minZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.maxX.toFloat(), box.maxY.toFloat(), box.maxZ.toFloat()
                    ).color(color.toArgb())
                    vertex(
                        stack.peek().positionMatrix, box.maxX.toFloat(), box.minY.toFloat(), box.maxZ.toFloat()
                    ).color(color.toArgb())
                }
                BufferRenderer.draw(end())
            }
        }

    }

    fun prepareGL(matrix: MatrixStack) {
        matrix.push()
        RenderSystem.lineWidth(1f)
        glEnable(GL_LINE_SMOOTH)
        glEnable(GL32.GL_DEPTH_CLAMP)
        glHint(GL_LINE_SMOOTH_HINT, GL_NICEST)
        //GlStateManager.shadeModel(GL_SMOOTH)
        GlStateManager._enableBlend()
        RenderSystem.defaultBlendFunc()
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
        GlStateManager._depthMask(false)
    }

    fun releaseGL(matrix: MatrixStack) {
        GlStateManager._enableDepthTest()
        RenderSystem.enableCull()
        GlStateManager._disableBlend()
        GlStateManager._depthMask(true)
        glDisable(GL32.GL_DEPTH_CLAMP)
        glDisable(GL_LINE_SMOOTH)
        RenderSystem.setShaderColor(1f, 1f, 1f, 1f)
        RenderSystem.lineWidth(1f)
        matrix.pop()
    }

    @JvmStatic
    var partialTicks = 0.0f
        private set
    var camPos: Vec3d = Vec3d.ZERO
        private set

    init {
        safeEventListener<RunGameLoopEvent.Tick> {
            partialTicks = mc.tickDelta
        }

        safeEventListener<Render3DEvent>(Int.MAX_VALUE, true) {
            partialTicks = it.tickDelta
            camPos = mc.gameRenderer.camera.pos
            setTranslation(-camPos.x, -camPos.y, -camPos.z)
        }
    }
}
