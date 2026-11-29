package dev.dyzjct.kura.gui.clickgui.animation

import dev.dyzjct.kura.gui.clickgui.component.Component
import net.minecraft.client.gui.GuiGraphicsExtractor

interface AnimationStrategy {
    fun onBind(component: Component)

    fun onUnbind(component: Component)

    fun onOpen()

    fun onClose()

    fun onRender(drawContext: GuiGraphicsExtractor, mouseX: Float, mouseY: Float, component: Component)

    fun reset()

    fun playFinished(): Boolean
}