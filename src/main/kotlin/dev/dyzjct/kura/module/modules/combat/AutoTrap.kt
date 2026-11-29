package dev.dyzjct.kura.module.modules.combat

import net.minecraft.world.entity.EntityTypes
import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.CrystalSetDeadEvent
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.manager.CombatManager
import dev.dyzjct.kura.manager.EntityManager
import dev.dyzjct.kura.manager.HotbarManager
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbarWithSetting
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.combat.HoleMiner.mineTargetFor
import dev.dyzjct.kura.module.modules.combat.HoleMiner.reservedMinePositions
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator.calcDamage
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator.isResistant
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.checkBreakRange
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.isReplaceable
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.util.combat.CalcContext
import dev.dyzjct.kura.util.combat.CrystalUtils
import dev.dyzjct.kura.util.combat.getTarget
import dev.dyzjct.kura.util.concurrent.onMainThread
import dev.dyzjct.kura.util.extension.sq
import dev.dyzjct.kura.util.graphics.ESPRenderer
import dev.dyzjct.kura.util.math.distanceSqTo
import dev.dyzjct.kura.util.player.getTargetSpeed
import dev.dyzjct.kura.util.player.updateController
import dev.dyzjct.kura.util.world.BlockUtil.canSee
import dev.dyzjct.kura.util.world.FastRayTraceAction
import dev.dyzjct.kura.util.world.getPlacementHit
import dev.dyzjct.kura.util.world.placeBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.FireBlock
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.ExperienceOrb
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Items
import net.minecraft.world.InteractionHand
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import java.awt.Color
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

@Suppress("unused")
object AutoTrap : Module(name = "AutoTrap", category = Category.COMBAT) {
    private val mode by msetting("Mode", Mode.Smart)
    private val targetRange by dsetting("TargetRange", 6.0, 1.0, 12.0)
    private val placeRange by dsetting("PlaceRange", 5.0, 1.0, 6.0)
    private val placeDelay by isetting("PlaceDelay", 50, 0, 500)
    private val blocksPerTick by isetting("BlocksPerTick", 2, 1, 8)
    private val maxExtraBlocks by isetting("MaxExtraBlocks", 4, 0, 16)
    private val maxSupport by isetting("Support", 2, 0, 3)
    private val airPlace by bsetting("AirPlace", false)
    private val rotate by bsetting("Rotate", false)
    private val swing by bsetting("Swing", false)
    private val strictDirection by bsetting("StrictDirection", false)
    private val onlyGround by bsetting("OnlyGround", false)
    private val maxTargetSpeed by dsetting("MaxSpeed", 10.0, 0.0, 30.0)
    private val autoToggle by bsetting("AutoToggle", false)

    // Combat synergy settings
    private val calcAutoCrystal by bsetting("AutoCrystalCalc", true)
    private val holeMinerSync by bsetting("HoleMinerSync", true)
    private val onlyEnabled by bsetting("OnlyEnabled", true)
    private val minAttackDamage by fsetting("MinAttackDmg", 5.0f, 0.0f, 36.0f)
    private val maxDamageLoss by fsetting("MaxDamageLoss", 1.5f, 0.0f, 12.0f)
    private val maxSelfDamage by fsetting("MaxSelfDamage", 12.0f, 0.0f, 36.0f)
    private val antiSuicide by bsetting("AntiSuicide", true)
    private val pocketTrap by bsetting("PocketTrap", true)
    private val unlockAttack by bsetting("UnlockAttack", true)
    private val pauseHolePush by bsetting("PauseHolePush", true)
    private val mineProtectMs by isetting("MineProtectMs", 1500, 0, 5000).isTrue { holeMinerSync }

    // Render settings
    private val render by bsetting("Render", true)
    private val trapColor by csetting("TrapColor", Color(80, 180, 255, 160)).isTrue { render }
    private val apertureColor by csetting("ApertureColor", Color(255, 95, 95, 160)).isTrue { render }

    private const val MIN_RETRY_MS = 220L
    private const val MAX_RETRY_MS = 1000L
    private const val MAX_BFS_VISITED = 16
    private const val MAX_BFS_ATTACK_CHECKS = 4
    private const val MAX_VIABLE_AC_POINTS = 8
    private const val PLAN_CACHE_MS = 150L
    private const val LOCKED_CACHE_MS = 250L

    private val renderer = ESPRenderer().apply { aFilled = 35; aOutline = 210 }
    private val pending = ConcurrentHashMap<BlockPos, Long>()
    private val retryCounts = ConcurrentHashMap<BlockPos, Int>()
    private val worldDirtySeq = AtomicInteger(0)
    private var sessionWorld: ClientLevel? = null
    private var nextPlaceAt = 0L
    private var lastPlaceTickAge = -1
    private var placedThisTick = 0

    private var extraBudgetTargetId = -1
    private var extraBudgetTargetPos: BlockPos? = null
    private val extraOwnedBlocks = HashSet<BlockPos>()

    private var cachedPlan: TrapPlan? = null
    private var cachedPlanKey: PlanKey? = null
    private var cachedPlanAt = 0L

    @Volatile
    private var trackedTarget: Player? = null

    @Volatile
    private var containmentBlocks: Set<BlockPos> = emptySet()

    @Volatile
    private var crystalBlockedPositions: Set<BlockPos> = emptySet()

    @Volatile
    private var lastForbiddenPositions: Set<BlockPos> = emptySet()

    @Volatile
    private var lastPlannedPositions: Set<BlockPos> = emptySet()

    @Volatile
    private var lastIsTrapped = false

    private var plannedPreview: List<BlockPos> = emptyList()
    private var reservedPreview: Set<BlockPos> = emptySet()
    private var status = "Idle"

    override fun onEnable() = reset()

    override fun onDisable() = reset()

    override fun getHudInfo(): String = status

    /**
     * Used by HoleMiner as a tie-breaker so it prefers mining non-containment blocks
     * (keeping Head Cap / Aperture Face Blocker intact when another block gives equal damage).
     */
    internal fun isContainmentBlock(pos: BlockPos, enemy: Player): Boolean =
        isEnabled && trackedTarget === enemy && pos in containmentBlocks

    /**
     * Used by AutoWeb to avoid blocking AutoTrap's planned obsidian placements.
     */
    internal fun plannedPositionsFor(enemy: Player): Set<BlockPos> =
        if (isEnabled && trackedTarget === enemy) lastPlannedPositions else emptySet()

    /**
     * True when AutoTrap considers the target fully trapped with no remaining placements.
     */
    internal fun isTargetTrapped(enemy: Player): Boolean =
        isEnabled && trackedTarget === enemy && lastIsTrapped && lastPlannedPositions.isEmpty()

