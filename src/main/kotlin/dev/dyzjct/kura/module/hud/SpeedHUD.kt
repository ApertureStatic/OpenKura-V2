package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.manager.MovementManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.util.concurrent.runSafe
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.text.DecimalFormat

object SpeedHUD : HUDModule(
    name = "SpeedHUD",
    langName = "移动速度",
    x = 12f,
    y = 110f,
    category = Category.HUD
) {
    private val formatter = DecimalFormat("0.0")

    override fun onRender(context: GuiGraphicsExtractor) {
        runSafe {
            renderInfoHud(context, "SPEED", "${formatter.format(speed())} km/h", InfoTone.TERTIARY)
        }
    }

    fun SafeClientEvent.speed(): Double {
        val ticksPerSecond = world.tickRateManager().tickrate()
        return MovementManager.currentPlayerSpeed * ticksPerSecond * 3.6
    }
}
