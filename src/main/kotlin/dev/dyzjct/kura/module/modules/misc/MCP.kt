package dev.dyzjct.kura.module.modules.misc

import dev.dyzjct.kura.util.screen.ScreenUtils.safeReturn
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.input.MouseClickEvent
import dev.dyzjct.kura.manager.HotbarManager
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbarNoCheck
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.combat.PearlFucker
import net.minecraft.world.item.Items
import net.minecraft.world.InteractionHand

object MCP : Module(
    name = "MCP", description = "Middle pearl", category = Category.MISC
) {

    init {
        safeEventListener<MouseClickEvent> {
            if (it.button == MouseClickEvent.MouseButton.MIDDLE && it.action == MouseClickEvent.MouseAction.PRESS) {
                if (mc.gui.screen().safeReturn()) return@safeEventListener
                HotbarManager.withOnlyItem(Items.ENDER_PEARL) {
                    spoofHotbarNoCheck(Items.ENDER_PEARL) {
                        interactPearl()
                    }
                }
            }
        }
    }

    private fun SafeClientEvent.interactPearl() {
        playerController.useItem(player, InteractionHand.MAIN_HAND)
        PearlFucker.ignoreTimer.reset()
    }
}
