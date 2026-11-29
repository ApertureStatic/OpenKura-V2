package dev.dyzjct.kura.graphics.shaders.impl

import dev.dyzjct.kura.KuraIdentifier
import dev.dyzjct.kura.graphics.MatrixUtils
import dev.dyzjct.kura.graphics.shaders.DrawShader
import dev.dyzjct.kura.system.render.graphic.Render3DEngine
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.world.phys.AABB
import java.awt.Color

object FadeBoxShader : DrawShader(KuraIdentifier("shaders/pos3color.vsh"), KuraIdentifier("shaders/fadebox.frag")) {
    fun translate(xOffset: Double, yOffset: Double, zOffset: Double) {
        val camera = mc.entityRenderDispatcher.camera?.position() ?: return
        val x = xOffset - camera.x
        val y = yOffset - camera.y
        val z = zOffset - camera.z

        val modelView = MatrixUtils.loadModelViewMatrix().getMatrix().translate(x.toFloat(), y.toFloat(), z.toFloat())

        updateModelViewMatrix(modelView)
    }
}

fun drawFilledFadeBox(stack: PoseStack, box: AABB, c: Color, c1: Color) {
    Render3DEngine.drawFilledFadeBox(stack, box, c, c1)
}
