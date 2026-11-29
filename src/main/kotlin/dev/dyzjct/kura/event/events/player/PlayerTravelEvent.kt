package dev.dyzjct.kura.event.events.player

import dev.dyzjct.kura.event.eventbus.*
import net.minecraft.world.phys.Vec3

class PlayerTravelEvent(var movementInput: Vec3) : Event, ICancellable by Cancellable(), IEventPosting by Companion {
    companion object : EventBus()
}