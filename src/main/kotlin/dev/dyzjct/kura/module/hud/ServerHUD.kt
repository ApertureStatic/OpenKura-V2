package dev.dyzjct.kura.module.hud

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.util.concurrent.runSafe
import net.minecraft.client.gui.GuiGraphicsExtractor

object ServerHUD : HUDModule(
    name = "Server",
    langName = "服务器显示",
    x = 110f,
    y = 66f,
    category = Category.HUD
) {
    override fun onRender(context: GuiGraphicsExtractor) {
        runSafe {
            val addr = if (mc.hasSingleplayerServer()) "Single Player" else mc.currentServer?.ip ?: "Unknown"
            renderInfoHud(context, "SERVER", addr, InfoTone.SECONDARY)
        }
    }
}
