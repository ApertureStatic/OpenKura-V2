package dev.dyzjct.kura.module.modules.movement

import com.mojang.blaze3d.platform.InputConstants
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.player.PlayerMoveEvent
import dev.dyzjct.kura.event.events.player.PlayerUpdateEvent
import dev.dyzjct.kura.manager.MovementManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.player.AutoSupply
import dev.dyzjct.kura.module.modules.player.FreeCam
import dev.dyzjct.kura.util.entity.EntityUtils
import dev.dyzjct.kura.util.entity.EntityUtils.baseMoveSpeed
import dev.dyzjct.kura.util.entity.EntityUtils.isInBurrow
import dev.dyzjct.kura.util.entity.EntityUtils.isInWeb
import dev.dyzjct.kura.util.player.KeyboardUtils
import net.minecraft.client.player.LocalPlayer
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket
import net.minecraft.world.entity.player.Input
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

object Strafe :
    Module(name = "Strafe", description = "Better Move.", category = Category.MOVEMENT) {
    private val mode = msetting("Mode", Mode.NORMAL)
    private val speed = fsetting("Speed", 1.0f, 0.5f, 2.0f)
    private var boost = bsetting("DamageBoost", false)
    private val boostHurtTime by isetting("BoostHurtTime", 9, 1, 10).isTrue(boost)
    private var burrowDetect = bsetting("BurrowDetect", true)
    private var bMode = msetting("BMode", BMode.Slow).isTrue(burrowDetect)
    private val speedState = MovementManager.SpeedState()

    override fun onEnable() {
        speedState.reset()
    }

    init {
        safeEventListener<PlayerMoveEvent> { event ->
            if (event.cancelled) return@safeEventListener
            if (player.isFallFlying || isInWeb(player)) return@safeEventListener
            if (player.isShiftKeyDown && (!isInBurrow() || !burrowDetect.value)) {
                return@safeEventListener
            }
            if (burrowDetect.value && bMode.value == BMode.Cancel && isInBurrow()) return@safeEventListener

            if (shouldReturn() && !player.isInWater && !player.isInLava) {
                event.cancelled = true
                if (EntityUtils.isMoving()) {
                    val isStrict = mode.value == Mode.STRICT
                    val finalSpeed = with(speedState) {
                        calculateSpeed(
                            event = event,
                            strict = isStrict,
                            autoJump = false,
                            speedMultiplier = speed.value.toDouble(),
                            jumpMultiplier = if (isStrict) 1.45 else 1.55,
                            stage2Friction = 0.76,
                            slowness = false,
                            damageBoost = boost.value,
                            boostHurtTime = boostHurtTime,
                            burrowSlow = burrowDetect.value && bMode.value == BMode.Slow && isInBurrow() && FreeCam.isDisabled
                        )
                    }
                    event.setSpeed(finalSpeed)
                } else {
                    speedState.reset()
                    event.setSpeed(0.0)
                }
            }
        }
    }

    override fun onDisable() {
        speedState.reset()
    }

    override fun getHudInfo(): String {
        return if (mode.value == Mode.NORMAL) "Normal" else "Strict"
    }

    private fun shouldReturn(): Boolean {
        return Speed.isDisabled
    }

    fun onInteract(player: LocalPlayer) {
    }

    private fun SafeClientEvent.isInteracting(): Boolean {
        return mc.options.keyUse.isDown ||
            player.isUsingItem ||
            mc.gui.screen() != null ||
            player.containerMenu !== player.inventoryMenu ||
            AutoSupply.isSupplying()
    }

    private fun isVanillaSneakPressed(): Boolean {
        if (mc.gui.screen() != null) return false
        val key = mc.options.keyShift.key
        return when (key.type) {
            InputConstants.Type.KEYBOARD -> InputConstants.isKeyDown(key.value)
            InputConstants.Type.MOUSE -> KeyboardUtils.isDown(KeyboardUtils.mouseBind(key.value + 1))
            else -> false
        }
    }

    private fun SafeClientEvent.isAtBlockEdge(): Boolean {
        if (!player.onGround() || player.noPhysics) return false

        val forward = (if (mc.options.keyUp.isDown) 1.0 else 0.0) - (if (mc.options.keyDown.isDown) 1.0 else 0.0)
        val strafe = (if (mc.options.keyLeft.isDown) 1.0 else 0.0) - (if (mc.options.keyRight.isDown) 1.0 else 0.0)

        var dx = player.deltaMovement.x
        var dz = player.deltaMovement.z
        if (forward != 0.0 || strafe != 0.0) {
            var yaw = player.yRot.toDouble()
            var f = forward
            var s = strafe
            if (f != 0.0) {
                if (s > 0.0) yaw += if (f > 0.0) -45.0 else 45.0
                else if (s < 0.0) yaw += if (f > 0.0) 45.0 else -45.0
                s = 0.0
                f = if (f > 0.0) 1.0 else -1.0
            } else {
                s = if (s > 0.0) 1.0 else -1.0
            }
            val lookahead = maxOf(hypot(dx, dz), baseMoveSpeed * speed.value)
            val rad = Math.toRadians(yaw + 90.0)
            dx = (f * cos(rad) + s * sin(rad)) * lookahead
            dz = (f * sin(rad) - s * cos(rad)) * lookahead
        }

        if (dx == 0.0 && dz == 0.0) return false
        val stepHeight = player.maxUpStep().toDouble().coerceAtLeast(0.6)
        return !world.getBlockCollisions(
            player,
            player.boundingBox.move(dx, -stepHeight, dz)
        ).iterator().hasNext()
    }

    @Suppress("unused")
    enum class Mode {
        STRICT, NORMAL
    }

    enum class BMode {
        Cancel, Slow
    }
}
