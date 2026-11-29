package dev.dyzjct.kura.gui.chat

import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.command.CommandManager
import dev.dyzjct.kura.module.hud.CommandHUD
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.ChatScreen
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.KeyEvent
import com.mojang.blaze3d.platform.InputConstants
import java.awt.Color
import kotlin.math.roundToInt

open class GuiChat(startString: String, historyBuffer: String, sentHistoryCursor: Int) : ChatScreen(startString, false) {

    private var cursor = 0
    private var bestMatchingString = ""
    private var completeStringList: List<String> = emptyList()

    private var lastArgumentSize = 0

    private val textInput: String
        get() = input.value

    init {
        if (startString != Kura.commandPrefix.value) {
            calculateCompleteStringList(startString)
        }
        this.historyBuffer = historyBuffer
        cursor = sentHistoryCursor
    }

    override fun charTyped(event: CharacterEvent): Boolean {
        if (CommandHUD.isCommandFocused()) {
            return super.charTyped(event)
        }
        historyPos = cursor
        val consumed = super.charTyped(event)
        cursor = historyPos

        if (!textInput.startsWith(Kura.commandPrefix.value)) {
            val vanilla = ChatScreen(textInput, false)
            Minecraft.getInstance().gui.setScreen(vanilla)
            vanilla.historyBuffer = historyBuffer
            vanilla.historyPos = cursor
            return true
        }

        calculateCompleteStringList(textInput)

        return consumed
    }

    private fun calculateCompleteStringList(line: String) {
        val prefix = Kura.commandPrefix.value
        val args = line.removePrefix(prefix).split(" ")

        lastArgumentSize = args.size
        completeStringList = CommandManager.complete(args)

        if (completeStringList.isNotEmpty()) {
            bestMatchingString = completeStringList.first()
        }
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val keyCode = event.key()
        if (CommandHUD.handleKeyPressed(keyCode, event.keycode(), event.modifiers())) {
            return true
        }
        if (keyCode == InputConstants.KEY_TAB && completeStringList.isNotEmpty()) {
            val prefix = Kura.commandPrefix.value
            val splits = input.value.removePrefix(prefix).split(" ")
            val lastStr = splits.last()

            if (bestMatchingString.startsWith(lastStr, ignoreCase = true)) {
                val newText = splits.dropLast(1)
                    .joinToString(" ") + if (splits.size > 1) " $bestMatchingString" else bestMatchingString
                input.value = "$prefix$newText"
            }

            return true
        }

        return super.keyPressed(event)
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, partialTicks: Float) {
        val accent = UiSetting.getAccentColor(0)
        val bg = UiSetting.getHudBgColor()
        val theme = UiSetting.getThemeSetting()
        val barX = 2f
        val barY = (height - 14f).coerceAtLeast(2f)
        val barW = if (CommandHUD.isBesideActive()) {
            (CommandHUD.getChatBarRightEdge() - barX).coerceAtLeast(10f)
        } else {
            (width - barX - 2f).coerceAtLeast(10f)
        }
        val barH = 12f

        context.nextStratum()
        UiSetting.drawStyledBox(
            context.pose(),
            barX,
            barY,
            barW,
            barH,
            bgColor = bg,
            borderColor = accent,
            radius = UiSetting.effectiveRadius(2.5f),
            shadow = false
        )
        val hud = Minecraft.getInstance().gui.hud
        hud.chat.extractRenderState(context, font, hud.guiTicks, mouseX, mouseY, displayMode, insertionClickMode())

        val textX = (font.width(input.value) + 6).toFloat()

        val filteredCompleteList = if (completeStringList.size > 10) {
            completeStringList.take(10)
        } else {
            completeStringList
        }

        if (input.isFocused && filteredCompleteList.isNotEmpty()) {
            val completeListMaxWidth =
                filteredCompleteList.maxOfOrNull { font.width(it) } ?: 2
            val lineH = font.lineHeight + 2
            val completeHeight = (filteredCompleteList.size * lineH).toFloat() + 4f
            val popupW = (completeListMaxWidth + 8f).coerceAtMost((width - 4f).coerceAtLeast(30f))
            val popupX = (textX - 4f).coerceIn(2f, (width - popupW - 2f).coerceAtLeast(2f))
            val completeBorderY = (barY - completeHeight - 2f).coerceAtLeast(2f)

            UiSetting.drawStyledBox(
                context.pose(),
                popupX,
                completeBorderY,
                popupW,
                completeHeight,
                bgColor = Color(theme.secondary.red, theme.secondary.green, theme.secondary.blue, 215),
                borderColor = Render2DEngine.applyOpacity(accent, 0.7f),
                radius = UiSetting.effectiveRadius(3f),
                shadow = false
            )
            val innerPopupW = (popupW - 8f).toInt().coerceAtLeast(10)
            filteredCompleteList.forEachIndexed { index, s ->
                val clipped = font.plainSubstrByWidth(s, innerPopupW)
                context.text(
                    font,
                    clipped,
                    (popupX + 4f).roundToInt(),
                    (completeBorderY + 2f + lineH * index).roundToInt(),
                    if (index == 0) accent.rgb else theme.text.rgb,
                    false
                )
            }
        }

        input.extractRenderState(context, mouseX, mouseY, partialTicks)
        context.nextStratum()
        CommandHUD.renderCommandBar(context, mouseX, mouseY, partialTicks)
    }

    override fun onClose() {
        super.onClose()
        lastArgumentSize = 0
    }
}
