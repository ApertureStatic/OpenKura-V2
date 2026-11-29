package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.util.math.TpsCalculator
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.util.Locale

object TpsHUD : HUDModule(name = "TpsHUD", langName = "TPS显示", x = 12f, y = 88f, category = Category.HUD) {
    override fun onRender(context: GuiGraphicsExtractor) {
        val tps = TpsCalculator.tickRate
        val tone = when {
            tps < 15.0f -> InfoTone.ERROR
            tps < 18.5f -> InfoTone.WARNING
            else -> InfoTone.SUCCESS
        }
        renderInfoHud(context, "TPS", String.format(Locale.ROOT, "%.2f", tps), tone)
    }
}
