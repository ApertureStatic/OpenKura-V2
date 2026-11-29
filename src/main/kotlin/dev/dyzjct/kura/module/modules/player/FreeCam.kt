package dev.dyzjct.kura.module.modules.player

import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.input.KeyboardInputEvent
import dev.dyzjct.kura.manager.RotationManager.addRotations
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.interfaces.tickDelta
import dev.dyzjct.kura.util.math.MathUtil
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.entity.player.Input
import net.minecraft.world.phys.Vec2
import kotlin.math.cos
import kotlin.math.sin


object FreeCam : Module(
    name = "FreeCam",
    description = "Free Camera.",
    category = Category.PLAYER
) {
    private val speed by dsetting("HSpeed", 1.0, 0.0, 3.0)
    private val hspeed by dsetting("VSpeed", 0.42, 0.0, 3.0)
    val rotate by bsetting("Rotate", true)
    private var fakeYaw = 0.0f
    private var fakePitch = 0.0f
    private var prevFakeYaw = 0.0f
    private var prevFakePitch = 0.0f
    private var fakeX = 0.0
    private var fakeY = 0.0
    private var fakeZ = 0.0
    private var prevFakeX = 0.0
    private var prevFakeY = 0.0
    private var prevFakeZ = 0.0
    private var previousSmartCull: Boolean? = null
    private var cameraLevel: ClientLevel? = null
    val cameraActive get() = isEnabled && cameraLevel != null && mc.level === cameraLevel


    override fun onEnable() {
        val level = mc.level ?: return
        val player = mc.player ?: return
        cameraLevel = level
        if (previousSmartCull == null) previousSmartCull = mc.smartCull
        mc.smartCull = false

        fakePitch = player.xRot
        fakeYaw = player.yRot

        prevFakePitch = fakePitch
        prevFakeYaw = fakeYaw

        fakeX = player.x
        fakeY = player.eyeY
        fakeZ = player.z

        prevFakeX = fakeX
        prevFakeY = fakeY
        prevFakeZ = fakeZ
    }


    override fun onDisable() {
        cameraLevel = null
        previousSmartCull?.let { mc.smartCull = it }
        previousSmartCull = null
    }

    init {
        ClientPlayConnectionEvents.DISCONNECT.register { _, _ -> safeDisable() }
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register { _, level ->
            if (cameraLevel !== level) safeDisable()
        }

        onMotion {
            if (!cameraActive) return@onMotion
            if (rotate && mc.hitResult != null && mc.hitResult!!.location != null) {
                addRotations(mc.hitResult!!.location)
            }
        }

        safeEventListener<KeyboardInputEvent> {
            if (!cameraActive) return@safeEventListener
            val motion: DoubleArray = directionSpeed(speed)

            prevFakeX = fakeX
            prevFakeY = fakeY
            prevFakeZ = fakeZ

            fakeX += motion[0]
            fakeZ += motion[1]

            if (mc.options.keyJump.isDown) fakeY += hspeed

            if (mc.options.keyShift.isDown) fakeY -= hspeed

            player.input.moveVector = Vec2.ZERO
            player.input.keyPresses = Input.EMPTY
        }
        onRender3D {
            if (!cameraActive) return@onRender3D
            prevFakeYaw = fakeYaw
            prevFakePitch = fakePitch

            fakeYaw = player.yRot
            fakePitch = player.xRot
        }
    }

    fun getFakeYaw(): Float {
        return MathUtil.interpolate(prevFakeYaw.toDouble(), fakeYaw.toDouble(), mc.tickDelta.toDouble()).toFloat()
    }

    fun getFakePitch(): Float {
        return MathUtil.interpolate(prevFakePitch.toDouble(), fakePitch.toDouble(), mc.tickDelta.toDouble()).toFloat()
    }

    fun getFakeX(): Double {
        return MathUtil.interpolate(prevFakeX, fakeX, mc.tickDelta.toDouble())
    }

    fun getFakeY(): Double {
        return MathUtil.interpolate(prevFakeY, fakeY, mc.tickDelta.toDouble())
    }

    fun getFakeZ(): Double {
        return MathUtil.interpolate(prevFakeZ, fakeZ, mc.tickDelta.toDouble())
    }

    private fun directionSpeed(speed: Double): DoubleArray {
        var forward = mc.player!!.input.moveVector.y
        var side = mc.player!!.input.moveVector.x
        val player = mc.player ?: return DoubleArray(2)
        var yaw = player.yRotO + (player.yRot - player.yRotO) * mc.tickDelta
        if (forward != 0.0f) {
            if (side > 0.0f) {
                yaw += (if ((forward > 0.0f)) -45 else 45).toFloat()
            } else if (side < 0.0f) {
                yaw += (if ((forward > 0.0f)) 45 else -45).toFloat()
            }
            side = 0.0f
            if (forward > 0.0f) {
                forward = 1.0f
            } else if (forward < 0.0f) {
                forward = -1.0f
            }
        }
        val sin = sin(Math.toRadians((yaw + 90.0f).toDouble()))
        val cos = cos(Math.toRadians((yaw + 90.0f).toDouble()))
        val posX = forward * speed * cos + side * speed * sin
        val posZ = forward * speed * sin - side * speed * cos
        return doubleArrayOf(posX, posZ)
    }
}
