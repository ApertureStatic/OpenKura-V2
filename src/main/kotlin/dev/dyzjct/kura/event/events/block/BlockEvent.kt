package dev.dyzjct.kura.event.events.block

import dev.dyzjct.kura.event.eventbus.Cancellable
import dev.dyzjct.kura.event.eventbus.Event
import dev.dyzjct.kura.event.eventbus.EventBus
import dev.dyzjct.kura.event.eventbus.ICancellable
import dev.dyzjct.kura.event.eventbus.IEventPosting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction

class BlockEvent(var pos: BlockPos, var facing: Direction) : Event, ICancellable by Cancellable(), IEventPosting by Companion {
    companion object: EventBus()
}