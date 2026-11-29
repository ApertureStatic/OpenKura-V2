package dev.dyzjct.kura.util.combat.crystal

import dev.dyzjct.kura.util.inventory.armorItems
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.util.combat.crystal.CrystalData.TargetInfo
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

object CrystalTargetTracker {
    @JvmStatic
    fun collect(
        self: Player?,
        range: Double,
        predictTicks: Int,
        maxTargets: Int
    ): List<TargetInfo> {
        if (self == null) return emptyList()

        val rangeSq = range * range
        val list = ArrayList<TargetInfo>()

        for (target in self.level().players()) {
            if (target === self) continue
            if (target.level() !== self.level()) continue
            if (!target.isAlive || target.isRemoved) continue
            if (target.isSpectator || target.isCreative) continue
            if (FriendManager.isTeammate(target)) continue
            if (self.distanceToSqr(target) > rangeSq) continue

            list.add(snapshot(target, predictTicks))
        }

        if (list.isEmpty()) return emptyList()

        list.sortWith(
            compareByDescending<TargetInfo> { it.total() }
                .thenBy { self.distanceToSqr(it.entity()) }
        )

        return if (list.size > maxTargets) ArrayList(list.subList(0, maxTargets)) else list
    }

    private fun snapshot(player: Player, predictTicks: Int): TargetInfo {
        val current = player.position()
        var predicted = current
        var motion = Vec3.ZERO

        if (predictTicks > 0) {
            predicted = CrystalPrediction.predictPos(player, predictTicks)
            motion = predicted.subtract(current)
        }

        val box: AABB = player.boundingBox.move(motion)
        val health = player.health
        val total = health + player.absorptionAmount

        return TargetInfo(player, predicted, box, motion, health, total, minArmorDurability(player))
    }

    private fun minArmorDurability(player: Player): Int {
        var min = 100
        for (stack in player.armorItems) {
            if (stack.isEmpty || !stack.isDamageableItem) continue
            val max = stack.maxDamage
            if (max <= 0) continue
            val percent = ((max - stack.damageValue).toLong() * 100L / max).toInt()
            if (percent < min) min = percent
        }
        return min
    }
}
