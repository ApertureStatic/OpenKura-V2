package dev.dyzjct.kura.util.player

import dev.dyzjct.kura.util.interfaces.MinecraftWrapper.Companion.mc
import net.minecraft.entity.Entity
import net.minecraft.entity.LivingEntity
import net.minecraft.entity.player.PlayerEntity
import kotlin.math.hypot

val currentTps: Float
    get() = mc.renderTickCounter.tickTime / 1000.0f

fun getTargetSpeed(target: Entity): Double {
    return hypot((target.x - target.prevX), (target.z - target.prevZ)) / currentTps * 3.6
}

fun getTargetSpeed(target: LivingEntity): Double = getTargetSpeed(target as Entity)
fun getTargetSpeed(target: PlayerEntity): Double = getTargetSpeed(target as Entity)
