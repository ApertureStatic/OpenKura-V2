package dev.dyzjct.kura.gui.clickgui

import com.mojang.blaze3d.platform.InputConstants
import dev.dyzjct.kura.manager.FileManager
import dev.dyzjct.kura.module.ModuleManager
import dev.dyzjct.kura.module.modules.client.ClickGui
import dev.dyzjct.kura.module.modules.client.HUDEditor
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component as Text
import java.awt.Color
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

object ConfigManagerScreen : Screen(Text.empty()) {
    private enum class InputField { NONE, SEARCH, NEW_NAME, RENAME }

    private data class Rect(val x1: Float, val y1: Float, val x2: Float, val y2: Float) {
        fun contains(x: Float, y: Float): Boolean = x in x1..x2 && y in y1..y2
    }

    private data class RowActionRects(
        val configName: String,
        val isDefault: Boolean,
        val loadRect: Rect,
        val saveRect: Rect,
        val renameRect: Rect?,
        val deleteRect: Rect?
    )

    private val mc = Minecraft.getInstance()
    private val drawDelegate get() = DrawDelegateSelector.currentDrawDelegate

    private var configs: List<FileManager.ConfigEntry> = emptyList()
    private var searchQuery = ""
    private var newConfigName = ""
    private var renamingTarget: String? = null
    private var renameDraft = ""
    private var pendingDeleteName: String? = null
    private var pendingDeleteExpiresAt = 0L

    private var statusMessage: String? = null
    private var statusIsError = false
    private var statusExpiresAt = 0L

    private var focusedField: InputField = InputField.NONE
        set(value) {
            if (field == value) return
            val input = mc.textInputManager()
            if (field != InputField.NONE) input.stopTextInput(this)
            field = value
            if (value != InputField.NONE) input.startTextInput(this)
        }

    // Smooth scroll & entrance animations
    private val openSpring = SpringValue(0f, { SpringSpec.spatialDefault() }, epsilon = 0.002f)
    private val scrollSpring = SpringValue(0f, { SpringSpec.spatialFast() }, epsilon = 0.05f)
    private var targetScroll = 0f
    private var maxScroll = 0f

    // Interactive hitboxes updated every frame
    private var refreshRect = Rect(0f, 0f, 0f, 0f)
    private var folderRect = Rect(0f, 0f, 0f, 0f)
    private var searchRect = Rect(0f, 0f, 0f, 0f)
    private var newNameRect = Rect(0f, 0f, 0f, 0f)
    private var createBtnRect = Rect(0f, 0f, 0f, 0f)
    private var listAreaRect = Rect(0f, 0f, 0f, 0f)
    private var dockGuiRect = Rect(0f, 0f, 0f, 0f)
    private var dockHudRect = Rect(0f, 0f, 0f, 0f)
    private val rowActionRects = mutableListOf<RowActionRects>()

    private val guiBtnSpring = SpringValue(0f, { SpringSpec.spatialBounce() }, epsilon = 0.002f)
    private val hudBtnSpring = SpringValue(0f, { SpringSpec.spatialBounce() }, epsilon = 0.002f)

    fun open() {
        if (mc.gui.screen() === ClickGuiScreen) {
            ClickGuiScreen.onClose()
        } else if (mc.gui.screen() === HudEditorScreen) {
            HudEditorScreen.onClose()
        }
        mc.gui.setScreen(this)
    }

    override fun isPauseScreen(): Boolean = false

    override fun added() {
        super.added()
        openSpring.snapTo(0f)
        targetScroll = 0f
        scrollSpring.snapTo(0f)
        focusedField = InputField.NONE
        renamingTarget = null
        pendingDeleteName = null
        refreshConfigs()
    }

    override fun removed() {
        focusedField = InputField.NONE
        renamingTarget = null
        pendingDeleteName = null
        super.removed()
    }

    private fun refreshConfigs() {
        configs = FileManager.listConfigs()
    }

    private fun showStatus(message: String, isError: Boolean = false) {
        statusMessage = message
        statusIsError = isError
        statusExpiresAt = System.currentTimeMillis() + 3000L
    }

