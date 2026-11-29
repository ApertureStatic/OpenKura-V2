package dev.dyzjct.kura.event.eventbus

import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.RunGameLoopEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.util.interfaces.MinecraftWrapper
import net.minecraft.client.multiplayer.ClientPacketListener
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.multiplayer.MultiPlayerGameMode
import net.minecraft.client.multiplayer.ClientLevel

abstract class AbstractClientEvent {
    val mc = MinecraftWrapper.mc
    abstract val world: ClientLevel?
    abstract val player: LocalPlayer?
    abstract val playerController: MultiPlayerGameMode?
    abstract val connection: ClientPacketListener?
}

open class ClientEvent : AbstractClientEvent() {
    final override val world = mc.level
    final override val player = mc.player
    final override val playerController = mc.gameMode
    final override val connection = mc.connection

    inline operator fun <T> invoke(block: ClientEvent.() -> T) = run(block)
}

open class SafeClientEvent internal constructor(
    override val world: ClientLevel,
    override val player: LocalPlayer,
    override val playerController: MultiPlayerGameMode,
    override val connection: ClientPacketListener
) : AbstractClientEvent() {
    inline operator fun <T> invoke(block: SafeClientEvent.() -> T) = run(block)

    companion object : ListenerOwner(), MinecraftWrapper {
        var instance: SafeClientEvent? = null; private set

        init {
            listener<ConnectionEvent.Disconnect>(Int.MAX_VALUE, true) {
                reset()
            }

            listener<WorldEvent.Unload>(Int.MAX_VALUE, true) {
                reset()
            }

            listener<RunGameLoopEvent.Tick>(Int.MAX_VALUE, true) {
                update()
            }
        }

        fun update() {
            val world = mc.level ?: return
            val player = mc.player ?: return
            val playerController = mc.gameMode ?: return
            val connection = mc.connection ?: return

            instance = SafeClientEvent(world, player, playerController, connection)
        }

        fun reset() {
            instance = null
        }
    }
}