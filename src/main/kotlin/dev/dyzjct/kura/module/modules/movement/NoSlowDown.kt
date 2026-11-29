package dev.dyzjct.kura.module.modules.movement

import dev.dyzjct.kura.manager.HotbarManager.sendSlotPacket
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.extension.sendSequencedPacket
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket
import net.minecraft.world.InteractionHand


object NoSlowDown : Module(
    name = "NoSlowDown",
    description = "Prevents being slowed down when using an item or going through cobwebs",
    category = Category.MOVEMENT
) {
    private var bypass = msetting("Bypass", BypassMode.Normal)
    var piston by bsetting("Piston", false)

    init {
        onMotion {
            if (player.isUsingItem) {
                if (!player.isPassenger && !player.isShiftKeyDown) {
                    when (bypass.value) {
                        BypassMode.Strict -> {
                            sendSlotPacket(player.inventory.selectedSlot)
                        }

                        BypassMode.Grim -> {
                            if (player.usedItemHand === InteractionHand.OFF_HAND) {
                                sendSlotPacket(player.inventory.selectedSlot % 8 + 1)
                                sendSlotPacket(player.inventory.selectedSlot)
                            } else {
                                sendSequencedPacket(world) { id ->
                                    ServerboundUseItemPacket(
                                        InteractionHand.OFF_HAND,
                                        id,
                                        player.yRot,
                                        player.xRot
                                    )
                                }
                            }
                        }
                    }

                }
            }
        }
    }

    enum class BypassMode {
        Normal, Strict, Grim
    }
}
