package dev.dyzjct.kura.gui.clickgui.component

import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.module.modules.client.UiSetting
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.awt.Color

class ComponentContainer(
    private var fillBackground: Boolean = false,
    var color: Color = UiSetting.getThemeSetting().secondary,
    private val elements: MutableList<Component> = mutableListOf(),
    override var drawDelegate: DrawDelegate = DrawDelegate.defaultDrawDelegate,
) : Component, MutableList<Component> by elements {
    override var x: Float = 0f
    override var y: Float = 0f
    override var width: Float = 0f
    override var height: Float = 0f

    override fun changeDrawDelegate(drawDelegate: DrawDelegate) {
        super.changeDrawDelegate(drawDelegate)
        elements.forEach { it.changeDrawDelegate(drawDelegate) }
    }

    override fun renderDelegate(context: GuiGraphicsExtractor, mouseX: Float, mouseY: Float) {
        elements.forEach { it.updateAnimation() }
        if (fillBackground && elements.isNotEmpty()) {
            val x = elements.minOf { it.x }
            val y = elements.minOf { it.y }
            val width = elements.maxOf { it.x + it.width } - x
            val height = elements.maxOf { it.y + it.height } - y

            drawDelegate.drawReact(context.pose(), x, y, width, height, color)
        }
        elements.forEach { it.renderDelegate(context, mouseX, mouseY) }
    }

    override fun mouseClicked(mouseX: Float, mouseY: Float, button: Int): Boolean {
        return elements.asReversed().any { it.mouseClicked(mouseX, mouseY, button) }
    }

    override fun mouseReleased(mouseX: Float, mouseY: Float, button: Int): Boolean {
        var handled = false
        for (element in elements.asReversed()) {
            if (element.mouseReleased(mouseX, mouseY, button)) {
                handled = true
            }
        }
        return handled
    }

    override fun keyTyped(keyCode: Int): Boolean {
        return elements.asReversed().any { it.keyTyped(keyCode) }
    }

    override fun charTyped(chr: Char, modifiers: Int): Boolean {
        return elements.asReversed().any { it.charTyped(chr, modifiers) }
    }

    fun moveToFront(component: Component) {
        if (elements.remove(component)) {
            elements.add(component)
        }
    }

    override fun guiClosed() {
        elements.forEach { it.guiClosed() }
    }
}
