package dev.dyzjct.kura.util.player

import dev.dyzjct.kura.util.extension.toDegree
import dev.dyzjct.kura.util.extension.toRadian
import dev.dyzjct.kura.util.player.RotationUtils.normalizeAngle
import net.minecraft.client.player.ClientInput
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.Options
import net.minecraft.world.entity.player.Input
import net.minecraft.world.phys.Vec2
import kotlin.math.atan2

object MovementUtils {
    fun LocalPlayer.calcMoveYaw(): Double {
        return calcMoveYaw(
            yaw = yRot,
            moveForward = input.moveVector.y,
            moveStrafe = input.moveVector.x
        )
    }

    fun calcMoveYaw(
        yaw: Float,
        moveForward: Float,
        moveStrafe: Float
    ): Double {
        val moveYaw = if (moveForward == 0.0f && moveStrafe == 0.0f) 0.0
        else atan2(moveForward, moveStrafe).toDegree() - 90.0
        return normalizeAngle(yaw + moveYaw).toRadian()
    }

    fun Options.resetMove() {
        keyUp.isDown = false
        keyDown.isDown = false
        keyLeft.isDown = false
        keyRight.isDown = false
    }

    fun ClientInput.resetMove() {
        val previous = keyPresses
        keyPresses = Input(false, false, false, false, previous.jump(), previous.shift(), previous.sprint())
        moveVector = Vec2.ZERO
    }
}
