package dev.dyzjct.kura.event.events.player

import dev.dyzjct.kura.event.eventbus.*
import net.minecraft.client.Minecraft
import net.minecraft.world.entity.MoverType
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.sin

class PlayerMoveEvent(var type: MoverType, var vec: Vec3) : Event,
    ICancellable by Cancellable(), IEventPosting by Companion {
    fun setSpeed(speed: Double) {
        val player = Minecraft.getInstance().player ?: return
        var yaw = player.yRot
        player.input?.let {
            var forward = it.moveVector.y.toDouble()
            var strafe = it.moveVector.x.toDouble()
            if (forward == 0.0 && strafe == 0.0) {
                vec.x = 0.0
                vec.z = 0.0
            } else {
                if (forward != 0.0) {
                    if (strafe > 0) {
                        yaw += (if (forward > 0) -45 else 45).toFloat()
                    } else if (strafe < 0) {
                        yaw += (if (forward > 0) 45 else -45).toFloat()
                    }
                    strafe = 0.0
                    forward = if (forward > 0) {
                        1.0
                    } else {
                        -1.0
                    }
                } else {
                    strafe = if (strafe > 0) 1.0 else -1.0
                }
                val cos = cos(Math.toRadians((yaw + 90).toDouble()))
                val sin = sin(Math.toRadians((yaw + 90).toDouble()))
                vec.x = (forward * speed * cos + strafe * speed * sin)
                vec.z = (forward * speed * sin - strafe * speed * cos)
            }
        }
    }

    companion object : NamedProfilerEventBus("kuraPlayerMove")
}
