package dev.dyzjct.kura.gui.clickgui.component

import dev.dyzjct.kura.gui.clickgui.render.Alignment
import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.setting.ColorSetting
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import java.awt.Color

class ColorPickerAdapter(
    private val colorSetting: ColorSetting,
    override var x: Float,
    override var y: Float,
    override var width: Float,
    override var drawDelegate: DrawDelegate,
    private val initHeight: Float
) : Component, Visible {
    private var extend = false
    private var svFocused = false
    private var hueFocused = false
    private var alphaFocused = false

    private var hue = 0f
    private var saturation = 1f
    private var brightness = 1f
    private var alpha = 255
    private var lastSyncedRgb: Int? = null

    private val openSpring = SpringValue(0f, { SpringSpec.spatialDefault() }, epsilon = 0.0001f)
    private val hoverSpring = SpringValue(0f, { SpringSpec.effectsFast() })
    private val satSpring = SpringValue(1f, { SpringSpec.spatialFast() }, epsilon = 0.001f)
    private val briSpring = SpringValue(1f, { SpringSpec.spatialFast() }, epsilon = 0.001f)
    private val hueSpring = SpringValue(0f, { SpringSpec.spatialFast() }, epsilon = 0.001f)
    private val alphaValSpring = SpringValue(1f, { SpringSpec.spatialFast() }, epsilon = 0.001f)
    override var height: Float = initHeight
    override val layoutHeight: Float get() = if (extend) initHeight + PICKER_HEIGHT else initHeight

    init {
        syncFromSetting(snap = true)
    }

    override fun isVisible(): Boolean {
        return colorSetting.isVisible()
    }

    override fun updateAnimation() {
        val progress = openSpring.animateTo(if (extend) 1f else 0f)
        if (!extend && progress <= 0f && openSpring.velocity <= 0f) {
            openSpring.snapTo(0f)
        }
        height = initHeight + PICKER_HEIGHT * openSpring.value.coerceAtLeast(0f)
    }

    override fun guiClosed() {
        svFocused = false
        hueFocused = false
        alphaFocused = false
    }

    private fun syncFromSetting(snap: Boolean = false) {
        val c = colorSetting.value
        if (c.rgb != lastSyncedRgb) {
            val hsb = Color.RGBtoHSB(c.red, c.green, c.blue, null)
            hue = hsb[0].coerceIn(0f, 1f)
            saturation = hsb[1].coerceIn(0f, 1f)
            brightness = hsb[2].coerceIn(0f, 1f)
            alpha = c.alpha.coerceIn(0, 255)
            lastSyncedRgb = c.rgb
            if (snap) {
                satSpring.snapTo(saturation)
                briSpring.snapTo(brightness)
                hueSpring.snapTo(hue)
                alphaValSpring.snapTo(alpha / 255f)
            }
        }
    }

    private fun applyColor() {
        val base = Color.getHSBColor(hue.coerceIn(0f, 1f), saturation.coerceIn(0f, 1f), brightness.coerceIn(0f, 1f))
        val updated = Color(base.red, base.green, base.blue, alpha.coerceIn(0, 255))
        colorSetting.value = updated
        lastSyncedRgb = updated.rgb
    }

    private fun pickerLayout(): PickerRects {
        val pad = 3f
        val barWidth = 7f
        val gap = 3f
        val top = y + initHeight + 3f
        val pickerHeight = PICKER_HEIGHT - 7f
        val svWidth = (width - pad * 2f - barWidth * 2f - gap * 2f).coerceAtLeast(24f)
        val svX = x + pad
        val hueX = svX + svWidth + gap
        val alphaX = hueX + barWidth + gap
        return PickerRects(svX, hueX, alphaX, top, svWidth, barWidth, pickerHeight)
    }

    private fun updateDragging(mouseX: Float, mouseY: Float, layout: PickerRects) {
        if (svFocused) {
            saturation = ((mouseX - layout.svX) / layout.svW).coerceIn(0f, 1f)
            brightness = (1f - (mouseY - layout.top) / layout.h).coerceIn(0f, 1f)
            applyColor()
        } else if (hueFocused) {
            hue = ((mouseY - layout.top) / layout.h).coerceIn(0f, 1f)
            applyColor()
        } else if (alphaFocused) {
            val factor = (1f - (mouseY - layout.top) / layout.h).coerceIn(0f, 1f)
            alpha = (factor * 255f).toInt().coerceIn(0, 255)
            applyColor()
        }
    }

    override fun DrawScope.render(mouseX: Float, mouseY: Float) {
        if (!svFocused && !hueFocused && !alphaFocused) {
            syncFromSetting()
        }

        val scheme = UiSetting.getM3Scheme()
        val currentColor = colorSetting.value
        val hoveringHeader = mouseX in x..(x + width) && mouseY in y..(y + initHeight)
        val hover = hoverSpring.animateTo(if (hoveringHeader || extend) 1f else 0f).coerceIn(0f, 1f)
        val openProgress = openSpring.value.coerceIn(0f, 1f)

        if (hover > 0.02f) {
            drawThemedRect(
                x - 1f,
                y + 0.5f,
                width + 2f,
                initHeight - 1f,
                M3Shapes.withAlpha(scheme.onSurface, (14 * hover).toInt()),
                maxRadius = 4f
            )
        }

        val swatchW = 14f + 1.5f * hover
        val swatchH = 7.5f + 0.6f * hover
        val swatchX = x + width - swatchW - 0.5f
        val swatchY = y + (initHeight - swatchH) * 0.5f

        val maxNameW = (width - swatchW - 4f).coerceAtLeast(16f)
        drawText(
            clipText(colorSetting.name, maxNameW),
            x + 0.5f + hover * 1.0f,
            y,
            scheme.onSurface,
            horizontalAlignment = Alignment.START,
            verticalAlignment = Alignment.CENTER,
            containerWidth = maxNameW,
            containerHeight = initHeight
        )

        drawPill(swatchX, swatchY, swatchW, swatchH, Color(currentColor.red, currentColor.green, currentColor.blue, 255))

        val curH = this@ColorPickerAdapter.height
        if (curH <= initHeight + 2f || openProgress <= 0.01f) return

        val layout = pickerLayout()
        if (svFocused || hueFocused || alphaFocused) {
            updateDragging(mouseX, mouseY, layout)
        }

        val animSat = satSpring.animateTo(saturation).coerceIn(0f, 1f)
        val animBri = briSpring.animateTo(brightness).coerceIn(0f, 1f)
        val animHue = hueSpring.animateTo(hue).coerceIn(0f, 1f)
        val animAlpha = alphaValSpring.animateTo(alpha / 255f).coerceIn(0f, 1f)

        val panelH = (curH - initHeight - 1f).coerceAtLeast(2f)
        Render2DEngine.addWindow(matrixStack, Render2DEngine.Rectangle(x, y + initHeight, x + width, y + curH))
        matrixStack.pushMatrix()
        matrixStack.translate(0f, (1f - openProgress) * -4f)
        try {
            M3Shapes.withGlobalAlpha(openProgress) {
                drawThemedRect(
                    x,
                    y + initHeight + 1f,
                    width,
                    panelH,
                    M3Shapes.withAlpha(scheme.surfaceContainerLowest, 195),
                    maxRadius = 5f
                )

                val pureHue = Color.getHSBColor(hue, 1f, 1f)
                Render2DEngine.drawQuadHorizontalGradient(
                    matrixStack,
                    layout.svX.toDouble(),
                    layout.top.toDouble(),
                    (layout.svX + layout.svW).toDouble(),
                    (layout.top + layout.h).toDouble(),
                    Color.WHITE.rgb,
                    pureHue.rgb
                )
                Render2DEngine.drawRectGradient(
                    matrixStack,
                    layout.svX,
                    layout.top,
                    layout.svW,
                    layout.h,
                    Color(0, 0, 0, 255),
                    Color(0, 0, 0, 0),
                    Color(0, 0, 0, 255),
                    Color(0, 0, 0, 0)
                )

                val dotX = layout.svX + animSat * layout.svW
                val dotY = layout.top + (1f - animBri) * layout.h
                drawCircle(dotX, dotY, if (svFocused) 3.6f else 3.0f, Color.WHITE)
                drawCircle(dotX, dotY, if (svFocused) 2.3f else 1.9f, Color(currentColor.red, currentColor.green, currentColor.blue))

                val segments = 6
                val segH = layout.h / segments
                for (segment in 0 until segments) {
                    val topHue = Color.getHSBColor(segment / segments.toFloat(), 1f, 1f)
                    val botHue = Color.getHSBColor((segment + 1) / segments.toFloat(), 1f, 1f)
                    Render2DEngine.drawRectGradient(
                        matrixStack,
                        layout.hueX,
                        layout.top + segment * segH,
                        layout.barW,
                        segH,
                        botHue,
                        topHue,
                        botHue,
                        topHue
                    )
                }
                val hueIndicatorY = layout.top + animHue * layout.h
                drawPill(layout.hueX - 0.8f, hueIndicatorY - 1.2f, layout.barW + 1.6f, 2.4f, Color.WHITE)

                Render2DEngine.drawRect(matrixStack, layout.alphaX, layout.top, layout.barW, layout.h, scheme.surfaceContainerHigh)
                val opaqueColor = Color(currentColor.red, currentColor.green, currentColor.blue, 255)
                val clearColor = Color(currentColor.red, currentColor.green, currentColor.blue, 0)
                Render2DEngine.drawRectGradient(
                    matrixStack,
                    layout.alphaX,
                    layout.top,
                    layout.barW,
                    layout.h,
                    clearColor,
                    opaqueColor,
                    clearColor,
                    opaqueColor
                )
                val alphaIndicatorY = layout.top + (1f - animAlpha) * layout.h
                drawPill(layout.alphaX - 0.8f, alphaIndicatorY - 1.2f, layout.barW + 1.6f, 2.4f, Color.WHITE)
            }
        } finally {
            matrixStack.popMatrix()
            Render2DEngine.popWindow()
        }
    }

    override fun mouseClicked(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (mouseX in x..(x + width) && mouseY in y..(y + initHeight) && (button == 0 || button == 1)) {
            extend = !extend
            openSpring.animateTo(if (extend) 1f else 0f)
            if (!extend) guiClosed()
            return true
        }

        if (!extend || button != 0 || !isHovering(mouseX, mouseY)) return false

        val layout = pickerLayout()
        return when {
            mouseX in layout.svX..(layout.svX + layout.svW) && mouseY in layout.top..(layout.top + layout.h) -> {
                svFocused = true
                updateDragging(mouseX, mouseY, layout)
                true
            }
            mouseX in layout.hueX..(layout.hueX + layout.barW) && mouseY in layout.top..(layout.top + layout.h) -> {
                hueFocused = true
                updateDragging(mouseX, mouseY, layout)
                true
            }
            mouseX in layout.alphaX..(layout.alphaX + layout.barW) && mouseY in layout.top..(layout.top + layout.h) -> {
                alphaFocused = true
                updateDragging(mouseX, mouseY, layout)
                true
            }
            else -> false
        }
    }

    override fun mouseReleased(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (button == 0 && (svFocused || hueFocused || alphaFocused)) {
            svFocused = false
            hueFocused = false
            alphaFocused = false
            return true
        }
        return false
    }

    private data class PickerRects(
        val svX: Float,
        val hueX: Float,
        val alphaX: Float,
        val top: Float,
        val svW: Float,
        val barW: Float,
        val h: Float
    )

    companion object {
        private const val PICKER_HEIGHT = 66f
    }
}