    private fun filteredConfigs(): List<FileManager.ConfigEntry> {
        val needle = searchQuery.trim().lowercase()
        if (needle.isEmpty()) return configs
        return configs.filter { it.name.lowercase().contains(needle) }
    }

    override fun extractBackground(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        extractBlurredBackground(context)
        val anim = openSpring.value.coerceIn(0f, 1f)
        val scrim = UiSetting.getM3Scheme().scrim
        val scrimAlpha = (scrim.alpha * 0.50f * anim).toInt().coerceIn(0, 255)
        if (scrimAlpha > 1) {
            Render2DEngine.drawRect(
                context.pose(),
                0f,
                0f,
                mc.window.guiScaledWidth.toFloat(),
                mc.window.guiScaledHeight.toFloat(),
                Color(scrim.red, scrim.green, scrim.blue, scrimAlpha)
            )
        }
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val now = System.currentTimeMillis()
        if (pendingDeleteName != null && now > pendingDeleteExpiresAt) {
            pendingDeleteName = null
        }
        if (statusMessage != null && now > statusExpiresAt) {
            statusMessage = null
        }

        val mx = mouseX.toFloat()
        val my = mouseY.toFloat()
        val screenW = mc.window.guiScaledWidth.toFloat().coerceAtLeast(1f)
        val screenH = mc.window.guiScaledHeight.toFloat().coerceAtLeast(1f)
        val scheme = UiSetting.getM3Scheme()

        val animRaw = openSpring.animateTo(1f)
        val alpha = animRaw.coerceIn(0f, 1f)
        if (alpha <= 0.01f) return

        val cardW = min(460f, screenW - 36f).coerceAtLeast(260f)
        val cardH = min(296f, screenH - 76f).coerceAtLeast(180f)
        val cardX = (screenW - cardW) * 0.5f
        val cardY = (screenH - cardH - 22f) * 0.5f + (1f - alpha) * 10f
        val cardR = UiSetting.expressiveRadius(UiSetting.ShapeToken.LARGE).coerceAtLeast(10f)

        M3Shapes.withGlobalAlpha(alpha) {
            // Main M3 Card container
            M3Shapes.drawM3Card(
                matrices = context.pose(),
                x = cardX,
                y = cardY,
                width = cardW,
                height = cardH,
                radius = cardR,
                fillColor = UiSetting.getHudSurface(UiSetting.SurfaceLevel.HIGH, alphaBoost = 24),
                outlineColor = UiSetting.getHudOutlineColor(0.45f),
                outlineWidth = 0.85f,
                elevation = if (UiSetting.uiShadow) 3.0f else 0f
            )

            val pad = 12f
            var cursorY = cardY + pad

            // Header row: Title + Active summary + Refresh / Folder buttons
            val title = "Config Manager"
            drawDelegate.drawText(context.pose(), title, cardX + pad, cursorY + 1f, scheme.onSurface)

            val enabledCount = ModuleManager.moduleList.count { it.isEnabled }
            val subText = "Active: ${FileManager.activeConfigName} · $enabledCount modules enabled"
            drawDelegate.drawText(
                context.pose(),
                subText,
                cardX + pad,
                cursorY + drawDelegate.textHeight + 3f,
                scheme.onSurfaceVariant
            )

            val btnH = 16f
            val folderLabel = "Folder"
            val refreshLabel = "Refresh"
            val folderW = drawDelegate.getStringWidth(folderLabel) + 14f
            val refreshW = drawDelegate.getStringWidth(refreshLabel) + 14f

            val folderX = cardX + cardW - pad - folderW
            val refreshX = folderX - 5f - refreshW
            folderRect = Rect(folderX, cursorY, folderX + folderW, cursorY + btnH)
            refreshRect = Rect(refreshX, cursorY, refreshX + refreshW, cursorY + btnH)

            drawActionPill(context, refreshRect, refreshLabel, mx, my, scheme.surfaceContainerHighest, scheme.onSurface, scheme.primaryContainer, scheme.onPrimaryContainer)
            drawActionPill(context, folderRect, folderLabel, mx, my, scheme.surfaceContainerHighest, scheme.onSurface, scheme.primaryContainer, scheme.onPrimaryContainer)

            cursorY += drawDelegate.textHeight * 2f + 10f

            // Toolbar row: Search input (left) + New config input & Save button (right)
            val toolH = 19f
            val createLabel = "+ Save"
            val createW = drawDelegate.getStringWidth(createLabel) + 14f
            val gap = 6f
            val availW = cardW - pad * 2f - createW - gap * 2f
            val searchW = (availW * 0.45f).coerceAtLeast(80f)
            val newNameW = (availW - searchW).coerceAtLeast(80f)

            searchRect = Rect(cardX + pad, cursorY, cardX + pad + searchW, cursorY + toolH)
            newNameRect = Rect(searchRect.x2 + gap, cursorY, searchRect.x2 + gap + newNameW, cursorY + toolH)
            createBtnRect = Rect(newNameRect.x2 + gap, cursorY, newNameRect.x2 + gap + createW, cursorY + toolH)

            drawTextInput(
                context = context,
                rect = searchRect,
                text = searchQuery,
                placeholder = "Search configs...",
                focused = focusedField == InputField.SEARCH,
                withSearchIcon = true,
                mx = mx,
                my = my
            )

            drawTextInput(
                context = context,
                rect = newNameRect,
                text = newConfigName,
                placeholder = "New config name...",
                focused = focusedField == InputField.NEW_NAME,
                withSearchIcon = false,
                mx = mx,
                my = my
            )

            drawActionPill(
                context = context,
                rect = createBtnRect,
                label = createLabel,
                mx = mx,
                my = my,
                idleBg = scheme.primary,
                idleFg = scheme.onPrimary,
                hoverBg = M3Shapes.lerpColor(scheme.primary, Color.WHITE, 0.12f),
                hoverFg = scheme.onPrimary
            )

            cursorY += toolH + 8f

            // Optional transient status toast banner
            statusMessage?.let { msg ->
                val bannerH = 15f
                val bg = if (statusIsError) scheme.errorContainer else scheme.secondaryContainer
                val fg = if (statusIsError) scheme.onErrorContainer else scheme.onSecondaryContainer
                M3Shapes.drawRoundedRect(
                    context.pose(),
                    cardX + pad,
                    cursorY,
                    cardW - pad * 2f,
                    bannerH,
                    bannerH * 0.5f,
                    bg
                )
                drawDelegate.drawText(
                    context.pose(),
                    msg,
                    cardX + pad + 8f,
                    cursorY + (bannerH - drawDelegate.textHeight) * 0.5f,
                    fg
                )
                cursorY += bannerH + 6f
            }

            // Config list area (scissored & scrollable)
            val listTop = cursorY
            val listBottom = cardY + cardH - pad
            val listH = (listBottom - listTop).coerceAtLeast(24f)
            listAreaRect = Rect(cardX + pad, listTop, cardX + cardW - pad, listBottom)

            val visibleList = filteredConfigs()
            val rowH = 34f
            val rowGap = 5f
            val contentH = if (visibleList.isEmpty()) 0f else visibleList.size * rowH + (visibleList.size - 1) * rowGap
            maxScroll = (contentH - listH).coerceAtLeast(0f)
            targetScroll = targetScroll.coerceIn(0f, maxScroll)
            val scrollY = scrollSpring.animateTo(targetScroll)

            rowActionRects.clear()

            context.enableScissor(
                listAreaRect.x1.toInt(),
                listAreaRect.y1.toInt(),
                listAreaRect.x2.toInt(),
                listAreaRect.y2.toInt()
            )
            try {
                if (visibleList.isEmpty()) {
                    val emptyText = if (searchQuery.isBlank()) "No configs found" else "No matching configs"
                    val tw = drawDelegate.getStringWidth(emptyText)
                    drawDelegate.drawText(
                        context.pose(),
                        emptyText,
                        listAreaRect.x1 + ((listAreaRect.x2 - listAreaRect.x1) - tw) * 0.5f,
                        listTop + (listH - drawDelegate.textHeight) * 0.5f,
                        scheme.onSurfaceVariant
                    )
                } else {
                    var rowY = listTop - scrollY
                    val rowW = listAreaRect.x2 - listAreaRect.x1
                    for (entry in visibleList) {
                        if (rowY + rowH >= listTop - 2f && rowY <= listBottom + 2f) {
                            drawConfigRow(context, entry, listAreaRect.x1, rowY, rowW, rowH, mx, my)
                        }
                        rowY += rowH + rowGap
                    }
                }
            } finally {
                context.disableScissor()
            }

            // Minimalist scrollbar indicator when content overflows
            if (maxScroll > 1f) {
                val trackH = listH
                val thumbH = max(18f, trackH * (listH / contentH))
                val thumbY = listTop + (scrollY / maxScroll) * (trackH - thumbH)
                M3Shapes.drawPill(
                    context.pose(),
                    cardX + cardW - 6f,
                    thumbY,
                    2.2f,
                    thumbH,
                    M3Shapes.withAlpha(scheme.outlineVariant, 160)
                )
            }

            // Bottom floating Dock (ClickGUI / HUD Editor)
            renderBottomDock(context, mx, my, screenW, screenH, alpha)
        }
    }

