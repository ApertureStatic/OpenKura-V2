package dev.dyzjct.kura.gui.clickgui

import dev.dyzjct.kura.gui.clickgui.animation.impl.SpringAnimationStrategy
import dev.dyzjct.kura.gui.clickgui.component.Panel
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.ModuleManager
import dev.dyzjct.kura.module.modules.client.ClickGui
import dev.dyzjct.kura.module.modules.client.HUDEditor
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import dev.dyzjct.kura.util.chat.ChatUtil
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import com.mojang.blaze3d.platform.InputConstants
import java.awt.Color
import kotlin.math.sin

object ClickGuiScreen : GuiScreen() {
    var inSearching: Boolean
        get() = textInputOwner === this
        private set(value) {
            if (value) textInputOwner = this else if (inSearching) textInputOwner = null
        }
    private var queryString = ""
    private var matchCount = 0
    private val mc = Minecraft.getInstance()

    private var searchRect = FloatArray(4)
    private var clearRect = FloatArray(4)
    private var hudBtnRect = FloatArray(4)
    private var configBtnRect = FloatArray(4)

    private val searchFocusSpring = SpringValue(0f, { SpringSpec.spatialDefault() }, epsilon = 0.002f)
    private val searchHoverSpring = SpringValue(0f, { SpringSpec.effectsFast() })
    private val hudBtnHoverSpring = SpringValue(0f, { SpringSpec.spatialBounce() }, epsilon = 0.002f)
    private val configBtnHoverSpring = SpringValue(0f, { SpringSpec.spatialBounce() }, epsilon = 0.002f)
    private val clearHoverSpring = SpringValue(0f, { SpringSpec.spatialFast() })

    init {
        var offsetX = 5f
        for (category in Category.entries) {
            if (category.isHUD || category == Category.HIDDEN) {
                continue
            }

            val modules = ModuleManager.moduleList.filter { it.moduleCategory == category }

            elements.add(
                Panel(
                    modules, category, this, offsetX, 5f, 105f, 16f,
                    DrawDelegateSelector.currentDrawDelegate
                )
            )

            offsetX += 115f
        }

        container.addAll(elements)
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)

        val currentScreen = mc.gui.screen() ?: return
        val drawDelegate = container.drawDelegate
        val scheme = UiSetting.getM3Scheme()
        val mx = mouseX.toFloat()
        val my = mouseY.toFloat()

        val screenAlpha = (animationStrategy as? SpringAnimationStrategy)?.currentAlpha ?: 1f
        if (screenAlpha <= 0.01f) return
        val dockRise = (1f - screenAlpha) * 12f

        val dockH = 22f
        val dockY = currentScreen.height - dockH - 12f + dockRise
        val hudLabel = "HUD Editor"
        val hudBtnW = drawDelegate.getStringWidth(hudLabel) + 18f
        val configLabel = "Configs"
        val configBtnW = drawDelegate.getStringWidth(configLabel) + 18f

        val focused = inSearching || queryString.isNotEmpty()
        val focusAmt = searchFocusSpring.animateTo(if (focused) 1f else 0f)
        val clampedFocus = focusAmt.coerceIn(0f, 1f)

        val searchW = if (UiSetting.disableSearch) 0f else (156f + 56f * focusAmt).coerceIn(140f, 228f)
        val searchGap = if (UiSetting.disableSearch) 0f else 6f
        val btnGap = 6f
        val totalW = searchW + searchGap + hudBtnW + btnGap + configBtnW
        val startX = (currentScreen.width - totalW) * 0.5f

