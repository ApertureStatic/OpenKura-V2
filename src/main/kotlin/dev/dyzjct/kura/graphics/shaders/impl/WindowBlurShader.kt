package dev.dyzjct.kura.graphics.shaders.impl

import com.mojang.blaze3d.systems.RenderSystem
import dev.dyzjct.kura.KuraIdentifier
import dev.dyzjct.kura.graphics.shaders.DrawShader
import dev.dyzjct.kura.graphics.use
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gl.SimpleFramebuffer
import net.minecraft.client.render.BufferRenderer
import net.minecraft.client.render.Tessellator
import net.minecraft.client.render.VertexFormat
import net.minecraft.client.render.VertexFormats
import org.lwjgl.opengl.GL20.*

object WindowBlurShader : MinecraftWrapper {
    private val pass1 = Pass(KuraIdentifier("shaders/window/windowblurh.vsh"))
    private val pass2 = Pass(KuraIdentifier("shaders/window/windowblurv.vsh"))
    private var intermediate: SimpleFramebuffer? = null

    fun render(width: Double, height: Double) = render(0.0, 0.0, width, height)

    fun render(x1: Double, y1: Double, x2: Double, y2: Double) {
        val main = mc.framebuffer
        if (x2 <= x1 || y2 <= y1 || main.textureWidth <= 0 || main.textureHeight <= 0) return
        val depth = glIsEnabled(GL_DEPTH_TEST)
        val blend = glIsEnabled(GL_BLEND)
        val cull = glIsEnabled(GL_CULL_FACE)
        val scissor = glIsEnabled(GL_SCISSOR_TEST)
        val depthMask = glGetBoolean(GL_DEPTH_WRITEMASK)
        val texture = RenderSystem.getShaderTexture(0)
        try {
            val target = intermediate ?: SimpleFramebuffer(main.textureWidth, main.textureHeight, false, MinecraftClient.IS_SYSTEM_MAC).also {
                intermediate = it
            }
            if (target.textureWidth != main.textureWidth || target.textureHeight != main.textureHeight) {
                target.resize(main.textureWidth, main.textureHeight, MinecraftClient.IS_SYSTEM_MAC)
            }
            RenderSystem.disableDepthTest()
            RenderSystem.depthMask(false)
            RenderSystem.disableCull()
            RenderSystem.disableBlend()
            RenderSystem.disableScissor()
            target.beginWrite(true)
            RenderSystem.activeTexture(GL_TEXTURE0)
            pass1.draw(main.colorAttachment, 0.0, 0.0, mc.window.scaledWidth.toDouble(), mc.window.scaledHeight.toDouble())
            main.beginWrite(true)
            if (scissor) glEnable(GL_SCISSOR_TEST)
            pass2.draw(target.colorAttachment, x1, y1, x2, y2)
        } finally {
            main.beginWrite(true)
            RenderSystem.bindTexture(texture)
            if (depth) RenderSystem.enableDepthTest() else RenderSystem.disableDepthTest()
            if (blend) RenderSystem.enableBlend() else RenderSystem.disableBlend()
            if (cull) RenderSystem.enableCull() else RenderSystem.disableCull()
            if (scissor) glEnable(GL_SCISSOR_TEST) else RenderSystem.disableScissor()
            RenderSystem.depthMask(depthMask)
        }
    }

    private class Pass(vertex: KuraIdentifier) : DrawShader(vertex, KuraIdentifier("shaders/window/windowblur.fsh")) {
        fun draw(texture: Int, x1: Double, y1: Double, x2: Double, y2: Double) = use {
            RenderSystem.bindTexture(texture)
            updateMatrix()
            glUniform1i(glGetUniformLocation(id, "background"), 0)
            glUniform2f(glGetUniformLocation(id, "resolution"), mc.framebuffer.textureWidth.toFloat(), mc.framebuffer.textureHeight.toFloat())
            val buffer = Tessellator.getInstance().begin(VertexFormat.DrawMode.QUADS, VertexFormats.POSITION)
            buffer.vertex(x1.toFloat(), y1.toFloat(), 0f)
            buffer.vertex(x1.toFloat(), y2.toFloat(), 0f)
            buffer.vertex(x2.toFloat(), y2.toFloat(), 0f)
            buffer.vertex(x2.toFloat(), y1.toFloat(), 0f)
            BufferRenderer.draw(buffer.end())
        }
    }
}