    private fun drawConfigRow(
        context: GuiGraphicsExtractor,
        entry: FileManager.ConfigEntry,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        mx: Float,
        my: Float
    ) {
        val scheme = UiSetting.getM3Scheme()
        val isActive = entry.name.equals(FileManager.activeConfigName, ignoreCase = true)
        val isRenaming = renamingTarget != null && renamingTarget.equals(entry.name, ignoreCase = true)
        val isConfirmingDelete = pendingDeleteName != null && pendingDeleteName.equals(entry.name, ignoreCase = true)
        val hoveringRow = mx in x..(x + w) && my in y..(y + h) && listAreaRect.contains(mx, my)

        val rowRadius = UiSetting.expressiveRadius(UiSetting.ShapeToken.MEDIUM).coerceAtMost(8f)
        val bg = when {
            isActive -> M3Shapes.lerpColor(scheme.surfaceContainerHighest, scheme.primaryContainer, 0.28f)
            hoveringRow -> scheme.surfaceContainerHighest
            else -> M3Shapes.withAlpha(scheme.surfaceContainerHigh, 200)
        }
        val outline = when {
            isActive -> M3Shapes.withAlpha(scheme.primary, 175)
            hoveringRow -> M3Shapes.withAlpha(scheme.outline, 130)
            else -> M3Shapes.withAlpha(scheme.outlineVariant, 80)
        }

        M3Shapes.drawRoundedRect(context.pose(), x, y, w, h, rowRadius, bg)
        M3Shapes.drawRoundedOutline(context.pose(), x, y, w, h, rowRadius, 0.8f, outline)

        // Status dot
        val dotColor = if (isActive) scheme.primary else M3Shapes.withAlpha(scheme.outlineVariant, 180)
        M3Shapes.drawCircle(context.pose(), x + 10f, y + h * 0.5f, 3.0f, dotColor, 12)

        // Action buttons on the right
        val btnH = 15f
        val btnY = y + (h - btnH) * 0.5f
        val btnGap = 4f
        var rightCursor = x + w - 7f

        val deleteRect: Rect?
        val renameRect: Rect?

        if (!entry.isDefault) {
            val delLabel = if (isConfirmingDelete) "Confirm?" else "×"
            val delW = drawDelegate.getStringWidth(delLabel) + if (isConfirmingDelete) 10f else 9f
            rightCursor -= delW
            deleteRect = Rect(rightCursor, btnY, rightCursor + delW, btnY + btnH)
            drawActionPill(
                context = context,
                rect = deleteRect,
                label = delLabel,
                mx = mx,
                my = my,
                idleBg = if (isConfirmingDelete) scheme.error else M3Shapes.withAlpha(scheme.errorContainer, 150),
                idleFg = if (isConfirmingDelete) scheme.onError else scheme.onErrorContainer,
                hoverBg = scheme.error,
                hoverFg = scheme.onError
            )
            rightCursor -= btnGap

            val renLabel = if (isRenaming) "OK" else "Rename"
            val renW = drawDelegate.getStringWidth(renLabel) + 10f
            rightCursor -= renW
            renameRect = Rect(rightCursor, btnY, rightCursor + renW, btnY + btnH)
            drawActionPill(
                context = context,
                rect = renameRect,
                label = renLabel,
                mx = mx,
                my = my,
                idleBg = if (isRenaming) scheme.primary else scheme.surfaceContainerHigh,
                idleFg = if (isRenaming) scheme.onPrimary else scheme.onSurfaceVariant,
                hoverBg = scheme.secondaryContainer,
                hoverFg = scheme.onSecondaryContainer
            )
            rightCursor -= btnGap
        } else {
            deleteRect = null
            renameRect = null
        }

        val saveLabel = "Save"
        val saveW = drawDelegate.getStringWidth(saveLabel) + 10f
        rightCursor -= saveW
        val saveRect = Rect(rightCursor, btnY, rightCursor + saveW, btnY + btnH)
        drawActionPill(
            context = context,
            rect = saveRect,
            label = saveLabel,
            mx = mx,
            my = my,
            idleBg = scheme.surfaceContainerHigh,
            idleFg = scheme.onSurface,
            hoverBg = scheme.secondaryContainer,
            hoverFg = scheme.onSecondaryContainer
        )
        rightCursor -= btnGap

        val loadLabel = "Load"
        val loadW = drawDelegate.getStringWidth(loadLabel) + 10f
        rightCursor -= loadW
        val loadRect = Rect(rightCursor, btnY, rightCursor + loadW, btnY + btnH)
        drawActionPill(
            context = context,
            rect = loadRect,
            label = loadLabel,
            mx = mx,
            my = my,
            idleBg = if (isActive) M3Shapes.withAlpha(scheme.primary, 65) else scheme.primaryContainer,
            idleFg = if (isActive) scheme.primary else scheme.onPrimaryContainer,
            hoverBg = scheme.primary,
            hoverFg = scheme.onPrimary
        )

        rowActionRects.add(RowActionRects(entry.name, entry.isDefault, loadRect, saveRect, renameRect, deleteRect))

        // Left text info (or inline rename input)
        val textX = x + 19f
        val maxTextW = (loadRect.x1 - 8f - textX).coerceAtLeast(40f)
        if (isRenaming) {
            val editRect = Rect(textX, y + 6f, textX + maxTextW, y + h - 6f)
            drawTextInput(
                context = context,
                rect = editRect,
                text = renameDraft,
                placeholder = "New name...",
                focused = focusedField == InputField.RENAME,
                withSearchIcon = false,
                mx = mx,
                my = my
            )
        } else {
            val nameY = y + 5.5f
            drawDelegate.drawText(context.pose(), entry.name, textX, nameY, scheme.onSurface)

            if (isActive) {
                val badge = "Active"
                val badgeX = textX + drawDelegate.getStringWidth(entry.name) + 6f
                val badgeW = drawDelegate.getStringWidth(badge) + 8f
                val badgeH = drawDelegate.textHeight + 2f
                if (badgeX + badgeW < loadRect.x1 - 4f) {
                    M3Shapes.drawPill(context.pose(), badgeX, nameY - 1f, badgeW, badgeH, scheme.primary)
                    drawDelegate.drawText(context.pose(), badge, badgeX + 4f, nameY, scheme.onPrimary)
                }
            }

            val meta = "${formatRelativeTime(entry.lastModified)} · ${entry.enabledModules} enabled · ${formatSize(entry.sizeBytes)}"
            drawDelegate.drawText(
                context.pose(),
                meta,
                textX,
                y + h - drawDelegate.textHeight - 5.5f,
                scheme.onSurfaceVariant
            )
        }
    }

