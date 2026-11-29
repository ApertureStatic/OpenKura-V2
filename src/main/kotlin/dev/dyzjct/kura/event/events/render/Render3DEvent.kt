package dev.dyzjct.kura.event.events.render

import dev.dyzjct.kura.event.eventbus.Event
import dev.dyzjct.kura.event.eventbus.IEventPosting
import dev.dyzjct.kura.event.eventbus.NamedProfilerEventBus
import com.mojang.blaze3d.vertex.PoseStack

class Render3DEvent(
    var matrices: PoseStack,
    var tickDelta: Float,
) : Event, IEventPosting by Companion {
    companion object : NamedProfilerEventBus("kuraRender3D")
}