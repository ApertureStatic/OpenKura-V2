package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.manager.CombatManager
import dev.dyzjct.kura.manager.EntityManager
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.combat.LogTrap.getMineTarget
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator.calcDamage
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator.isResistant
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.checkBreakRange
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.isReplaceable
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.module.modules.player.PacketMine.cancelMainMine
import dev.dyzjct.kura.module.modules.player.PacketMine.hookPos
import dev.dyzjct.kura.module.modules.player.PacketMine.isInMineRange
import dev.dyzjct.kura.module.modules.player.PacketMine.mineDistanceSq
import dev.dyzjct.kura.util.combat.CalcContext
import dev.dyzjct.kura.util.combat.CrystalUtils
import dev.dyzjct.kura.util.math.distanceSqTo
import dev.dyzjct.kura.util.math.sq
import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.world.BlockUtil.canBreak
import dev.dyzjct.kura.util.world.BlockUtil.canSee
import dev.dyzjct.kura.util.world.FastRayTraceAction
import dev.dyzjct.kura.util.world.getVisibleSides
import dev.dyzjct.kura.util.world.isOf
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Items
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.FireBlock
import net.minecraft.world.level.block.WebBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

object HoleMiner : Module(
    name = "HoleMiner",
    description = "auto mine target feet.",
    category = Category.COMBAT
) {
    private var targetRange by dsetting("TargetRange", 8.0, 1.0, 12.0, 0.1)
    private var mineRange by dsetting("MineRange", 5.5, 1.0, 8.0, 0.05)
    private var raytrace by bsetting("RayTrace", false)
    private var wallRange by dsetting("WallRange", 5.5, 1.0, 8.0, 0.05).isFalse { raytrace }
    private var crystalPlaceRange by dsetting("CrystalPlaceRange", 5.5, 1.0, 8.0)
    private var crystalAttackRange by dsetting("CrystalBreakRange", 5.5, 1.0, 8.0)
    private var minDamage by fsetting("MinDamage", 6.0f, 0.0f, 36.0f)
    private var maxSelfDamage by fsetting("MaxSelfDamage", 10.0f, 0.0f, 36.0f)
    private var antiSuicide by bsetting("AntiSuicide", true)
    internal var antiReplace by bsetting("AntiReplace", true)
    private var ground by bsetting("OnlyGround", true)
    private var instant by bsetting("Instant", false)
    private var delay by isetting("Delay", 50, 0, 300)

    private const val DAMAGE_EPS = 0.35f
    private const val MEANINGFUL_GAIN = 0.75f
    private const val PAIR_EXTRA_GAIN = 1.0f
    private const val MAX_PC_SIMS_SINGLE = 24
    private const val MAX_PC_SIMS_PAIR = 16

    private var timer = TimerUtils()
    private val ownedMinePositions = LinkedHashSet<BlockPos>()
    private val trackedMinePositions = LinkedHashSet<BlockPos>()
    private val recentlyMined = HashMap<BlockPos, Long>()
    private var plannedTarget: Player? = null
    private var plannedPositions: Set<BlockPos> = emptySet()
    private var plannedAtMs = 0L

    // Deterministic second-slot handoff when DoubleBreak hooks a 2-block plan across 2 ticks
    private var pendingPairTarget: Player? = null
    private var pendingPairFirst: BlockPos? = null
    private var pendingPairSecond: BlockPos? = null
    private var pendingPairAtMs = 0L

    internal val minDamageThreshold: Float get() = minDamage

    override fun onEnable() = clearMineState()

    override fun onDisable() = clearMineState()

    private fun clearMineState() {
        ownedMinePositions.clear()
        trackedMinePositions.clear()
        recentlyMined.clear()
        plannedTarget = null
        plannedPositions = emptySet()
        plannedAtMs = 0L
        clearPendingPair()
    }

    private fun clearPendingPair() {
        pendingPairTarget = null
        pendingPairFirst = null
        pendingPairSecond = null
        pendingPairAtMs = 0L
    }

    internal fun SafeClientEvent.activeMiningPositions(): List<BlockPos> {
        if (!isEnabled || !PacketMine.isEnabled) return emptyList()
        val main = activePos(PacketMine.blockData)
        val double = if (PacketMine.doubleBreak) activePos(PacketMine.doubleData) else null
        return if (main != null && double != null && main == double) {
            listOf(main)
        } else {
            listOfNotNull(main, double)
        }
    }

    internal fun SafeClientEvent.mineTargetFor(enemy: Player): Set<BlockPos> {
        val result = LinkedHashSet<BlockPos>()
        if (isEnabled && PacketMine.isEnabled) {
            PacketMine.blockData?.blockPos?.takeIf {
                it.distSqr(enemy.blockPosition()) <= 16.0
            }?.let { result.add(it.immutable()) }
            if (PacketMine.doubleBreak) {
                PacketMine.doubleData?.blockPos?.takeIf {
                    it.distSqr(enemy.blockPosition()) <= 16.0
                }?.let { result.add(it.immutable()) }
            }
        }
        val now = System.currentTimeMillis()
        if (isEnabled && plannedTarget === enemy && now - plannedAtMs <= 600L) {
            for (pos in plannedPositions) {
                if (pos.distSqr(enemy.blockPosition()) <= 16.0) {
                    result.add(pos)
                }
            }
        }
        return result
    }

    internal fun SafeClientEvent.reservedMinePositions(enemy: Player, protectMs: Long): Set<BlockPos> {
        val result = LinkedHashSet<BlockPos>()
        result.addAll(mineTargetFor(enemy))
        if (protectMs > 0L && recentlyMined.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val iter = recentlyMined.entries.iterator()
            while (iter.hasNext()) {
                val (pos, brokenAt) = iter.next()
                if (now - brokenAt > 5000L) {
                    iter.remove()
                    continue
                }
                if (now - brokenAt <= protectMs
                    && world.getBlockState(pos).canBeReplaced()
                    && pos.distSqr(enemy.blockPosition()) <= 16.0
                ) {
                    result.add(pos)
                }
            }
        }
        return result
    }

    internal fun SafeClientEvent.blocksMiningPos(crystalBase: BlockPos): Boolean {
        if (!antiReplace) return false
        val crystalBox = CrystalUtils.getCrystalBB(crystalBase)
        return activeMiningPositions().any { crystalBox.intersects(AABB(it)) }
    }

    private fun recordBrokenIfTracked(pos: BlockPos, newState: BlockState) {
        if (!newState.canBeReplaced()) return
        val isOwned = pos in ownedMinePositions
            || pos in trackedMinePositions
            || pos in plannedPositions
            || (PacketMine.isEnabled && (PacketMine.blockData?.blockPos == pos
                || (PacketMine.doubleBreak && PacketMine.doubleData?.blockPos == pos)))
        if (isOwned) {
            val imm = pos.immutable()
            recentlyMined[imm] = System.currentTimeMillis()
            ownedMinePositions.remove(imm)
            trackedMinePositions.remove(imm)
        }
    }

    private fun SafeClientEvent.updateMineHistory() {
        val now = System.currentTimeMillis()
        recentlyMined.entries.removeIf { now - it.value > 5000L }
        if (now - plannedAtMs > 600L) {
            plannedTarget = null
            plannedPositions = emptySet()
        }
        if (now - pendingPairAtMs > 800L) {
            clearPendingPair()
        }
        val active = activeMiningPositions()
        for (pos in active) {
            trackedMinePositions.add(pos.immutable())
        }
        val ownedIter = ownedMinePositions.iterator()
        while (ownedIter.hasNext()) {
            val pos = ownedIter.next()
            if (world.getBlockState(pos).canBeReplaced() || (pos !in active && !isInHoleMineRange(pos, extra = 4.0))) {
                ownedIter.remove()
            }
        }
        val iter = trackedMinePositions.iterator()
        while (iter.hasNext()) {
            val pos = iter.next()
            if (world.getBlockState(pos).canBeReplaced()) {
                recentlyMined[pos] = now
                iter.remove()
            } else if (pos !in active && pos.distSqr(player.blockPosition()) > 100.0) {
                iter.remove()
            }
        }
    }

    init {
        listener<ConnectionEvent.Disconnect> { clearMineState() }
        listener<WorldEvent.Unload> { clearMineState() }
        safeEventListener<WorldEvent.ServerBlockUpdate> { event ->
            recordBrokenIfTracked(event.pos, event.newState)
        }
        safeEventListener<WorldEvent.ClientBlockUpdate> { event ->
            recordBrokenIfTracked(event.pos, event.newState)
        }
        onMotion {
            updateMineHistory()
            if (getMineTarget() != null) return@onMotion
            val targets = findTargets()
            cancelStaleOwnedMine(targets)
            if (targets.isEmpty()) return@onMotion
            for (enemy in targets) {
                if (doHoleMineForEnemy(enemy, enemy.blockPosition())) return@onMotion
            }
            stopOwnedMineIfSufficient()
        }
    }

    private fun SafeClientEvent.findTargets(): List<Player> {
        val maxRangeSq = targetRange * targetRange
        return world.players().asSequence()
            .filter {
                it !== player
                    && it.level() === world
                    && it.isAlive
                    && !it.isRemoved
                    && !it.isSpectator
                    && !FriendManager.isTeammate(it)
                    && player.distanceToSqr(it) <= maxRangeSq
            }
            .sortedBy { player.distanceToSqr(it) }
            .toList()
    }

    internal fun SafeClientEvent.doHoleMine(target: Player) {
        if (!doHoleMineForEnemy(target, target.blockPosition())) {
            stopOwnedMineIfSufficient()
        }
    }

    internal fun SafeClientEvent.doHoleMine(targetPos: BlockPos, target: Player? = null) {
        if (!PacketMine.isEnabled) return
        if (ground && !player.onGround) return
        if (CombatSystem.eating && player.isUsingItem) return
        if (PacketMine.onDoubleBreak) return

        cancelOutOfRangeOwnedMine()

        val enemy = target ?: world.players().firstOrNull {
            it !== player && it.level() === world && it.isAlive && !it.isRemoved && !it.isSpectator &&
                !FriendManager.isTeammate(it) && it.blockPosition() == targetPos
        }
        if (enemy != null) {
            if (!doHoleMineForEnemy(enemy, targetPos)) {
                stopOwnedMineIfSufficient()
            }
            return
        }

        // Offline / LogTrap fallback (no live Player entity)
        val mainPos = activePos(PacketMine.blockData)
        val doublePos = if (PacketMine.doubleBreak) activePos(PacketMine.doubleData) else null
        if (!canHookNext(mainPos, doublePos)) return
        if (!timer.passed(delay)) return
        val fallback = selectFallbackMinePos(targetPos, mainPos, doublePos) ?: return
        if (fallback == doublePos) return
        hookHoleMine(fallback)
    }

    /**
     * Returns true if this enemy still needs mining (either actively mining or just hooked),
     * or false if this enemy is already genuinely attackable and needs no mining.
     */
    private fun SafeClientEvent.doHoleMineForEnemy(enemy: Player, targetPos: BlockPos): Boolean {
        if (!PacketMine.isEnabled) return true
        if (ground && !player.onGround) return true
        if (CombatSystem.eating && player.isUsingItem) return true
        if (PacketMine.onDoubleBreak) return true

        cancelOutOfRangeOwnedMine()

        val clippedBlocks = collectClippedBlocks(enemy)
        val mineableClipped = clippedBlocks.filter { it.mineable }
        val mineableClippedSet = mineableClipped.mapTo(HashSet(mineableClipped.size)) { it.pos }
        val hasFeetClipped = mineableClipped.any { it.isFeet }
        val hasAnyClipped = mineableClipped.isNotEmpty()
        val targetWebbed = isTargetWebbed(enemy)

        val currentlyAttackable = canCurrentlyAttack(enemy, clippedBlocks)
        if (!hasFeetClipped && currentlyAttackable) {
            // Target is genuinely attackable right now and not feet-clipped.
            // Only keep mining an upper/head clipped block if removing it meaningfully boosts damage.
            if (!hasAnyClipped) return false
            val quickCtx = buildAttackContext(enemy, clippedBlocks, targetWebbed)
            val bestHeadGain = mineableClipped.maxOfOrNull { c ->
                evaluateRemoval(quickCtx, setOf(c.pos), allowPcSim = true, usePairPcBudget = false).bestDamage
            } ?: 0.0f
            if (bestHeadGain <= quickCtx.baselineScore.bestDamage + MEANINGFUL_GAIN) {
                return false
            }
        }

        var mainPos = activePos(PacketMine.blockData)
        val doublePos = if (PacketMine.doubleBreak) activePos(PacketMine.doubleData) else null

        // Fast handoff: if Tick 1 hooked the first block of a planned DoubleBreak pair, immediately hook the second.
        if (PacketMine.doubleBreak && mainPos != null && doublePos == mainPos) {
            val second = pendingPairSecond
            if (pendingPairTarget === enemy
                && pendingPairFirst == mainPos
                && second != null
                && second != mainPos
                && System.currentTimeMillis() - pendingPairAtMs <= 800L
                && isValidMineBlock(
                    second,
                    allowNonResistant = true,
                    isClipped = second in mineableClippedSet
                )
            ) {
                if (!timer.passed(delay)) return true
                clearPendingPair()
                plannedTarget = enemy
                plannedPositions = setOf(mainPos, second)
                plannedAtMs = System.currentTimeMillis()
                hookHoleMine(second)
                return true
            }
        }

        // Preempt an owned non-clipped mine immediately when:
        // 1. Target has a mineable clipped/burrow block not currently being mined, OR
        // 2. Target moved/got webbed and our owned non-clipped mine is no longer near/useful for this target.
        val pendingClipped = mineableClipped.filter { it.pos != mainPos && it.pos != doublePos }
        val canPreemptForClip = pendingClipped.isNotEmpty()
            && mainPos != null
            && mainPos in ownedMinePositions
            && mainPos !in mineableClippedSet
            && (doublePos == null || doublePos !in mineableClippedSet)

        var preemptUselessOwned = false
        if (!canPreemptForClip && !canHookNext(mainPos, doublePos)
            && mainPos != null && mainPos in ownedMinePositions && mainPos !in mineableClippedSet
            && timer.passed(delay)
        ) {
            val checkCtx = buildAttackContext(enemy, clippedBlocks, targetWebbed)
            val currentMainScore = evaluateRemoval(
                checkCtx,
                setOfNotNull(mainPos, doublePos),
                allowPcSim = true,
                usePairPcBudget = false
            )
            val mainIsDirectNeighbor = isDirectTargetBlock(mainPos, enemy)
            val mainHelps = currentMainScore.unlocksAttack
                || currentMainScore.bestDamage > checkCtx.baselineScore.bestDamage + 0.1f
                || mainIsDirectNeighbor
            if (!mainHelps) {
                cancelMainMine(mainPos)
                ownedMinePositions.remove(mainPos)
                if (pendingPairFirst == mainPos) clearPendingPair()
                mainPos = activePos(PacketMine.blockData)
                preemptUselessOwned = true
            }
        }

        if (!canHookNext(mainPos, doublePos) && !canPreemptForClip && !preemptUselessOwned) return true
        if (!timer.passed(delay)) return true

        val plan = selectBestMinePlan(
            enemy = enemy,
            targetPos = targetPos,
            clippedBlocks = clippedBlocks,
            mineableClipped = mineableClipped,
            targetWebbed = targetWebbed,
            mainPos = if (canPreemptForClip) null else mainPos,
            doublePos = doublePos,
            preemptExclude = if (canPreemptForClip) mainPos else null,
            requireClipped = canPreemptForClip
        ) ?: return mainPos != null && mainPos.distSqr(enemy.blockPosition()) <= 25.0

        if (plan.hookNow == doublePos) return true
        if (plan.hookNext != null) {
            pendingPairTarget = enemy
            pendingPairFirst = plan.hookNow
            pendingPairSecond = plan.hookNext
            pendingPairAtMs = System.currentTimeMillis()
        } else {
            clearPendingPair()
        }
        plannedTarget = enemy
        plannedPositions = plan.plannedSet
        plannedAtMs = System.currentTimeMillis()
        hookHoleMine(plan.hookNow)
        return true
    }

    private fun SafeClientEvent.isTargetWebbed(enemy: Player): Boolean {
        val box = enemy.boundingBox.deflate(1.0e-4)
        val minX = floor(box.minX).toInt()
        val maxX = floor(box.maxX).toInt()
        val minY = floor(box.minY).toInt()
        val maxY = floor(box.maxY).toInt()
        val minZ = floor(box.minZ).toInt()
        val maxZ = floor(box.maxZ).toInt()
        for (x in minX..maxX) {
            for (y in minY..maxY) {
                for (z in minZ..maxZ) {
                    if (world.getBlockState(BlockPos(x, y, z)).block is WebBlock) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun isDirectTargetBlock(pos: BlockPos, enemy: Player): Boolean {
        val box = enemy.boundingBox.deflate(1.0e-4)
        val minX = floor(box.minX).toInt()
        val maxX = floor(box.maxX).toInt()
        val minY = floor(box.minY).toInt()
        val maxY = floor(box.maxY).toInt()
        val minZ = floor(box.minZ).toInt()
        val maxZ = floor(box.maxZ).toInt()
        if (pos.y !in minY..(maxY + 1)) return false
        val dx = when {
            pos.x < minX -> minX - pos.x
            pos.x > maxX -> pos.x - maxX
            else -> 0
        }
        val dz = when {
            pos.z < minZ -> minZ - pos.z
            pos.z > maxZ -> pos.z - maxZ
            else -> 0
        }
        return dx + dz <= 1
    }

    private fun SafeClientEvent.cancelStaleOwnedMine(targets: List<Player>) {
        if (!PacketMine.isEnabled) return
        val activeMain = activePos(PacketMine.blockData) ?: return
        if (activeMain !in ownedMinePositions) return
        val outOfRange = !isInHoleMineRange(activeMain)
        val irrelevantToTargets = targets.none { activeMain.distSqr(it.blockPosition()) <= 16.0 }
        if (outOfRange || irrelevantToTargets) {
            cancelMainMine(activeMain)
            ownedMinePositions.remove(activeMain)
            if (pendingPairFirst == activeMain) clearPendingPair()
        }
    }

    private fun SafeClientEvent.cancelOutOfRangeOwnedMine() {
        activePos(PacketMine.blockData)?.let { activeMain ->
            if (activeMain in ownedMinePositions && !isInHoleMineRange(activeMain)) {
                cancelMainMine(activeMain)
                ownedMinePositions.remove(activeMain)
                if (pendingPairFirst == activeMain) clearPendingPair()
            }
        }
    }

    private fun SafeClientEvent.hookHoleMine(candidate: BlockPos) {
        if (PacketMine.blockData?.blockPos == candidate) return
        val imm = candidate.immutable()
        hookPos(candidate)
        if (PacketMine.blockData?.blockPos == candidate) {
            ownedMinePositions.add(imm)
            trackedMinePositions.add(imm)
            timer.reset()
        }
    }

    private fun SafeClientEvent.stopOwnedMineIfSufficient() {
        plannedTarget = null
        plannedPositions = emptySet()
        clearPendingPair()
        if (!PacketMine.isEnabled) return
        val main = PacketMine.blockData?.blockPos ?: return
        if (main in ownedMinePositions) {
            cancelMainMine(main)
            ownedMinePositions.remove(main)
        }
    }

    private fun SafeClientEvent.hasCrystalItem(): Boolean {
        if (player.offhandItem.isOf(Items.END_CRYSTAL)) return true
        val limit = if (CombatSystem.inventorySwitch) player.inventory.nonEquipmentItems.size else 9
        for (i in 0 until minOf(limit, player.inventory.nonEquipmentItems.size)) {
            if (player.inventory.nonEquipmentItems[i].isOf(Items.END_CRYSTAL)) return true
        }
        return false
    }

    private fun SafeClientEvent.canCurrentlyAttack(
        target: Player,
        clippedBlocks: List<ClippedBlock>
    ): Boolean {
        val lethalThreshold = target.health + target.absorptionAmount
        val required = minOf(minDamage, lethalThreshold)

        // Trust the actual live output of AutoCrystal / PistonCrystal!
        // Never use a loose direct-crystal guess to override AutoCrystal when AutoCrystal.placeInfo == null,
        // because AutoCrystal enforces placeBalance/placeMaxSelf/noSuicide/predict/webSync that would otherwise deadlock HoleMiner.
        // Standalone direct-crystal evaluation (no external crystal aura module to consult).
        if (hasCrystalItem()) {
            val nonResistantOverlay = buildNonResistantOverlay(clippedBlocks)
            if (currentDirectCrystalDamage(target, nonResistantOverlay) >= required) return true
        }
        return false
    }

    private fun SafeClientEvent.currentDirectCrystalDamage(
        enemy: Player,
        rayOverlay: Map<BlockPos, BlockState>
    ): Float {
        val points = collectRawCrystalPoints(enemy)
        if (points.isEmpty()) return 0.0f
        val occupants = collectCrystalOccupants()
        val selfContext = CombatManager.contextSelf ?: CalcContext(this, player, player.position())
        val mutablePos = BlockPos.MutableBlockPos()
        val required = minOf(minDamage, enemy.health + enemy.absorptionAmount)
        var best = 0.0f
        for (point in points) {
            if (!point.existing && !canPlaceCrystalSimulated(point.base, emptyMap(), occupants, false)) continue
            val selfDamage = calcSelfDamageSimulated(selfContext, point.crystalPos, rayOverlay, mutablePos)
            if (!isSelfSafe(selfDamage)) continue
            val dmg = calcDamage(
                enemy,
                enemy.position(),
                enemy.boundingBox,
                point.crystalPos.x,
                point.crystalPos.y,
                point.crystalPos.z,
                mutablePos,
                true,
                rayOverlay
            )
            if (dmg > best) best = dmg
            if (best >= required) return best
        }
        return best
    }

    private fun SafeClientEvent.selectBestMinePlan(
        enemy: Player,
        targetPos: BlockPos,
        clippedBlocks: List<ClippedBlock>,
        mineableClipped: List<ClippedBlock>,
        targetWebbed: Boolean,
        mainPos: BlockPos?,
        doublePos: BlockPos?,
        preemptExclude: BlockPos? = null,
        requireClipped: Boolean = false
    ): MinePlan? {
        val alreadyRemoved = listOfNotNull(mainPos, doublePos).toSet()
        val ctx = buildAttackContext(enemy, clippedBlocks, targetWebbed)
        val candidates = collectMineCandidates(enemy, targetPos, mineableClipped, doublePos, ctx)
            .filter { it != mainPos && it != doublePos && it != preemptExclude }
            .let { list -> if (requireClipped && alreadyRemoved.isNotEmpty()) list.filter { it in ctx.clippedMap } else list }
            .sortedWith(
                compareBy<BlockPos> { candidatePriority(it, targetPos, enemy, ctx.clippedMap) }
                    .thenByDescending { isResistant(world.getBlockState(it)) || CrystalUtils.isResistant(world.getBlockState(it)) }
                    .thenBy { mineDistanceSq(it) }
            )
        if (candidates.isEmpty()) return null

        val doubleBreakEnabled = PacketMine.isEnabled && PacketMine.doubleBreak

        // Case 1: One slot is already hooked (mainPos == doublePos with DoubleBreak, or preempting main while doubleData is active).
        if (alreadyRemoved.isNotEmpty()) {
            val currentScore = evaluateRemoval(ctx, alreadyRemoved, allowPcSim = true, usePairPcBudget = false)
            val mainIsClipped = mainPos != null && mainPos in ctx.clippedMap
            val hasOtherClipped = mineableClipped.any { it.pos !in alreadyRemoved }

            // If a clipped block in main blockData ALREADY unlocks AC/PC and no other clipped block exists,
            // keep it in blockData (1.0x speed, instant-remine safe) instead of demoting it into doubleData.
            if (mainIsClipped && currentScore.unlocksAttack && !hasOtherClipped) {
                return null
            }

            var bestSecond: BlockPos? = null
            var bestScore: EvalScore? = null
            var bestPriority = Int.MAX_VALUE
            var bestDistSq = Double.MAX_VALUE

            for (pos in candidates) {
                val combined = alreadyRemoved + pos
                val score = evaluateRemoval(ctx, combined, allowPcSim = true, usePairPcBudget = true)
                if (!requireClipped && !meaningfullyImproves(score, currentScore, minGain = MEANINGFUL_GAIN)) continue

                val priority = candidatePriority(pos, targetPos, enemy, ctx.clippedMap)
                val distSq = mineDistanceSq(pos)
                if (bestScore == null || isBetterEval(
                        score, score, priority, distSq,
                        bestScore, bestScore, bestPriority, bestDistSq,
                        ctx
                    )
                ) {
                    bestSecond = pos
                    bestScore = score
                    bestPriority = priority
                    bestDistSq = distSq
                }
            }
            return bestSecond?.let {
                MinePlan(hookNow = it, hookNext = null, plannedSet = alreadyRemoved + it)
            }
        }

        // Case 2: Both slots free (or DoubleBreak disabled). Evaluate all single-block candidates first.
        val singleScores = HashMap<BlockPos, EvalScore>(candidates.size)
        var bestSinglePos: BlockPos? = null
        var bestSingleScore: EvalScore? = null
        var bestSinglePriority = Int.MAX_VALUE
        var bestSingleDistSq = Double.MAX_VALUE

        for (pos in candidates) {
            val score = evaluateRemoval(ctx, setOf(pos), allowPcSim = true, usePairPcBudget = false)
            singleScores[pos] = score
            val priority = candidatePriority(pos, targetPos, enemy, ctx.clippedMap)
            val distSq = mineDistanceSq(pos)
            if (bestSingleScore == null || isBetterEval(
                    score, score, priority, distSq,
                    bestSingleScore, bestSingleScore, bestSinglePriority, bestSingleDistSq,
                    ctx
                )
            ) {
                bestSinglePos = pos
                bestSingleScore = score
                bestSinglePriority = priority
                bestSingleDistSq = distSq
            }
        }

        // Evaluate focused 2-block combinations:
        // - When DoubleBreak is enabled: mine both simultaneously in optimal order (secondary in doubleData, primary in blockData).
        // - When DoubleBreak is disabled & no single block unlocks an attack: 2-step lookahead picks the best 1st block!
        val shouldEvalPairs = candidates.size >= 2 && (
            doubleBreakEnabled
                || bestSingleScore == null
                || !bestSingleScore.unlocksAttack
        )

        var bestPairHookFirst: BlockPos? = null
        var bestPairHookSecond: BlockPos? = null
        var bestPairScore: EvalScore? = null
        var bestPairPrimaryScore: EvalScore? = null
        var bestPairPriority = Int.MAX_VALUE
        var bestPairDistSq = Double.MAX_VALUE

        if (shouldEvalPairs) {
            val pairCandidates = buildPairCandidates(
                candidates = candidates,
                mineableClipped = mineableClipped,
                singleScores = singleScores,
                targetPos = targetPos,
                enemy = enemy,
                ctx = ctx
            )
            for ((a, b) in pairCandidates) {
                val aScore = singleScores[a] ?: EvalScore.EMPTY
                val bScore = singleScores[b] ?: EvalScore.EMPTY
                val pairScore = evaluateRemoval(ctx, setOf(a, b), allowPcSim = true, usePairPcBudget = true)

                // Both blocks in the pair must genuinely contribute to the outcome.
                val aContributes = meaningfullyImproves(pairScore, bScore, minGain = MEANINGFUL_GAIN)
                val bContributes = meaningfullyImproves(pairScore, aScore, minGain = MEANINGFUL_GAIN)
                if (!aContributes || !bContributes) continue

                val aPriority = candidatePriority(a, targetPos, enemy, ctx.clippedMap)
                val bPriority = candidatePriority(b, targetPos, enemy, ctx.clippedMap)
                val aDist = mineDistanceSq(a)
                val bDist = mineDistanceSq(b)

                // Decide which block is PRIMARY (breaks FIRST in blockData) and which is SECONDARY (doubleData).
                val aIsPrimary = isBetterPrimaryInPair(
                    a, aScore, aPriority, aDist,
                    b, bScore, bPriority, bDist,
                    ctx
                )
                val primary = if (aIsPrimary) a else b
                val secondary = if (aIsPrimary) b else a
                val primaryScore = if (aIsPrimary) aScore else bScore
                val pairPriority = minOf(aPriority, bPriority)
                val pairDist = minOf(aDist, bDist)

                if (bestPairScore == null || isBetterEval(
                        pairScore, primaryScore, pairPriority, pairDist,
                        bestPairScore, bestPairPrimaryScore ?: EvalScore.EMPTY, bestPairPriority, bestPairDistSq,
                        ctx
                    )
                ) {
                    bestPairScore = pairScore
                    bestPairPrimaryScore = primaryScore
                    bestPairPriority = pairPriority
                    bestPairDistSq = pairDist
                    bestPairHookFirst = secondary // goes into doubleData (breaks 2nd)
                    bestPairHookSecond = primary  // goes into blockData (breaks 1st)
                }
            }
        }

        // Choose between bestPair and bestSingle.
        val baseline = ctx.baselineScore
        if (bestPairScore != null && bestPairHookFirst != null && bestPairHookSecond != null
            && (!requireClipped || bestPairScore.clippedCount > 0)
        ) {
            if (doubleBreakEnabled) {
                val singleRef = bestSingleScore ?: EvalScore.EMPTY
                val pairBeatsSingle = meaningfullyImproves(bestPairScore, singleRef, minGain = PAIR_EXTRA_GAIN)
                    && (bestPairScore.clippedCount > 0 || bestPairScore.unlocksAttack || bestPairScore.bestDamage > baseline.bestDamage + 0.1f)
                if (pairBeatsSingle) {
                    return MinePlan(
                        hookNow = bestPairHookFirst,
                        hookNext = bestPairHookSecond,
                        plannedSet = setOf(bestPairHookFirst, bestPairHookSecond)
                    )
                }
            } else {
                // Single-break 2-step lookahead: if no single block unlocks an attack, start with the primary block of the winning 2-block combo!
                val singleUnlocks = bestSingleScore?.unlocksAttack == true
                val singleDmg = bestSingleScore?.bestDamage ?: 0.0f
                val lookaheadWins = !singleUnlocks && (
                    bestPairScore.unlocksAttack
                        || bestPairScore.bestDamage > singleDmg + PAIR_EXTRA_GAIN
                        || (bestPairScore.feetClippedCount > (bestSingleScore?.feetClippedCount ?: 0))
                )
                if (lookaheadWins) {
                    return MinePlan(
                        hookNow = bestPairHookSecond,
                        hookNext = null,
                        plannedSet = setOf(bestPairHookSecond, bestPairHookFirst)
                    )
                }
            }
        }

        val chosen = bestSinglePos ?: return null
        val chosenScore = bestSingleScore ?: EvalScore.EMPTY

        // Always allow mining any block the target is clipped into.
        if (chosenScore.clippedCount > 0) {
            return MinePlan(hookNow = chosen, hookNext = null, plannedSet = setOf(chosen))
        }
        if (requireClipped) return null

        // If the chosen block unlocks an attack or improves damage over baseline, mine it immediately!
        if (chosenScore.unlocksAttack || chosenScore.bestDamage > baseline.bestDamage + 0.05f) {
            return MinePlan(hookNow = chosen, hookNext = null, plannedSet = setOf(chosen))
        }

        // Fallback peeling when target is NOT attackable yet (e.g., multi-layer box, bedrock feet + trapped head,
        // or webbed target enclosed by blocks): peel the highest-priority enclosing block rather than sitting idle!
        val fallback = selectFallbackPeelCandidate(candidates, targetPos, enemy, ctx) ?: return null
        return MinePlan(hookNow = fallback, hookNext = null, plannedSet = setOf(fallback))
    }

    private fun SafeClientEvent.selectFallbackPeelCandidate(
        candidates: List<BlockPos>,
        targetPos: BlockPos,
        enemy: Player,
        ctx: AttackContext
    ): BlockPos? {
        // 1. Direct feet surround (breaks open standard 1x1 / multi-layer holes)
        candidates.filter { candidatePriority(it, targetPos, enemy, ctx.clippedMap) <= 1 }
            .minByOrNull { mineDistanceSq(it) }
            ?.let { return it }

        // 2. When feet are bedrock/open but target still isn't attackable (e.g., webbed or trapped at head level),
        //    peel upper surround / head blockers (opens PistonCrystal & faceplace) or outer city blocks!
        val maxFallbackPriority = if (ctx.targetWebbed || ctx.evalPc) 5 else 4
        candidates.filter {
            val p = candidatePriority(it, targetPos, enemy, ctx.clippedMap)
            p <= maxFallbackPriority
        }.minWithOrNull(
            compareBy<BlockPos> { candidatePriority(it, targetPos, enemy, ctx.clippedMap) }
                .thenBy { mineDistanceSq(it) }
        )?.let { return it }

        // 3. When target is webbed and still completely unattackable, peel even AutoTrap-penalized upper blocks if needed
        if (ctx.targetWebbed) {
            return candidates.minWithOrNull(
                compareBy<BlockPos> { it.distSqr(targetPos) }
                    .thenBy { mineDistanceSq(it) }
            )
        }
        return null
    }

    private fun SafeClientEvent.buildPairCandidates(
        candidates: List<BlockPos>,
        mineableClipped: List<ClippedBlock>,
        singleScores: Map<BlockPos, EvalScore>,
        targetPos: BlockPos,
        enemy: Player,
        ctx: AttackContext
    ): LinkedHashSet<Pair<BlockPos, BlockPos>> {
        val candidateSet = candidates.toHashSet()
        val pairs = LinkedHashSet<Pair<BlockPos, BlockPos>>(32)

        fun addPair(a: BlockPos, b: BlockPos) {
            if (a == b || a !in candidateSet || b !in candidateSet) return
            val ordered = if (a.asLong() < b.asLong()) a to b else b to a
            pairs.add(ordered)
        }

        // 1. All clipped-with-clipped pairs (multi-burrow / corner phase / feet+head clip)
        val clippedList = mineableClipped.map { it.pos }.filter { it in candidateSet }
        for (i in clippedList.indices) {
            for (j in i + 1 until clippedList.size) {
                addPair(clippedList[i], clippedList[j])
            }
        }

        // 2. Top single-scoring pool (sorted by our exact evaluation)
        val topPool = candidates.sortedWith(
            compareByDescending<BlockPos> { singleScores[it]?.unlocksAttack == true }
                .thenByDescending { singleScores[it]?.feetClippedCount ?: 0 }
                .thenByDescending { singleScores[it]?.clippedCount ?: 0 }
                .thenByDescending { singleScores[it]?.bestDamage ?: 0.0f }
                .thenBy { candidatePriority(it, targetPos, enemy, ctx.clippedMap) }
                .thenBy { mineDistanceSq(it) }
        ).take(6)

        // 3. Clipped block + direct surround / upper surround / top pool (Burrow + Surround!)
        for (clip in clippedList.take(4)) {
            for (dir in Direction.Plane.HORIZONTAL) {
                val adj = clip.relative(dir)
                addPair(clip, adj)
                addPair(clip, adj.above())
                val sur = targetPos.relative(dir)
                addPair(clip, sur)
                if (ctx.evalPc) addPair(clip, sur.above())
            }
            for (top in topPool) {
                addPair(clip, top)
            }
        }

        // 4. Top pool cross-pairs
        for (i in topPool.indices) {
            for (j in i + 1 until topPool.size) {
                addPair(topPool[i], topPool[j])
            }
        }

        // 5. Geometric city & piston pairs (double surround, surround + head blocker, head corridor)
        for (dir in Direction.Plane.HORIZONTAL) {
            val inner = targetPos.relative(dir)
            val outer = inner.relative(dir)
            addPair(inner, outer)
            addPair(inner, inner.above())
            addPair(targetPos, inner)
            if (ctx.evalPc) {
                addPair(inner.above(), outer.above())
                addPair(targetPos.above(), inner.above())
            }
        }
        return pairs
    }

    private fun meaningfullyImproves(
        next: EvalScore,
        prev: EvalScore,
        minGain: Float
    ): Boolean {
        if (next.unlocksAttack && !prev.unlocksAttack) return true
        if (next.lethal && !prev.lethal) return true
        if (next.feetClippedCount > prev.feetClippedCount) return true
        if (next.clippedCount > prev.clippedCount && (next.unlocksAttack || next.bestDamage >= prev.bestDamage - 0.05f)) {
            return true
        }
        if (next.dualUnlock && !prev.dualUnlock && next.bestDamage >= prev.bestDamage - 0.05f) return true
        return next.bestDamage >= prev.bestDamage + minGain
    }

    private fun isBetterPrimaryInPair(
        a: BlockPos,
        aScore: EvalScore,
        aPriority: Int,
        aDist: Double,
        b: BlockPos,
        bScore: EvalScore,
        bPriority: Int,
        bDist: Double,
        ctx: AttackContext
    ): Boolean {
        val aClip = ctx.clippedMap[a]
        val bClip = ctx.clippedMap[b]
        val aFeetClip = aClip?.isFeet == true
        val bFeetClip = bClip?.isFeet == true
        if (aFeetClip != bFeetClip) return aFeetClip
        val aAnyClip = aClip != null
        val bAnyClip = bClip != null
        if (aAnyClip != bAnyClip) return aAnyClip
        return isBetterEval(aScore, aScore, aPriority, aDist, bScore, bScore, bPriority, bDist, ctx)
    }

    private fun isBetterEval(
        score: EvalScore,
        secondary: EvalScore,
        priority: Int,
        distSq: Double,
        bestScore: EvalScore,
        bestSecondary: EvalScore,
        bestPriority: Int,
        bestDistSq: Double,
        ctx: AttackContext
    ): Boolean {
        // 1. Core requirement: actually unlocking AutoCrystal or PistonCrystal attack comes first!
        if (score.unlocksAttack != bestScore.unlocksAttack) return score.unlocksAttack

        // 2. Among equal unlock states, prefer clearing blocks the target is clipped/burrowed into (feet first, then any clip).
        val aHasFeetClip = score.feetClippedCount > 0
        val bHasFeetClip = bestScore.feetClippedCount > 0
        if (aHasFeetClip != bHasFeetClip) return aHasFeetClip

        val aHasClip = score.clippedCount > 0
        val bHasClip = bestScore.clippedCount > 0
        if (aHasClip != bHasClip) return aHasClip

        // 3. Lethal attack priority
        if (score.lethal != bestScore.lethal) return score.lethal

        // 4. Higher real damage (with small epsilon so near-ties use strategic tie-breakers cleanly)
        val dmgDiff = score.bestDamage - bestScore.bestDamage
        if (abs(dmgDiff) > DAMAGE_EPS) return dmgDiff > 0.0f

        // 5. Dual unlock (both AutoCrystal AND PistonCrystal can hit)
        if (score.dualUnlock != bestScore.dualUnlock) return score.dualUnlock

        // 6. When damage is tied and AutoCrystal is enabled, prefer AutoCrystal (faster & no piston/redstone setup cost)
        if (ctx.acEnabled && score.acUnlock != bestScore.acUnlock) return score.acUnlock

        // 7. AntiReplace pre-place crystal spot
        if (score.antiReplace != bestScore.antiReplace) return score.antiReplace

        // 8. Prefer clearing more clipped blocks / larger hitbox overlap volume
        if (score.feetClippedCount != bestScore.feetClippedCount) return score.feetClippedCount > bestScore.feetClippedCount
        if (score.clippedCount != bestScore.clippedCount) return score.clippedCount > bestScore.clippedCount
        if (abs(score.clippedVolume - bestScore.clippedVolume) > 0.02) return score.clippedVolume > bestScore.clippedVolume

        // 9. Exact damage comparison within epsilon
        if (score.bestDamage != bestScore.bestDamage) return score.bestDamage > bestScore.bestDamage

        // 10. Secondary single-block strength (for DoubleBreak pairs)
        if (secondary.unlocksAttack != bestSecondary.unlocksAttack) return secondary.unlocksAttack
        if (abs(secondary.bestDamage - bestSecondary.bestDamage) > DAMAGE_EPS) {
            return secondary.bestDamage > bestSecondary.bestDamage
        }

        // 11. Prefer blast-resistant blocks over weak blocks when everything else is equal
        if (score.hasResistant != bestScore.hasResistant) return score.hasResistant

        // 12. Geometric priority (including AutoTrap containment tie-break) & mining distance
        if (priority != bestPriority) return priority < bestPriority
        return distSq < bestDistSq
    }

    private fun SafeClientEvent.selectFallbackMinePos(
        targetPos: BlockPos,
        mainPos: BlockPos?,
        doublePos: BlockPos?
    ): BlockPos? {
        for (offset in CityOffset.entries) {
            val pos = targetPos.offset(offset.offset)
            if (pos == mainPos || pos == doublePos) continue
            if (world.isEmptyBlock(pos)) {
                if (offset != CityOffset.CENTER && instant) break
                continue
            }
            if (!isValidMineBlock(pos, allowNonResistant = true, isClipped = offset == CityOffset.CENTER)) continue
            return pos
        }
        return null
    }

    private fun SafeClientEvent.collectMineCandidates(
        enemy: Player,
        targetPos: BlockPos,
        mineableClipped: List<ClippedBlock>,
        doublePos: BlockPos?,
        ctx: AttackContext
    ): List<BlockPos> {
        val result = LinkedHashSet<BlockPos>(32)

        // 1. Highest priority: ALL mineable blocks that target is clipped/burrowed into (feet + head/upper body)
        for (clip in mineableClipped) {
            if (clip.pos != doublePos) {
                result.add(clip.pos)
            }
        }

        // Check direct surrounds around targetPos for Instant mode guard
        var hasOpenDirectSurround = false
        for (offset in CityOffset.entries) {
            val pos = targetPos.offset(offset.offset)
            if (world.isEmptyBlock(pos)) {
                if (offset != CityOffset.CENTER) {
                    hasOpenDirectSurround = true
                }
                continue
            }
            if (pos == doublePos) continue
            val isCenter = offset == CityOffset.CENTER
            if (isValidMineBlock(pos, allowNonResistant = true, isClipped = isCenter)) {
                result.add(pos.immutable())
            }
        }
        if (instant && hasOpenDirectSurround && doublePos == null && activePos(PacketMine.blockData) == null) {
            return mineableClipped.map { it.pos }
        }

        // 2. Direct horizontal surround & head-level surround around EVERY cell of target's footprint
        val box = enemy.boundingBox.deflate(1.0e-4)
        val minX = floor(box.minX).toInt()
        val maxX = floor(box.maxX).toInt()
        val feetY = floor(box.minY).toInt()
        val maxY = floor(box.maxY).toInt()
        val minZ = floor(box.minZ).toInt()
        val maxZ = floor(box.maxZ).toInt()
        for (x in minX..maxX) {
            for (z in minZ..maxZ) {
                val feetCell = BlockPos(x, feetY, z)
                for (dir in Direction.Plane.HORIZONTAL) {
                    val adj = feetCell.relative(dir)
                    addIfMineable(adj, doublePos, result, allowNonResistant = true)
                    addIfMineable(adj.above(), doublePos, result, allowNonResistant = ctx.evalPc || ctx.targetWebbed)
                }
                for (y in (feetY + 1)..(maxY + 1)) {
                    addIfMineable(BlockPos(x, y, z), doublePos, result, allowNonResistant = ctx.evalPc || ctx.targetWebbed)
                }
            }
        }

        // 3. Outer city / double surround / diagonal feet / PistonCrystal outer head corridor
        for (dir in Direction.Plane.HORIZONTAL) {
            val surround = targetPos.relative(dir)
            val outer = surround.relative(dir)
            addIfMineable(surround.above(), doublePos, result, allowNonResistant = ctx.evalPc || ctx.targetWebbed)
            addIfMineable(outer, doublePos, result, allowNonResistant = ctx.evalPc || ctx.targetWebbed)
            if (ctx.evalPc) {
                addIfMineable(outer.above(), doublePos, result, allowNonResistant = true)
            }
        }
        for (dx in intArrayOf(-1, 1)) {
            for (dz in intArrayOf(-1, 1)) {
                addIfMineable(targetPos.offset(dx, 0, dz), doublePos, result, allowNonResistant = ctx.evalPc || ctx.targetWebbed)
                if (ctx.evalPc) {
                    addIfMineable(targetPos.offset(dx, 1, dz), doublePos, result, allowNonResistant = true)
                }
            }
        }

        // 4. Blocks directly occupying crystal placement columns on nearby obsidian/bedrock bases
        //    (Always allow non-resistant here: even cobble/slab/piston on top of obsidian blocks AutoCrystal placement!)
        for (point in ctx.points) {
            if (point.existing) continue
            addIfMineable(point.base.above(), doublePos, result, allowNonResistant = true)
            if (CombatSystem.oldVersion) {
                addIfMineable(point.base.above(2), doublePos, result, allowNonResistant = true)
            }
        }

        return result.toList()
    }

    private fun SafeClientEvent.addIfMineable(
        pos: BlockPos,
        doublePos: BlockPos?,
        out: MutableSet<BlockPos>,
        allowNonResistant: Boolean = false
    ) {
        if (pos == doublePos || world.isEmptyBlock(pos)) return
        if (isValidMineBlock(pos, allowNonResistant = allowNonResistant, isClipped = false)) {
            out.add(pos.immutable())
        }
    }

    private fun SafeClientEvent.isInHoleMineRange(pos: BlockPos, extra: Double = 0.0): Boolean {
        val effectiveRange = minOf(mineRange, PacketMine.range)
        val effectiveWall = minOf(if (raytrace) effectiveRange else wallRange, PacketMine.wallRange)
        return isInMineRange(pos, extra = extra, maxRange = effectiveRange, wallLimit = effectiveWall)
    }

    /**
     * Collider-based multi-point visibility check so cobwebs (WebBlock), fire, grass, vines, etc.
     * NEVER falsely block HoleMiner when RayTrace is enabled!
     */
    private fun SafeClientEvent.canSeeForMining(pos: BlockPos): Boolean {
        val eyePos = player.eyePosition
        val visible = getVisibleSides(pos)
        if (visible.isEmpty()) return false
        val offsets = doubleArrayOf(0.0, -0.35, 0.35)
        for (side in visible) {
            val step = side.step
            val baseX = pos.x + 0.5 + step.x * 0.495
            val baseY = pos.y + 0.5 + step.y * 0.495
            val baseZ = pos.z + 0.5 + step.z * 0.495
            for (u in offsets) {
                for (v in offsets) {
                    if ((u == 0.0) != (v == 0.0)) continue
                    val testVec = when (side.axis) {
                        Direction.Axis.X -> Vec3(baseX, baseY + u, baseZ + v)
                        Direction.Axis.Y -> Vec3(baseX + u, baseY, baseZ + v)
                        Direction.Axis.Z -> Vec3(baseX + u, baseY + v, baseZ)
                    }
                    val result = world.clip(
                        ClipContext(
                            eyePos,
                            testVec,
                            ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE,
                            player
                        )
                    )
                    if (result.type == HitResult.Type.MISS
                        || (result.type == HitResult.Type.BLOCK && result.blockPos == pos)
                    ) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun SafeClientEvent.collectClippedBlocks(enemy: Player): List<ClippedBlock> {
        val box = enemy.boundingBox.deflate(1.0e-4)
        val minX = floor(box.minX).toInt()
        val maxX = floor(box.maxX).toInt()
        val minY = floor(box.minY).toInt()
        val maxY = floor(box.maxY).toInt()
        val minZ = floor(box.minZ).toInt()
        val maxZ = floor(box.maxZ).toInt()
        val lowerCutoffY = box.minY + minOf(0.9, (box.maxY - box.minY) * 0.55)
        val center = enemy.blockPosition()

        val result = ArrayList<ClippedBlock>(6)
        for (x in minX..maxX) {
            for (y in minY..maxY) {
                for (z in minZ..maxZ) {
                    val pos = BlockPos(x, y, z)
                    val state = world.getBlockState(pos)
                    if (state.isAir || state.canBeReplaced() || !state.fluidState.isEmpty
                        || state.block is WebBlock || state.block is FireBlock
                    ) continue
                    val shape = state.getCollisionShape(world, pos)
                    if (shape.isEmpty) continue

                    var volume = 0.0
                    var hitsLower = false
                    for (local in shape.toAabbs()) {
                        val aabb = local.move(pos)
                        val ox = min(box.maxX, aabb.maxX) - max(box.minX, aabb.minX)
                        val oy = min(box.maxY, aabb.maxY) - max(box.minY, aabb.minY)
                        val oz = min(box.maxZ, aabb.maxZ) - max(box.minZ, aabb.minZ)
                        if (ox > 0.0 && oy > 0.0 && oz > 0.0) {
                            volume += ox * oy * oz
                            if (max(box.minY, aabb.minY) < lowerCutoffY) {
                                hitsLower = true
                            }
                        }
                    }
                    if (volume <= 0.0) continue

                    val imm = pos.immutable()
                    val resistant = isResistant(state) || CrystalUtils.isResistant(state)
                    val mineable = isValidMineBlock(imm, allowNonResistant = true, isClipped = true)
                    result.add(
                        ClippedBlock(
                            pos = imm,
                            isFeet = hitsLower || y == minY,
                            overlapVolume = volume,
                            isCenter = imm == center,
                            resistant = resistant,
                            mineable = mineable
                        )
                    )
                }
            }
        }

        if (result.size > 1) {
            result.sortWith(
                compareByDescending<ClippedBlock> { it.isFeet }
                    .thenByDescending { it.overlapVolume }
                    .thenByDescending { it.isCenter }
                    .thenBy { mineDistanceSq(it.pos) }
            )
        }
        return result
    }

    private fun buildNonResistantOverlay(clippedBlocks: List<ClippedBlock>): Map<BlockPos, BlockState> {
        var map: HashMap<BlockPos, BlockState>? = null
        for (clip in clippedBlocks) {
            if (!clip.resistant) {
                if (map == null) map = HashMap(4)
                map[clip.pos] = Blocks.OBSIDIAN.defaultBlockState()
            }
        }
        return map ?: emptyMap()
    }

    private fun SafeClientEvent.isValidMineBlock(
        pos: BlockPos,
        allowNonResistant: Boolean = false,
        isClipped: Boolean = false
    ): Boolean {
        if (PacketMine.isCoolingDown(pos)) return false
        if (!isInHoleMineRange(pos)) return false
        if (CombatManager.protectsFromMining(pos)) return false
        if (!canBreak(pos, false)) return false
        val state = world.getBlockState(pos)
        // Never mine cobwebs holding target or fire
        if (state.block is WebBlock || state.block is FireBlock) return false
        if (!allowNonResistant && !isResistant(state) && !CrystalUtils.isResistant(state)) return false
        if (raytrace && !canSeeForMining(pos)) {
            // Even with RayTrace enabled, allow mining clipped/burrow blocks inside PacketMine's wallRange
            // (a burrowed target inside surround + head-cap is completely occluded from outside).
            val clipWallLimit = minOf(wallRange, PacketMine.wallRange)
            if (!isClipped || mineDistanceSq(pos) >= clipWallLimit * clipWallLimit) {
                return false
            }
        }
        return true
    }

    private fun candidatePriority(
        pos: BlockPos,
        targetPos: BlockPos,
        enemy: Player?,
        clippedMap: Map<BlockPos, ClippedBlock>
    ): Int {
        val clip = clippedMap[pos]
        if (clip != null) {
            return if (clip.isFeet) 0 else 2
        }
        val dx = pos.x - targetPos.x
        val dy = pos.y - targetPos.y
        val dz = pos.z - targetPos.z
        val manhattanXZ = abs(dx) + abs(dz)
        val base = when {
            dy == 0 && manhattanXZ == 0 -> 0 // Feet center
            dy == 0 && manhattanXZ == 1 -> 1 // Direct surround
            dy == 1 && manhattanXZ == 0 -> 2 // Head center
            dy == 0 && manhattanXZ == 2 -> 3 // Extended city / double surround / diagonal feet
            dy == 1 && manhattanXZ == 1 -> 4 // Upper surround (PistonCrystal / faceplace)
            dy == 1 && manhattanXZ == 2 -> 5 // Outer head corridor (PistonCrystal)
            else -> 6 + manhattanXZ + abs(dy)
        }
        val trapPenalty = if (enemy != null && AutoTrap.isEnabled && AutoTrap.isContainmentBlock(pos, enemy)) 10 else 0
        return base + trapPenalty
    }

    private fun SafeClientEvent.collectCrystalOccupants(): List<Entity> =
        world.entitiesForRendering().filter { it.isAlive && !it.isRemoved && !it.isSpectator && it !is EndCrystal }

    private fun SafeClientEvent.collectRawCrystalPoints(enemy: Player): List<RawCrystalPoint> {
        val result = ArrayList<RawCrystalPoint>(48)
        val effectivePlaceRange = crystalPlaceRange
        val effectiveAttackRange = crystalAttackRange
        val placeRangeSq = effectivePlaceRange.sq
        val wallRangeSq = CombatSystem.wallRange.sq
        val attackRange = effectiveAttackRange.toFloat()
        val oldVersion = CombatSystem.oldVersion
        val center = enemy.blockPosition()

        for (x in -3..3) {
            for (z in -3..3) {
                if (x * x + z * z > 10) continue
                for (y in -2..1) {
                    val base = center.offset(x, y, z)
                    if (!world.isInWorldBounds(base) || !world.worldBorder.isWithinBounds(base)) continue
                    val state = world.getBlockState(base)
                    if (state.block !== Blocks.OBSIDIAN && state.block !== Blocks.BEDROCK) continue
                    val crystalX = base.x + 0.5
                    val crystalY = base.y + 1.0
                    val crystalZ = base.z + 0.5
                    if (player.distanceSqTo(crystalX, crystalY, crystalZ) > placeRangeSq) continue
                    if (oldVersion
                        && player.distanceSqTo(base.toVec3dCenter()) > wallRangeSq
                        && !canSee(base.x.toDouble(), base.y.toDouble(), base.z.toDouble())
                    ) continue
                    if (!checkBreakRange(crystalX, crystalY, crystalZ, attackRange, oldVersion, CombatSystem.wallRange)) continue
                    result.add(RawCrystalPoint(base.immutable(), Vec3(crystalX, crystalY, crystalZ), false))
                }
            }
        }
        val existingSearchRadiusSq = (ceil(effectivePlaceRange) + 3.0).sq
        for (entity in EntityManager.entity) {
            if (entity is EndCrystal && entity.isAlive && !entity.isRemoved
                && entity.position().distanceToSqr(enemy.position()) <= existingSearchRadiusSq
                && checkBreakRange(entity, attackRange, oldVersion, CombatSystem.wallRange)
            ) {
                result.add(RawCrystalPoint(entity.blockPosition().below().immutable(), entity.position(), true))
            }
        }
        return result
    }

    private fun SafeClientEvent.buildAttackContext(
        enemy: Player,
        clippedBlocks: List<ClippedBlock>,
        targetWebbed: Boolean
    ): AttackContext {
        val enemyHp = enemy.health + enemy.absorptionAmount
        val requiredDamage = minOf(minDamage, enemyHp)
        // No external crystal aura module: HoleMiner always evaluates crystals with its own standalone rules.
        val acEnabled = false
        val pcEnabled = false
        val evalAc = true
        val evalPc = false
        val strictAcBox = false
        val acFilter: ((Float, Float, Boolean) -> Boolean)? = null

        val clippedMap = clippedBlocks.associateBy { it.pos }
        val nonResistantOverlay = buildNonResistantOverlay(clippedBlocks)
        val occupants = collectCrystalOccupants()
        val selfContext = CombatManager.contextSelf ?: CalcContext(this, player, player.position())
        val mutablePos = BlockPos.MutableBlockPos()
        val enemyBox = enemy.boundingBox
        val selfBox = selfContext.currentBox.minmax(selfContext.predictBox)

        val preparedPoints = if (evalAc) {
            val raw = collectRawCrystalPoints(enemy)
            ArrayList<PreparedCrystalPoint>(raw.size).apply {
                for (pt in raw) {
                    val baseCanPlace = pt.existing || canPlaceCrystalSimulated(pt.base, emptyMap(), occupants, strictAcBox)
                    val selfDmg = if (baseCanPlace) {
                        calcSelfDamageSimulated(selfContext, pt.crystalPos, nonResistantOverlay, mutablePos)
                    } else 0.0f
                    val selfSafe = baseCanPlace && isSelfSafe(selfDmg)
                    val baseDmg = if (selfSafe) {
                        calcDamage(
                            enemy,
                            enemy.position(),
                            enemyBox,
                            pt.crystalPos.x,
                            pt.crystalPos.y,
                            pt.crystalPos.z,
                            mutablePos,
                            true,
                            nonResistantOverlay
                        )
                    } else 0.0f
                    val acAccepted = selfSafe && (acFilter == null || acFilter(baseDmg, selfDmg, pt.existing))

                    val targetInf = buildRayInfluenceBox(enemyBox, pt.crystalPos, pt.base)
                    val selfInf = buildRayInfluenceBox(selfBox, pt.crystalPos, null)
                    add(
                        PreparedCrystalPoint(
                            base = pt.base,
                            crystalPos = pt.crystalPos,
                            existing = pt.existing,
                            aboveCurrentlyEmpty = world.isEmptyBlock(pt.base.above()),
                            crystalBB = CrystalUtils.getCrystalBB(pt.base),
                            baseValid = acAccepted,
                            baseSelfDamage = selfDmg,
                            baseDamage = if (acAccepted) baseDmg else 0.0f,
                            targetInfluenceBox = targetInf,
                            selfInfluenceBox = selfInf
                        )
                    )
                }
            }
        } else {
            emptyList()
        }

        val baselineAcDamage = preparedPoints.maxOfOrNull { if (it.baseValid) it.baseDamage else 0.0f } ?: 0.0f
        val baselinePcDamage = 0.0f
        val baselineAcUnlock = evalAc && baselineAcDamage >= requiredDamage
        val baselinePcUnlock = false
        val baselineLethal = evalAc && baselineAcDamage >= enemyHp

        val baselineScore = EvalScore(
            acDamage = baselineAcDamage,
            pcDamage = baselinePcDamage,
            acUnlock = baselineAcUnlock,
            pcUnlock = baselinePcUnlock,
            lethal = baselineLethal,
            clippedCount = 0,
            feetClippedCount = 0,
            clippedVolume = 0.0,
            antiReplace = false,
            hasResistant = false
        )

        return AttackContext(
            enemy = enemy,
            center = enemy.blockPosition(),
            enemyHp = enemyHp,
            requiredDamage = requiredDamage,
            targetWebbed = targetWebbed,
            acEnabled = acEnabled,
            evalAc = evalAc,
            evalPc = evalPc,
            acFilter = acFilter,
            clippedMap = clippedMap,
            nonResistantOverlay = nonResistantOverlay,
            occupants = occupants,
            strictAcBox = strictAcBox,
            selfContext = selfContext,
            mutablePos = mutablePos,
            points = preparedPoints,
            baselinePcDamage = baselinePcDamage,
            baselineScore = baselineScore,
            pcSingleBudget = MAX_PC_SIMS_SINGLE,
            pcPairBudget = MAX_PC_SIMS_PAIR
        )
    }

    private fun isPcUnlockValid(
        enemy: Player,
        pcDamage: Float,
        acDamage: Float,
        requiredDamage: Float,
        acEnabled: Boolean,
        evalPc: Boolean
    ): Boolean {
        if (!evalPc || pcDamage < requiredDamage) return false
        return true
    }

    private fun buildRayInfluenceBox(entityBox: AABB, crystalPos: Vec3, base: BlockPos?): AABB {
        var minX = min(entityBox.minX, crystalPos.x - 0.5)
        var minY = min(entityBox.minY, crystalPos.y)
        var minZ = min(entityBox.minZ, crystalPos.z - 0.5)
        var maxX = max(entityBox.maxX, crystalPos.x + 0.5)
        var maxY = max(entityBox.maxY, crystalPos.y + 1.0)
        var maxZ = max(entityBox.maxZ, crystalPos.z + 0.5)
        if (base != null) {
            minX = min(minX, base.x.toDouble())
            minY = min(minY, base.y + 1.0)
            minZ = min(minZ, base.z.toDouble())
            maxX = max(maxX, base.x + 1.0)
            maxY = max(maxY, base.y + if (CombatSystem.oldVersion) 3.0 else 2.0)
            maxZ = max(maxZ, base.z + 1.0)
        }
        return AABB(minX, minY, minZ, maxX, maxY, maxZ).inflate(0.05)
    }

    private fun SafeClientEvent.evaluateRemoval(
        ctx: AttackContext,
        removed: Set<BlockPos>,
        allowPcSim: Boolean,
        usePairPcBudget: Boolean
    ): EvalScore {
        val airStates = if (removed.isEmpty()) emptyMap() else removed.associateWith { Blocks.AIR.defaultBlockState() }
        val rayStates = when {
            ctx.nonResistantOverlay.isEmpty() -> airStates
            airStates.isEmpty() -> ctx.nonResistantOverlay
            else -> HashMap<BlockPos, BlockState>(ctx.nonResistantOverlay.size + airStates.size).apply {
                putAll(ctx.nonResistantOverlay)
                putAll(airStates)
            }
        }

        var acDamage = 0.0f
        var bestAntiReplace = false

        if (ctx.evalAc) {
            for (point in ctx.points) {
                if (!point.existing && point.base in removed) continue

                var touchesTarget = false
                var touchesSelf = false
                for (pos in removed) {
                    if (!touchesTarget && (pos == point.base.above()
                            || (CombatSystem.oldVersion && pos == point.base.above(2))
                            || intersectsBlock(point.targetInfluenceBox, pos))
                    ) {
                        touchesTarget = true
                    }
                    if (!touchesSelf && intersectsBlock(point.selfInfluenceBox, pos)) {
                        touchesSelf = true
                    }
                    if (touchesTarget && touchesSelf) break
                }

                val targetDamage: Float
                if (!touchesTarget && !touchesSelf) {
                    if (!point.baseValid) continue
                    targetDamage = point.baseDamage
                } else {
                    if (!point.existing) {
                        val canPlace = if (touchesTarget) {
                            canPlaceCrystalSimulated(point.base, airStates, ctx.occupants, ctx.strictAcBox)
                        } else {
                            point.baseValid
                        }
                        if (!canPlace) continue
                    }
                    val selfDamage = if (touchesSelf || !point.baseValid) {
                        val s = calcSelfDamageSimulated(ctx.selfContext, point.crystalPos, rayStates, ctx.mutablePos)
                        if (!isSelfSafe(s)) continue
                        s
                    } else {
                        point.baseSelfDamage
                    }
                    targetDamage = if (touchesTarget || !point.baseValid) {
                        calcDamage(
                            ctx.enemy,
                            ctx.enemy.position(),
                            ctx.enemy.boundingBox,
                            point.crystalPos.x,
                            point.crystalPos.y,
                            point.crystalPos.z,
                            ctx.mutablePos,
                            true,
                            rayStates
                        )
                    } else {
                        point.baseDamage
                    }
                    val filter = ctx.acFilter
                    if (filter != null && !filter(targetDamage, selfDamage, point.existing)) continue
                }

                val blocksMined = !point.existing
                    && point.aboveCurrentlyEmpty
                    && removed.any { intersectsBlock(point.crystalBB, it) }
                if (targetDamage > acDamage || (targetDamage == acDamage && blocksMined && !bestAntiReplace)) {
                    acDamage = targetDamage
                    bestAntiReplace = blocksMined
                }
            }
        }

        val pcDamage = 0.0f

        var clippedCount = 0
        var feetClippedCount = 0
        var clippedVolume = 0.0
        var hasResistant = false
        for (pos in removed) {
            val state = world.getBlockState(pos)
            if (isResistant(state) || CrystalUtils.isResistant(state)) {
                hasResistant = true
            }
            val clip = ctx.clippedMap[pos] ?: continue
            clippedCount++
            if (clip.isFeet) feetClippedCount++
            clippedVolume += clip.overlapVolume
        }

        val acUnlock = ctx.evalAc && acDamage >= ctx.requiredDamage
        val pcUnlock = isPcUnlockValid(ctx.enemy, pcDamage, acDamage, ctx.requiredDamage, ctx.acEnabled, ctx.evalPc)
        val lethal = ctx.evalAc && acDamage >= ctx.enemyHp

        return EvalScore(
            acDamage = acDamage,
            pcDamage = pcDamage,
            acUnlock = acUnlock,
            pcUnlock = pcUnlock,
            lethal = lethal,
            clippedCount = clippedCount,
            feetClippedCount = feetClippedCount,
            clippedVolume = clippedVolume,
            antiReplace = bestAntiReplace && acDamage > 0.0f,
            hasResistant = hasResistant
        )
    }

    private fun isInPistonZone(pos: BlockPos, center: BlockPos): Boolean =
        abs(pos.x - center.x) <= 3 && (pos.y - center.y) in -1..2 && abs(pos.z - center.z) <= 3

    private fun intersectsBlock(box: AABB, pos: BlockPos): Boolean =
        box.minX < pos.x + 1.0 && box.maxX > pos.x.toDouble()
            && box.minY < pos.y + 1.0 && box.maxY > pos.y.toDouble()
            && box.minZ < pos.z + 1.0 && box.maxZ > pos.z.toDouble()

    private fun SafeClientEvent.isSelfSafe(selfDamage: Float): Boolean {
        if (selfDamage > maxSelfDamage) return false
        if (antiSuicide && player.health + player.absorptionAmount - selfDamage <= 2.0f) return false
        return true
    }

    private fun SafeClientEvent.canPlaceCrystalSimulated(
        base: BlockPos,
        states: Map<BlockPos, BlockState>,
        occupants: List<Entity>,
        strictAutoCrystalBox: Boolean
    ): Boolean {
        val baseBlock = (states[base] ?: world.getBlockState(base)).block
        if (baseBlock !== Blocks.BEDROCK && baseBlock !== Blocks.OBSIDIAN) return false

        val boost = base.above()
        val boostState = states[boost] ?: world.getBlockState(boost)
        if (boostState.block is FireBlock) return false
        if (boostState.block !== Blocks.AIR && !isReplaceable(boostState.block)) return false

        val boost2 = base.above(2)
        val boost2State = states[boost2] ?: world.getBlockState(boost2)
        if (CombatSystem.oldVersion && !boost2State.isAir) return false

        val topY = when {
            strictAutoCrystalBox -> base.y + 4.0 // Matches AutoCrystal.canPlaceCrystal (box y+1..y+3 + upBox y+2..y+4)
            CombatSystem.oldVersion -> base.y + 3.0
            else -> base.y + 2.0
        }
        val box = AABB(
            base.x.toDouble(),
            base.y + 1.0,
            base.z.toDouble(),
            base.x + 1.0,
            topY,
            base.z + 1.0
        )
        for (entity in occupants) {
            if (entity.boundingBox.intersects(box)) return false
        }
        return true
    }

    private fun SafeClientEvent.calcSelfDamageSimulated(
        selfContext: CalcContext,
        crystalPos: Vec3,
        states: Map<BlockPos, BlockState>,
        mutablePos: BlockPos.MutableBlockPos
    ): Float {
        fun calc(predict: Boolean): Float = selfContext.calcDamage(crystalPos, predict, mutablePos) { pos, state ->
            val planned = states[pos]
            val effective = planned ?: state
            when {
                effective.isAir || (!CrystalUtils.isResistant(effective) && !isResistant(effective)) -> FastRayTraceAction.SKIP
                planned != null -> FastRayTraceAction.HIT
                else -> FastRayTraceAction.CALC
            }
        }
        return max(calc(false), calc(true))
    }

    private fun SafeClientEvent.canHookNext(mainPos: BlockPos?, doublePos: BlockPos?): Boolean {
        if (mainPos == null) return doublePos == null
        return PacketMine.isEnabled && PacketMine.doubleBreak && doublePos != null && mainPos == doublePos
    }

    private fun SafeClientEvent.activePos(data: PacketMine.BlockData?): BlockPos? =
        data?.blockPos?.takeUnless { world.isEmptyBlock(it) || world.getBlockState(it).block is FireBlock }

    private data class ClippedBlock(
        val pos: BlockPos,
        val isFeet: Boolean,
        val overlapVolume: Double,
        val isCenter: Boolean,
        val resistant: Boolean,
        val mineable: Boolean
    )

    private data class RawCrystalPoint(
        val base: BlockPos,
        val crystalPos: Vec3,
        val existing: Boolean
    )

    private data class PreparedCrystalPoint(
        val base: BlockPos,
        val crystalPos: Vec3,
        val existing: Boolean,
        val aboveCurrentlyEmpty: Boolean,
        val crystalBB: AABB,
        val baseValid: Boolean,
        val baseSelfDamage: Float,
        val baseDamage: Float,
        val targetInfluenceBox: AABB,
        val selfInfluenceBox: AABB
    )

    private class AttackContext(
        val enemy: Player,
        val center: BlockPos,
        val enemyHp: Float,
        val requiredDamage: Float,
        val targetWebbed: Boolean,
        val acEnabled: Boolean,
        val evalAc: Boolean,
        val evalPc: Boolean,
        val acFilter: ((Float, Float, Boolean) -> Boolean)?,
        val clippedMap: Map<BlockPos, ClippedBlock>,
        val nonResistantOverlay: Map<BlockPos, BlockState>,
        val occupants: List<Entity>,
        val strictAcBox: Boolean,
        val selfContext: CalcContext,
        val mutablePos: BlockPos.MutableBlockPos,
        val points: List<PreparedCrystalPoint>,
        val baselinePcDamage: Float,
        val baselineScore: EvalScore,
        var pcSingleBudget: Int,
        var pcPairBudget: Int
    )

    private data class MinePlan(
        val hookNow: BlockPos,
        val hookNext: BlockPos?,
        val plannedSet: Set<BlockPos>
    )

    private data class EvalScore(
        val acDamage: Float,
        val pcDamage: Float,
        val acUnlock: Boolean,
        val pcUnlock: Boolean,
        val lethal: Boolean,
        val clippedCount: Int,
        val feetClippedCount: Int,
        val clippedVolume: Double,
        val antiReplace: Boolean,
        val hasResistant: Boolean
    ) {
        val bestDamage: Float get() = max(acDamage, pcDamage)
        val unlocksAttack: Boolean get() = acUnlock || pcUnlock
        val dualUnlock: Boolean get() = acUnlock && pcUnlock

        companion object {
            val EMPTY = EvalScore(
                acDamage = 0.0f,
                pcDamage = 0.0f,
                acUnlock = false,
                pcUnlock = false,
                lethal = false,
                clippedCount = 0,
                feetClippedCount = 0,
                clippedVolume = 0.0,
                antiReplace = false,
                hasResistant = false
            )
        }
    }

    private enum class CityOffset(val offset: BlockPos) {
        CENTER(BlockPos.ZERO),
        NORTH(BlockPos(0, 0, -1)),
        EAST(BlockPos(1, 0, 0)),
        SOUTH(BlockPos(0, 0, 1)),
        WEST(BlockPos(-1, 0, 0))
    }
}
