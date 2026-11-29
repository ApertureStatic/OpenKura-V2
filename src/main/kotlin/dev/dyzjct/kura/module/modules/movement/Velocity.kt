package dev.dyzjct.kura.module.modules.movement

import dev.dyzjct.kura.util.entity.EntityUtils.isInBurrow
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.network.protocol.game.ClientboundExplodePacket
import java.util.*

object Velocity : Module(name = "Velocity", category = Category.MOVEMENT) {
    private val mode = msetting("Mode", Mode.Vanilla)
    var noPush = bsetting("NoPush", true)
    private var horizontal = fsetting("Horizontal", 0f, 0f, 100f).enumIs(mode, Mode.Vanilla)
    private var vertical = fsetting("Vertical", 0f, 0f, 100f).enumIs(mode, Mode.Vanilla)

    init {
        safeEventListener<PacketEvents.Receive> { event ->
            if (mode.value == Mode.Cancel) {
                if(event.packet is ClientboundExplodePacket){
                    event.cancelled = true
                }
            }
            var h = horizontal.value
            var v = vertical.value
            if (mode.value == Mode.Wall) {
                h = 0f
                v = 0f
            }
            when (event.packet) {
                is ClientboundSetEntityMotionPacket -> {
                    val velocity = event.packet
                    if (mode.value == Mode.Vanilla || isInBurrow(player)) {
                        if (velocity.id() == player.id) {
                            if (h == 0f && v == 0f) event.cancelled = true
                            else event.replacement = ClientboundSetEntityMotionPacket(
                                velocity.id(), velocity.movement().multiply(h / 100.0, v / 100.0, h / 100.0)
                            )
                        }
                    }
                }

                is ClientboundExplodePacket -> {
                    val velocity = event.packet
                    if (mode.value == Mode.Vanilla || isInBurrow(player)) {
                        val knockback = velocity.playerKnockback().map { it.multiply(h / 100.0, v / 100.0, h / 100.0) }
                        event.replacement = ClientboundExplodePacket(
                            velocity.center(), velocity.radius(), velocity.blockCount(), knockback,
                            velocity.explosionParticle(), velocity.explosionSound(), velocity.blockParticles(), velocity.playSound()
                        )
                    }
                }
            }
        }
    }

    override fun getHudInfo(): String {
        return mode.value.name
    }

    enum class Mode {
        Vanilla, Wall,Cancel
    }
}