    private fun drawTextInput(
        context: GuiGraphicsExtractor,
        rect: Rect,
        text: String,
        placeholder: String,
        focused: Boolean,
        withSearchIcon: Boolean,
        mx: Float,
        my: Float
    ) {
        val scheme = UiSetting.getM3Scheme()
        val hover = rect.contains(mx, my)
        val w = rect.x2 - rect.x1
        val h = rect.y2 - rect.y1
        val radius = h * 0.5f

        val outline = when {
            focused -> scheme.primary
            hover -> scheme.outline
            else -> M3Shapes.withAlpha(scheme.outlineVariant, 120)
        }
        M3Shapes.drawRoundedRect(context.pose(), rect.x1, rect.y1, w, h, radius, scheme.surfaceContainerHighest)
        M3Shapes.drawRoundedOutline(context.pose(), rect.x1, rect.y1, w, h, radius, if (focused) 1.05f else 0.75f, outline)

        var textX = rect.x1 + 8f
        if (withSearchIcon) {
            M3Shapes.drawSearchIcon(
                context.pose(),
                rect.x1 + 10f,
                rect.y1 + h * 0.5f,
                3.4f,
                if (focused) scheme.primary else scheme.onSurfaceVariant,
                1.1f
            )
            textX = rect.x1 + 19f
        }

        val display = if (text.isEmpty()) placeholder else text
        val color = if (text.isEmpty()) scheme.onSurfaceVariant else scheme.onSurface
        drawDelegate.drawText(
            context.pose(),
            display,
            textX,
            rect.y1 + (h - drawDelegate.textHeight) * 0.5f,
            color
        )

        if (focused) {
            val caretPulse = ((sin(System.currentTimeMillis() * 0.01) + 1.0) * 0.5).toFloat()
            val caretOffset = if (text.isEmpty()) 0f else drawDelegate.getStringWidth(text) + 1f
            val caretX = (textX + caretOffset).coerceAtMost(rect.x2 - 5f)
            M3Shapes.drawPill(
                context.pose(),
                caretX,
                rect.y1 + 4.5f,
                1.1f,
                h - 9f,
                M3Shapes.scaleAlpha(scheme.primary, 0.25f + 0.75f * caretPulse)
            )
        }
    }

