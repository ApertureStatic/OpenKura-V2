package dev.dyzjct.kura.gui.clickgui.component

import dev.dyzjct.kura.gui.clickgui.GuiScreen
import dev.dyzjct.kura.gui.clickgui.render.Alignment
import dev.dyzjct.kura.gui.clickgui.render.DrawDelegate
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.gui.clickgui.render.Padding
import dev.dyzjct.kura.module.AbstractModule
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import kotlin.math.abs
import kotlin.math.max

class Panel(
    modules: List<AbstractModule>,
    val category: Category,
    val guiScreen: GuiScreen,
    override var x: Float,
    override var y: Float,
    override var width: Float,
    override var height: Float,
    override var drawDelegate: DrawDelegate
) : ListComponent(guiScreen.container, height, elementSpacing = 1f) {
    override val layoutHeight: Float get() = expandedLayoutHeight

    private var dragging = false
    private var dragOffsetX = 0f
    private var dragOffsetY = 0f

    // Staggered entrance + spring drag inertia & lift
    private var entranceStartMs = 0L
    private val entranceSpring = SpringValue(1f, { SpringSpec.spatialDefault() }, epsilon = 0.002f)
    private val dragLiftSpring = SpringValue(0f, { SpringSpec.spatialBounce() }, epsilon = 0.002f)
    private val headerHoverSpring = SpringValue(0f, { SpringSpec.effectsFast() }, epsilon = 0.003f)
    private val visualXSpring = SpringValue(x, { SpringSpec.spatialFast() }, epsilon = 0.04f)
    private val visualYSpring = SpringValue(y, { SpringSpec.spatialFast() }, epsilon = 0.04f)
    private var positionInitialized = false

    private val beforeFilterModuleComponents = mutableListOf<ModuleComponent>()

    init {
        modules.forEach {
            beforeFilterModuleComponents.add(
                ModuleComponent(
                    it, this, x, y, width, 15.5f, drawDelegate
                )
            )
        }
        elements.addAll(beforeFilterModuleComponents)
        rearrange()
    }

    fun triggerEntrance(staggerIndex: Int) {
        entranceStartMs = System.currentTimeMillis() + staggerIndex * 26L
        entranceSpring.snapTo(0f)
        visualXSpring.snapTo(x)
        visualYSpring.snapTo(y)
        positionInitialized = true
    }

    fun filterModulesByName(condition: (String) -> Boolean): Int {
        elements.clear()
        val matched = beforeFilterModuleComponents.filter {
            condition(it.module.moduleName) || condition(it.module.getName())
        }
        elements.addAll(matched)
        rearrange()
        return matched.size
    }

    fun getModules() {
        elements.clear()
        elements.addAll(beforeFilterModuleComponents)
        rearrange()
    }

    fun focusModuleSettings(module: AbstractModule) {
        if (!isOpened) {
            setOpenState(true)
        }
        beforeFilterModuleComponents.forEach { comp ->
            if (comp.module === module) {
                comp.openSettingsDrawer()
            }
        }
        guiScreen.moveToFirstRender(this)
        rearrange()
    }

    override fun rearrange() {
        val baseY = y + 2f
        var offsetY = selfHeight
        elements.forEach {
            it.x = x + 2f
            it.width = width - 4f
            it.y = baseY + offsetY
            it.rearrange()
            offsetY += it.height + elementSpacing
        }
        totalHeight = max(selfHeight, offsetY + 3f)

        updateHeight()
    }

    override fun DrawScope.render(mouseX: Float, mouseY: Float) {
        if (!positionInitialized) {
            visualXSpring.snapTo(x)
            visualYSpring.snapTo(y)
            positionInitialized = true
        }

        if (dragging) {
            val screenWidth = AbstractModule.mc.window.guiScaledWidth.toFloat()
            val screenHeight = AbstractModule.mc.window.guiScaledHeight.toFloat()
            this@Panel.x = (mouseX - dragOffsetX).coerceIn(2f, (screenWidth - width - 2f).coerceAtLeast(2f))
            this@Panel.y = (mouseY - dragOffsetY).coerceIn(2f, (screenHeight - selfHeight - 2f).coerceAtLeast(2f))
            rearrange()
        }

        val now = System.currentTimeMillis()
        val entranceProgress = if (now >= entranceStartMs) {
            entranceSpring.animateTo(1f)
        } else {
            entranceSpring.value
        }
        val entranceAlpha = entranceProgress.coerceIn(0f, 1f)
        if (entranceAlpha <= 0.01f) return

        // Smooth physical inertia when dragging; snap if jumped via layout reset
        if (!dragging && (abs(visualXSpring.value - x) > 120f || abs(visualYSpring.value - y) > 120f)) {
            visualXSpring.snapTo(x)
            visualYSpring.snapTo(y)
        }
        val visX = visualXSpring.animateTo(x)
        val visY = visualYSpring.animateTo(y)
        val inertiaDx = visX - x
        val inertiaDy = visY - y

        val hoveringHeader = isHoveringOnTitle(mouseX, mouseY)
        val headerHover = headerHoverSpring.animateTo(if (hoveringHeader || dragging) 1f else 0f).coerceIn(0f, 1f)
        val lift = dragLiftSpring.animateTo(if (dragging) 1f else 0f)

        val entranceRiseY = (1f - entranceProgress) * 14f
        val panelScale = ((0.94f + 0.06f * entranceProgress) * (1f + 0.022f * lift)).coerceIn(0.85f, 1.08f)

        val scheme = UiSetting.getM3Scheme()
        val themeSetting = UiSetting.getThemeSetting()
        val cardRadius = UiSetting.expressiveRadius(UiSetting.ShapeToken.MEDIUM).coerceAtMost(9.5f)
        val openProgress = openSpring.value.coerceIn(0f, 1f)

        val pivotX = x + width * 0.5f
        val pivotY = y + selfHeight * 0.5f

        context.pose().pushMatrix()
        context.pose().translate(pivotX + inertiaDx, pivotY + inertiaDy + entranceRiseY)
        context.pose().scale(panelScale, panelScale)
        context.pose().translate(-pivotX, -pivotY)
        try {
            M3Shapes.withGlobalAlpha(entranceAlpha) {
                val outlineAlpha = (72 + 48 * headerHover + 55 * lift.coerceIn(0f, 1f)).toInt().coerceIn(0, 220)
                val outlineCol = if (themeSetting.panelBorder) {
                    if (dragging) M3Shapes.withAlpha(scheme.primary, 175)
                    else M3Shapes.withAlpha(scheme.outlineVariant, outlineAlpha)
                } else null

                // Unified minimal card surface
                drawThemedCard(
                    x = x,
                    y = y,
                    width = width,
                    height = height,
                    fillColor = UiSetting.getHudSurface(UiSetting.SurfaceLevel.DEFAULT, alphaBoost = 12),
                    outlineColor = outlineCol,
                    maxRadius = cardRadius,
                    shadow = UiSetting.uiShadow
                )

                if (themeSetting.fillPanelTitle) {
                    drawThemedRect(
                        x,
                        y,
                        width,
                        selfHeight,
                        M3Shapes.withAlpha(scheme.primaryContainer, 236),
                        maxRadius = cardRadius
                    )
                } else if (headerHover > 0.02f) {
                    drawThemedRect(
                        x + 1f,
                        y + 1f,
                        width - 2f,
                        selfHeight - 1.5f,
                        M3Shapes.withAlpha(scheme.onSurface, (14 * headerHover).toInt()),
                        maxRadius = (cardRadius - 1f).coerceAtLeast(2f)
                    )
                }

                // Minimal accent dot on left of header
                val dotR = 1.7f + 0.45f * headerHover
                drawCircle(
                    x + 7.5f,
                    y + selfHeight * 0.5f,
                    dotR,
                    if (themeSetting.fillPanelTitle) scheme.onPrimaryContainer else scheme.primary
                )

                val headerFg = if (themeSetting.fillPanelTitle) scheme.onPrimaryContainer else scheme.onSurface
                drawText(
                    category.name,
                    headerFg,
                    padding = Padding(left = 13f),
                    verticalAlignment = Alignment.CENTER,
                    horizontalAlignment = Alignment.START,
                    containerHeight = selfHeight
                )

                drawChevron(
                    x + width - 8.5f,
                    y + selfHeight * 0.5f,
                    4.0f,
                    openProgress,
                    M3Shapes.lerpColor(scheme.onSurfaceVariant, headerFg, headerHover),
                    1.1f
                )

                // Hairline divider when panel is open
                if (!themeSetting.fillPanelTitle && openProgress > 0.05f) {
                    drawRect(
                        x + 6f,
                        y + selfHeight + 0.5f,
                        width - 12f,
                        0.6f,
                        M3Shapes.withAlpha(scheme.outlineVariant, (78 * openProgress).toInt())
                    )
                }

                renderChildElements(mouseX - inertiaDx, mouseY - inertiaDy - entranceRiseY)
            }
        } finally {
            context.pose().popMatrix()
        }
    }

    override fun reduce() {
        elements.forEach {
            it.guiClosed()
        }
    }

    override fun guiClosed() {
        dragging = false
        super.guiClosed()
    }

    override fun mouseClicked(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (isHovering(mouseX, mouseY)) {
            guiScreen.moveToFirstRender(this)
            if (isHoveringOnTitle(mouseX, mouseY) && button == 0) {
                dragging = true
                dragOffsetX = mouseX - x
                dragOffsetY = mouseY - y
                return true
            }
        }
        return super.mouseClicked(mouseX, mouseY, button)
    }

    override fun mouseReleased(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (dragging && button == 0) {
            dragging = false
            super.mouseReleased(mouseX, mouseY, button)
            return true
        }
        return super.mouseReleased(mouseX, mouseY, button)
    }
}
