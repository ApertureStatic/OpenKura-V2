package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.m3.M3Shapes
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import dev.dyzjct.kura.util.concurrent.runSafe
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.world.level.Level
import java.util.Locale

object CoordsHUD : HUDModule(name = "CoordsHUD", langName = "坐标显示", x = 12f, y = 320f) {
    override fun onRender(context: GuiGraphicsExtractor) {
        runSafe {
            val inNether = isPlayerInHell()
            val scale = if (inNether) 8.0 else 0.125
            val curPos = String.format(Locale.ROOT, "%.1f, %.1f, %.1f", player.x, player.y, player.z)
            val altPos = String.format(Locale.ROOT, "%.1f, %.1f, %.1f", player.x * scale, player.y, player.z * scale)

            val font = FontRenderers.ui
            val scheme = UiSetting.getM3Scheme()

            val curTag = if (inNether) "NETHER" else "XYZ"
            val altTag = if (inNether) "OW" else "NETHER"

            val curTagColor = if (inNether) scheme.error else scheme.primary
            val altTagColor = if (inNether) scheme.secondary else scheme.tertiary

            val showBg = UiSetting.hudTextBackground
            val chipH = if (showBg) (font.fontHeight + 4.5f).coerceAtLeast(14f) else (font.fontHeight + 4f)
            val padX = if (showBg) 5f else 2f
            val curTagW = font.getStringWidth(curTag)
            val curValW = font.getStringWidth(curPos)
            val altTagW = font.getStringWidth(altTag)
            val altValW = font.getStringWidth(altPos)

            width = padX + curTagW + 4f + curValW + 9f + altTagW + 4f + altValW + padX
            height = chipH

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

            val textY = centeredTextY(y, chipH, font)

            var cursorX = x + padX
            drawHudText(context, curTag, cursorX, textY, curTagColor, withShadow = true, font = font)
            cursorX += curTagW + 4f

            drawHudText(context, curPos, cursorX, textY, scheme.onSurface, withShadow = true, font = font)
            cursorX += curValW + 4.5f

            Render2DEngine.drawRect(
                context.pose(),
                cursorX,
                y + 3.5f,
                1f,
                chipH - 7f,
                M3Shapes.withAlpha(scheme.outlineVariant, 125)
            )
            cursorX += 4.5f

            drawHudText(context, altTag, cursorX, textY, altTagColor, withShadow = true, font = font)
            cursorX += altTagW + 4f

            drawHudText(context, altPos, cursorX, textY, scheme.onSurfaceVariant, withShadow = true, font = font)
        }
    }

    private fun SafeClientEvent.isPlayerInHell() = world.dimension() == Level.NETHER
}
