package dev.dyzjct.kura.util.graphics

import com.mojang.blaze3d.systems.RenderSystem
import net.minecraft.client.MinecraftClient
import net.minecraft.client.gl.PostEffectProcessor
import net.minecraft.client.gl.SimpleFramebuffer
import net.minecraft.util.Identifier
import org.lwjgl.opengl.GL11

class BlurRenderer : AutoCloseable {
    private val client = MinecraftClient.getInstance()
    private var framebuffer: SimpleFramebuffer? = null
    private var processor: PostEffectProcessor? = null

    fun renderWithBlur(drawBackground: () -> Unit) {
        val main = client.framebuffer
        if (main.textureWidth <= 0 || main.textureHeight <= 0) return
        val depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST)
        val blend = GL11.glIsEnabled(GL11.GL_BLEND)
        val depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)
        try {
            val target = framebuffer ?: SimpleFramebuffer(main.textureWidth, main.textureHeight, true, MinecraftClient.IS_SYSTEM_MAC).also {
                it.setClearColor(0f, 0f, 0f, 0f)
                framebuffer = it
            }
            if (target.textureWidth != main.textureWidth || target.textureHeight != main.textureHeight) {
                target.resize(main.textureWidth, main.textureHeight, MinecraftClient.IS_SYSTEM_MAC)
                processor?.setupDimensions(main.textureWidth, main.textureHeight)
            }
            val blur = processor ?: PostEffectProcessor(client.textureManager, client.resourceManager, target, Identifier.ofVanilla("shaders/post/blur.json")).also {
                it.setupDimensions(main.textureWidth, main.textureHeight)
                processor = it
            }
            target.clear(MinecraftClient.IS_SYSTEM_MAC)
            target.beginWrite(true)
            drawBackground()
            blur.render(0f)
            main.beginWrite(true)
            RenderSystem.enableBlend()
            RenderSystem.defaultBlendFunc()
            target.draw(main.textureWidth, main.textureHeight, false)
        } finally {
            main.beginWrite(true)
            RenderSystem.depthMask(depthMask)
            if (depth) RenderSystem.enableDepthTest() else RenderSystem.disableDepthTest()
            if (blend) RenderSystem.enableBlend() else RenderSystem.disableBlend()
        }
    }

    override fun close() {
        processor?.close()
        processor = null
        framebuffer?.delete()
        framebuffer = null
    }
}
