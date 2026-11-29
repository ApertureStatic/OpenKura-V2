package dev.dyzjct.kura.manager

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.manager.EnemyBehaviorManager.Snapshot
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator.DamageReduction
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator.calcBaseDamage
import dev.dyzjct.kura.util.combat.CrystalUtils
import dev.dyzjct.kura.util.combat.isValidCombatTarget
import dev.dyzjct.kura.util.world.FastRayTraceAction
import dev.dyzjct.kura.util.world.fastRaytrace
import dev.dyzjct.kura.util.world.getPlacementHit
import dev.dyzjct.kura.util.world.hole.HoleSnapPathfinder
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.damagesource.CombatRules
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.max

/** Bounded, defensive, single-opponent lookahead. No packets, inventory swaps or world writes. */
object CombatAdvisor {
    enum class Action(val label: String) { Hold("留在原位"), Move("移动到标记处"), EnterHole("进标记洞"), Patch("补标记处 / Surround"), Totem("手持图腾") }
    enum class Threat(val label: String) { Melee("可近战"), Break("可打现有水晶"), Place("持晶可放打"), PossiblePlace("若能切出水晶可放打"), Mine("正在挖围脚") }
    data class Advice(val action: Action, val mark: Vec3?, val threats: Set<Threat>, val before: Double, val after: Double) {
        internal fun consider(candidate: Action, destination: Vec3?, end: Double, effort: Double, transit: Double = before): Advice {
            val score = 0.25 * max(before, transit) + 0.75 * end + effort
            return if (score < after - 1e-6) copy(action = candidate, mark = destination, after = score) else this
        }
    }

    // Scores are relative losses, NOT probabilities. A totem can absorb one lethal hit, not the damage itself.
    internal fun loss(damage: Double, hp: Double, totem: Boolean): Double =
        (damage / hp.coerceAtLeast(1.0)).coerceAtMost(1.0) + if (damage >= hp) (if (totem) 0.35 else 2.0) else 0.0

    private class Exposure(var known: Double = 0.0, var conditional: Double = 0.0) {
        fun score(hp: Double, totem: Boolean) = max(loss(known, hp, totem), 0.4 * loss(conditional, hp, totem))
    }

