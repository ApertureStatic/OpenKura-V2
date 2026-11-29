package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.manager.EntityManager
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import net.minecraft.client.gui.GuiGraphicsExtractor

object FriendListHUD : HUDModule(
    name = "FriendListHUD",
    langName = "好友列表",
    x = 12f,
    y = 140f,
    category = Category.HUD
) {
    private val friendNames: List<String>
        get() = EntityManager.players
            .filter { FriendManager.isFriend(it.name.string) }
            .map { it.name.string }

    override fun onRender(context: GuiGraphicsExtractor) {
        renderListCard(context, friendNames, preview = false)
    }

    override fun DrawScope.renderEditorPreview(mouseX: Float, mouseY: Float) {
        val names = friendNames.ifEmpty { listOf("KuraFriend", "Alice") }
        renderListCard(context, names, preview = friendNames.isEmpty())
    }

    private fun renderListCard(context: GuiGraphicsExtractor, names: List<String>, preview: Boolean) {
        val font = FontRenderers.ui
        val scheme = UiSetting.getM3Scheme()

        val showBg = UiSetting.hudTextBackground
        val headerTitle = "Friends"
        val countText = names.size.toString()
        val headerContentW = font.getStringWidth("$headerTitle · $countText")

        val rowH = font.fontHeight + 3f
        val headerH = font.fontHeight + 3.5f
        val padX = if (showBg) 5.5f else 2f
        val maxRowW = if (names.isEmpty()) {
            font.getStringWidth("None")
        } else {
            names.maxOf { n -> 6.5f + font.getStringWidth(n) }
        }

        val rowCount = names.size.coerceAtLeast(1)
        width = (maxOf(headerContentW, maxRowW) + padX * 2f).coerceAtLeast(if (showBg) 82f else 64f)
        height = headerH + rowCount * rowH + (if (showBg) 3f else 2f)

        if (showBg) {
            UiSetting.drawHudCard(
                matrices = context.pose(),
                x = x,
                y = y,
                width = width,
                height = height,
                preset = UiSetting.HudCardPreset.SUBTLE
            )
        }

        val headerTextY = centeredTextY(y, headerH, font)
        drawHudText(context, "$headerTitle · $countText", x + padX, headerTextY, scheme.primary, withShadow = true, font = font)

        var rowY = y + headerH + 1f
        if (names.isEmpty()) {
            val emptyY = centeredTextY(rowY, rowH, font)
            drawHudText(context, "None", x + padX, emptyY, scheme.onSurfaceVariant, withShadow = true, font = font)
            return
        }

        names.forEach { name ->
            val cy = rowY + rowH * 0.5f
            val ty = centeredTextY(rowY, rowH, font)
            M3Shapes.drawCircle(context.pose(), x + padX + 1.8f, cy, 1.4f, scheme.tertiary, 10)
            drawHudText(context, name, x + padX + 6.5f, ty, scheme.onSurface, withShadow = true, font = font)
            rowY += rowH
        }
    }
}
