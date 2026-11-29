package dev.dyzjct.kura.gui.clickgui.animation.impl

import dev.dyzjct.kura.gui.clickgui.animation.AbstractAnimationStrategy
import dev.dyzjct.kura.gui.clickgui.component.Component
import dev.dyzjct.kura.gui.clickgui.render.Alignment
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import net.minecraft.client.gui.GuiGraphicsExtractor

class ScalaAnimationStrategy : AbstractAnimationStrategy() {
    override fun onBind(component: Component) {}

    override fun onUnbind(component: Component) {}

    override fun onRender(drawContext: GuiGraphicsExtractor, mouseX: Float, mouseY: Float, component: Component) {
        if (progress <= 0f) return
        drawContext.pose().pushMatrix()
        try {
            when (UiSetting.scalaDirection) {
                Alignment.START -> {
                    drawContext.pose().scale(progress, progress)
                }

                Alignment.CENTER -> {
                    val scale = MinecraftWrapper.minecraft.window
                    drawContext.pose().translate(scale.guiScaledWidth / 2f, scale.guiScaledHeight / 2f)
                    drawContext.pose().scale(progress, progress)
                    drawContext.pose().translate(-scale.guiScaledWidth / 2f, -scale.guiScaledHeight / 2f)
                }

                Alignment.END -> {
                    val scale = MinecraftWrapper.minecraft.window
                    drawContext.pose().translate(scale.guiScaledWidth.toFloat(), scale.guiScaledHeight.toFloat())
                    drawContext.pose().scale(progress, progress)
                    drawContext.pose().translate(-scale.guiScaledWidth.toFloat(), -scale.guiScaledHeight.toFloat())

                }
            }

            component.renderDelegate(drawContext, mouseX, mouseY)
        } finally {
            drawContext.pose().popMatrix()
        }
    }
}
