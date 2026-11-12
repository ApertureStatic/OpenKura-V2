package dev.dyzjct.kura.graphics.shaders.impl

import dev.dyzjct.kura.KuraIdentifier
import dev.dyzjct.kura.graphics.MatrixUtils
import dev.dyzjct.kura.graphics.shaders.DrawShader
import dev.dyzjct.kura.system.render.graphic.Render3DEngine
import net.minecraft.client.util.math.MatrixStack
import net.minecraft.util.math.Box
import java.awt.Color

object FadeBoxShader : DrawShader(KuraIdentifier("shaders/pos3color.vsh"), KuraIdentifier("shaders/fadebox.frag")) {
    fun translate(xOffset: Double, yOffset: Double, zOffset: Double) {
        val x = xOffset - mc.entityRenderDispatcher.camera.pos.x
        val y = yOffset - mc.entityRenderDispatcher.camera.pos.y
        val z = zOffset - mc.entityRenderDispatcher.camera.pos.z

        val modelView = MatrixUtils.loadModelViewMatrix().getMatrix().translate(x.toFloat(), y.toFloat(), z.toFloat())

        updateModelViewMatrix(modelView)
    }
}

fun drawFilledFadeBox(stack: MatrixStack, box: Box, c: Color, c1: Color) {
    Render3DEngine.drawFilledFadeBox(stack, box, c, c1)
}