        M3Shapes.withGlobalAlpha(screenAlpha) {
            if (!UiSetting.disableSearch) {
                val sx = startX
                searchRect = floatArrayOf(sx, dockY, sx + searchW, dockY + dockH)
                val hoveringSearch = mx in sx..(sx + searchW) && my in dockY..(dockY + dockH)
                val hoverAmt = searchHoverSpring.animateTo(if (hoveringSearch) 1f else 0f).coerceIn(0f, 1f)
                val radius = dockH * 0.5f

                val outline = M3Shapes.lerpColor(
                    UiSetting.getHudOutlineColor(0.35f) ?: Color(0, 0, 0, 0),
                    scheme.primary,
                    maxOf(clampedFocus, hoverAmt * 0.45f)
                )

                M3Shapes.drawM3Card(
                    matrices = context.pose(),
                    x = sx,
                    y = dockY,
                    width = searchW,
                    height = dockH,
                    radius = radius,
                    fillColor = UiSetting.getHudSurface(UiSetting.SurfaceLevel.HIGHEST, alphaBoost = 18),
                    outlineColor = outline.takeIf { it.alpha > 2 },
                    outlineWidth = 0.8f + 0.4f * clampedFocus,
                    elevation = if (UiSetting.uiShadow) 2.2f else 0f
                )

                // Minimalist search icon
                M3Shapes.drawSearchIcon(
                    context.pose(),
                    sx + 11.5f,
                    dockY + dockH * 0.5f,
                    3.8f,
                    M3Shapes.lerpColor(scheme.onSurfaceVariant, scheme.primary, clampedFocus),
                    1.15f
                )

                val displayText = if (queryString.isEmpty()) {
                    if (inSearching) "Type to filter..." else "Search..."
                } else {
                    queryString
                }

                val textX = sx + 21f
                drawDelegate.drawText(
                    context.pose(),
                    displayText,
                    textX,
                    dockY + (dockH - drawDelegate.textHeight) * 0.5f,
                    if (queryString.isEmpty()) scheme.onSurfaceVariant else scheme.onSurface
                )

                if (inSearching) {
                    val caretPulse = ((sin(System.currentTimeMillis() * 0.01) + 1.0) * 0.5).toFloat()
                    val caretOffset = if (queryString.isEmpty()) 0f else drawDelegate.getStringWidth(queryString) + 1f
                    M3Shapes.drawPill(
                        context.pose(),
                        textX + caretOffset,
                        dockY + 5.5f,
                        1.1f,
                        dockH - 11f,
                        M3Shapes.scaleAlpha(scheme.primary, 0.25f + 0.75f * caretPulse)
                    )
                }

                // Trailing match count + minimal clear button only when query is non-empty
                if (queryString.isNotEmpty()) {
                    val badgeText = "$matchCount"
                    val badgeW = drawDelegate.getStringWidth(badgeText) + 6f
                    val clearSize = 13f
                    val clearX = sx + searchW - clearSize - 4.5f
                    val clearY = dockY + (dockH - clearSize) * 0.5f
                    clearRect = floatArrayOf(clearX, clearY, clearX + clearSize, clearY + clearSize)

                    val hoverClear = mx in clearX..(clearX + clearSize) && my in clearY..(clearY + clearSize)
                    val clearHover = clearHoverSpring.animateTo(if (hoverClear) 1f else 0f).coerceIn(0f, 1f)

                    drawDelegate.drawText(
                        context.pose(),
                        badgeText,
                        clearX - badgeW,
                        dockY + (dockH - drawDelegate.textHeight) * 0.5f,
                        scheme.primary
                    )

                    if (clearHover > 0.02f) {
                        M3Shapes.drawCircle(
                            context.pose(),
                            clearX + clearSize * 0.5f,
                            clearY + clearSize * 0.5f,
                            clearSize * 0.5f * (0.85f + 0.15f * clearHover),
                            M3Shapes.scaleAlpha(scheme.errorContainer, clearHover),
                            12
                        )
                    }
                    M3Shapes.drawCross(
                        context.pose(),
                        clearX + clearSize * 0.5f,
                        clearY + clearSize * 0.5f,
                        5.8f,
                        M3Shapes.lerpColor(scheme.onSurfaceVariant, scheme.onErrorContainer, clearHover),
                        1.1f
                    )
                } else {
                    clearRect = floatArrayOf(0f, 0f, 0f, 0f)
                }
            } else {
                searchRect = floatArrayOf(0f, 0f, 0f, 0f)
                clearRect = floatArrayOf(0f, 0f, 0f, 0f)
            }

            // Minimalist floating HUD Editor switch pill with spring hover lift
            val bx = startX + searchW + searchGap
            hudBtnRect = floatArrayOf(bx, dockY, bx + hudBtnW, dockY + dockH)
            val hoverHudBtn = mx in bx..(bx + hudBtnW) && my in dockY..(dockY + dockH)
            val btnLift = hudBtnHoverSpring.animateTo(if (hoverHudBtn) 1f else 0f)
            val clampedLift = btnLift.coerceIn(0f, 1f)
            val btnScale = (1f + 0.035f * btnLift).coerceIn(0.94f, 1.08f)

            val btnCx = bx + hudBtnW * 0.5f
            val btnCy = dockY + dockH * 0.5f - clampedLift * 1.0f
            context.pose().pushMatrix()
            context.pose().translate(btnCx, btnCy)
            context.pose().scale(btnScale, btnScale)
            context.pose().translate(-btnCx, -(dockY + dockH * 0.5f))
            try {
                val baseFill = UiSetting.getHudSurface(UiSetting.SurfaceLevel.HIGHEST, alphaBoost = 18)
                val fill = M3Shapes.lerpColor(baseFill, scheme.primaryContainer, clampedLift * 0.85f)
                val textCol = M3Shapes.lerpColor(scheme.onSurface, scheme.onPrimaryContainer, clampedLift * 0.85f)
                M3Shapes.drawM3Card(
                    matrices = context.pose(),
                    x = bx,
                    y = dockY,
                    width = hudBtnW,
                    height = dockH,
                    radius = dockH * 0.5f,
                    fillColor = fill,
                    outlineColor = M3Shapes.lerpColor(
                        UiSetting.getHudOutlineColor(0.35f) ?: Color(0, 0, 0, 0),
                        scheme.primary,
                        clampedLift * 0.7f
                    ).takeIf { it.alpha > 2 },
                    outlineWidth = 0.8f,
                    elevation = if (UiSetting.uiShadow) 2.2f else 0f
                )
                drawDelegate.drawText(
                    context.pose(),
                    hudLabel,
                    bx + (hudBtnW - drawDelegate.getStringWidth(hudLabel)) * 0.5f,
                    dockY + (dockH - drawDelegate.textHeight) * 0.5f,
                    textCol
                )
            } finally {
                context.pose().popMatrix()
            }

            // Floating Configs Manager switch pill
            val cxBtn = bx + hudBtnW + btnGap
            configBtnRect = floatArrayOf(cxBtn, dockY, cxBtn + configBtnW, dockY + dockH)
            val hoverConfigBtn = mx in cxBtn..(cxBtn + configBtnW) && my in dockY..(dockY + dockH)
            val cfgLift = configBtnHoverSpring.animateTo(if (hoverConfigBtn) 1f else 0f)
            val clampedCfgLift = cfgLift.coerceIn(0f, 1f)
            val cfgScale = (1f + 0.035f * cfgLift).coerceIn(0.94f, 1.08f)

            val cfgCx = cxBtn + configBtnW * 0.5f
            val cfgCy = dockY + dockH * 0.5f - clampedCfgLift * 1.0f
            context.pose().pushMatrix()
            context.pose().translate(cfgCx, cfgCy)
            context.pose().scale(cfgScale, cfgScale)
            context.pose().translate(-cfgCx, -(dockY + dockH * 0.5f))
            try {
                val baseFill = UiSetting.getHudSurface(UiSetting.SurfaceLevel.HIGHEST, alphaBoost = 18)
                val fill = M3Shapes.lerpColor(baseFill, scheme.secondaryContainer, clampedCfgLift * 0.85f)
                val textCol = M3Shapes.lerpColor(scheme.onSurface, scheme.onSecondaryContainer, clampedCfgLift * 0.85f)
                M3Shapes.drawM3Card(
                    matrices = context.pose(),
                    x = cxBtn,
                    y = dockY,
                    width = configBtnW,
                    height = dockH,
                    radius = dockH * 0.5f,
                    fillColor = fill,
                    outlineColor = M3Shapes.lerpColor(
                        UiSetting.getHudOutlineColor(0.35f) ?: Color(0, 0, 0, 0),
                        scheme.secondary,
                        clampedCfgLift * 0.7f
                    ).takeIf { it.alpha > 2 },
                    outlineWidth = 0.8f,
                    elevation = if (UiSetting.uiShadow) 2.2f else 0f
                )
                drawDelegate.drawText(
                    context.pose(),
                    configLabel,
                    cxBtn + (configBtnW - drawDelegate.getStringWidth(configLabel)) * 0.5f,
                    dockY + (dockH - drawDelegate.textHeight) * 0.5f,
                    textCol
                )
            } finally {
                context.pose().popMatrix()
            }
        }
    }

    override fun mouseClicked(mouseX: Double, mouseY: Double, button: Int): Boolean {
        val mx = mouseX.toFloat()
        val my = mouseY.toFloat()

        if (button == 0) {
            // Clear search button
            if (queryString.isNotEmpty() && mx in clearRect[0]..clearRect[2] && my in clearRect[1]..clearRect[3]) {
                queryString = ""
                inSearching = false
                updatePanelModule()
                return true
            }
            // Search bar focus
            if (!UiSetting.disableSearch && mx in searchRect[0]..searchRect[2] && my in searchRect[1]..searchRect[3]) {
                inSearching = true
                return true
            }
            // Switch to HUD Editor button
            if (mx in hudBtnRect[0]..hudBtnRect[2] && my in hudBtnRect[1]..hudBtnRect[3]) {
                hudBtnHoverSpring.impulse(-3.2f)
                HUDEditor.enable()
                return true
            }
            // Switch to Config Manager button
            if (mx in configBtnRect[0]..configBtnRect[2] && my in configBtnRect[1]..configBtnRect[3]) {
                configBtnHoverSpring.impulse(-3.2f)
                ConfigManagerScreen.open()
                return true
            }
        }

        inSearching = false
        return super.mouseClicked(mouseX, mouseY, button)
    }

    override fun keyTyped(keyCode: Int): Boolean {
        if (super.keyTyped(keyCode)) {
            return true
        }

        if (UiSetting.searchDebug) ChatUtil.sendMessage(keyCode.toString())

        if (!inSearching && keyCode != 0 && keyCode == ClickGui.bind) {
            onClose()
            return true
        }

        val ctrlDown = dev.dyzjct.kura.util.player.KeyboardUtils.isCtrlDown

        if (!UiSetting.disableSearch && (
                keyCode == InputConstants.KEY_RETURN ||
                keyCode == InputConstants.KEY_NUMPADENTER ||
                (ctrlDown && keyCode == InputConstants.KEY_F)
            )
        ) {
            inSearching = if (keyCode == InputConstants.KEY_RETURN || keyCode == InputConstants.KEY_NUMPADENTER) !inSearching else true
            return true
        }

        if (!inSearching) {
            if (keyCode == InputConstants.KEY_ESCAPE && queryString.isNotEmpty()) {
                queryString = ""
                updatePanelModule()
                return true
            }
            return false
        }

        if (UiSetting.disableSearch) {
            inSearching = false
            return false
        }

        when (keyCode) {
            InputConstants.KEY_ESCAPE -> {
                if (queryString.isNotEmpty()) {
                    queryString = ""
                    updatePanelModule()
                }
                inSearching = false
                return true
            }

            InputConstants.KEY_BACKSPACE -> {
                if (queryString.isNotEmpty()) {
                    queryString = queryString.dropLast(1)
                    updatePanelModule()
                }
                return true
            }
        }

        return true
    }

    override fun charTyped(chr: Char, modifiers: Int): Boolean {
        if (super.charTyped(chr, modifiers)) {
            return true
        }

        if (inSearching && !UiSetting.disableSearch && !Character.isISOControl(chr)) {
            queryString += chr
            updatePanelModule()
            return true
        }

        return false
    }

    override fun onClose() {
        inSearching = false
        if (queryString.isNotEmpty()) {
            queryString = ""
            updatePanelModule()
        }
        super.onClose()
        if (ClickGui.isEnabled) ClickGui.disable()
    }

    private fun updatePanelModule() {
        val needle = queryString.lowercase()
        var total = 0
        elements.mapNotNull { it as? Panel }.forEach { panel ->
            total += panel.filterModulesByName { moduleName ->
                moduleName.lowercase().contains(needle)
            }
        }
        matchCount = total
    }

    fun updatePanelModuleOnModeChange() {
        elements.mapNotNull { it as? Panel }.forEach {
            it.getModules()
        }
    }
}
