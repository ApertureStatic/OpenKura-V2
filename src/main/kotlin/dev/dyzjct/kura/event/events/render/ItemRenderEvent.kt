package dev.dyzjct.kura.event.events.render

import dev.dyzjct.kura.event.eventbus.Event
import dev.dyzjct.kura.event.eventbus.EventBus
import dev.dyzjct.kura.event.eventbus.IEventPosting
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.world.InteractionHand

class ItemRenderEvent (val matrices: PoseStack, val hand: InteractionHand) : Event, IEventPosting by Companion {
    companion object : EventBus()
}