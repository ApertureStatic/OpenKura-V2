package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.manager.HotbarManager.doSwap
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.world.item.Items
import net.minecraft.world.inventory.ContainerInput

object MainHandTotem :
    Module(name = "MainHandTotem", description = "null", category = Category.COMBAT) {
    private val autoSwitch by bsetting("AutoSwitch", true)
    private val slot by isetting("Slot", 0, 0, 9)
    private val health by dsetting("SwitchHealth", 15.0, 0.0, 36.0)
    private var prevSlot = -1

    init {
        onMotion {
            if (mc.gui.screen() is InventoryScreen) return@onMotion
            if (player.inventory.getItem(0).item === Items.TOTEM_OF_UNDYING) return@onMotion
            for (i in 9..34) {
                if (player.inventory.getItem(i).item === Items.TOTEM_OF_UNDYING) {
                    playerController.handleContainerInput(
                        player.containerMenu.containerId,
                        i,
                        0,
                        ContainerInput.SWAP,
                        player
                    )
                    playerController.handleContainerInput(
                        player.containerMenu.containerId,
                        slot,
                        0,
                        ContainerInput.SWAP,
                        player
                    )
                    break
                }
            }
        }
        onLoop {
            if (autoSwitch && healthCheck()) {
                prevSlot = -1
                if (player.inventory.getItem(0).item === Items.TOTEM_OF_UNDYING) {
                    doSwap(0)
                }
                return@onLoop
            }
            if (mc.gui.screen() != null || !mc.options.keyUse.isDown) {
                if (prevSlot != -1) {
                    doSwap(prevSlot)
                    prevSlot = -1
                }
                return@onLoop
            }
            if (player.mainHandItem.item !== Items.TOTEM_OF_UNDYING) return@onLoop
            val appleSlot = (0..8).firstOrNull {
                player.inventory.getItem(it).item === Items.ENCHANTED_GOLDEN_APPLE
            } ?: (0..8).firstOrNull {
                player.inventory.getItem(it).item === Items.GOLDEN_APPLE
            } ?: return@onLoop
            prevSlot = player.inventory.selectedSlot
            doSwap(appleSlot)
        }
    }

    private fun SafeClientEvent.healthCheck(): Boolean {
        return (player.health + player.absorptionAmount).toDouble() <= health
    }
}
