package dev.dyzjct.kura.module.modules.render

import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.system.render.pipeline.KuraRenderPipeline
import dev.dyzjct.kura.util.animation.Easing
import net.minecraft.client.renderer.entity.state.AvatarRenderState
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket
import net.minecraft.world.entity.EntityEvent
import net.minecraft.world.entity.player.Player
import java.awt.Color
import java.util.concurrent.ConcurrentLinkedQueue

object PopChams : Module(name = "PopChams", description = "Rendering on totem pop.", category = Category.RENDER) {
    private val colorFill by csetting("ColorFill", Color(255, 255, 255, 200))
    private val fadeLength by isetting("FadeLength", 200, 0, 1000)
    private val scale by fsetting("Scale", 1f, 0.1f, 2f)
    private data class Ghost(val state: AvatarRenderState, val started: Long)
    private val ghosts = ConcurrentLinkedQueue<Ghost>()

    init {
        onPacketReceive { event ->
            val packet = event.packet as? ClientboundEntityEventPacket ?: return@onPacketReceive
            if (packet.eventId != EntityEvent.PROTECTED_FROM_DEATH) return@onPacketReceive
            mc.execute {
                if (!isEnabled || mc.level !== world) return@execute
                val target = packet.getEntity(world) as? Player ?: return@execute
                if (target === player || player.distanceTo(target) >= 25f) return@execute
                val state = mc.entityRenderDispatcher.extractEntity(target, 1f) as? AvatarRenderState ?: return@execute
                ghosts.add(Ghost(state, System.currentTimeMillis()))
            }
        }

        onRender3D {
            val now = System.currentTimeMillis()
            for (ghost in ghosts) {
                if (fadeLength <= 0 || now - ghost.started >= fadeLength) {
                    ghosts.remove(ghost)
                } else {
                    val color = colorFill
                    val fade = Easing.IN_CUBIC.dec(Easing.toDelta(ghost.started, fadeLength))
                    KuraRenderPipeline.submitAvatar(ghost.state, scale * 1.1f, Color(color.red, color.green, color.blue, (color.alpha * fade).toInt().coerceIn(0, 255)))
                }
            }
        }
    }

    override fun onDisable() = ghosts.clear()
    override fun onLogout() = ghosts.clear()
}
