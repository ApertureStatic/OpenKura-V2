package dev.dyzjct.kura.gui.clickgui.component

import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue

abstract class ListComponent(
    val parentComponent: Component,
    protected val selfHeight: Float,
    protected val elementSpacing: Float = 2.5f
) : Component {
    val elements = mutableListOf<Component>()
    protected val openSpring = SpringValue(0f, { SpringSpec.spatialDefault() }, epsilon = 0.0001f)
    var isOpened = false
        set(value) {
            if (field == value) return
            field = value
            openSpring.animateTo(if (value) 1f else 0f)
        }

    override var height: Float = selfHeight
    protected var totalHeight: Float = selfHeight
    override val layoutHeight: Float
        get() = if (isOpened) expandedLayoutHeight else selfHeight
    protected val expandedLayoutHeight: Float
        get() = visibleElements().fold(totalHeight) { measured, child ->
            measured + (child.layoutHeight - child.height)
        }

    protected fun visibleElements(): List<Component> {
        return elements.filter { it !is Visible || it.isVisible() }
    }

    override fun updateAnimation() {
        visibleElements().forEach { it.updateAnimation() }
        val progress = openSpring.animateTo(if (isOpened) 1f else 0f)
        if (!isOpened && progress <= 0f && openSpring.velocity <= 0f) {
            openSpring.snapTo(0f)
        }
        rearrange()
    }

    protected fun updateHeight() {
        height = selfHeight + (totalHeight - selfHeight).coerceAtLeast(0f) * openSpring.value.coerceAtLeast(0f)
    }

    protected fun setOpenState(isOpened: Boolean) {
        this.isOpened = isOpened
    }

    protected fun forceSetOpenState(isOpened: Boolean) {
        this.isOpened = isOpened
        openSpring.snapTo(if (isOpened) 1f else 0f)
        updateHeight()
    }

    protected fun DrawScope.renderChildElements(mouseX: Float, mouseY: Float) {
        if (height > selfHeight + 0.5f) {
            val openAlpha = openSpring.value.coerceIn(0f, 1f)
            if (openAlpha <= 0.01f) return
            val slideY = (1f - openAlpha) * -4.5f
            Render2DEngine.addWindow(context.pose(), Render2DEngine.Rectangle(x, y + selfHeight, x + width, y + height))
            context.pose().pushMatrix()
            context.pose().translate(0f, slideY)
            try {
                M3Shapes.withGlobalAlpha(openAlpha) {
                    visibleElements().forEach {
                        if (it.y + slideY < y + height && it.y + it.height + slideY > y + selfHeight) {
                            it.renderDelegate(context, mouseX, mouseY - slideY)
                        }
                    }
                }
            } finally {
                context.pose().popMatrix()
                Render2DEngine.popWindow()
            }
        }
    }

    override fun rearrange() {
        var offsetY = selfHeight + elementSpacing
        visibleElements().forEach {
            it.x = x
            it.y = y + offsetY
            it.rearrange()
            offsetY += it.height + elementSpacing
        }
        totalHeight = offsetY

        updateHeight()
    }

    override fun mouseClicked(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (isHoveringOnTitle(mouseX, mouseY) && button == 1) {
            setOpenState(!isOpened)

            if (isOpened) {
                expand()
            } else {
                reduce()
            }
            rearrange()
            return true
        }

        if (isOpened && isHovering(mouseX, mouseY)) {
            return visibleElements().any {
                it.mouseClicked(mouseX, mouseY, button)
            }
        }

        return false
    }

    override fun mouseReleased(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (isOpened) {
            var handled = false
            for (element in visibleElements()) {
                if (element.mouseReleased(mouseX, mouseY, button)) {
                    handled = true
                }
            }
            return handled
        }

        return false
    }

    override fun keyTyped(keyCode: Int): Boolean {
        if (isOpened) {
            return visibleElements().any {
                it.keyTyped(keyCode)
            }
        }

        return false
    }

    override fun charTyped(chr: Char, modifiers: Int): Boolean {
        if (isOpened) {
            return visibleElements().any {
                it.charTyped(chr, modifiers)
            }
        }

        return false
    }

    protected fun isHoveringOnTitle(mouseX: Float, mouseY: Float): Boolean {
        return mouseX in x..(x + width) && mouseY in y..(y + selfHeight)
    }

    open fun expand() {}

    open fun reduce() {}

    override fun changeDrawDelegate(drawDelegate: DrawDelegate) {
        super.changeDrawDelegate(drawDelegate)
        elements.forEach { it.changeDrawDelegate(drawDelegate) }
    }

    override fun guiClosed() {
        elements.forEach { it.guiClosed() }
    }
}