    /**
     * True when AutoTrap has already sent placement packets for all open cap positions
     * and is waiting for the server block confirmation.
     */
    internal fun hasPendingCapFor(
        enemy: Player,
        openCaps: Collection<BlockPos>,
        now: Long = System.currentTimeMillis()
    ): Boolean {
        if (!isEnabled || trackedTarget !== enemy || openCaps.isEmpty()) return false
        return openCaps.all { pos -> (pending[pos] ?: 0L) > now }
    }

    private fun invalidatePlanIfNear(pos: BlockPos) {
        val target = trackedTarget ?: return
        if (pos.distSqr(target.blockPosition()) <= 36.0) {
            worldDirtySeq.incrementAndGet()
        }
    }

    private fun reset() {
        pending.clear()
        retryCounts.clear()
        worldDirtySeq.incrementAndGet()
        sessionWorld = null
        nextPlaceAt = 0L
        lastPlaceTickAge = -1
        placedThisTick = 0
        extraBudgetTargetId = -1
        extraBudgetTargetPos = null
        extraOwnedBlocks.clear()
        cachedPlan = null
        cachedPlanKey = null
        cachedPlanAt = 0L
        trackedTarget = null
        containmentBlocks = emptySet()
        crystalBlockedPositions = emptySet()
        lastForbiddenPositions = emptySet()
        lastPlannedPositions = emptySet()
        lastIsTrapped = false
        plannedPreview = emptyList()
        reservedPreview = emptySet()
        renderer.clear()
        status = "Idle"
    }

    init {
        listener<ConnectionEvent.Disconnect> { reset() }
        listener<WorldEvent.Unload> { reset() }

        safeEventListener<WorldEvent.ServerBlockUpdate> { event ->
            if (!event.newState.canBeReplaced()) {
                pending.remove(event.pos)
                retryCounts.remove(event.pos)
            }
            invalidatePlanIfNear(event.pos)
        }

        safeEventListener<WorldEvent.ClientBlockUpdate> { event ->
            if (!event.newState.canBeReplaced()) {
                pending.remove(event.pos)
                retryCounts.remove(event.pos)
            }
            invalidatePlanIfNear(event.pos)
        }

        safeEventListener<WorldEvent.Entity.Add> { event ->
            if (event.entity is EndCrystal) {
                val target = trackedTarget ?: return@safeEventListener
                if (event.entity.distanceToSqr(target) <= 25.0) {
                    worldDirtySeq.incrementAndGet()
                }
            }
        }

        safeEventListener<CrystalSetDeadEvent> { event ->
            val target = trackedTarget
            if (target != null && event.crystals.any { it.distanceToSqr(target) <= 25.0 }) {
                worldDirtySeq.incrementAndGet()
            }
            val waiting = crystalBlockedPositions
            if (waiting.isEmpty()) return@safeEventListener
            val candidates = waiting.filter { pos ->
                event.crystals.any { crystal ->
                    CrystalUtils.placeBoxIntersectsCrystalBox(pos, crystal)
                }
            }
            if (candidates.isEmpty()) return@safeEventListener
            val deadIds = event.crystals.mapTo(HashSet()) { it.id }
            onMainThread {
                if (!isEnabled || !player.isAlive || player.isSpectator) return@onMainThread
                if (onlyGround && !player.onGround()) return@onMainThread
                if (CombatSystem.eating && player.isUsingItem) return@onMainThread
                if (pauseHolePush && CombatManager.holePush != null) return@onMainThread
                if (PacketMine.isEnabled && PacketMine.onDoubleBreak) return@onMainThread
                val range = placeRange
                val now = System.currentTimeMillis()
                if (now < nextPlaceAt) return@onMainThread
                val forbidden = HashSet(lastForbiddenPositions)
                if (holeMinerSync) {
                    if (PacketMine.isEnabled) {
                        PacketMine.blockData?.blockPos?.let { forbidden.add(it.immutable()) }
                        if (PacketMine.doubleBreak) {
                            PacketMine.doubleData?.blockPos?.let { forbidden.add(it.immutable()) }
                        }
                    }
                    trackedTarget?.let { forbidden.addAll(reservedMinePositions(it, mineProtectMs.toLong())) }
                }
                val toPlace = candidates.filter { pos ->
                    pos !in forbidden
                        && (pending[pos] ?: 0L) <= now
                        && canPlaceBlock(pos, range, ignoredEntityIds = deadIds)
                }
                if (toPlace.isNotEmpty()) {
                    val placed = executePlacements(toPlace, range, now, limit = blocksPerTick, ignoredEntityIds = deadIds)
                    if (placed > 0) {
                        nextPlaceAt = now + placeDelay.toLong()
                    }
                }
            }
        }

        // Priority -50: runs after HolePush (100) and PistonCrystal (0) so active combat states are fresh.
        safeEventListener<TickEvent.Post>(-50) {
            if (!isEnabled) return@safeEventListener
            if (sessionWorld !== world) {
                reset()
                sessionWorld = world
            }
            val now = System.currentTimeMillis()
            val pendingIter = pending.entries.iterator()
            while (pendingIter.hasNext()) {
                val (pos, expireAt) = pendingIter.next()
                if (!world.getBlockState(pos).canBeReplaced()) {
                    pendingIter.remove()
                    retryCounts.remove(pos)
                } else if (now >= expireAt) {
                    pendingIter.remove()
                }
            }

            if (!player.isAlive || player.isSpectator) {
                clearPlan("Dead")
                return@safeEventListener
            }
            if (onlyGround && !player.onGround()) {
                clearPlan("Airborne")
                return@safeEventListener
            }
            if (CombatSystem.eating && player.isUsingItem) {
                clearPlan("Eating")
                return@safeEventListener
            }
            if (pauseHolePush && CombatManager.holePush != null) {
                clearPlan("HolePush")
                return@safeEventListener
            }
            if (PacketMine.isEnabled && PacketMine.onDoubleBreak) {
                clearPlan("Mining")
                return@safeEventListener
            }

            val enemy = getTarget(targetRange)
            if (enemy == null || !enemy.isAlive || enemy.isRemoved) {
                clearPlan("No target")
                return@safeEventListener
            }
            if (maxTargetSpeed > 0.0 && getTargetSpeed(enemy) > maxTargetSpeed) {
                clearPlan("Fast")
                return@safeEventListener
            }
            if (!spoofHotbarWithSetting(Items.OBSIDIAN, true) {}) {
                clearPlan("No obby")
                return@safeEventListener
            }

            val range = placeRange
            if (enemy.id != extraBudgetTargetId || enemy.blockPosition() != extraBudgetTargetPos) {
                extraBudgetTargetId = enemy.id
                extraBudgetTargetPos = enemy.blockPosition().immutable()
                extraOwnedBlocks.clear()
                retryCounts.clear()
            } else if (extraOwnedBlocks.isNotEmpty()) {
                extraOwnedBlocks.removeIf { world.getBlockState(it).canBeReplaced() && (pending[it] ?: 0L) <= now }
            }
            val key = buildPlanKey(enemy)
            val prevPlan = cachedPlan
            val cacheTtl = if (prevPlan != null && prevPlan.isTrapped && prevPlan.placements.isEmpty()) {
                LOCKED_CACHE_MS
            } else {
                PLAN_CACHE_MS
            }

            val plan = if (prevPlan != null && cachedPlanKey == key && now - cachedPlanAt < cacheTtl) {
                prevPlan
            } else {
                buildTrapPlan(enemy, range).also {
                    cachedPlan = it
                    cachedPlanKey = key
                    cachedPlanAt = now
                }
            }

            trackedTarget = enemy
            containmentBlocks = plan.containmentBlocks
            crystalBlockedPositions = plan.crystalBlockedPositions
            lastForbiddenPositions = plan.hardForbidden
            lastPlannedPositions = plan.placements.toHashSet()
            lastIsTrapped = plan.isTrapped
            plannedPreview = plan.placements
            reservedPreview = plan.reservedAttackCells
            status = plan.status

            if (autoToggle && plan.isTrapped && plan.placements.isEmpty()) {
                disable()
                return@safeEventListener
            }

            if (now < nextPlaceAt || plan.placements.isEmpty()) return@safeEventListener

            val ready = plan.placements.filter { (pending[it] ?: 0L) <= now }
            if (ready.isEmpty()) return@safeEventListener

            val placed = executePlacements(ready, range, now, blocksPerTick, extraPositions = plan.extraPositions)
            if (placed > 0) {
                nextPlaceAt = now + placeDelay.toLong()
                worldDirtySeq.incrementAndGet()
            }
        }

        onRender3D { event ->
            if (!render || sessionWorld !== world || !player.isAlive) return@onRender3D
            if (plannedPreview.isEmpty() && reservedPreview.isEmpty()) return@onRender3D
            renderer.clear()
            for (pos in plannedPreview) {
                renderer.add(pos, trapColor, trapColor)
            }
            for (pos in reservedPreview) {
                renderer.add(pos, apertureColor, apertureColor)
            }
            renderer.render(event.matrices, true)
        }
    }

