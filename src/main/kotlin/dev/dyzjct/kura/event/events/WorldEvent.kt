package dev.dyzjct.kura.event.events

import dev.dyzjct.kura.event.eventbus.Event
import dev.dyzjct.kura.event.eventbus.EventBus
import dev.dyzjct.kura.event.eventbus.IEventPosting
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.core.BlockPos

sealed class WorldEvent : Event {
    internal object Unload : WorldEvent(), IEventPosting by EventBus()
    internal object Load : WorldEvent(), IEventPosting by EventBus()

    sealed class Entity(val entity: net.minecraft.world.entity.Entity) : WorldEvent() {
        class Add(entity: net.minecraft.world.entity.Entity) : Entity(entity), IEventPosting by Companion {
            companion object : EventBus()
        }

        class Remove(entity: net.minecraft.world.entity.Entity) : Entity(entity), IEventPosting by Companion {
            companion object : EventBus()
        }
    }

    class ServerBlockUpdate(
        val pos: BlockPos,
        val oldState: BlockState,
        val newState: BlockState
    ) : WorldEvent(), IEventPosting by Companion {
        companion object : EventBus()
    }

    class ClientBlockUpdate(
        val pos: BlockPos,
        val oldState: BlockState,
        val newState: BlockState
    ) : WorldEvent(), IEventPosting by Companion {
        companion object : EventBus()
    }

    class RenderUpdate(
        val blockPos: BlockPos
    ) : WorldEvent(), IEventPosting by Companion {
        companion object : EventBus()
    }
}