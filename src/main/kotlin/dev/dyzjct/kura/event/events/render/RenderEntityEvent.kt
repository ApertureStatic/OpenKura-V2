package dev.dyzjct.kura.event.events.render

import dev.dyzjct.kura.event.eventbus.Event
import dev.dyzjct.kura.event.eventbus.EventBus
import dev.dyzjct.kura.event.eventbus.IEventPosting
import net.minecraft.client.renderer.entity.state.EntityRenderState
import net.minecraft.world.entity.Entity

sealed class RenderEntityEvent(val entity: Entity, val state: EntityRenderState, val partialTick: Float) : Event {
    class Pre(entity: Entity, state: EntityRenderState, partialTick: Float) :
        RenderEntityEvent(entity, state, partialTick), IEventPosting by Companion {
        companion object : EventBus()
    }

    class Post(entity: Entity, state: EntityRenderState, partialTick: Float) :
        RenderEntityEvent(entity, state, partialTick), IEventPosting by Companion {
        companion object : EventBus()
    }
}
