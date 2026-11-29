package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.command.CommandManager
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.util.chat.ChatUtil
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.input.MouseButtonInfo
import net.minecraft.client.gui.components.EditBox
import net.minecraft.network.chat.Component
import com.mojang.blaze3d.platform.InputConstants
import kotlin.math.abs
import kotlin.math.roundToInt

object CommandHUD : HUDModule(
    name = "CommandHUD",
    langName = "指令输入",
    x = 300f,
    y = 240f,
    category = Category.HUD,
    description = "Material 3 Expressive command input pill beside chat input"
) {
    private val dockMode0 = msetting("DockMode", DockMode.Beside)
    private val dockMode by dockMode0
    private val barWidth by fsetting("Width", 160f, 96f, 280f)
    private val closeOnSend by bsetting("CloseOnSend", true)
    private val showBadge by bsetting("ShowBadge", true)

    enum class DockMode {
        Beside, Custom
    }

    private var cmdField: EditBox? = null
    private var activeChatField: EditBox? = null
    private var activeScreen: ChatScreen? = null

    private var preservedText: String = ""
    private var preservedFocused: Boolean = false

    private val history = ArrayList<String>()
    private var historyIndex = 0
    private var completions: List<String> = emptyList()
    private var bestMatch: String = ""

    private var barX = 0f
    private var barY = 0f
    private var barW = 160f
    private var barH = 14f

    fun isBesideActive(): Boolean {
        return isEnabled && dockMode == DockMode.Beside
    }

    fun isCommandFocused(): Boolean {
        return isEnabled && cmdField?.isFocused == true
    }

    fun getChatBarRightEdge(): Int {
        return (barX - 5f).roundToInt()
    }

    private fun centeredTextY(boxY: Float, boxH: Float, fontHeight: Int): Int {
        return boxY.roundToInt() + ((boxH - fontHeight) * 0.5f).roundToInt().coerceAtLeast(1)
    }

    private fun restoreBlendState() {
    }

    private fun syncEditorBounds() {
        val sw = mc.window.guiScaledWidth.toFloat()
        val sh = mc.window.guiScaledHeight.toFloat()
        val targetH = if (dockMode == DockMode.Beside) 14f else 18f
        this@CommandHUD.width = barWidth.coerceAtMost((sw - 4f).coerceAtLeast(96f))
        this@CommandHUD.height = targetH
        if (dockMode == DockMode.Beside && !dragging) {
            this@CommandHUD.x = (sw - this@CommandHUD.width - 2f).coerceAtLeast(2f)
            this@CommandHUD.y = (sh - targetH - 2f).coerceAtLeast(2f)
            // Dock mode owns the position; keep the saved anchor in sync with it.
            capturePosition()
        } else if (!dragging) {
            this@CommandHUD.x = this@CommandHUD.x.coerceIn(0f, (sw - this@CommandHUD.width).coerceAtLeast(0f))
            this@CommandHUD.y = this@CommandHUD.y.coerceIn(0f, (sh - targetH).coerceAtLeast(0f))
        }
    }

    override fun prepareEditorLayout() {
        syncEditorBounds()
    }

    fun clearPreservedState() {
        preservedText = ""
        preservedFocused = false
        completions = emptyList()
        bestMatch = ""
    }

    fun onChatRemoved() {
        cmdField = null
        activeChatField = null
        activeScreen = null
    }

    override fun onDisable() {
        onChatRemoved()
        clearPreservedState()
    }

    fun onChatInit(
        screen: ChatScreen,
        chatField: EditBox,
        textRenderer: Font,
        screenWidth: Int,
        screenHeight: Int,
        addChild: (EditBox) -> Unit
    ) {
        if (!isEnabled) {
            onChatRemoved()
            return
        }

        activeScreen = screen
        activeChatField = chatField

        barW = barWidth.coerceAtMost((screenWidth - 130f).coerceAtLeast(96f))
        if (dockMode == DockMode.Beside) {
            barH = 14f
            barX = (screenWidth - barW - 2f).coerceAtLeast(2f)
            barY = (screenHeight - barH - 2f).coerceAtLeast(2f)
            chatField.width = (getChatBarRightEdge() - chatField.x - 4).coerceAtLeast(60)
        } else {
            barH = 18f
            barX = x.coerceIn(2f, (screenWidth - barW - 2f).coerceAtLeast(2f))
            barY = y.coerceIn(2f, (screenHeight - barH - 2f).coerceAtLeast(2f))
        }

        chatField.setCanLoseFocus(true)

        val badgeW = if (showBadge) 18 else 7
        val fieldX = barX.roundToInt() + badgeW
        val fieldY = centeredTextY(barY, barH, textRenderer.lineHeight)
        val fieldW = (barW.roundToInt() - badgeW - 6).coerceAtLeast(20)

        val field = EditBox(
            textRenderer,
            fieldX,
            fieldY,
            fieldW,
            (barH - 2f).toInt().coerceAtLeast(9),
            Component.literal("Command")
        )
        field.setBordered(false)
        field.setMaxLength(256)
        field.setCanLoseFocus(true)
        field.value = preservedText
        field.setResponder { newText ->
            preservedText = newText
            updateCompletions(newText)
        }
        addChild(field)

        cmdField = field
        updateCompletions(field.value)

        if (preservedFocused) {
            screen.focused = field
        } else {
            screen.focused = chatField
        }
    }

    fun renderCommandBar(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        if (!isEnabled) return
        val field = cmdField ?: return
        val scheme = UiSetting.getM3Scheme()
        val focused = field.isFocused
        val radius = UiSetting.expressiveRadius(UiSetting.ShapeToken.SMALL)

        context.nextStratum()
        UiSetting.drawHudCard(
            matrices = context.pose(),
            x = barX,
            y = barY,
            width = barW,
            height = barH,
            preset = UiSetting.HudCardPreset.FLOATING,
            fillColorOverride = UiSetting.getHudSurface(UiSetting.SurfaceLevel.HIGHEST, alphaBoost = 16),
            outlineColorOverride = if (focused) scheme.primary else null,
            outlineWidthOverride = if (focused) 1.15f else 0.75f,
            radiusOverride = radius
        )

        val textRenderer = mc.font
        val textY = centeredTextY(barY, barH, textRenderer.lineHeight)
        if (showBadge) {
            context.text(
                textRenderer,
                ">",
                barX.roundToInt() + 5,
                textY,
                if (focused) scheme.primary.rgb else scheme.onSurfaceVariant.rgb,
                false
            )
        }

        if (field.value.isEmpty()) {
            val hintOffset = if (focused) 2 else 0
            val maxHintWidth = (field.width - hintOffset).coerceAtLeast(0)
            val hintText = textRenderer.plainSubstrByWidth("Command...", maxHintWidth)
            if (hintText.isNotEmpty()) {
                context.text(
                    textRenderer,
                    hintText,
                    field.x + hintOffset,
                    textY,
                    scheme.onSurfaceVariant.rgb,
                    false
                )
            }
        }

        field.extractRenderState(context, mouseX, mouseY, delta)

        if (focused && completions.isNotEmpty()) {
            context.nextStratum()
            val shown = if (completions.size > 10) completions.take(10) else completions
            val screenW = mc.window.guiScaledWidth.toFloat()
            val maxW = (shown.maxOfOrNull { textRenderer.width(it) } ?: 24).coerceAtLeast(44)
            val boxW = (maxW + 16f).coerceAtMost((screenW - 8f).coerceAtLeast(44f))
            val lineH = textRenderer.lineHeight + 5
            val boxH = shown.size * lineH + 8f
            val popupX = barX.coerceIn(4f, (screenW - boxW - 4f).coerceAtLeast(4f))
            val popupY = (barY - boxH - 4f).coerceAtLeast(4f)
            val menuR = UiSetting.expressiveRadius(UiSetting.ShapeToken.MEDIUM)

            UiSetting.drawHudCard(
                matrices = context.pose(),
                x = popupX,
                y = popupY,
                width = boxW,
                height = boxH,
                preset = UiSetting.HudCardPreset.FLOATING,
                fillColorOverride = UiSetting.getHudSurface(UiSetting.SurfaceLevel.HIGHEST, alphaBoost = 22),
                radiusOverride = menuR
            )

            val innerPopupW = (boxW - 16f).toInt().coerceAtLeast(10)
            shown.forEachIndexed { index, suggestion ->
                val itemY = popupY + 4f + index * lineH
                if (index == 0) {
                    M3Shapes.drawRoundedRect(
                        context.pose(),
                        popupX + 4f,
                        itemY,
                        boxW - 8f,
                        lineH.toFloat() - 1f,
                        UiSetting.expressiveRadius(UiSetting.ShapeToken.EXTRA_SMALL),
                        scheme.secondaryContainer
                    )
                    restoreBlendState()
                }
                val clipped = textRenderer.plainSubstrByWidth(suggestion, innerPopupW)
                context.text(
                    textRenderer,
                    clipped,
                    popupX.roundToInt() + 8,
                    centeredTextY(itemY, lineH.toFloat() - 1f, textRenderer.lineHeight),
                    if (index == 0) scheme.onSecondaryContainer.rgb else scheme.onSurface.rgb,
                    false
                )
            }
        }
        context.nextStratum()
    }

    fun handleMouseClicked(
        screen: ChatScreen,
        chatField: EditBox,
        mouseX: Double,
        mouseY: Double,
        button: Int
    ): Boolean {
        if (!isEnabled) return false
        val field = cmdField ?: return false

        if (mouseX >= barX && mouseX <= barX + barW && mouseY >= barY && mouseY <= barY + barH) {
            screen.focused = field
            preservedFocused = true
            field.mouseClicked(MouseButtonEvent(mouseX, mouseY, MouseButtonInfo(button, 0)), false)
            return true
        }

        if (field.isFocused) {
            screen.focused = chatField
            preservedFocused = false
        }
        return false
    }

    fun handleKeyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (!isEnabled) return false
        val field = cmdField ?: return false
        if (!field.isFocused) return false

        when (keyCode) {
            InputConstants.KEY_ESCAPE -> {
                clearPreservedState()
                mc.gui.setScreen(null)
                return true
            }

            InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> {
                executeCurrentCommand(field)
                return true
            }

            InputConstants.KEY_TAB -> {
                applyBestCompletion(field)
                return true
            }

            InputConstants.KEY_UP -> {
                navigateHistory(field, -1)
                return true
            }

            InputConstants.KEY_DOWN -> {
                navigateHistory(field, 1)
                return true
            }

            else -> {
                field.keyPressed(KeyEvent(keyCode, scanCode, modifiers))
                return true
            }
        }
    }

    private fun executeCurrentCommand(field: EditBox) {
        val raw = field.value.trim()
        if (raw.isNotEmpty()) {
            if (history.lastOrNull() != raw) {
                history.add(raw)
            }
            historyIndex = history.size

            val cmd = raw.removePrefix(Kura.commandPrefix.value).trim()
            if (cmd.isNotEmpty()) {
                val error = CommandManager.invoke(cmd)
                if (error != null) {
                    ChatUtil.sendErrorMessage(error)
                }
            } else {
                ChatUtil.sendWarnMessage("Please enter a command.")
            }
        }

        field.value = ""
        preservedText = ""
        completions = emptyList()
        bestMatch = ""

        if (closeOnSend) {
            preservedFocused = false
            mc.gui.setScreen(null)
        }
    }

    private fun applyBestCompletion(field: EditBox) {
        if (completions.isEmpty()) return
        val prefix = Kura.commandPrefix.value
        val hasPrefix = field.value.startsWith(prefix)
        val body = if (hasPrefix) field.value.removePrefix(prefix) else field.value
        val splits = body.split(" ")
        val lastStr = splits.last()
        if (bestMatch.startsWith(lastStr, ignoreCase = true)) {
            val completed = splits.dropLast(1).joinToString(" ") +
                if (splits.size > 1) " $bestMatch" else bestMatch
            field.value = if (hasPrefix) "$prefix$completed" else completed
        }
    }

    private fun navigateHistory(field: EditBox, delta: Int) {
        if (history.isEmpty()) return
        val next = (historyIndex + delta).coerceIn(0, history.size)
        historyIndex = next
        field.value = if (next == history.size) "" else history[next]
    }

    private fun updateCompletions(line: String) {
        val body = line.removePrefix(Kura.commandPrefix.value)
        if (body.isBlank()) {
            completions = emptyList()
            bestMatch = ""
            return
        }
        val args = body.split(" ")
        completions = CommandManager.complete(args)
        bestMatch = completions.firstOrNull() ?: ""
    }

    override fun DrawScope.renderEditorPreview(mouseX: Float, mouseY: Float) {
        syncEditorBounds()
        val drawX = this@CommandHUD.x
        val drawY = this@CommandHUD.y
        val drawW = this@CommandHUD.width
        val drawH = this@CommandHUD.height
        val scheme = UiSetting.getM3Scheme()
        val radius = UiSetting.expressiveRadius(UiSetting.ShapeToken.SMALL)

        UiSetting.drawHudCard(
            matrices = context.pose(),
            x = drawX,
            y = drawY,
            width = drawW,
            height = drawH,
            preset = UiSetting.HudCardPreset.FLOATING,
            radiusOverride = radius
        )

        val textRenderer = mc.font
        val textY = centeredTextY(drawY, drawH, textRenderer.lineHeight)
        val badgeOffset = if (showBadge) 14 else 6
        if (showBadge) {
            context.text(
                textRenderer,
                ">",
                drawX.roundToInt() + 5,
                textY,
                scheme.primary.rgb,
                false
            )
        }
        val hintX = drawX.roundToInt() + badgeOffset
        val hintText = textRenderer.plainSubstrByWidth("Command...", (drawW.roundToInt() - badgeOffset - 6).coerceAtLeast(0))
        if (hintText.isNotEmpty()) {
            context.text(textRenderer, hintText, hintX, textY, scheme.onSurfaceVariant.rgb, false)
        }
    }

    override fun mouseReleased(mouseX: Float, mouseY: Float, button: Int): Boolean {
        if (dragging && button == InputConstants.MOUSE_BUTTON_LEFT && dockMode == DockMode.Beside) {
            val sw = mc.window.guiScaledWidth.toFloat()
            val sh = mc.window.guiScaledHeight.toFloat()
            val besideX = (sw - width - 2f).coerceAtLeast(0f)
            val besideY = (sh - height - 2f).coerceAtLeast(0f)
            if (abs(x - besideX) > 6f || abs(y - besideY) > 6f) {
                dockMode0.setValueByString("Custom")
            }
        }
        return super.mouseReleased(mouseX, mouseY, button)
    }
}
