package dev.dyzjct.kura.util.player

import dev.dyzjct.kura.util.concurrent.runSafe
import net.minecraft.client.network.ClientPlayerInteractionManager
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket

fun ClientPlayerInteractionManager.updateController() {
    runSafe {
        runCatching {
            val i = player.inventory.selectedSlot
            if (i != lastSelectedSlot) {
                lastSelectedSlot = i
                connection.sendPacket(UpdateSelectedSlotC2SPacket(lastSelectedSlot))
            }
        }
    }
}
