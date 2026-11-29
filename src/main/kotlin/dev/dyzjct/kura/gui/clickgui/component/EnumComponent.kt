package dev.dyzjct.kura.gui.clickgui.component

import dev.dyzjct.kura.gui.clickgui.render.Alignment
import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.setting.ModeSetting
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import dev.dyzjct.kura.util.interfaces.DisplayEnum

class EnumComponent(
    val enumSetting: ModeSetting<Enum<*>>,
    parentComponent: Component,
    override var x: Float,
    override var y: Float,
    override var width: Float,
    override var height: Float,
    override var drawDelegate: DrawDelegate
) : ListComponent(parentComponent, height, elementSpacing = 1f), Visible {
    private val hoverSpring = SpringValue(0f, { SpringSpec.effectsFast() })
    private val selectedIndexSpring = SpringValue(
        enumSetting.modes.indexOf(enumSetting.value).coerceAtLeast(0).toFloat(),
        { SpringSpec.spatialFast() },
        epsilon = 0.002f
    )
    private var lastRenderedLabel: String = resolveLabel(enumSetting.value)
    private var previousLabel: String = ""
    private val valueSwapSpring = SpringValue(1f, { SpringSpec.spatialFast() }, epsilon = 0.003f)

    init {
        enumSetting.modes.forEachIndexed { index, enum ->
            elements.add(EnumItemComponent(enum, enumSetting, x, y, width, 13f, drawDelegate) {
                enumSetting.setValueByIndex(index)
                parentComponent.rearrange()
            })
        }
        forceSetOpenState(false)
        rearrange()
    }

    private fun resolveLabel(v: Enum<*>): String =
        if (v is DisplayEnum) v.displayString else v.name

    override fun isVisible(): Boolean {
        return enumSetting.isVisible()
    }

    override fun rearrange() {
        var offsetY = selfHeight + 2f
        val itemW = (width - 4f).coerceAtLeast(24f)
        elements.forEach {
            it.x = x + 2f
            it.width = itemW
            it.y = y + offsetY
            it.rearrange()
            offsetY += it.height + elementSpacing
        }
        totalHeight = offsetY + 1.5f

        updateHeight()
    }

    override fun DrawScope.render(mouseX: Float, mouseY: Float) {
        val scheme = UiSetting.getM3Scheme()
        val hovering = isHoveringOnTitle(mouseX, mouseY)
        val hover = hoverSpring.animateTo(if (hovering) 1f else 0f).coerceIn(0f, 1f)
        val openProgress = openSpring.value.coerceIn(0f, 1f)

        val currentLabel = resolveLabel(enumSetting.value)
        if (currentLabel != lastRenderedLabel) {
            previousLabel = lastRenderedLabel
            lastRenderedLabel = currentLabel
            valueSwapSpring.snapTo(0f)
        }
        val swap = valueSwapSpring.animateTo(1f)
        if (valueSwapSpring.isSettled && swap >= 0.99f) {
            previousLabel = ""
        }

        if (hover > 0.02f) {
            drawThemedRect(
                x - 1f,
                y + 0.5f,
                width + 2f,
                selfHeight - 1f,
                M3Shapes.withAlpha(scheme.onSurface, (14 * hover).toInt()),
                maxRadius = 4f
            )
        }

        val maxValW = (width * 0.54f).coerceAtLeast(24f)
        val clippedVal = clipText(currentLabel, maxValW - 8f)
        val valW = getTextWidth(clippedVal)
        val valColor = if (isOpened) scheme.primary else M3Shapes.lerpColor(scheme.onSurfaceVariant, scheme.onSurface, hover * 0.5f)

        if (previousLabel.isNotEmpty() && swap < 0.98f) {
            val swapClamped = swap.coerceIn(0f, 1f)
            val prevClipped = clipText(previousLabel, maxValW - 8f)
            val prevW = getTextWidth(prevClipped)
            val travel = selfHeight * 0.55f
            Render2DEngine.addWindow(context.pose(), Render2DEngine.Rectangle(x, y, x + width - 6.5f, y + selfHeight))
            try {
                drawText(
                    prevClipped,
                    x + width - prevW - 7.5f,
                    y - travel * swapClamped,
                    M3Shapes.scaleAlpha(valColor, 1f - swapClamped),
                    horizontalAlignment = Alignment.START,
                    verticalAlignment = Alignment.CENTER,
                    containerWidth = prevW,
                    containerHeight = selfHeight
                )
                drawText(
                    clippedVal,
                    x + width - valW - 7.5f,
                    y + travel * (1f - swap),
                    M3Shapes.scaleAlpha(valColor, swapClamped),
                    horizontalAlignment = Alignment.START,
                    verticalAlignment = Alignment.CENTER,
                    containerWidth = valW,
                    containerHeight = selfHeight
                )
            } finally {
                Render2DEngine.popWindow()
            }
        } else {
            drawText(
                clippedVal,
                x + width - valW - 7.5f,
                y,
                valColor,
                horizontalAlignment = Alignment.START,
                verticalAlignment = Alignment.CENTER,
                containerWidth = valW,
                containerHeight = selfHeight
            )
        }

        drawChevron(x + width - 3.5f, y + selfHeight * 0.5f, 3.2f, openProgress, valColor, 1.0f)

        val maxNameW = (width - valW - 11f).coerceAtLeast(16f)
        drawText(
            clipText(enumSetting.name, maxNameW),
            x + 0.5f + hover * 1.0f,
            y,
            scheme.onSurface,
            horizontalAlignment = Alignment.START,
            verticalAlignment = Alignment.CENTER,
            containerWidth = maxNameW,
            containerHeight = selfHeight
        )

        // Minimalist dropdown with shared spring-sliding selection pill
        if (height > selfHeight + 0.8f && openProgress > 0.01f) {
            val targetIdx = enumSetting.modes.indexOf(enumSetting.value).coerceAtLeast(0).toFloat()
            val animIdx = selectedIndexSpring.animateTo(targetIdx)
            val slideY = (1f - openProgress) * -4.5f
            val itemStep = 13f + elementSpacing
            val pillY = y + selfHeight + 2f + animIdx * itemStep

            Render2DEngine.addWindow(context.pose(), Render2DEngine.Rectangle(x, y + selfHeight, x + width, y + height))
            context.pose().pushMatrix()
            context.pose().translate(0f, slideY)
            try {
                M3Shapes.withGlobalAlpha(openProgress) {
                    val dropH = (height - selfHeight - 1.5f).coerceAtLeast(0f)
                    drawThemedRect(
                        x + 0.5f,
                        y + selfHeight + 1f,
                        width - 1f,
                        dropH,
                        M3Shapes.withAlpha(scheme.surfaceContainerLowest, 175),
                        maxRadius = 4.5f
                    )
                    // Shared sliding highlight pill + accent bar
                    drawThemedRect(
                        x + 2f,
                        pillY,
                        width - 4f,
                        13f,
                        M3Shapes.withAlpha(scheme.primary, 42),
                        maxRadius = 3.5f
                    )
                    drawPill(x + 3f, pillY + 3f, 1.8f, 7f, scheme.primary)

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

    override fun mouseClicked(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (isHoveringOnTitle(mouseX, mouseY) && button == 0) {
            enumSetting.forwardLoop()
            parentComponent.rearrange()
            return true
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    private class EnumItemComponent(
        private val enum: Enum<*>,
        private val setting: ModeSetting<Enum<*>>,
        override var x: Float,
        override var y: Float,
        override var width: Float,
        override var height: Float,
        override var drawDelegate: DrawDelegate,
        private val onClick: () -> Unit
    ) : Component {
        private val hoverSpring = SpringValue(0f, { SpringSpec.effectsFast() })

        override fun DrawScope.render(mouseX: Float, mouseY: Float) {
            val scheme = UiSetting.getM3Scheme()
            val selected = setting.value == enum
            val hover = hoverSpring.animateTo(if (isHovering(mouseX, mouseY)) 1f else 0f).coerceIn(0f, 1f)

            if (!selected && hover > 0.02f) {
                drawThemedRect(x, y, width, height, M3Shapes.withAlpha(scheme.onSurface, (16 * hover).toInt()), maxRadius = 3f)
            }

            val label = if (enum is DisplayEnum) enum.displayString else enum.name
            val textColor = if (selected) scheme.primary else M3Shapes.lerpColor(scheme.onSurfaceVariant, scheme.onSurface, hover)

            val textX = x + 7.5f + hover * 1.2f
            val maxW = (width - (textX - x) - 3f).coerceAtLeast(10f)
            drawText(
                clipText(label, maxW),
                textX,
                y,
                textColor,
                horizontalAlignment = Alignment.START,
                verticalAlignment = Alignment.CENTER,
                containerWidth = maxW,
                containerHeight = height
            )
        }

        override fun mouseClicked(mouseX: Float, mouseY: Float, button: Int): Boolean {
            if (isHovering(mouseX, mouseY) && button == 0) {
                onClick()
                return true
            }
            return false
        }
    }
}
