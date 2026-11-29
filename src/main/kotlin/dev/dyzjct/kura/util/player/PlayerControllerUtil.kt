package dev.dyzjct.kura.util.player

import dev.dyzjct.kura.manager.HotbarManager.syncSelected
import dev.dyzjct.kura.util.concurrent.runSafe
import net.minecraft.client.multiplayer.MultiPlayerGameMode

fun MultiPlayerGameMode.updateController() {
    runSafe {
        runCatching {
            syncSelected()
        }
    }
}