    private fun SafeClientEvent.buildPlanKey(enemy: Player): PlanKey {
        val box = enemy.boundingBox
        return PlanKey(
            enemyId = enemy.id,
            minX8 = floor(box.minX * 8.0).toInt(),
            minY8 = floor(box.minY * 8.0).toInt(),
            minZ8 = floor(box.minZ * 8.0).toInt(),
            maxY8 = ceil(box.maxY * 8.0).toInt(),
            playerBlockPos = player.blockPosition(),
            worldSeq = worldDirtySeq.get(),
            activeAcBase = null,
            mainMinePos = if (PacketMine.isEnabled) PacketMine.blockData?.blockPos else null,
            doubleMinePos = if (PacketMine.isEnabled && PacketMine.doubleBreak) PacketMine.doubleData?.blockPos else null,
            mode = mode as Mode,
            airPlace = airPlace,
            maxExtraBlocks = maxExtraBlocks,
            extraOwnedCount = extraOwnedBlocks.size,
            flags = if (HoleMiner.isEnabled) 8 else 0
        )
    }

    private fun clearPlan(reason: String) {
        cachedPlan = null
        cachedPlanKey = null
        cachedPlanAt = 0L
        trackedTarget = null
        containmentBlocks = emptySet()
        crystalBlockedPositions = emptySet()
        lastForbiddenPositions = emptySet()
        lastPlannedPositions = emptySet()
        lastIsTrapped = false
        plannedPreview = emptyList()
        reservedPreview = emptySet()
        status = reason
    }

    private fun SafeClientEvent.retryBackoffMs(pos: BlockPos): Long {
        val latency = (connection.getPlayerInfo(player.uuid)?.latency ?: 50).toLong().coerceAtLeast(0L)
        val base = (latency + 180L).coerceIn(MIN_RETRY_MS, 500L)
        val attempt = (retryCounts[pos] ?: 0).coerceIn(0, 2)
        retryCounts[pos] = attempt + 1
        return (base shl attempt).coerceAtMost(MAX_RETRY_MS)
    }

    private fun SafeClientEvent.executePlacements(
        positions: List<BlockPos>,
        range: Double,
        now: Long,
        limit: Int,
        ignoredEntityIds: Set<Int> = emptySet(),
        extraPositions: Set<BlockPos> = emptySet()
    ): Int {
        if (player.tickCount != lastPlaceTickAge) {
            lastPlaceTickAge = player.tickCount
            placedThisTick = 0
        }
        val remaining = (blocksPerTick - placedThisTick).coerceAtLeast(0)
        val effectiveLimit = minOf(limit, remaining)
        if (effectiveLimit <= 0) return 0

        // Pre-resolve valid (pos, hit) batch BEFORE swapping hotbar/inventory so empty batches send 0 packets!
        val batch = ArrayList<Pair<BlockPos, BlockHitResult>>(effectiveLimit)
        val previewStates = HashMap<BlockPos, BlockState>(effectiveLimit)
        for (pos in positions) {
            if (batch.size >= effectiveLimit) break
            if (!canPlaceBlock(pos, range, previewStates, ignoreCrystals = false, ignoredEntityIds = ignoredEntityIds)) continue
            val hit = getPlacementHit(
                pos = pos,
                airPlace = airPlace,
                range = range,
                strictDirection = strictDirection,
                states = previewStates
            ) ?: continue
            val imm = pos.immutable()
            previewStates[imm] = Blocks.OBSIDIAN.defaultBlockState()
            batch.add(imm to hit)
        }
        if (batch.isEmpty()) return 0

        var placedCount = 0
        synchronized(HotbarManager) {
            if (CombatSystem.eating && player.isUsingItem) return 0
            if (PacketMine.isEnabled && PacketMine.onDoubleBreak) return 0
            playerController.updateController()
            spoofHotbarWithSetting(Items.OBSIDIAN) {
                for ((imm, hit) in batch) {
                    if (placeBlock(hit, InteractionHand.MAIN_HAND, rotate = rotate, swing = swing, renderPos = imm, sound = true)) {
                        pending[imm] = now + retryBackoffMs(imm)
                        if (imm in extraPositions) {
                            extraOwnedBlocks.add(imm)
                        }
                        placedCount++
                        placedThisTick++
                    }
                }
            }
        }
        return placedCount
    }