    internal fun SafeClientEvent.evaluate(view: Snapshot, breaking: BlockPos?): Advice {
        val enemy = view.target
        if (!isValidCombatTarget(enemy)) return Advice(Action.Hold, null, emptySet(), 0.0, 0.0)
        val start = player.position()
        val feet = player.blockPosition()
        val cover = breaking?.takeIf { it.y == feet.y && it.distManhattan(feet) == 1 && !world.isEmptyBlock(it) }
        val hp = (player.health + player.absorptionAmount).toDouble()
        val totem = player.mainHandItem.item == Items.TOTEM_OF_UNDYING || player.offhandItem.item == Items.TOTEM_OF_UNDYING
        val crystalInHand = enemy.mainHandItem.item == Items.END_CRYSTAL || enemy.offhandItem.item == Items.END_CRYSTAL
        val eye = enemy.eyePosition
        val futureEye = eye.add(view.predictedPos.subtract(enemy.position()))
        val reachSq = enemy.entityInteractionRange() * enemy.entityInteractionRange()
        val placeSq = enemy.blockInteractionRange() * enemy.blockInteractionRange()
        val scratch = BlockPos.MutableBlockPos()
        val crystals = world.getEntitiesOfClass(EndCrystal::class.java, player.boundingBox.inflate(12.0))
            .filter { it.isAlive && it.boundingBox.distanceToSqr(eye) <= reachSq }
            .sortedBy { it.distanceToSqr(player) }.take(2)
        // Bound map queries and explosion rays. Recheck occupancy for EACH response, including our new body position.
        val bases = BlockPos.betweenClosed(feet.offset(-2, -1, -2), feet.offset(2, 0, 2)).asSequence()
            .filter { p -> world.getBlockState(p).block in crystalBases &&
                eye.distanceToSqr(Vec3.atBottomCenterOf(p.above())) <= placeSq &&
                (world.isEmptyBlock(p.above()) || p.above() == cover) &&
                world.getEntities(player, CrystalUtils.getCrystalPlacingBB(p)).none { it.isAlive && !it.isSpectator } }
            .map { it.immutable() }.sortedBy { start.distanceToSqr(Vec3.atBottomCenterOf(it.above())) }.take(3).toList()
        val armor = DamageReduction(player)
        val melee = CombatRules.getDamageAfterAbsorb(player, enemy.getAttributeValue(Attributes.ATTACK_DAMAGE).toFloat(),
            world.damageSources().playerAttack(enemy), player.armorValue.toFloat(), player.getAttributeValue(Attributes.ARMOR_TOUGHNESS).toFloat()) *
            (1.0 - 0.2 * ((player.getEffect(MobEffects.RESISTANCE)?.amplifier ?: -1) + 1)).coerceAtLeast(0.0)
        val threats = mutableSetOf<Threat>()
        if (cover != null) threats += Threat.Mine

        fun exposure(pos: Vec3, patch: BlockPos? = null, record: Boolean = false): Exposure {
            val box = player.boundingBox.move(pos.subtract(start))
            val result = Exposure()
            fun consider(threat: Threat, damage: Double) {
                if (record) threats += threat
                if (threat == Threat.PossiblePlace) result.conditional = max(result.conditional, damage)
                else result.known = max(result.known, damage)
            }
            // Compare both the intact world and the counterfactual where the observed mining succeeds.
            for (removed in if (cover == null) listOf(null) else listOf(null, cover)) {
                val states = buildMap<BlockPos, BlockState> {
                    patch?.let { put(it, Blocks.OBSIDIAN.defaultBlockState()) }
                    removed?.let { put(it, Blocks.AIR.defaultBlockState()) }
                }
                fun clear(from: Vec3, to: Vec3) = !world.fastRaytrace(from, to, 24, scratch) { p, _ ->
                    when (p) {
                        removed -> FastRayTraceAction.SKIP
                        patch -> FastRayTraceAction.HIT
                        else -> FastRayTraceAction.CALC
                    }
                }
                fun blast(at: Vec3) = armor.calcReductionDamage(calcBaseDamage(player, pos, box,
                    at.x, at.y, at.z, scratch, states = states)).toDouble()
                fun reachable(from: Vec3, body: AABB): Boolean {
                    if (body.distanceToSqr(from) > reachSq) return false
                    val x = from.x.coerceIn(body.minX, body.maxX)
                    val z = from.z.coerceIn(body.minZ, body.maxZ)
                    return listOf(from.y.coerceIn(body.minY, body.maxY), body.center.y, body.maxY - 0.05).any { y ->
                        val hit = Vec3(x, y, z)
                        from.distanceToSqr(hit) <= reachSq && clear(from, hit)
                    }
                }
                if (reachable(eye, box) || reachable(futureEye, box)) consider(Threat.Melee, melee)
                for (c in crystals) if (reachable(eye, c.boundingBox)) consider(Threat.Break, blast(c.position()))
                // Use the same base shortlist for every reply. Placing obsidian may ADD a threat.
                for (base in if (patch == null) bases else bases + patch) {
                    if (base == removed) continue
                    val cell = base.above()
                    fun air(p: BlockPos) = (states[p] ?: world.getBlockState(p)).isAir
                    if (!air(cell) || (CombatSystem.oldVersion && !air(cell.above()))) continue
                    val at = Vec3.atBottomCenterOf(cell)
                    val space = CrystalUtils.getCrystalPlacingBB(base)
                    if (box.intersects(space) || eye.y < at.y || eye.distanceToSqr(at) > placeSq ||
                        !clear(eye, at.add(0.0, 0.01, 0.0)) || !reachable(eye, CrystalUtils.getCrystalBB(at))) continue
                    if (base == patch && world.getEntities(player, space).any { it.isAlive && !it.isSpectator }) continue
                    if (crystalInHand) consider(Threat.Place, blast(at)) else consider(Threat.PossiblePlace, blast(at))
                }
            }
            return result
        }

        fun risk(pos: Vec3, patch: BlockPos? = null) = exposure(pos, patch).score(hp, totem)
        val initial = exposure(start, record = true)
        val baseline = initial.score(hp, totem)
        var best = Advice(Action.Hold, null, threats.toSet(), baseline, baseline)
        fun offer(action: Action, mark: Vec3?, end: Double, effort: Double, transit: Double = baseline) {
            best = best.consider(action, mark, end, effort, transit)
        }
        if (baseline == 0.0) return best
        val canPatch = player.onGround() && hasObsidian() && !(CombatSystem.eating && player.isUsingItem)
        for (side in Direction.Plane.HORIZONTAL) {
            val cell = feet.relative(side)
            val step = Vec3(side.stepX.toDouble(), 0.0, side.stepZ.toDouble())
            if (player.onGround() && !player.isPassenger && clearWalk(player.boundingBox.expandTowards(step)) && supported(start, step)) {
                val dest = start.add(step)
                offer(Action.Move, dest, risk(dest), 0.04,
                    risk(start.add(step.scale(0.5))))
            }
            if (player.onGround() && !player.isPassenger) {
                val hole = HoleSnapPathfinder.findHoleContaining(world, cell.below(), includeDouble = false)
                if (hole != null && !hole.isPartiallyTrapped && start.y - hole.center.y in 0.5..1.05) {
                    val entry = Vec3(hole.center.x, start.y, hole.center.z)
                    val entryBox = player.boundingBox.move(entry.subtract(start))
                    if (clearWalk(player.boundingBox.expandTowards(entry.subtract(start))) &&
                        clearWalk(entryBox.expandTowards(hole.center.subtract(entry)))) {
                        val contested = view.intent == EnemyBehaviorManager.Intent.ApproachingHole && view.hole?.origin == hole.origin
                        offer(Action.EnterHole, hole.center, risk(hole.center), if (contested) 0.25 else 0.08, risk(entry))
                    }
                }
            }
            if (canPatch && world.worldBorder.isWithinBounds(cell) && world.getBlockState(cell).canBeReplaced() &&
                world.getEntities(null, AABB(cell)).none { it.isAlive && !it.isSpectator } && getPlacementHit(cell) != null) {
                offer(Action.Patch, Vec3.atCenterOf(cell), risk(start, cell), 0.06)
            }
        }
        if (!totem && baseline >= 1.0 && (0..8).any { player.inventory.getItem(it).item == Items.TOTEM_OF_UNDYING }) {
            offer(Action.Totem, null, initial.score(hp, true), 0.08)
        }
        return best
    }