    private fun drawActionPill(
        context: GuiGraphicsExtractor,
        rect: Rect,
        label: String,
        mx: Float,
        my: Float,
        idleBg: Color,
        idleFg: Color,
        hoverBg: Color,
        hoverFg: Color
    ) {
        val hover = rect.contains(mx, my)
        val w = rect.x2 - rect.x1
        val h = rect.y2 - rect.y1
        val bg = if (hover) hoverBg else idleBg
        val fg = if (hover) hoverFg else idleFg
        M3Shapes.drawRoundedRect(context.pose(), rect.x1, rect.y1, w, h, h * 0.5f, bg)
        drawDelegate.drawText(
            context.pose(),
            label,
            rect.x1 + (w - drawDelegate.getStringWidth(label)) * 0.5f,
            rect.y1 + (h - drawDelegate.textHeight) * 0.5f,
            fg
        )
    }

    private fun renderBottomDock(
        context: GuiGraphicsExtractor,
        mx: Float,
        my: Float,
        screenW: Float,
        screenH: Float,
        alpha: Float
    ) {
        val scheme = UiSetting.getM3Scheme()
        val dockRise = (1f - alpha) * 12f
        val barH = 22f
        val btnH = 16f
        val padX = 4f
        val gap = 4f

        val guiLabel = "ClickGUI"
        val hudLabel = "HUD Editor"
        val guiW = drawDelegate.getStringWidth(guiLabel) + 14f
        val hudW = drawDelegate.getStringWidth(hudLabel) + 14f
        val barW = padX * 2f + guiW + gap + hudW
        val barX = (screenW - barW) * 0.5f
        val barY = screenH - barH - 12f + dockRise

        M3Shapes.drawM3Card(
            matrices = context.pose(),
            x = barX,
            y = barY,
            width = barW,
            height = barH,
            radius = barH * 0.5f,
            fillColor = UiSetting.getHudSurface(UiSetting.SurfaceLevel.HIGHEST, alphaBoost = 24),
            outlineColor = UiSetting.getHudOutlineColor(0.45f),
            outlineWidth = 0.8f,
            elevation = if (UiSetting.uiShadow) 2.2f else 0f
        )

        val btnY = barY + (barH - btnH) * 0.5f
        dockGuiRect = Rect(barX + padX, btnY, barX + padX + guiW, btnY + btnH)
        dockHudRect = Rect(dockGuiRect.x2 + gap, btnY, dockGuiRect.x2 + gap + hudW, btnY + btnH)

        drawDockSpringButton(context, dockGuiRect, guiLabel, guiBtnSpring, mx, my, scheme.primaryContainer, scheme.onPrimaryContainer)
        drawDockSpringButton(context, dockHudRect, hudLabel, hudBtnSpring, mx, my, scheme.surfaceContainerHigh, scheme.onSurface)
    }