    private fun SafeClientEvent.buildTrapPlan(enemy: Player, range: Double): TrapPlan {
        val box = enemy.boundingBox.deflate(1.0e-4)
        val enemyBox = enemy.boundingBox
        val feetY = floor(box.minY + 0.5).toInt()
        val faceY = feetY + 1
        val capY = max(ceil(box.maxY).toInt(), feetY + 1)

        val minX = floor(box.minX).toInt()
        val maxX = ceil(box.maxX).toInt()
        val minZ = floor(box.minZ).toInt()
        val maxZ = ceil(box.maxZ).toInt()

        val footprint = LinkedHashSet<BlockPos>()
        val footprintXZ = HashSet<Long>()
        for (x in minX until maxX) {
            for (z in minZ until maxZ) {
                footprint.add(BlockPos(x, feetY, z))
                footprintXZ.add(packXZ(x, z))
            }
        }
        if (footprint.isEmpty()) {
            footprint.add(enemy.blockPosition())
            footprintXZ.add(packXZ(enemy.blockPosition().x, enemy.blockPosition().z))
        }

        val perimeterMap = LinkedHashMap<BlockPos, MutableList<Direction>>()
        for (cell in footprint) {
            for (dir in Direction.Plane.HORIZONTAL) {
                val side = cell.relative(dir)
                if (packXZ(side.x, side.z) !in footprintXZ) {
                    perimeterMap.getOrPut(side) { ArrayList(2) }.add(dir)
                }
            }
        }
        val perimeter = perimeterMap.entries.map { PerimeterCell(it.key, it.value) }

        val enemyVelX = enemy.x - enemy.xo
        val enemyVelZ = enemy.z - enemy.zo

        // 1. Gather hard-forbidden positions (interior, HoleMiner/PacketMine, active PistonCrystal, etc.)
        val hardForbidden = HashSet<BlockPos>()
        for (cell in footprint) {
            for (y in feetY until capY) {
                hardForbidden.add(BlockPos(cell.x, y, cell.z))
            }
        }

        val hmSyncActive = holeMinerSync && (!onlyEnabled || HoleMiner.isEnabled || PacketMine.isEnabled)
        val acCalcActive = calcAutoCrystal && (!onlyEnabled || (hmSyncActive && HoleMiner.isEnabled))

        val activeMines = LinkedHashSet<BlockPos>()
        if (hmSyncActive) {
            activeMines.addAll(mineTargetFor(enemy))
            activeMines.addAll(reservedMinePositions(enemy, mineProtectMs.toLong()))
            // Respect direct PacketMine targets near enemy even when already air (e.g. PacketMine Instant mode)
            if (PacketMine.isEnabled) {
                PacketMine.blockData?.blockPos?.takeIf {
                    it.distSqr(enemy.blockPosition()) <= 16.0
                }?.let { activeMines.add(it.immutable()) }
                if (PacketMine.doubleBreak) {
                    PacketMine.doubleData?.blockPos?.takeIf {
                        it.distSqr(enemy.blockPosition()) <= 16.0
                    }?.let { activeMines.add(it.immutable()) }
                }
            }
            hardForbidden.addAll(activeMines)
        }

        // 2. Prepare fast AutoCrystal channel (compute pools ONCE, then O(1) incremental checks!)
        val occupants = EntityManager.entity.filter {
            it.isAlive && !it.isSpectator
                && it !is EndCrystal
                && it !is ItemEntity
                && it !is ExperienceOrb
        }
        val selfContext = CombatManager.contextSelf ?: CalcContext(this, player, player.position())
        val mutablePos = BlockPos.MutableBlockPos()
        val crystalPoints = if (acCalcActive) collectCrystalPoints(enemy, null) else emptyList()

        val postMineStates: Map<BlockPos, BlockState> =
            if (hmSyncActive && activeMines.isNotEmpty()) activeMines.associateWith { Blocks.AIR.defaultBlockState() }
            else emptyMap()

        val enemyHp = enemy.health + enemy.absorptionAmount
        val effectiveAcMinDmg = if (hmSyncActive && HoleMiner.isEnabled) {
            minOf(minAttackDamage, HoleMiner.minDamageThreshold)
        } else {
            minAttackDamage
        }

        // Baseline AC pool (computed ONCE)
        val baselineAcPool = if (acCalcActive) {
            evalAutoCrystalPool(enemy, emptyMap(), crystalPoints, occupants, selfContext, mutablePos, enemyBox)
        } else emptyList()
        val baselineAcBest = baselineAcPool.firstOrNull()
        val baselineAcDamage = baselineAcBest?.baseDamage ?: 0.0f

        // Post-mine AC & PC pools (computed AT MOST ONCE when HoleMiner has active/reserved spots)
        val postMineAcPool = if (acCalcActive && postMineStates.isNotEmpty()) {
            evalAutoCrystalPool(enemy, postMineStates, crystalPoints, occupants, selfContext, mutablePos, enemyBox)
        } else emptyList()
        val postMineAcBest = postMineAcPool.firstOrNull()
        val postMineAcDamage = postMineAcBest?.baseDamage ?: 0.0f

        var acChannel: AcChannel? = if (baselineAcBest != null
            && isDamageUsable(baselineAcDamage, effectiveAcMinDmg, enemyHp)
        ) {
            val minKeep = minOf(effectiveAcMinDmg, baselineAcDamage) - maxDamageLoss - 0.1f
            AcChannel(
                anchorDamage = baselineAcDamage,
                minReq = effectiveAcMinDmg,
                currentBest = baselineAcBest,
                viablePoints = baselineAcPool.filter { it.baseDamage >= minKeep }.take(MAX_VIABLE_AC_POINTS)
            )
        } else null

        val postMineAcChannel: AcChannel? = if (postMineStates.isNotEmpty()
            && postMineAcBest != null
            && postMineAcDamage > 0.0f
            && (isDamageUsable(postMineAcDamage, effectiveAcMinDmg, enemyHp) || postMineAcDamage > baselineAcDamage + 0.25f)
            && (acChannel == null || postMineAcDamage > baselineAcDamage + 0.25f)
        ) {
            val minReq = minOf(effectiveAcMinDmg, postMineAcDamage)
            val minKeep = minReq - maxDamageLoss - 0.1f
            AcChannel(
                anchorDamage = postMineAcDamage,
                minReq = minReq,
                currentBest = postMineAcBest,
                viablePoints = postMineAcPool.filter { it.baseDamage >= minKeep }.take(MAX_VIABLE_AC_POINTS)
            )
        } else null

        val virtualStates = LinkedHashMap<BlockPos, BlockState>()
        val plannedPlacements = ArrayList<BlockPos>()
        val plannedExtraPositions = HashSet<BlockPos>()
        val containment = LinkedHashSet<BlockPos>()
        val reservedAttackCells = LinkedHashSet<BlockPos>()
        val crystalBlocked = LinkedHashSet<BlockPos>()
        var extraUsed = extraOwnedBlocks.size

        reservedAttackCells.addAll(activeMines)

        fun evalSingleAcPoint(point: ScoredAcPoint, states: Map<BlockPos, BlockState>): Float {
            if (!point.existing && !canPlaceCrystalSimulated(point.base, states, occupants)) return 0.0f
            // Adding obsidian can only keep or reduce self-damage; baseline already verified safe self-damage.
            return calcDamage(
                enemy, enemy.position(), enemyBox,
                point.crystalPos.x, point.crystalPos.y, point.crystalPos.z,
                mutablePos, true, states
            )
        }

        fun checkAcChannel(
            channel: AcChannel,
            addedPositions: Collection<BlockPos>,
            allStates: Map<BlockPos, BlockState>,
            addedAllKeys: Collection<BlockPos>,
            allowLoss: Float
        ): ScoredAcPoint? {
            val cur = channel.currentBest
            // Fast path 1: added blocks don't touch current best crystal's placement or ray box -> 0 raytraces!
            if (!touchesAcPoint(cur, addedPositions)) {
                return cur
            }
            // Fast path 2: re-check ONLY current best crystal (1 base, no self-damage raytrace)
            val curDmg = evalSingleAcPoint(cur, allStates)
            if (isDamagePreserved(channel.anchorDamage, curDmg, channel.minReq, enemyHp, allowLoss)) {
                return cur
            }
            // Fallback: scan pre-filtered viable bases (max 8, sorted desc, early exit!)
            val minAcceptable = if (channel.anchorDamage >= enemyHp) enemyHp else max(channel.minReq, channel.anchorDamage - allowLoss)
            for (point in channel.viablePoints) {
                if (point === cur) continue
                if (point.baseDamage < minAcceptable) break
                // Note: must check against ALL virtual obsidian in addedAllKeys (not just newly addedPositions!)
                if (!touchesAcPoint(point, addedAllKeys)) {
                    return point
                }
                val dmg = evalSingleAcPoint(point, allStates)
                if (isDamagePreserved(channel.anchorDamage, dmg, channel.minReq, enemyHp, allowLoss)) {
                    return point
                }
            }
            return null
        }

        fun checkPreservesAttacks(
            addedPositions: Collection<BlockPos>,
            testStates: Map<BlockPos, BlockState>,
            critical: Boolean
        ): PreservationCheck {
            val allowLoss = if (critical) maxDamageLoss else minOf(maxDamageLoss, 0.5f)
            var nextAcBest: ScoredAcPoint? = null
            var nextPostAcBest: ScoredAcPoint? = null

            // 1. Current AutoCrystal
            val curAc = acChannel
            if (curAc != null) {
                nextAcBest = checkAcChannel(curAc, addedPositions, testStates, testStates.keys, allowLoss)
                    ?: return PreservationCheck.FAILED
            }

            // 2. Post-mine HoleMiner attacks
            if (postMineAcChannel != null) {
                val mergedPostMine = HashMap<BlockPos, BlockState>(testStates.size + postMineStates.size)
                mergedPostMine.putAll(testStates)
                mergedPostMine.putAll(postMineStates)

                nextPostAcBest = checkAcChannel(postMineAcChannel, addedPositions, mergedPostMine, testStates.keys, allowLoss)
                    ?: return PreservationCheck.FAILED
            }

            return PreservationCheck(true, nextAcBest, nextPostAcBest)
        }

        fun checkNewlyUnlockedAcBase(placedPos: BlockPos) {
            if (!unlockAttack || acChannel != null || !acCalcActive) return
            if (!crystalInRange(placedPos)) return
            val crystalPos = Vec3(placedPos.x + 0.5, placedPos.y + 1.0, placedPos.z + 0.5)
            if (!canPlaceCrystalSimulated(placedPos, virtualStates, occupants)) return
            val selfDmg = calcSelfDamageSimulated(selfContext, crystalPos, virtualStates, mutablePos)
            if (selfDmg > maxSelfDamage || (antiSuicide && player.health + player.absorptionAmount - selfDmg <= 2.0f)) return
            val dmg = calcDamage(enemy, enemy.position(), enemyBox, crystalPos.x, crystalPos.y, crystalPos.z, mutablePos, true, virtualStates)
            if (isDamageUsable(dmg, effectiveAcMinDmg, enemyHp)) {
                val scored = ScoredAcPoint(placedPos, crystalPos, false, dmg, selfDmg, buildAcInfluenceBox(crystalPos, enemyBox))
                acChannel = AcChannel(dmg, effectiveAcMinDmg, scored, listOf(scored))
            }
        }

        fun findSafeSupportPath(targetPos: BlockPos, critical: Boolean): Pair<List<BlockPos>?, PreservationCheck?> {
            // Fast path: direct placement (or airPlace)
            val targetOnlyStates = virtualStates + (targetPos to Blocks.OBSIDIAN.defaultBlockState())
            if (getPlacementHit(targetPos, airPlace, range, strictDirection, states = virtualStates) != null) {
                val check = checkPreservesAttacks(listOf(targetPos), targetOnlyStates, critical)
                return if (check.ok) listOf(targetPos) to check else null to check
            }
            if (airPlace || maxSupport <= 0) return null to null

            // Crucial optimization: if targetPos ITSELF breaks an attack, no support path can fix it -> skip BFS!
            val targetAloneCheck = checkPreservesAttacks(listOf(targetPos), targetOnlyStates, critical)
            if (!targetAloneCheck.ok) return null to PreservationCheck.FAILED

            // Bounded BFS support search that routes around attack corridors
            val queue = ArrayDeque<List<BlockPos>>()
            val visited = HashSet<BlockPos>()
            queue.addLast(listOf(targetPos))
            visited.add(targetPos)
            var foundGeometricSupport = false
            var attackChecks = 0

            while (queue.isNotEmpty() && visited.size <= MAX_BFS_VISITED && attackChecks < MAX_BFS_ATTACK_CHECKS) {
                val chain = queue.removeFirst()
                val tip = chain.last()
                if (chain.size > 1) {
                    if (getPlacementHit(tip, false, range, strictDirection, states = virtualStates) != null) {
                        foundGeometricSupport = true
                        attackChecks++
                        val ordered = chain.asReversed()
                        val testStates = HashMap<BlockPos, BlockState>(virtualStates.size + ordered.size)
                        testStates.putAll(virtualStates)
                        for (p in ordered) testStates[p] = Blocks.OBSIDIAN.defaultBlockState()
                        val check = checkPreservesAttacks(ordered, testStates, critical)
                        if (check.ok) return ordered to check
                        continue
                    }
                }
                if (chain.size > maxSupport) continue
                for (dir in SUPPORT_DIRECTIONS) {
                    val next = tip.relative(dir)
                    if (next in visited || next in hardForbidden) continue
                    if (next in virtualStates || !world.getBlockState(next).canBeReplaced()) continue
                    if (!canPlaceBlock(next, range, virtualStates, ignoreCrystals = false)) continue
                    visited.add(next)
                    queue.addLast(chain + next)
                }
            }
            return null to if (foundGeometricSupport) PreservationCheck.FAILED else null
        }

        fun tryAccept(pos: BlockPos, critical: Boolean, isContainment: Boolean, isExtra: Boolean = false): AcceptResult {
            val state = virtualStates[pos] ?: world.getBlockState(pos)
            if (!state.canBeReplaced()) {
                if (isContainment) containment.add(pos)
                return AcceptResult.ALREADY_SOLID
            }
            if (isExtra && extraUsed >= maxExtraBlocks) {
                return AcceptResult.BUDGET_EXCEEDED
            }
            if (pos in hardForbidden) {
                reservedAttackCells.add(pos)
                return AcceptResult.FORBIDDEN
            }
            if (world.isOutsideBuildHeight(pos) || !world.worldBorder.isWithinBounds(pos)) {
                return AcceptResult.UNREACHABLE
            }
            if (player.eyePosition.distanceToSqr(pos.toVec3dCenter()) > (range + 0.85).sq) {
                return AcceptResult.UNREACHABLE
            }

            // Check entity collisions (special-case live crystal entities so we can snap in on CrystalSetDeadEvent)
            if (hasBlockingEntity(pos, ignoreCrystals = false)) {
                if (!hasBlockingEntity(pos, ignoreCrystals = true)) {
                    val testStates = virtualStates + (pos to Blocks.OBSIDIAN.defaultBlockState())
                    if (checkPreservesAttacks(listOf(pos), testStates, critical).ok) {
                        crystalBlocked.add(pos)
                    } else {
                        reservedAttackCells.add(pos)
                    }
                }
                return AcceptResult.ENTITY_BLOCKED
            }

            val (path, check) = findSafeSupportPath(pos, critical)
            if (path == null || check == null || !check.ok) {
                if (check != null && !check.ok) {
                    reservedAttackCells.add(pos)
                    return AcceptResult.ATTACK_CONFLICT
                }
                return AcceptResult.UNREACHABLE
            }

            if (isExtra) {
                val newExtraCount = path.count { it !in virtualStates }
                if (extraUsed + newExtraCount > maxExtraBlocks) {
                    return AcceptResult.BUDGET_EXCEEDED
                }
            }

            for (p in path) {
                if (p !in virtualStates) {
                    virtualStates[p] = Blocks.OBSIDIAN.defaultBlockState()
                    plannedPlacements.add(p)
                    if (isExtra) {
                        plannedExtraPositions.add(p)
                        extraUsed++
                    }
                }
            }
            if (isContainment) containment.add(pos)
            check.nextAcBest?.let { acChannel?.currentBest = it }
            check.nextPostAcBest?.let { postMineAcChannel?.currentBest = it }
            if (pos.y == feetY) checkNewlyUnlockedAcBase(pos)
            return AcceptResult.ACCEPTED
        }

        // ====================================================================
        // Tier 1: Vertical Head Cap (locks enemy inside hole immediately)
        // ====================================================================
        var anyCapBlocked = false
        for (cell in footprint) {
            val capPos = BlockPos(cell.x, capY, cell.z)
            val res = tryAccept(capPos, critical = true, isContainment = true)
            if (res != AcceptResult.ALREADY_SOLID && res != AcceptResult.ACCEPTED) {
                anyCapBlocked = true
            }
        }

        // ====================================================================
        // Tier 2: Feet Surround (blocks horizontal escape & builds crystal/piston bases)
        // ====================================================================
        val needsUnlockScoring = unlockAttack && acChannel == null
            && postMineAcChannel == null
        val unlockScores = if (needsUnlockScoring) {
            perimeter.associate { cell ->
                var score = 0.0f
                if (world.getBlockState(cell.pos).canBeReplaced() && cell.pos !in hardForbidden && crystalInRange(cell.pos)) {
                    // Fast O(1) single-base AC score (no full scans!)
                    val simStates = virtualStates + (cell.pos to Blocks.OBSIDIAN.defaultBlockState())
                    if (acCalcActive && canPlaceCrystalSimulated(cell.pos, simStates, occupants)) {
                        val cp = Vec3(cell.pos.x + 0.5, cell.pos.y + 1.0, cell.pos.z + 0.5)
                        val selfDmg = calcSelfDamageSimulated(selfContext, cp, simStates, mutablePos)
                        if (selfDmg <= maxSelfDamage && (!antiSuicide || player.health + player.absorptionAmount - selfDmg > 2.0f)) {
                            score = calcDamage(enemy, enemy.position(), enemyBox, cp.x, cp.y, cp.z, mutablePos, true, simStates)
                        }
                    }
                }
                cell.pos to score
            }
        } else emptyMap()

        val activeAcCrystalCell = baselineAcBest?.base?.above()
        val sortedPerimeter = perimeter.sortedWith(
            compareByDescending<PerimeterCell> { unlockScores[it.pos] ?: 0.0f }
                .thenBy { cell -> if (activeAcCrystalCell != null && cell.pos == activeAcCrystalCell) 1 else 0 }
                .thenByDescending { cell ->
                    cell.outwardDirs.maxOf { dir -> enemyVelX * dir.stepX + enemyVelZ * dir.stepZ }
                }
                .thenBy { player.eyePosition.distanceToSqr(it.pos.toVec3dCenter()) }
        )

        val openFeetApertures = ArrayList<PerimeterCell>()
        val closedPerimeter = ArrayList<PerimeterCell>()

        for (cell in sortedPerimeter) {
            val res = tryAccept(cell.pos, critical = true, isContainment = false)
            if (res == AcceptResult.ALREADY_SOLID || res == AcceptResult.ACCEPTED) {
                closedPerimeter.add(cell)
            } else {
                openFeetApertures.add(cell)
            }
        }

        // ====================================================================
        // Tier 3: Aperture Containment (keeps enemy stuck even when feet is open for AC/HoleMiner!)
        // ====================================================================
        for (aperture in openFeetApertures) {
            val faceBlocker = aperture.pos.above()
            val faceRes = if (faceY < capY) {
                tryAccept(faceBlocker, critical = true, isContainment = true)
            } else {
                AcceptResult.UNREACHABLE
            }

            if (pocketTrap && extraUsed < maxExtraBlocks && faceRes != AcceptResult.ALREADY_SOLID && faceRes != AcceptResult.ACCEPTED) {
                // Prioritize highest anti-escape pocket blockers first within MaxExtraBlocks budget
                for (dir in aperture.outwardDirs) {
                    if (extraUsed >= maxExtraBlocks) break
                    tryAccept(aperture.pos.relative(dir).above(), critical = false, isContainment = false, isExtra = true)
                }
                if (extraUsed < maxExtraBlocks) {
                    tryAccept(BlockPos(aperture.pos.x, capY, aperture.pos.z), critical = false, isContainment = false, isExtra = true)
                }
                for (dir in aperture.outwardDirs) {
                    if (extraUsed >= maxExtraBlocks) break
                    val outerForward = aperture.pos.relative(dir)
                    tryAccept(outerForward, critical = false, isContainment = false, isExtra = true)
                    val left = aperture.pos.relative(dir.counterClockWise)
                    val right = aperture.pos.relative(dir.clockWise)
                    tryAccept(left.above(), critical = false, isContainment = false, isExtra = true)
                    tryAccept(right.above(), critical = false, isContainment = false, isExtra = true)
                    tryAccept(left, critical = false, isContainment = false, isExtra = true)
                    tryAccept(right, critical = false, isContainment = false, isExtra = true)
                }
            }
        }

        // ====================================================================
        // Tier 4: Non-Interfering Upper / Face Surround (Smart & Full modes, bounded by MaxExtraBlocks)
        // ====================================================================
        if (mode != Mode.Feet && faceY < capY && extraUsed < maxExtraBlocks) {
            for (cell in closedPerimeter) {
                if (extraUsed >= maxExtraBlocks) break
                tryAccept(cell.pos.above(), critical = false, isContainment = false, isExtra = true)
            }
        }

        // ====================================================================
        // Tier 5: Fallback High Cap (if y+2 cap was blocked) & Crown Reinforcement (Full mode)
        // ====================================================================
        if (anyCapBlocked || (mode == Mode.Full && extraUsed < maxExtraBlocks)) {
            val extraTier5 = !anyCapBlocked
            for (cell in footprint) {
                if (extraTier5 && extraUsed >= maxExtraBlocks) break
                tryAccept(
                    BlockPos(cell.x, capY + 1, cell.z),
                    critical = anyCapBlocked,
                    isContainment = anyCapBlocked,
                    isExtra = extraTier5
                )
            }
            for (cell in sortedPerimeter) {
                if (extraTier5 && extraUsed >= maxExtraBlocks) break
                tryAccept(
                    BlockPos(cell.pos.x, capY, cell.pos.z),
                    critical = anyCapBlocked,
                    isContainment = false,
                    isExtra = extraTier5
                )
            }
        }

        // Compute whether enemy is effectively trapped in virtualStates
        val verticalSealed = footprint.all { cell ->
            val cap = BlockPos(cell.x, capY, cell.z)
            val highCap = BlockPos(cell.x, capY + 1, cell.z)
            !(virtualStates[cap] ?: world.getBlockState(cap)).canBeReplaced()
                || !(virtualStates[highCap] ?: world.getBlockState(highCap)).canBeReplaced()
        }
        val horizontalSealed = perimeter.all { cell ->
            val feetSolid = !(virtualStates[cell.pos] ?: world.getBlockState(cell.pos)).canBeReplaced()
            val faceSolid = faceY < capY && !(virtualStates[cell.pos.above()] ?: world.getBlockState(cell.pos.above())).canBeReplaced()
            feetSolid || faceSolid
        }
        val isTrapped = verticalSealed && horizontalSealed

        val hudStatus = buildString {
            when {
                postMineAcChannel != null -> append("HM->AC")
                acChannel != null -> append("AC")
                activeMines.isNotEmpty() -> append("HM")
                else -> append("Trap")
            }
            if (isTrapped && plannedPlacements.isEmpty()) append(" [Locked]")
        }

        return TrapPlan(
            placements = plannedPlacements,
            extraPositions = plannedExtraPositions,
            containmentBlocks = containment,
            reservedAttackCells = reservedAttackCells,
            crystalBlockedPositions = crystalBlocked,
            hardForbidden = hardForbidden,
            isTrapped = isTrapped,
            status = hudStatus
        )
    }

