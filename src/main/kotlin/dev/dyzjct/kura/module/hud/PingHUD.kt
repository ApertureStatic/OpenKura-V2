package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.modules.client.Colors
import dev.dyzjct.kura.util.math.TpsCalculator.globalInfoPingValue
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.util.concurrent.runSafe
import net.minecraft.client.gui.DrawContext

object PingHUD : HUDModule(
    name = "Ping",
    langName = "延迟显示",
    x = 170f,
    y = 170f,
    category = Category.HUD
) {

    override fun onRender(context: DrawContext) {
        runSafe {
            val fontColor = Colors.hudColor.value.rgb
            val privatePingValue = this@runSafe.globalInfoPingValue()
            val finalString = "Ping " + ChatUtil.SECTIONSIGN + "f" + privatePingValue
            FontRenderers.lexend.drawString(context.matrices, finalString, x + 2.0, y + 3.0, fontColor)
            width = FontRenderers.lexend.getStringWidth(finalString) + 4
        }
    }
}