    private fun drawDockSpringButton(
        context: GuiGraphicsExtractor,
        rect: Rect,
        label: String,
        spring: SpringValue,
        mx: Float,
        my: Float,
        hoverBg: Color,
        hoverFg: Color
    ) {
        val scheme = UiSetting.getM3Scheme()
        val hover = rect.contains(mx, my)
        val anim = spring.animateTo(if (hover) 1f else 0f)
        val clamped = anim.coerceIn(0f, 1f)
        val scale = (1f + 0.03f * anim).coerceIn(0.92f, 1.07f)
        val w = rect.x2 - rect.x1
        val h = rect.y2 - rect.y1
        val cx = rect.x1 + w * 0.5f
        val cy = rect.y1 + h * 0.5f

        context.pose().pushMatrix()
        context.pose().translate(cx, cy)
        context.pose().scale(scale, scale)
        context.pose().translate(-cx, -cy)
        try {
            val bg = M3Shapes.lerpColor(Color(0, 0, 0, 0), hoverBg, clamped)
            val fg = M3Shapes.lerpColor(scheme.onSurfaceVariant, hoverFg, clamped)
            if (bg.alpha > 2) {
                M3Shapes.drawRoundedRect(context.pose(), rect.x1, rect.y1, w, h, h * 0.5f, bg)
            }
            drawDelegate.drawText(
                context.pose(),
                label,
                rect.x1 + (w - drawDelegate.getStringWidth(label)) * 0.5f,
                rect.y1 + (h - drawDelegate.textHeight) * 0.5f,
                fg
            )
        } finally {
            context.pose().popMatrix()
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) {
            return super.mouseClicked(event, doubleClick)
        }
        val mx = event.x().toFloat()
        val my = event.y().toFloat()

        // Dock navigation
        if (dockGuiRect.contains(mx, my)) {
            guiBtnSpring.impulse(-3.0f)
            ClickGui.enable()
            return true
        }
        if (dockHudRect.contains(mx, my)) {
            hudBtnSpring.impulse(-3.0f)
            HUDEditor.enable()
            return true
        }

        // Header actions
        if (refreshRect.contains(mx, my)) {
            refreshConfigs()
            showStatus("Config list refreshed")
            return true
        }
        if (folderRect.contains(mx, my)) {
            if (FileManager.openConfigFolder()) {
                showStatus("Opened config folder")
            } else {
                showStatus("Could not open folder", isError = true)
            }
            return true
        }

        // Toolbar inputs & create
        if (searchRect.contains(mx, my)) {
            focusedField = InputField.SEARCH
            return true
        }
        if (newNameRect.contains(mx, my)) {
            focusedField = InputField.NEW_NAME
            return true
        }
        if (createBtnRect.contains(mx, my)) {
            commitCreateConfig()
            return true
        }

        // Row actions (only if inside scissored list viewport)
        if (listAreaRect.contains(mx, my)) {
            for (row in rowActionRects) {
                if (row.loadRect.contains(mx, my)) {
                    FileManager.loadConfig(row.configName)
                        .onSuccess { showStatus("Loaded '$it'") }
                        .onFailure { showStatus(it.message ?: "Failed to load", isError = true) }
                    refreshConfigs()
                    return true
                }
                if (row.saveRect.contains(mx, my)) {
                    FileManager.saveConfig(row.configName)
                        .onSuccess { showStatus("Saved '$it'") }
                        .onFailure { showStatus(it.message ?: "Failed to save", isError = true) }
                    refreshConfigs()
                    return true
                }
                if (row.renameRect != null && row.renameRect.contains(mx, my)) {
                    if (renamingTarget.equals(row.configName, ignoreCase = true)) {
                        commitRename()
                    } else {
                        renamingTarget = row.configName
                        renameDraft = row.configName
                        focusedField = InputField.RENAME
                    }
                    return true
                }
                if (row.deleteRect != null && row.deleteRect.contains(mx, my)) {
                    if (pendingDeleteName.equals(row.configName, ignoreCase = true)) {
                        pendingDeleteName = null
                        FileManager.deleteConfig(row.configName)
                            .onSuccess { showStatus("Deleted '${row.configName}'") }
                            .onFailure { showStatus(it.message ?: "Failed to delete", isError = true) }
                        refreshConfigs()
                    } else {
                        pendingDeleteName = row.configName
                        pendingDeleteExpiresAt = System.currentTimeMillis() + 2500L
                    }
                    return true
                }
            }
        }

        focusedField = InputField.NONE
        return super.mouseClicked(event, doubleClick)
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        horizontalAmount: Double,
        verticalAmount: Double
    ): Boolean {
        if (verticalAmount != 0.0 && maxScroll > 0f && listAreaRect.contains(mouseX.toFloat(), mouseY.toFloat())) {
            targetScroll = (targetScroll - (verticalAmount * 22.0).toFloat()).coerceIn(0f, maxScroll)
            return true
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val keyCode = event.key()
        if (keyCode == InputConstants.KEY_ESCAPE) {
            when (focusedField) {
                InputField.RENAME -> {
                    renamingTarget = null
                    focusedField = InputField.NONE
                    return true
                }
                InputField.SEARCH, InputField.NEW_NAME -> {
                    focusedField = InputField.NONE
                    return true
                }
                InputField.NONE -> {
                    onClose()
                    return true
                }
            }
        }

        if (focusedField != InputField.NONE) {
            when (keyCode) {
                InputConstants.KEY_BACKSPACE -> {
                    when (focusedField) {
                        InputField.SEARCH -> if (searchQuery.isNotEmpty()) searchQuery = searchQuery.dropLast(1)
                        InputField.NEW_NAME -> if (newConfigName.isNotEmpty()) newConfigName = newConfigName.dropLast(1)
                        InputField.RENAME -> if (renameDraft.isNotEmpty()) renameDraft = renameDraft.dropLast(1)
                        InputField.NONE -> {}
                    }
                    return true
                }
                InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                    when (focusedField) {
                        InputField.NEW_NAME -> commitCreateConfig()
                        InputField.RENAME -> commitRename()
                        InputField.SEARCH -> focusedField = InputField.NONE
                        InputField.NONE -> {}
                    }
                    return true
                }
            }
            return true
        }

        return super.keyPressed(event)
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (focusedField == InputField.NONE) {
            return super.charTyped(event)
        }
        val str = event.codepointAsString()
        for (ch in str) {
            if (Character.isISOControl(ch)) continue
            when (focusedField) {
                InputField.SEARCH -> if (searchQuery.length < 32) searchQuery += ch
                InputField.NEW_NAME -> if (newConfigName.length < 32) newConfigName += ch
                InputField.RENAME -> if (renameDraft.length < 32) renameDraft += ch
                InputField.NONE -> {}
            }
        }
        return true
    }

