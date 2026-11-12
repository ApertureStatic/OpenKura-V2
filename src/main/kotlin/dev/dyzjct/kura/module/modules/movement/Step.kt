package dev.dyzjct.kura.module.modules.movement

import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.time.TimerUtils
import net.minecraft.entity.Entity
import net.minecraft.entity.LivingEntity
import net.minecraft.entity.attribute.EntityAttributes
import net.minecraft.entity.passive.HorseEntity
import net.minecraft.entity.passive.LlamaEntity
import net.minecraft.entity.passive.MuleEntity
import net.minecraft.entity.passive.PigEntity
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket.PositionAndOnGround

object Step : Module(
    name = "Step",
    description = "Allows you to walk up full blocks instantly",
    category = Category.MOVEMENT
) {
    private fun Entity.setStepHeight(value: Float) {
        (this as? LivingEntity)?.getAttributeInstance(EntityAttributes.GENERIC_STEP_HEIGHT)?.baseValue = value.toDouble()
    }

    private var mode = msetting("Mode", Mode.VANILLA)
    private var strict = bsetting("Strict", false)
    private var entityStep = bsetting("EntityStep", false)
    private var stepDelay = isetting("StepDelay", 200, 0, 1000)
    private var stepHeight0 = fsetting("Height", 2.0f, 1.0f, 5.0f)
    private var timer = bsetting("TimerBoost", false)
    private var timerSpeed = fsetting("TimerSpeed", 1.0f, 0.1f, 3.0f).isTrue(timer)
    private var entityRiding: Entity? = null
    private var stepTimer = TimerUtils()

    init {
        onMotion {
            if (timer.value) Kura.TICK_TIMER = timerSpeed.value
            if (player.isOnGround && stepTimer.passed(stepDelay.value)) {
                if (player.isRiding) {
                    player.controllingVehicle?.let {
                        entityRiding = it
                        if (entityStep.value) {
                            it.setStepHeight(stepHeight0.value)
                        }
                    }
                } else if (player.controllingVehicle == null) {
                    player.setStepHeight(stepHeight0.value)
                }
            } else {
                if (player.isRiding && player.controllingVehicle != null) {
                    entityRiding = player.controllingVehicle
                    entityRiding?.let { entityRiding ->
                        if (entityRiding is HorseEntity || entityRiding is LlamaEntity || entityRiding is MuleEntity || entityRiding is PigEntity && player.controllingVehicle === entityRiding && entityRiding.canBeSaddled()) {
                            entityRiding.setStepHeight(1f)
                        } else {
                            entityRiding.setStepHeight(0.5f)
                        }
                    }
                } else {
                    player.setStepHeight(0.6f)
                }
            }
            when (mode.value) {
                Mode.VANILLA -> {
                    player.setStepHeight(stepHeight0.value)
                }

                Mode.PACKET -> {
                    val stepHeight = player.y - player.prevY

                    if (stepHeight <= 0.75 || stepHeight > stepHeight0.value || strict.value && stepHeight > 1) {
                        return@onMotion
                    }

                    val offsets = getOffset(stepHeight)
                    if (offsets != null && offsets.size > 1) {
                        for (offset in offsets) {
                            player.networkHandler.sendPacket(
                                PositionAndOnGround(
                                    player.prevX,
                                    player.prevY + offset,
                                    player.prevZ,
                                    false
                                )
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onDisable() {
        runSafe {
            player.setStepHeight(0.6f)
            if (timer.value) Kura.TICK_TIMER = 1f
        }
    }

    private fun getOffset(height: Double): DoubleArray? {
        return when (height) {
            0.75 -> {
                if (strict.value) {
                    doubleArrayOf(0.42, 0.753, 0.75)
                } else {
                    doubleArrayOf(0.42, 0.753)
                }
            }

            0.8125 -> {
                if (strict.value) {
                    doubleArrayOf(0.39, 0.7, 0.8125)
                } else {
                    doubleArrayOf(0.39, 0.7)
                }
            }

            0.875 -> {
                if (strict.value) {
                    doubleArrayOf(0.39, 0.7, 0.875)
                } else {
                    doubleArrayOf(0.39, 0.7)
                }
            }

            1.0 -> {
                if (strict.value) {
                    doubleArrayOf(0.42, 0.753, 1.0)
                } else {
                    doubleArrayOf(0.42, 0.753)
                }
            }

            1.5 -> {
                doubleArrayOf(0.42, 0.75, 1.0, 1.16, 1.23, 1.2)
            }

            2.0 -> {
                doubleArrayOf(0.42, 0.78, 0.63, 0.51, 0.9, 1.21, 1.45, 1.43)
            }

            2.5 -> {
                doubleArrayOf(0.425, 0.821, 0.699, 0.599, 1.022, 1.372, 1.652, 1.869, 2.019, 1.907)
            }

            else -> {
                null
            }
        }
    }

    enum class Mode {
        VANILLA, PACKET
    }
}