    private fun SafeClientEvent.collectCrystalPoints(enemy: Player, activeAcBase: BlockPos? = null): List<CrystalBase> {
        val result = ArrayList<CrystalBase>(24)
        val seenBases = HashSet<BlockPos>(24)
        val center = enemy.blockPosition()
        // Focused 5x3x5 cube around enemy covers all surround, city, diagonal, and faceplace bases (~4.5x fewer blocks)
        for (x in -2..2) {
            for (y in -1..1) {
                for (z in -2..2) {
                    val base = center.offset(x, y, z)
                    val state = world.getBlockState(base)
                    if (state.block !== Blocks.OBSIDIAN && state.block !== Blocks.BEDROCK) continue
                    if (!crystalInRange(base)) continue
                    val imm = base.immutable()
                    seenBases.add(imm)
                    result.add(CrystalBase(imm, Vec3(base.x + 0.5, base.y + 1.0, base.z + 0.5), false))
                }
            }
        }
        if (activeAcBase != null && activeAcBase !in seenBases) {
            val state = world.getBlockState(activeAcBase)
            if ((state.block === Blocks.OBSIDIAN || state.block === Blocks.BEDROCK) && crystalInRange(activeAcBase)) {
                val imm = activeAcBase.immutable()
                seenBases.add(imm)
                result.add(CrystalBase(imm, Vec3(imm.x + 0.5, imm.y + 1.0, imm.z + 0.5), false))
            }
        }
        val crystalBreakRange = placeRange
        val breakRangeSq = (crystalBreakRange + 2.0).sq
        for (entity in EntityManager.entity) {
            if (entity is EndCrystal && entity.isAlive
                && entity.position().distanceToSqr(enemy.position()) <= breakRangeSq
                && checkBreakRange(entity, crystalBreakRange.toFloat(), CombatSystem.oldVersion, CombatSystem.wallRange)
            ) {
                result.add(CrystalBase(entity.blockPosition().below(), entity.position(), true))
            }
        }
        return result
    }

