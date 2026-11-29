package dev.dyzjct.kura.util.combat

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.manager.EnemyBehaviorManager
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.util.extension.sq
import dev.dyzjct.kura.util.math.distanceSqToCenter
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.animal.Animal
import net.minecraft.world.entity.player.Player
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/** Live, loaded player that is safe to treat as an opponent. */
fun SafeClientEvent.isValidCombatTarget(entity: Player): Boolean =
    entity !== player && entity.id != player.id && entity.uuid != player.uuid &&
        entity.isAlive && !entity.isRemoved && !entity.isSpectator &&
        entity.level() === world && !FriendManager.isTeammate(entity)

/** Same as [isValidCombatTarget], with a distance check measured to the entity. */
fun SafeClientEvent.isValidCombatTarget(entity: Player, rangeSq: Double): Boolean =
    isValidCombatTarget(entity) && player.distanceToSqr(entity) <= rangeSq

private fun SafeClientEvent.isLiveEntity(entity: Entity): Boolean =
    entity.isAlive && !entity.isRemoved && entity.level() === world

fun SafeClientEvent.getTarget(range: Double): Player? =
    world.entitiesForRendering().asSequence()
        .filterIsInstance<Player>()
        .filter { isValidCombatTarget(it) && player.distanceSqToCenter(it.blockPosition()) <= range.sq }
        .minByOrNull { player.distanceSqToCenter(it.blockPosition()) }

fun SafeClientEvent.getEntityTarget(
    range: Double,
    mob: Boolean = true,
    ani: Boolean = true
): Entity? =
    world.entitiesForRendering().asSequence()
        .filter { isLiveEntity(it) && player.distanceSqToCenter(it.blockPosition()) <= range.sq }
        .filter { it !is Player || isValidCombatTarget(it) }
        .sortedBy { player.distanceSqToCenter(it.blockPosition()) }
        .firstOrNull { it is Player || (mob && it is Mob) || (ani && it is Animal) }

fun SafeClientEvent.getInfiniteTarget(
    min: Double,
    max: Double,
    mob: Boolean = true,
    ani: Boolean = true
): Entity? =
    world.entitiesForRendering().asSequence()
        .filter {
            isLiveEntity(it) && player.distanceSqToCenter(it.blockPosition()) <= max.sq &&
                player.distanceSqToCenter(it.blockPosition()) > min.sq
        }
        .filter { it !is Player || isValidCombatTarget(it) }
        .sortedBy { player.distanceSqToCenter(it.blockPosition()) }
        .firstOrNull { it is Player || (mob && it is Mob) || (ani && it is Animal) }

fun SafeClientEvent.getPredictedTarget(entity: Player, ticks: Int): TargetInfo {
    val pos = entity.position()
    val predictedPos = if (ticks > 0) EnemyBehaviorManager.predictPos(entity, ticks) else pos
    val motion = predictedPos.subtract(pos)
    val targetBox = entity.boundingBox.move(motion)

    return TargetInfo(
        entity, predictedPos, targetBox, entity.blockPosition()
    )
}

data class TargetInfo(
    val entity: Player, val pos: Vec3, val box: AABB, val blockPos: BlockPos
)
