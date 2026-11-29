package dev.dyzjct.kura.module.modules.misc

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.event.events.screen.GuiScreenEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.util.chat.ChatUtil
import net.minecraft.client.gui.screens.DeathScreen

object AutoRespawn : Module(
    name = "AutoRespawn",
    description = "Automatic respawn",
    category = Category.MISC
) {

    init {
        safeEventListener<GuiScreenEvent.Displayed> {
            if (it.screen is DeathScreen) {
                val pos = player.blockPosition()
                ChatUtil.sendMessage("You died at x ${pos.x} y ${pos.y} z ${pos.z}")
                player.respawn()
            }
        }
    }
}