    private fun SafeClientEvent.crystalInRange(base: BlockPos): Boolean {
        if (!world.isInWorldBounds(base) || !world.worldBorder.isWithinBounds(base)) return false
        val cx = base.x + 0.5
        val cy = base.y + 1.0
        val cz = base.z + 0.5
        val maxCrystalRangeSq = placeRange.sq
        if (player.eyePosition.distanceToSqr(cx, cy, cz) > maxCrystalRangeSq) return false
        if (CombatSystem.oldVersion
            && player.distanceSqTo(base.toVec3dCenter()) > CombatSystem.wallRange.sq
            && !canSee(base.x.toDouble(), base.y.toDouble(), base.z.toDouble())
        ) return false
        return true
    }

    private fun SafeClientEvent.evalAutoCrystalPool(
        enemy: Player,
        states: Map<BlockPos, BlockState>,
        points: List<CrystalBase>,
        occupants: List<Entity>,
        selfContext: CalcContext,
        mutablePos: BlockPos.MutableBlockPos,
        enemyBox: AABB
    ): List<ScoredAcPoint> {
        if (points.isEmpty()) return emptyList()
        val scored = ArrayList<ScoredAcPoint>(12)
        val selfHealth = player.health + player.absorptionAmount
        for (point in points) {
            if (!point.existing && !canPlaceCrystalSimulated(point.base, states, occupants)) continue
            val dmg = calcDamage(
                enemy, enemy.position(), enemyBox,
                point.crystalPos.x, point.crystalPos.y, point.crystalPos.z,
                mutablePos, true, states
            )
            if (dmg <= 0.0f) continue
            // Only compute self-damage raytrace for bases that actually deal target damage!
            val selfDmg = calcSelfDamageSimulated(selfContext, point.crystalPos, states, mutablePos)
            if (selfDmg > maxSelfDamage) continue
            if (antiSuicide && selfHealth - selfDmg <= 2.0f) continue
            scored.add(
                ScoredAcPoint(
                    base = point.base,
                    crystalPos = point.crystalPos,
                    existing = point.existing,
                    baseDamage = dmg,
                    selfDamage = selfDmg,
                    influenceBox = buildAcInfluenceBox(point.crystalPos, enemyBox)
                )
            )
        }
        scored.sortWith(compareByDescending<ScoredAcPoint> { it.baseDamage }.thenBy { it.selfDamage })
        return scored
    }

