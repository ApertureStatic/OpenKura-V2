package dev.dyzjct.kura.module.modules.movement

import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.manager.MovementManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.event.events.player.PlayerMoveEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.util.entity.EntityUtils
import dev.dyzjct.kura.util.entity.EntityUtils.isInBurrow

object Speed :
    Module(name = "Speed", description = "Faster Move.", category = Category.MOVEMENT) {
    private val speed by fsetting("Speed", 1.0f, 0.5f, 2.0f)
    private var damageBoost by bsetting("DamageBoost", true)
    private val boostHurtTime by isetting("BoostHurtTime", 9, 1, 10).isTrue { damageBoost }
    private var strict by bsetting("Strict", true)
    private var useTimer by bsetting("UseTimer", true)
    private var slowness by bsetting("Slowness", false)
    private var burrowDetect by bsetting("BurrowDetect", true)
    private val speedState = MovementManager.SpeedState()

    override fun onEnable() {
        speedState.reset()
    }

    override fun onDisable() {
        Kura.TICK_TIMER = 1f
        speedState.reset()
    }

    init {
        safeEventListener<PlayerMoveEvent> { event ->
            if (player.abilities.flying) return@safeEventListener
            if (player.isFallFlying) return@safeEventListener
            if (player.foodData.foodLevel <= 6) return@safeEventListener
            if (event.cancelled) return@safeEventListener
            event.cancelled = true
            if (EntityUtils.isMoving()) {
                Kura.TICK_TIMER = if (useTimer) 1.088f else 1f
                val finalSpeed = with(speedState) {
                    calculateSpeed(
                        event = event,
                        strict = strict,
                        autoJump = true,
                        speedMultiplier = speed.toDouble(),
                        slowness = slowness,
                        damageBoost = damageBoost,
                        boostHurtTime = boostHurtTime,
                        burrowSlow = burrowDetect && isInBurrow()
                    )
                }
                event.setSpeed(finalSpeed)
            } else {
                Kura.TICK_TIMER = 1f
                speedState.reset()
                event.setSpeed(0.0)
            }
        }
    }
}
