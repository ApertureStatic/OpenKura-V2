package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.math.TpsCalculator.globalInfoPingValue
import net.minecraft.client.gui.GuiGraphicsExtractor

object PingHUD : HUDModule(
    name = "Ping",
    langName = "延迟显示",
    x = 12f,
    y = 66f,
    category = Category.HUD
) {
    override fun onRender(context: GuiGraphicsExtractor) {
        runSafe {
            val ping = this@runSafe.globalInfoPingValue()
            val tone = when {
                ping >= 160 -> InfoTone.ERROR
                ping >= 80 -> InfoTone.WARNING
                else -> InfoTone.SUCCESS
            }
            renderInfoHud(context, "PING", "$ping ms", tone)
        }
    }
}