    private fun buildAcInfluenceBox(crystalPos: Vec3, enemyBox: AABB): AABB =
        AABB(crystalPos, crystalPos).minmax(enemyBox).inflate(0.5)

    private fun touchesAcPoint(point: ScoredAcPoint, positions: Collection<BlockPos>): Boolean {
        val up1 = point.base.above()
        val up2 = if (CombatSystem.oldVersion) point.base.above(2) else null
        val box = point.influenceBox
        for (pos in positions) {
            if (pos == up1 || (up2 != null && pos == up2)) return true
            if (pos.x + 1.0 > box.minX && pos.x < box.maxX
                && pos.y + 1.0 > box.minY && pos.y < box.maxY
                && pos.z + 1.0 > box.minZ && pos.z < box.maxZ
            ) return true
        }
        return false
    }

    private fun SafeClientEvent.canPlaceCrystalSimulated(
        base: BlockPos,
        states: Map<BlockPos, BlockState>,
        occupants: List<Entity>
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

        val box = AABB(
            base.x.toDouble(),
            base.y + 1.0,
            base.z.toDouble(),
            base.x + 1.0,
            base.y + if (CombatSystem.oldVersion) 3.0 else 2.0,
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

    private fun isDamageUsable(damage: Float, minRequired: Float, enemyHp: Float): Boolean =
        damage > 0.0f && (damage >= minRequired || damage >= enemyHp)

    private fun isDamagePreserved(
        before: Float,
        after: Float,
        minRequired: Float,
        enemyHp: Float,
        allowLoss: Float
    ): Boolean {
        if (!isDamageUsable(before, minRequired, enemyHp)) return true
        if (before >= enemyHp) return after >= enemyHp
        return after >= minRequired && after >= before - allowLoss
    }

    private fun SafeClientEvent.canPlaceBlock(
        pos: BlockPos,
        range: Double,
        states: Map<BlockPos, BlockState> = emptyMap(),
        ignoreCrystals: Boolean = false,
        ignoredEntityIds: Set<Int> = emptySet()
    ): Boolean {
        if (world.isOutsideBuildHeight(pos) || !world.worldBorder.isWithinBounds(pos)) return false
        if (!(states[pos] ?: world.getBlockState(pos)).canBeReplaced()) return false
        if (player.eyePosition.distanceToSqr(pos.toVec3dCenter()) > (range + 0.85).sq) return false
        return !hasBlockingEntity(pos, ignoreCrystals, ignoredEntityIds)
    }

    private fun SafeClientEvent.hasBlockingEntity(
        pos: BlockPos,
        ignoreCrystals: Boolean,
        ignoredEntityIds: Set<Int> = emptySet()
    ): Boolean {
        val box = AABB(pos)
        if (player.boundingBox.intersects(box)) return true
        return world.getEntities(null, box).any { entity ->
            entity.isAlive && !entity.isSpectator
                && entity !is ItemEntity && entity !is ExperienceOrb
                && entity.id !in ignoredEntityIds
                && (!ignoreCrystals || entity !is EndCrystal)
        }
    }

    private fun packXZ(x: Int, z: Int): Long = (x.toLong() shl 32) or (z.toLong() and 0xFFFF_FFFFL)

    private val SUPPORT_DIRECTIONS = arrayOf(
        Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP
    )

    private enum class AcceptResult {
        ALREADY_SOLID, ACCEPTED, FORBIDDEN, ENTITY_BLOCKED, ATTACK_CONFLICT, UNREACHABLE, BUDGET_EXCEEDED
    }

    private data class PerimeterCell(val pos: BlockPos, val outwardDirs: List<Direction>)

    private data class CrystalBase(val base: BlockPos, val crystalPos: Vec3, val existing: Boolean)

    private data class ScoredAcPoint(
        val base: BlockPos,
        val crystalPos: Vec3,
        val existing: Boolean,
        val baseDamage: Float,
        val selfDamage: Float,
        val influenceBox: AABB
    )

    private class AcChannel(
        val anchorDamage: Float,
        val minReq: Float,
        var currentBest: ScoredAcPoint,
        val viablePoints: List<ScoredAcPoint>
    )

    private data class PreservationCheck(
        val ok: Boolean,
        val nextAcBest: ScoredAcPoint? = null,
        val nextPostAcBest: ScoredAcPoint? = null
    ) {
        companion object {
            val FAILED = PreservationCheck(false)
        }
    }

    private data class PlanKey(
        val enemyId: Int,
        val minX8: Int,
        val minY8: Int,
        val minZ8: Int,
        val maxY8: Int,
        val playerBlockPos: BlockPos,
        val worldSeq: Int,
        val activeAcBase: BlockPos?,
        val mainMinePos: BlockPos?,
        val doubleMinePos: BlockPos?,
        val mode: Mode,
        val airPlace: Boolean,
        val maxExtraBlocks: Int,
        val extraOwnedCount: Int,
        val flags: Int
    )

    private data class TrapPlan(
        val placements: List<BlockPos>,
        val extraPositions: Set<BlockPos>,
        val containmentBlocks: Set<BlockPos>,
        val reservedAttackCells: Set<BlockPos>,
        val crystalBlockedPositions: Set<BlockPos>,
        val hardForbidden: Set<BlockPos>,
        val isTrapped: Boolean,
        val status: String
    )

    enum class Mode {
        Smart, Feet, Full
    }
}
