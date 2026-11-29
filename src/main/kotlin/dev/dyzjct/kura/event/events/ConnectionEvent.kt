package dev.dyzjct.kura.event.events

import dev.dyzjct.kura.event.eventbus.Event
import dev.dyzjct.kura.event.eventbus.EventBus
import dev.dyzjct.kura.event.eventbus.IEventPosting
import net.minecraft.client.multiplayer.resolver.ServerAddress
import net.minecraft.client.multiplayer.ServerData

sealed class ConnectionEvent : Event {
    class Join(val serverInfo: ServerData, val serverAddress: ServerAddress) : ConnectionEvent(),
        IEventPosting by Companion {
        companion object : EventBus()
    }

    internal object Disconnect : ConnectionEvent(), IEventPosting by EventBus()
}