    private val crystalBases = setOf(Blocks.OBSIDIAN, Blocks.BEDROCK)
    private val hazards = setOf(Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.COBWEB, Blocks.POWDER_SNOW, Blocks.CACTUS,
        Blocks.SWEET_BERRY_BUSH, Blocks.MAGMA_BLOCK, Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE, Blocks.WITHER_ROSE)

    private fun SafeClientEvent.clearWalk(swept: AABB): Boolean {
        if (!world.worldBorder.isWithinBounds(swept) || !world.noCollision(player, swept) ||
            world.getEntities(player, swept).any { it.isAlive && it.blocksBuilding && !it.isSpectator }) return false
        // Include the floor in the hazard check (magma, fire, fluids), not the collision query.
        for (p in BlockPos.betweenClosed(BlockPos.containing(swept.minX, swept.minY - 0.05, swept.minZ),
            BlockPos.containing(swept.maxX, swept.maxY, swept.maxZ))) {
            val state = world.getBlockState(p)
            if (state.block in hazards || !state.fluidState.isEmpty) return false
        }
        return true
    }

    private fun SafeClientEvent.supported(from: Vec3, step: Vec3) = listOf(0.5, 1.0).all {
        val ground = BlockPos.containing(from.add(step.scale(it)).subtract(0.0, 0.05, 0.0))
        world.getBlockState(ground).isFaceSturdy(world, ground, Direction.UP)
    }

    // HotbarManager.findItemSlot may clear the cursor; advice must be side-effect free.
    private fun SafeClientEvent.hasObsidian(): Boolean {
        if (HotbarManager.onlyItem?.let { it != Items.OBSIDIAN } == true) return false
        if (player.mainHandItem.item == Items.OBSIDIAN) return true
        val slots = when (CombatSystem.switchMode.value) {
            CombatSystem.SwitchMode.None -> 0
            CombatSystem.SwitchMode.Bypass -> if (player.containerMenu === player.inventoryMenu) 36 else 9
            else -> 9
        }
        return (0 until slots).any { player.inventory.getItem(it).item == Items.OBSIDIAN }
    }
}
