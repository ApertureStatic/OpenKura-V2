package dev.dyzjct.kura.util.player

import dev.dyzjct.kura.util.interfaces.MinecraftWrapper.Companion.mc
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import kotlin.math.hypot

val currentTps: Float
    get() = 1f / (mc.level?.tickRateManager()?.tickrate() ?: 20f)

fun getTargetSpeed(target: Entity): Double {
    return hypot((target.x - target.xo), (target.z - target.zo)) / currentTps * 3.6
}

fun getTargetSpeed(target: LivingEntity): Double = getTargetSpeed(target as Entity)
fun getTargetSpeed(target: Player): Double = getTargetSpeed(target as Entity)
