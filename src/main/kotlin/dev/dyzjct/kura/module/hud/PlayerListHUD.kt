package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.gui.clickgui.render.DrawScope
import dev.dyzjct.kura.manager.EntityManager
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.scaledHealth
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.math.distanceSqTo
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.world.entity.player.Player
import java.util.Locale

object PlayerListHUD :
    HUDModule(name = "PlayerListHUD", langName = "玩家列表", x = 12f, y = 210f, category = Category.HUD) {

    private data class PlayerRow(
        val name: String,
        val health: Float,
        val distance: Float,
        val isFriend: Boolean,
        val isHighlight: Boolean
    )

    private val SafeClientEvent.playerList: List<Player>
        get() = EntityManager.players.stream()
            .filter { it != player }
            .sorted(Comparator.comparingDouble { player.distanceSqTo(it.position()) })
            .toList()

    private val highlightList = arrayOf(
        "fin",
        "lemon",
        "yangchao",
        "xbs1"
    )

    override fun DrawScope.renderOnGame() {
        runSafe {
            val rows = playerList.map { p ->
                PlayerRow(
                    name = p.name.string,
                    health = p.scaledHealth,
                    distance = p.distanceTo(player),
                    isFriend = FriendManager.isFriend(p),
                    isHighlight = highlightList.any { p.name.string.contains(it, ignoreCase = true) }
                )
            }
            renderPlayerCard(context, rows)
        }
    }

    override fun DrawScope.renderEditorPreview(mouseX: Float, mouseY: Float) {
        var rendered = false
        runSafe {
            val live = playerList
            if (live.isNotEmpty()) {
                val rows = live.map { p ->
                    PlayerRow(
                        name = p.name.string,
                        health = p.scaledHealth,
                        distance = p.distanceTo(player),
                        isFriend = FriendManager.isFriend(p),
                        isHighlight = highlightList.any { p.name.string.contains(it, ignoreCase = true) }
                    )
                }
                renderPlayerCard(context, rows)
                rendered = true
            }
        }
        if (!rendered) {
            renderPlayerCard(
                context,
                listOf(
                    PlayerRow("CrystalEnemy", 18.5f, 4.2f, isFriend = false, isHighlight = false),
                    PlayerRow("AllyPlayer", 20.0f, 9.8f, isFriend = true, isHighlight = false)
                )
            )
        }
    }

    private fun renderPlayerCard(context: GuiGraphicsExtractor, rows: List<PlayerRow>) {
        val font = FontRenderers.ui
        val scheme = UiSetting.getM3Scheme()

        val showBg = UiSetting.hudTextBackground
        val headerTitle = "Players"
        val countText = rows.size.toString()
        val headerW = font.getStringWidth("$headerTitle · $countText")

        val rowH = font.fontHeight + 3f
        val headerH = font.fontHeight + 3.5f
        val padX = if (showBg) 5.5f else 2f

        val maxRowW = if (rows.isEmpty()) {
            font.getStringWidth("None")
        } else {
            rows.maxOf { r ->
                val hpStr = String.format(Locale.ROOT, "%.1f", r.health)
                val distStr = String.format(Locale.ROOT, "%.1fm", r.distance)
                font.getStringWidth(hpStr) + 6f + font.getStringWidth(r.name) + 8f + font.getStringWidth(distStr)
            }
        }

        val rowCount = rows.size.coerceAtLeast(1)
        width = (maxOf(headerW, maxRowW) + padX * 2f).coerceAtLeast(if (showBg) 92f else 68f)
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
        if (rows.isEmpty()) {
            val emptyY = centeredTextY(rowY, rowH, font)
            drawHudText(context, "None", x + padX, emptyY, scheme.onSurfaceVariant, withShadow = true, font = font)
            return
        }

        rows.forEach { r ->
            val hpStr = String.format(Locale.ROOT, "%.1f", r.health)
            val distStr = String.format(Locale.ROOT, "%.1fm", r.distance)
            val hpW = font.getStringWidth(hpStr)
            val distW = font.getStringWidth(distStr)
            val textY = centeredTextY(rowY, rowH, font)

            val hpColor = when {
                r.health >= 14f -> scheme.success
                r.health >= 8f -> scheme.warning
                else -> scheme.error
            }
            val nameColor = when {
                r.isHighlight -> scheme.warning
                r.isFriend -> scheme.tertiary
                else -> scheme.onSurface
            }

            drawHudText(context, hpStr, x + padX, textY, hpColor, withShadow = true, font = font)
            drawHudText(context, r.name, x + padX + hpW + 6f, textY, nameColor, withShadow = true, font = font)
            drawHudText(context, distStr, x + width - padX - distW, textY, scheme.onSurfaceVariant, withShadow = true, font = font)

            rowY += rowH
        }
    }
}