    private fun commitCreateConfig() {
        val clean = FileManager.sanitizeConfigName(newConfigName)
        if (clean.isEmpty()) {
            showStatus("Enter a config name first", isError = true)
            focusedField = InputField.NEW_NAME
            return
        }
        FileManager.saveConfig(clean)
            .onSuccess {
                newConfigName = ""
                focusedField = InputField.NONE
                refreshConfigs()
                showStatus("Saved config '$it'")
            }
            .onFailure {
                showStatus(it.message ?: "Failed to save config", isError = true)
            }
    }

    private fun commitRename() {
        val target = renamingTarget ?: return
        FileManager.renameConfig(target, renameDraft)
            .onSuccess {
                renamingTarget = null
                focusedField = InputField.NONE
                refreshConfigs()
                showStatus("Renamed to '$it'")
            }
            .onFailure {
                showStatus(it.message ?: "Rename failed", isError = true)
            }
    }

    private fun formatRelativeTime(timestamp: Long): String {
        if (timestamp <= 0L) return "Not saved yet"
        val diffSec = ((System.currentTimeMillis() - timestamp) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 60 -> "Just now"
            diffSec < 3600 -> "${diffSec / 60}m ago"
            diffSec < 86400 -> "${diffSec / 3600}h ago"
            else -> "${diffSec / 86400}d ago"
        }
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${(bytes / 102.4).roundToInt() / 10.0} KB"
            else -> "${(bytes / (1024.0 * 102.4)).roundToInt() / 10.0} MB"
        }
    }
}
