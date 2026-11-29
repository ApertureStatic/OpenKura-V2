package dev.dyzjct.kura.manager

import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.events.player.PlayerMoveEvent
import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.util.entity.EntityUtils.baseMoveSpeed
import dev.dyzjct.kura.util.entity.EntityUtils.isInBurrow
import dev.dyzjct.kura.util.entity.EntityUtils.isInWeb
import dev.dyzjct.kura.util.entity.EntityUtils.jumpSpeed
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket
import net.minecraft.network.protocol.game.ClientboundExplodePacket
import net.minecraft.world.effect.MobEffects
import kotlin.math.hypot
import kotlin.math.max

object MovementManager : AlwaysListening {
    var currentPlayerSpeed = 0.0
    var boostSpeed = 0.0
    private const val BOOST_DECAY = 0.85
    private const val MIN_BOOST_THRESHOLD = 0.01

    fun onInit() {
        safeEventListener<PacketEvents.Receive>(Int.MAX_VALUE, true) { event ->
            when (val packet = event.packet) {
                is ClientboundSetEntityMotionPacket -> {
                    if (packet.id() == player.id) {
                        val movement = packet.movement()
                        val horizontal = hypot(movement.x, movement.z)
                        boostSpeed = max(boostSpeed, horizontal)
                    }
                }

                is ClientboundExplodePacket -> {
                    val movement = packet.playerKnockback().orElse(null) ?: return@safeEventListener
                    val horizontal = hypot(movement.x, movement.z)
                    boostSpeed = max(boostSpeed, horizontal)
                }
            }
        }

        safeEventListener<TickEvent.Post>(true) {
            currentPlayerSpeed = hypot((player.x - player.xo), (player.z - player.zo))
            if (boostSpeed > 0.0) {
                if (player.isInWater || player.isInLava || isInWeb(player) || isInBurrow()) {
                    boostReset()
                } else {
                    boostSpeed *= BOOST_DECAY
                    if (boostSpeed < MIN_BOOST_THRESHOLD) {
                        boostReset()
                    }
                }
            }
        }
    }

    /**
     * Applies packet-backed damage boost to [speed] without mutating the caller's base speed state.
     */
    fun SafeClientEvent.applyDamageBoost(
        speed: Double,
        hurtTimeThreshold: Int,
        maxBoost: Double = baseMoveSpeed * 1.5
    ): Double {
        if (boostSpeed <= MIN_BOOST_THRESHOLD) return speed
        if (player.hurtTime > 0 && player.hurtTime < hurtTimeThreshold) return speed
        if (player.isInWater || player.isInLava || isInWeb(player)) return speed
        return speed + boostSpeed.coerceAtMost(maxBoost)
    }

    fun boostReset() {
        boostSpeed = 0.0
    }

    /**
     * Unified horizontal movement speed state & calculation shared by Speed and Strafe.
     */
    class SpeedState {
        var stage = 1
        var moveSpeed = 0.2873
        var ticks = 0

        fun reset() {
            stage = 1
            ticks = 0
            moveSpeed = 0.2873
        }

        fun SafeClientEvent.calculateSpeed(
            event: PlayerMoveEvent,
            strict: Boolean,
            autoJump: Boolean,
            speedMultiplier: Double,
            jumpMultiplier: Double = 2.149,
            stage2Friction: Double = 0.66,
            slowness: Boolean = false,
            damageBoost: Boolean = false,
            boostHurtTime: Int = 9,
            burrowSlow: Boolean = false
        ): Double {
            val prevSpeed = if (speedMultiplier > 0.0) currentPlayerSpeed / speedMultiplier else currentPlayerSpeed

            if (player.onGround()) {
                if (autoJump && stage == 1) {
                    player.setDeltaMovement(
                        player.deltaMovement.x,
                        jumpSpeed,
                        player.deltaMovement.z
                    )
                    event.vec.y = jumpSpeed
                    moveSpeed = baseMoveSpeed * jumpMultiplier
                    stage = 2
                } else if (!autoJump && event.vec.y > 0.0) {
                    moveSpeed = baseMoveSpeed * jumpMultiplier
                    stage = 2
                } else if (!autoJump) {
                    moveSpeed = baseMoveSpeed
                    stage = 1
                } else if (stage == 2) {
                    moveSpeed = prevSpeed - stage2Friction * (prevSpeed - baseMoveSpeed)
                    stage = 3
                } else {
                    stage = 1
                    moveSpeed = prevSpeed - prevSpeed / 159.0
                }
            } else if (stage == 2) {
                moveSpeed = prevSpeed - stage2Friction * (prevSpeed - baseMoveSpeed)
                stage = 3
            } else {
                if (world.getBlockCollisions(
                        player,
                        player.boundingBox.move(0.0, player.deltaMovement.y, 0.0)
                    ).iterator().hasNext() || player.verticalCollision
                ) {
                    stage = 1
                }
                moveSpeed = prevSpeed - prevSpeed / 159.0
            }

            moveSpeed = moveSpeed.coerceAtLeast(baseMoveSpeed)

            val restricted = strict || player.input.moveVector.y <= 0f
            var baseStrictSpeed = if (restricted) 0.465 else 0.576
            var baseRestrictedSpeed = if (restricted) 0.44 else 0.57
            if (player.hasEffect(MobEffects.SPEED)) {
                val amplifier = player.getEffect(MobEffects.SPEED)!!.amplifier.toDouble()
                baseStrictSpeed *= 1.0 + 0.2 * (amplifier + 1)
                baseRestrictedSpeed *= 1.0 + 0.2 * (amplifier + 1)
            }
            if (player.hasEffect(MobEffects.SLOWNESS)) {
                if (slowness) {
                    val amplifier = player.getEffect(MobEffects.SLOWNESS)!!.amplifier.toDouble()
                    baseStrictSpeed /= 1.0 + 0.2 * (amplifier + 1)
                    baseRestrictedSpeed /= 1.0 + 0.2 * (amplifier + 1)
                } else {
                    baseStrictSpeed = baseMoveSpeed
                    baseRestrictedSpeed = baseMoveSpeed
                }
            }

            moveSpeed = moveSpeed.coerceAtMost(if (ticks > 25) baseStrictSpeed else baseRestrictedSpeed)
            if (ticks++ > 50) ticks = 0

            var finalSpeed = moveSpeed * speedMultiplier
            if (damageBoost) {
                finalSpeed = applyDamageBoost(
                    finalSpeed,
                    boostHurtTime,
                    maxBoost = if (strict) baseMoveSpeed else baseMoveSpeed * 1.5
                )
            }
            if (burrowSlow) {
                finalSpeed = 0.2873 * 0.1
            }
            return finalSpeed
        }
    }
}
