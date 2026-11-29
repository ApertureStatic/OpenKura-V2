package dev.dyzjct.kura.module.modules.combat

import net.minecraft.world.level.block.piston.PistonMath
import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.util.world.isOf
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.CrystalSetDeadEvent
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbarWithSetting
import dev.dyzjct.kura.manager.CombatManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.crystal.AutoCrystalLite
import dev.dyzjct.kura.module.modules.crystal.AutoCrystalLite.acceptsPushDamage
import dev.dyzjct.kura.module.modules.crystal.AutoCrystalLite.findCrystalClearPlan
import dev.dyzjct.kura.module.modules.crystal.AutoCrystalLite.requestHolePushCrystalClear
import dev.dyzjct.kura.module.modules.crystal.AutoCrystalLite.triggerHolePushPreAttack
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator.calcDamage
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.checkBreakRange
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.isReplaceable
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.module.modules.player.PacketMine.hookPos
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.util.combat.CalcContext
import dev.dyzjct.kura.util.combat.CrystalUtils
import dev.dyzjct.kura.util.combat.getTarget
import dev.dyzjct.kura.util.concurrent.onMainThread
import dev.dyzjct.kura.util.player.updateController
import dev.dyzjct.kura.util.world.BlockUtil.canSee
import dev.dyzjct.kura.util.world.getPlacementHit
import dev.dyzjct.kura.util.world.placeBlock
import dev.dyzjct.kura.util.world.FastRayTraceAction
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.piston.PistonBaseBlock
import net.minecraft.world.level.block.piston.PistonHeadBlock
import net.minecraft.world.level.block.RedstoneTorchBlock
import net.minecraft.world.level.block.RedstoneWallTorchBlock
import net.minecraft.world.level.block.SupportType
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.world.level.material.PushReaction
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.material.FluidState
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.SignalGetter
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.entity.ExperienceOrb
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.shapes.Shapes
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.minecraft.world.phys.shapes.VoxelShape
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

object HolePush : Module(
    name = "HolePush",
    description = "Predict piston pushes and compare crystal damage at the destination.",
    category = Category.COMBAT
) {
    private const val EPSILON = 1.0e-7
    private const val POSITION_TOLERANCE = 0.03
    private val checkDown by bsetting("CheckDown", false)
    private val maxPushes by isetting("MaxPushes", 2, 1, 2)
    private val delay by dsetting("Delay", 50.0, 0.0, 250.0)
    private val targetRange by dsetting("TargetRange", 8.0, 1.0, 12.0)
    private val placeRange by dsetting("PlaceRange", 6.0, 1.0, 8.0)
    private val attackRange by dsetting("AttackRange", 6.0, 1.0, 8.0)
    private val airPlace by bsetting("AirPlace", false)
    private val autoToggle by bsetting("AutoToggle", true)
    private val pushDelay by dsetting("PushDelay", 250.0, 0.0, 1000.0).isFalse { autoToggle }
    private val maxSelfDamage by fsetting("MaxSelfDamage", 12.0f, 0.0f, 36.0f)
    private val antiSuicide by bsetting("AntiSuicide", true)
    private val breakCrystal by bsetting("BreakCrystal", true)
    private val preAttack by bsetting("PreAttack", true)
    private val debug by bsetting("Debug", false)
    private var sessionWorld: ClientLevel? = null
    private var target: Player? = null
    @Volatile
    private var active: Plan? = null
    @Volatile
    private var clearing: Clearing? = null
    @Volatile
    private var activePushTarget: PushTarget? = null
    @Volatile
    private var reservedBlocks: Set<BlockPos> = emptySet()
    private var preview: Plan? = null
    private var tick = 0
    private var placedTick = 0
    private var placedAtMs = 0L
    private var stepIndex = 0
    private var nextCalcTick = 0
    private var nextActionAt = 0L
    private var failed: Pair<BlockPos, Direction>? = null
    private var retryTick = 0
    var pushDamage = 0.0f
        private set
    var pistonCrystalDamage = 0.0f
        private set

    init {
        safeEventListener<TickEvent.Post>(100) {
            if (!isEnabled) return@safeEventListener
            if (sessionWorld !== world) {
                reset()
                sessionWorld = world
            }
            tick++
            if (!player.isAlive || player.isSpectator) {
                reset()
                return@safeEventListener
            }
            clearing?.let {
                processClearing(it)
                return@safeEventListener
            }
            active?.let {
                observe(it)
                return@safeEventListener
            }
            if (CombatSystem.eating && player.isUsingItem || tick < nextCalcTick
                || System.currentTimeMillis() < nextActionAt) return@safeEventListener
            nextCalcTick = tick + 2
            preview = null
            pushDamage = 0.0f
            pistonCrystalDamage = 0.0f
            target = getTarget(targetRange)
            val enemy = target ?: return@safeEventListener
            if (resistantOverlap(enemy, enemy.boundingBox) <= EPSILON) return@safeEventListener
            if (yieldToPistonCrystal(enemy)) return@safeEventListener
            val piston = pistonItem()
            if (piston == null) {
                if (autoToggle) disable()
                return@safeEventListener
            }
            val plan = findBest(enemy, piston) ?: return@safeEventListener
            pushDamage = plan.damage.target
            preview = plan
            if (startStep(plan, 0, piston)) {
                if (debug) ChatUtil.sendMessage(
                    "[HolePush] path=%s, to=%s, AC=%.1f, pistonCrystal=%.1f, self=%.1f, cleared=%s, crystal=%s, blocked=%s".format(
                        plan.steps.joinToString(" -> ") { "${it.facing.name}/${if (isTorch(it.powerState)) "Torch" else "Block"}" },
                        feet(plan.steps.last().to), pushDamage, pistonCrystalDamage,
                        plan.damage.self, plan.cleared, plan.damage.crystal, plan.blocked))
            }
        }
        safeEventListener<CrystalSetDeadEvent> { event ->
            val state = clearing ?: return@safeEventListener
            if (!isEnabled) return@safeEventListener
            val deadIds = event.crystals.mapTo(HashSet()) { it.id }
            val relevant = deadIds.any { it in state.crystalIds } || event.crystals.any { crystal ->
                state.reservedBlocks.any { crystal.boundingBox.intersects(AABB(it)) }
            }
            if (!relevant) return@safeEventListener
            onMainThread {
                if (!isEnabled || !player.isAlive || player.isSpectator) return@onMainThread
                if (CombatSystem.eating && player.isUsingItem) return@onMainThread
                val current = clearing ?: return@onMainThread
                if (current !== state) return@onMainThread
                val enemy = target ?: run {
                    cancelClearing()
                    return@onMainThread
                }
                if (!enemy.isAlive || enemy.isRemoved || resistantOverlap(enemy, enemy.boundingBox) <= EPSILON
                    || yieldToPistonCrystal(enemy) || enemy.boundingBox != current.step.from
                ) {
                    cancelClearing()
                    return@onMainThread
                }
                val remaining = blockingCrystalsOf(current.step, ignoredIds = deadIds)
                if (remaining.isNotEmpty()) {
                    clearing = current.copy(crystalIds = remaining.mapTo(HashSet()) { it.id })
                    requestHolePushCrystalClear(remaining.first(), current.reservedBlocks, maxSelfDamage, antiSuicide)
                    return@onMainThread
                }
                clearing = null
                AutoCrystalLite.clearHolePushCrystalClear()
                if (build(current.step, current.piston, ignoredCrystalIds = deadIds)) {
                    activateStep(current.plan, current.stepIndex, enemy)
                } else {
                    reservedBlocks = emptySet()
                    activePushTarget = null
                    nextCalcTick = tick + 1
                }
            }
        }
        listener<ConnectionEvent.Disconnect> { reset() }
    }

    override fun onEnable() = reset()
    override fun onDisable() = reset()
    override fun getHudInfo(): String = "AC %.1f".format(pushDamage)

    internal val isWorking: Boolean get() = isEnabled && (active != null || clearing != null)

    internal fun activePreAttackTarget(): PushTarget? =
        if (isEnabled && preAttack && active != null) activePushTarget else null

    internal fun reservedPlacementBlocks(): Set<BlockPos> =
        if (isEnabled) reservedBlocks else emptySet()

    // PistonCrystal no longer ships in this build; keep the hook so the rest of the flow is unchanged.
    private fun SafeClientEvent.yieldToPistonCrystal(enemy: Player): Boolean {
        pistonCrystalDamage = 0.0f
        return false
    }

    private fun publishCombatState() {
        val target = activePushTarget
        CombatManager.holePush = if (isEnabled && (active != null || clearing != null || target != null || reservedBlocks.isNotEmpty())) {
            CombatManager.HolePushState(emptySet(), reservedBlocks, target?.asCombatTarget())
        } else {
            null
        }
    }

    private fun PushTarget.asCombatTarget(): CombatManager.PushTarget = CombatManager.PushTarget(
        enemy = enemy,
        destPos = destPos,
        destBox = destBox,
        fromBox = fromBox,
        states = states,
        piston = piston,
        head = head,
        facing = facing,
        placedAtMs = placedAtMs,
        preferredCrystalBase = preferredCrystalBase
    )

    private fun reset() {
        sessionWorld = null
        target = null
        active = null
        clearing = null
        activePushTarget = null
        reservedBlocks = emptySet()
        preview = null
        failed = null
        tick = 0
        placedTick = 0
        placedAtMs = 0L
        stepIndex = 0
        nextCalcTick = 0
        retryTick = 0
        nextActionAt = 0L
        pushDamage = 0.0f
        pistonCrystalDamage = 0.0f
        AutoCrystalLite.clearHolePushCrystalClear()
        CombatManager.holePush = null
    }

    // AutoWeb and HoleMiner query the same scored plan; probes never place blocks.
    @Suppress("UNUSED_PARAMETER")
    fun SafeClientEvent.doHolePush(targetPos: BlockPos, check: Boolean, test: Boolean = false): BlockPos? {
        if (!isEnabled) return null
        val enemy = target ?: return null
        if (enemy.blockPosition().above() != targetPos || !enemy.isAlive) return null
        if (resistantOverlap(enemy, enemy.boundingBox) <= EPSILON) return null
        if (yieldToPistonCrystal(enemy)) return null
        clearing?.let { return it.step.power }
        val plan = active ?: preview ?: return null
        if (active == null && feet(plan.from).distanceToSqr(enemy.position()) > 0.01) return null
        if (!test && active == null && System.currentTimeMillis() >= nextActionAt) {
            val piston = pistonItem() ?: return null
            if (!startStep(plan, 0, piston)) return null
        }
        return plan.steps[if (active == null) 0 else stepIndex].power
    }

    private fun SafeClientEvent.pistonItem(): Item? = when {
        spoofHotbarWithSetting(Items.PISTON, true) {} -> Items.PISTON
        spoofHotbarWithSetting(Items.STICKY_PISTON, true) {} -> Items.STICKY_PISTON
        else -> null
    }

    private fun SafeClientEvent.findBest(enemy: Player, piston: Item): Plan? {
        val from = enemy.boundingBox
        val originalOverlap = resistantOverlap(enemy, from)
        if (originalOverlap <= EPSILON) return null
        val points = crystalPoints()
        val occupants = world.entitiesForRendering().filter { it !== enemy && it.isAlive && !it.isSpectator }.toList()
        val selfContext = CombatManager.contextSelf ?: CalcContext(this, player, player.position())
        val selfDamages = HashMap<Pair<Vec3, Map<BlockPos, BlockState>>, Float>()
        val canPlaceCrystal = player.offhandItem.isOf(Items.END_CRYSTAL)
            || spoofHotbarWithSetting(Items.END_CRYSTAL, true) {}
        val targetDamages = HashMap<Triple<Vec3, Vec3, Map<BlockPos, BlockState>>, Float>()
        val clearableCrystals = HashMap<Int, Boolean>()
        val pistons = available(piston)
        val powers = powerItems().associateWith { available(it) }
        var best: Plan? = null

        fun affordable(route: List<Step>): Boolean = route.sumOf { it.pistonItems } <= pistons &&
            powers.all { (item, count) -> route.filter { it.powerItem == item }.sumOf { it.powerItems } <= count }

        fun evaluate(route: List<Step>, remainingOverlap: Double) {
            val last = route.last()
            val to = last.to
            // A stroke must make progress and reduce overlap with blast-resistant blocks.
            if (feet(to).distanceToSqr(feet(from)) <= EPSILON) return
            if (remainingOverlap >= originalOverlap - EPSILON) return
            val states = last.states
            val position = feet(to)
            val clearedCrystalIds = route.flatMapTo(HashSet()) { it.blockingCrystals }
            var score = Damage()
            val freed = HashSet<BlockPos>()
            for (point in points) {
                if (point.existing) {
                    if (point.entityId in clearedCrystalIds) continue
                } else {
                    if (!canPlaceCrystal) continue
                    val base = states[point.pos.below()] ?: world.getBlockState(point.pos.below())
                    if (!base.isOf(Blocks.OBSIDIAN) && !base.isOf(Blocks.BEDROCK)) continue
                    val space = states[point.pos] ?: world.getBlockState(point.pos)
                    if (space.isOf(Blocks.FIRE) || !space.isAir && !isReplaceable(space.block)
                        || CombatSystem.oldVersion && !(states[point.pos.above()] ?: world.getBlockState(point.pos.above())).isAir) continue
                    val box = AABB(point.pos).expandTowards(0.0, 1.0, 0.0)
                    if (box.intersects(to) || occupants.any {
                            !(it is EndCrystal && it.id in clearedCrystalIds) && it.boundingBox.intersects(box)
                        }
                    ) continue
                }
                val self = selfDamages.getOrPut(point.origin to states) { damage(selfContext, point.origin, states) }
                if (self > maxSelfDamage || antiSuicide && self + 1.0f >= player.health + player.absorptionAmount) continue
                val damage = targetDamages.getOrPut(Triple(position, point.origin, states)) {
                    calcDamage(enemy, position, to, point.origin.x, point.origin.y, point.origin.z,
                        BlockPos.MutableBlockPos(), true, states)
                }
                if (!point.existing && damage > 0.0f && AABB(point.pos).expandTowards(0.0, 1.0, 0.0).intersects(from)) freed.add(point.pos)
                if (!acceptsPushDamage(enemy, damage, self, point.existing)) continue
                if (damage > score.target || damage == score.target && self < score.self)
                    score = Damage(damage, self, point.pos.below())
            }
            val plan = Plan(route, score, remainingOverlap, freed.size,
                player.eyePosition.distanceToSqr(route.first().piston.toVec3dCenter()))
            if (best == null || better(plan, best!!)) best = plan
        }

        // Keep each stroke's virtual terrain: the first piston, head and power can obstruct the second.
        for (first in steps(enemy, from, piston, clearableCache = clearableCrystals)) {
            if (!affordable(listOf(first))) continue
            val firstOverlap = resistantOverlap(enemy, first.to, first.states)
            if (firstOverlap <= EPSILON) {
                // Stop pushing once the first stroke has already pushed the target out of blast-resistant blocks.
                evaluate(listOf(first), firstOverlap)
                continue
            }
            if (firstOverlap < originalOverlap - EPSILON) evaluate(listOf(first), firstOverlap)
            if (maxPushes < 2) continue
            for (second in steps(enemy, first.to, piston, first.states, setOf(first.piston), clearableCrystals)) {
                val route = listOf(first, second)
                if (!affordable(route)) continue
                val secondOverlap = resistantOverlap(enemy, second.to, second.states)
                if (secondOverlap < minOf(originalOverlap, firstOverlap) - EPSILON) evaluate(route, secondOverlap)
            }
        }
        return best
    }

    private fun SafeClientEvent.available(item: Item): Int {
        if (!spoofHotbarWithSetting(item, true) {}) return 0
        val slots = when (CombatSystem.switchMode.value) {
            CombatSystem.SwitchMode.None -> player.inventory.selectedSlot..player.inventory.selectedSlot
            CombatSystem.SwitchMode.Bypass -> 0..35
            else -> 0..8
        }
        return slots.sumOf { player.inventory.getItem(it).let { stack -> if (stack.isOf(item)) stack.count else 0 } }
    }

    private fun powerItems(): List<Item> = listOf(Items.REDSTONE_BLOCK, Items.REDSTONE_TORCH)

    private fun powerPositions(piston: BlockPos, facing: Direction, torch: Boolean): Set<BlockPos> = buildSet {
        for (side in Direction.entries) if (side != facing) add(piston.relative(side))
        if (torch) {
            // Quasi-connectivity checks the neighbours of the block above the piston.
            for (side in Direction.entries) if (side != Direction.DOWN) add(piston.above().relative(side))
            // A torch can also strongly power a solid block above it, which feeds the piston.
            for (side in Direction.entries) if (side != facing) add(piston.relative(side).below())
        }
        remove(piston)
        remove(piston.relative(facing))
    }

    private fun SafeClientEvent.steps(
        enemy: Player, from: AABB, material: Item, before: Map<BlockPos, BlockState> = emptyMap(),
        excluded: Set<BlockPos> = emptySet(),
        clearableCache: MutableMap<Int, Boolean> = HashMap()
    ): List<Step> = buildList {
        val inventory = powerItems().associateWith { available(it) > 0 }
        val allowCrystals = breakCrystal
        fun canClearAll(crystals: List<EndCrystal>): Boolean = crystals.all { crystal ->
            clearableCache.getOrPut(crystal.id) {
                findCrystalClearPlan(crystal, emptySet(), maxSelfDamage, antiSuicide) != null
            }
        }
        for (head in cells(from)) for (facing in Direction.Plane.HORIZONTAL) {
            val piston = head.relative(facing.opposite)
            if (piston in excluded || tick < retryTick && failed == (piston to facing) || !inRange(piston.toVec3dCenter())) continue
            val headState = before[head] ?: world.getBlockState(head)
            if (!headState.isAir && headState.pistonPushReaction != PushReaction.POPPED) continue
            val state = before[piston] ?: world.getBlockState(piston)
            val existing = state.block is PistonBaseBlock
            val pistonCrystals = if (existing) emptyList() else {
                if (!canBlock(piston, enemy, from, before, allowCrystals = allowCrystals)) continue
                if (allowCrystals) blockingCrystalsAt(piston) else emptyList()
            }
            if (pistonCrystals.isNotEmpty() && !canClearAll(pistonCrystals)) continue
            val base = if (existing) state else
                (if (material == Items.STICKY_PISTON) Blocks.STICKY_PISTON else Blocks.PISTON).defaultBlockState()
                    .setValue(PistonBaseBlock.FACING, facing)
            for ((item, available) in inventory) for (power in powerPositions(piston, facing, item == Items.REDSTONE_TORCH)) {
                val torch = item == Items.REDSTONE_TORCH
                val oldPower = before[power] ?: world.getBlockState(power)
                val reuse = if (torch) isTorch(oldPower) && oldPower.getValue(RedstoneTorchBlock.LIT) else oldPower.isOf(Blocks.REDSTONE_BLOCK)
                if (!inRange(power.toVec3dCenter()) || !reuse && (!available || !canBlock(power, enemy, from, before, allowCrystals = allowCrystals))) continue
                if (torch && !oldPower.fluidState.isEmpty) continue
                val powerCrystals = if (reuse || !allowCrystals) emptyList() else blockingCrystalsAt(power)
                if (powerCrystals.isNotEmpty() && !canClearAll(powerCrystals)) continue
                val down = power.below()
                val downState = before[down] ?: world.getBlockState(down)
                // Never place an obsidian helper under the power source; require a real floor instead.
                if (!reuse && checkDown && down != piston && downState.getCollisionShape(world, down).isEmpty) continue
                val powerFirst = !existing && placeHit(piston, states = before) == null
                // A torch has no collision shape and cannot substitute for a solid placement support.
                if (powerFirst && torch) continue
                val placing = before + if (powerFirst) emptyMap() else mapOf(piston to base)
                val options = if (reuse) listOf(oldPower to null) else if (torch) {
                    torchPlacements(power, placing)
                } else {
                    val hit = placeHit(power, states = placing) ?: continue
                    listOf(Blocks.REDSTONE_BLOCK.defaultBlockState() to hit)
                }
                val blockingIds = if (pistonCrystals.isEmpty() && powerCrystals.isEmpty()) {
                    emptySet()
                } else {
                    buildSet {
                        pistonCrystals.forEach { add(it.id) }
                        powerCrystals.forEach { add(it.id) }
                    }
                }
                for ((powerState, powerHit) in options) {
                    val ready = before + mapOf(piston to base, power to powerState)
                    val view = PowerView(world, ready)
                    if (!pistonPowered(view, piston, facing) || !stableTorches(view, ready)) continue
                    if (powerFirst && placeHit(piston, states = before + (power to powerState)) == null) continue
                    val after = ready + mapOf(
                        piston to base.setValue(PistonBaseBlock.EXTENDED, true),
                        head to Blocks.PISTON_HEAD.defaultBlockState().setValue(PistonHeadBlock.FACING, facing)
                    )
                    if (!stableTorches(PowerView(world, after), after)) continue
                    val to = simulate(enemy, from, piston, facing, power, ready) ?: continue
                    add(Step(piston, facing, power, powerFirst, from, to, after,
                        if (existing) 0 else 1, if (reuse) 0 else 1, powerState, powerHit, blockingIds))
                }
            }
        }
    }

    private fun isTorch(state: BlockState): Boolean =
        state.isOf(Blocks.REDSTONE_TORCH) || state.isOf(Blocks.REDSTONE_WALL_TORCH)

    private fun torchSide(state: BlockState): Direction =
        if (state.isOf(Blocks.REDSTONE_WALL_TORCH)) state.getValue(RedstoneWallTorchBlock.FACING).opposite else Direction.DOWN

    private fun torchSupported(view: PowerView, pos: BlockPos, state: BlockState): Boolean {
        val side = torchSide(state)
        val mount = pos.relative(side)
        val support = view.getBlockState(mount)
        return !support.canBeReplaced() && if (side == Direction.DOWN)
            support.isFaceSturdy(view, mount, Direction.UP, SupportType.CENTER)
        else support.isFaceSturdy(view, mount, side.opposite)
    }

    private fun stableTorches(view: PowerView, states: Map<BlockPos, BlockState>): Boolean = states.all { (pos, state) ->
        !isTorch(state) || state.getValue(RedstoneTorchBlock.LIT) && torchSupported(view, pos, state)
            && !view.hasSignal(pos.relative(torchSide(state)), torchSide(state))
    }

    private fun pistonPowered(view: PowerView, piston: BlockPos, facing: Direction): Boolean {
        for (side in Direction.entries)
            if (side != facing && view.hasSignal(piston.relative(side), side)) return true
        if (view.hasSignal(piston, Direction.DOWN)) return true
        for (side in Direction.entries)
            if (side != Direction.DOWN && view.hasSignal(piston.above().relative(side), side)) return true
        return false
    }

    private fun SafeClientEvent.torchPlacements(
        pos: BlockPos, states: Map<BlockPos, BlockState>
    ): List<Pair<BlockState, BlockHitResult>> = buildList {
        val view = PowerView(world, states)
        for (side in Direction.entries) {
            if (side == Direction.UP) continue
            val state = if (side == Direction.DOWN) Blocks.REDSTONE_TORCH.defaultBlockState() else
                Blocks.REDSTONE_WALL_TORCH.defaultBlockState().setValue(RedstoneWallTorchBlock.FACING, side.opposite)
            if (!torchSupported(view, pos, state)) continue
            val mount = pos.relative(side)
            val hit = mount.toVec3dCenter().add(Vec3.atLowerCornerOf(side.opposite.step).scale(0.5))
            if (inRange(hit)) add(state to BlockHitResult(hit, side.opposite, mount, false))
        }
    }

    // Vanilla redstone queries run against the planned blocks without modifying the client world.
    private class PowerView(private val world: BlockGetter, private val states: Map<BlockPos, BlockState>) : SignalGetter {
        override fun getBlockState(pos: BlockPos): BlockState = states[pos] ?: world.getBlockState(pos)
        override fun getFluidState(pos: BlockPos): FluidState = getBlockState(pos).fluidState
        override fun getBlockEntity(pos: BlockPos): BlockEntity? = if (pos in states) null else world.getBlockEntity(pos)
        override fun getHeight(): Int = world.height
        override fun getMinY(): Int = world.minY
    }

    private fun SafeClientEvent.resistantOverlap(
        enemy: Player, box: AABB, states: Map<BlockPos, BlockState> = emptyMap()
    ): Double {
        val contracted = box.deflate(1.0e-4)
        return cells(contracted).sumOf { pos ->
            val state = states[pos] ?: world.getBlockState(pos)
            if (!CrystalUtils.isResistant(state)) 0.0 else
                state.getCollisionShape(world, pos, CollisionContext.of(enemy)).toAabbs().sumOf {
                    overlap(contracted, it.move(pos))
                }
        }
    }

    private fun better(plan: Plan, best: Plan): Boolean {
        if (plan.cleared != best.cleared) return plan.cleared
        if (!plan.cleared && abs(plan.remainingOverlap - best.remainingOverlap) > EPSILON)
            return plan.remainingOverlap < best.remainingOverlap
        if ((plan.damage.target > 0.0f) != (best.damage.target > 0.0f)) return plan.damage.target > 0.0f
        if (plan.steps.size != best.steps.size) return plan.steps.size < best.steps.size
        if (abs(plan.damage.target - best.damage.target) > 0.5f) return plan.damage.target > best.damage.target
        if (plan.blocked != best.blocked) return !plan.blocked
        if (plan.damage.target != best.damage.target) return plan.damage.target > best.damage.target
        if (plan.damage.self != best.damage.self) return plan.damage.self < best.damage.self
        if (plan.freed != best.freed) return plan.freed > best.freed
        val cost = plan.steps.sumOf { it.pistonItems + it.powerItems }
        val bestCost = best.steps.sumOf { it.pistonItems + it.powerItems }
        if (cost != bestCost) return cost < bestCost
        return plan.distance < best.distance
    }

    private fun SafeClientEvent.damage(context: CalcContext, origin: Vec3, states: Map<BlockPos, BlockState>): Float {
        fun at(predict: Boolean) = context.calcDamage(origin, predict, BlockPos.MutableBlockPos()) { pos, state ->
            val planned = states[pos]
            when {
                !CrystalUtils.isResistant(planned ?: state) -> FastRayTraceAction.SKIP
                planned != null -> FastRayTraceAction.HIT
                else -> FastRayTraceAction.CALC
            }
        }
        return maxOf(at(false), at(true))
    }

    private fun SafeClientEvent.crystalInRange(base: BlockPos, origin: Vec3): Boolean =
        !world.isOutsideBuildHeight(base) && world.worldBorder.isWithinBounds(base)
            && player.position().distanceToSqr(origin) <= placeRange * placeRange
            && (!CombatSystem.oldVersion || player.position().distanceToSqr(base.toVec3dCenter()) <=
                CombatSystem.wallRange * CombatSystem.wallRange || canSee(base.x.toDouble(), base.y.toDouble(), base.z.toDouble()))

    private fun SafeClientEvent.crystalPoints(): List<CrystalPoint> = buildList {
        val radius = ceil(placeRange).toInt() + 1
        val center = player.blockPosition()
        for (base in BlockPos.betweenClosed(center.offset(-radius, -radius, -radius), center.offset(radius, radius, radius))) {
            val block = world.getBlockState(base).block
            if (block != Blocks.OBSIDIAN && block != Blocks.BEDROCK) continue
            val pos = base.above().immutable()
            val origin = Vec3(pos.x + 0.5, pos.y.toDouble(), pos.z + 0.5)
            if (crystalInRange(base, origin))
                add(CrystalPoint(pos, origin, false))
        }
        for (entity in world.entitiesForRendering()) {
            if (entity is EndCrystal && entity.isAlive
                && checkBreakRange(entity, attackRange.toFloat(), CombatSystem.oldVersion, CombatSystem.wallRange))
                add(CrystalPoint(entity.blockPosition(), entity.position(), true, entity.id))
        }
    }

    // KuraV3's two half-strokes: clip each 0.51 movement against terrain, entities and the border.
    private fun SafeClientEvent.simulate(
        enemy: Player, from: AABB, piston: BlockPos, facing: Direction, power: BlockPos,
        states: Map<BlockPos, BlockState> = emptyMap()
    ): AABB? {
        if (!facing.axis.isHorizontal || enemy.pistonPushReaction == PushReaction.IGNORE_ENTITY) return null
        val head = piston.relative(facing)
        if (world.isOutsideBuildHeight(piston) || world.isOutsideBuildHeight(head)
            || !world.worldBorder.isWithinBounds(piston) || !world.worldBorder.isWithinBounds(head)) return null
        val before = PowerView(world, states)
        val headState = before.getBlockState(head)
        if (!headState.isAir && headState.pistonPushReaction != PushReaction.POPPED) return null
        val state = before.getBlockState(piston)
        val base = if (state.block is PistonBaseBlock) {
            if (state.getValue(PistonBaseBlock.FACING) != facing || state.getValue(PistonBaseBlock.EXTENDED)) return null
            state
        } else {
            if (!state.canBeReplaced()) return null
            Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, facing)
        }
        val terrain = states + buildMap {
            put(piston, base.setValue(PistonBaseBlock.EXTENDED, true))
            put(power, states[power] ?: Blocks.REDSTONE_BLOCK.defaultBlockState())
            // Only this stroke's moving head is suppressed during piston entity movement.
            put(head, Blocks.AIR.defaultBlockState())
        }
        val view = PowerView(world, terrain)
        val parts = Blocks.PISTON_HEAD.defaultBlockState().setValue(PistonHeadBlock.FACING, facing)
            .getCollisionShape(view, head).toAabbs()
        val direction = Vec3.atLowerCornerOf(facing.step)
        var moved = from
        for (progress in doubleArrayOf(0.0, 0.5)) {
            var push = 0.0
            for (part in parts) {
                val swept = PistonMath.getMovementArea(part.move(Vec3.atLowerCornerOf(piston).add(direction.scale(progress))), facing, 0.5)
                if (!swept.intersects(moved)) continue
                push = maxOf(push, when (facing) {
                    Direction.EAST -> swept.maxX - moved.minX
                    Direction.WEST -> moved.maxX - swept.minX
                    Direction.SOUTH -> swept.maxZ - moved.minZ
                    Direction.NORTH -> moved.maxZ - swept.minZ
                    else -> 0.0
                })
            }
            if (push <= 0.0) continue
            var amount = minOf(push, 0.5) + 0.01
            val slowing = cells(moved).map { (if (progress == 0.0) before else view).getBlockState(it).block }
            amount *= when {
                Blocks.COBWEB in slowing -> 0.25
                Blocks.SWEET_BERRY_BUSH in slowing -> 0.8
                enemy.isInPowderSnow && Blocks.POWDER_SNOW in slowing -> 0.9
                else -> 1.0
            }
            val movement = direction.scale(amount)
            val area = moved.expandTowards(movement).inflate(1.0)
            val collisions = ArrayList<VoxelShape>()
            for (pos in cells(area)) {
                val shape = view.getBlockState(pos).getCollisionShape(view, pos, CollisionContext.of(enemy))
                if (!shape.isEmpty) collisions.add(shape.move(pos))
            }
            collisions.addAll(world.getEntityCollisions(enemy, moved.expandTowards(movement)))
            if (world.worldBorder.isInsideCloseToBorder(enemy, moved.expandTowards(movement))) collisions.add(world.worldBorder.collisionShape)
            val requested = if (facing.axis == Direction.Axis.X) movement.x else movement.z
            val allowed = Shapes.collide(facing.axis, moved, collisions, requested)
            if (allowed * allowed > EPSILON)
                moved = moved.move(if (facing.axis == Direction.Axis.X) allowed else 0.0, 0.0,
                    if (facing.axis == Direction.Axis.Z) allowed else 0.0)
        }
        if (parts.any { it.move(head).intersects(moved.deflate(EPSILON)) }) return null
        return moved.takeIf { feet(it).distanceToSqr(feet(from)) > EPSILON }
    }

    private fun SafeClientEvent.build(
        plan: Step,
        piston: Item,
        ignoredCrystalIds: Set<Int> = emptySet()
    ): Boolean {
        val enemy = target ?: return false
        if (resistantOverlap(enemy, enemy.boundingBox) <= EPSILON) return false
        if (yieldToPistonCrystal(enemy)) return false
        if (enemy.boundingBox != plan.from) return false
        val existing = world.getBlockState(plan.piston).block is PistonBaseBlock
        val currentPower = world.getBlockState(plan.power)
        val powered = currentPower == plan.powerState
        if (isTorch(plan.powerState) && !currentPower.fluidState.isEmpty) return false
        if (!existing && !canBlock(plan.piston, enemy, plan.from, emptyMap(), ignoredCrystalIds = ignoredCrystalIds)
            || !powered && !canBlock(plan.power, enemy, plan.from, emptyMap(), ignoredCrystalIds = ignoredCrystalIds)) return false
        val base = if (existing) world.getBlockState(plan.piston) else
            (if (piston == Items.STICKY_PISTON) Blocks.STICKY_PISTON else Blocks.PISTON).defaultBlockState()
                .setValue(PistonBaseBlock.FACING, plan.facing)
        if (existing && (base.getValue(PistonBaseBlock.FACING) != plan.facing || base.getValue(PistonBaseBlock.EXTENDED))) return false
        val ready = mapOf(plan.piston to base, plan.power to plan.powerState)
        val view = PowerView(world, ready)
        if (!pistonPowered(view, plan.piston, plan.facing) || !stableTorches(view, ready)) return false
        val extended = ready + mapOf(
            plan.piston to base.setValue(PistonBaseBlock.EXTENDED, true),
            plan.piston.relative(plan.facing) to Blocks.PISTON_HEAD.defaultBlockState().setValue(PistonHeadBlock.FACING, plan.facing)
        )
        if (!stableTorches(PowerView(world, extended), extended)) return false
        val reachable = simulate(enemy, enemy.boundingBox, plan.piston, plan.facing, plan.power, ready)
            ?: return false
        if (!sameBox(reachable, plan.to, EPSILON)) return false
        val pistonHit = if (existing) null else placeHit(plan.piston,
            states = if (plan.powerFirst) mapOf(plan.power to plan.powerState) else emptyMap()) ?: return false
        val powerHit = if (powered) null else if (isTorch(plan.powerState)) {
            torchPlacements(plan.power, mapOf(plan.piston to base)).firstOrNull {
                it.first == plan.powerState && it.second.blockPos == plan.powerHit?.blockPos && it.second.direction == plan.powerHit?.direction
            }?.second ?: return false
        } else placeHit(plan.power, states = if (plan.powerFirst) emptyMap() else mapOf(plan.piston to base)) ?: return false
        playerController.updateController()
        // Both interactions stay in one client tick; torch activation is confirmed by observe().
        if (plan.powerFirst && powerHit != null && !place(plan.powerItem, powerHit)) return false
        if (pistonHit != null && !place(piston, pistonHit, plan.facing)) return false
        if (!plan.powerFirst && powerHit != null && !place(plan.powerItem, powerHit)) return false
        return true
    }

    private fun SafeClientEvent.place(item: Item, hit: BlockHitResult, facing: Direction? = null): Boolean =
        placeBlock(item, hit, facing = facing)

    private fun SafeClientEvent.startStep(plan: Plan, stepIdx: Int, piston: Item): Boolean {
        val enemy = target ?: return false
        val step = plan.steps[stepIdx]
        val blockers = blockingCrystalsOf(step)
        if (blockers.isNotEmpty()) {
            if (!breakCrystal) return false
            val reserved = unplacedBlocksOf(step)
            val clearPlan = requestHolePushCrystalClear(blockers.first(), reserved, maxSelfDamage, antiSuicide)
                ?: return false
            clearing = Clearing(plan, piston, stepIdx, tick, blockers.mapTo(HashSet()) { it.id }, reserved)
            active = null
            activePushTarget = null
            reservedBlocks = reserved
            publishCombatState()
            if (debug) ChatUtil.sendMessage(
                "[HolePush] Clearing crystal via %s for step %d.".format(clearPlan::class.simpleName, stepIdx + 1)
            )
            return true
        }
        if (!build(step, piston)) return false
        activateStep(plan, stepIdx, enemy)
        return true
    }

    private fun SafeClientEvent.activateStep(plan: Plan, stepIdx: Int, enemy: Player) {
        val step = plan.steps[stepIdx]
        clearing = null
        AutoCrystalLite.clearHolePushCrystalClear()
        active = plan
        stepIndex = stepIdx
        placedTick = tick
        placedAtMs = System.currentTimeMillis()
        reservedBlocks = if (stepIdx + 1 < plan.steps.size) {
            unplacedBlocksOf(plan.steps[stepIdx + 1])
        } else {
            emptySet()
        }
        activePushTarget = if (preAttack) {
            PushTarget(
                enemy = enemy,
                destPos = feet(step.to),
                destBox = step.to,
                fromBox = step.from,
                states = HashMap(step.states),
                piston = step.piston,
                head = step.piston.relative(step.facing),
                facing = step.facing,
                placedAtMs = placedAtMs,
                preferredCrystalBase = if (stepIdx == plan.steps.lastIndex) plan.damage.crystal else null
            )
        } else {
            null
        }
        publishCombatState()
        if (preAttack) triggerHolePushPreAttack()
    }

    private fun SafeClientEvent.processClearing(state: Clearing) {
        val enemy = target
        if (enemy == null || !enemy.isAlive || enemy.isRemoved
            || player.distanceToSqr(enemy) > targetRange * targetRange
            || resistantOverlap(enemy, enemy.boundingBox) <= EPSILON
            || yieldToPistonCrystal(enemy)
            || enemy.boundingBox != state.step.from
        ) {
            cancelClearing()
            nextCalcTick = tick + 1
            return
        }
        if (CombatSystem.eating && player.isUsingItem) return
        val remaining = blockingCrystalsOf(state.step)
        if (remaining.isEmpty()) {
            clearing = null
            AutoCrystalLite.clearHolePushCrystalClear()
            if (build(state.step, state.piston)) {
                activateStep(state.plan, state.stepIndex, enemy)
            } else {
                reservedBlocks = emptySet()
                activePushTarget = null
                preview = null
                publishCombatState()
                nextCalcTick = tick + 1
            }
            return
        }
        if (tick - state.startedTick >= 15) {
            failed = state.step.piston to state.step.facing
            retryTick = tick + 20
            cancelClearing()
            nextActionAt = System.currentTimeMillis() + delay.toLong()
            if (debug) ChatUtil.sendMessage("[HolePush] Crystal clear timed out; recalculating.")
            return
        }
        val clearPlan = requestHolePushCrystalClear(remaining.first(), state.reservedBlocks, maxSelfDamage, antiSuicide)
        if (clearPlan == null) {
            cancelClearing()
            nextCalcTick = tick + 1
            return
        }
        clearing = state.copy(crystalIds = remaining.mapTo(HashSet()) { it.id })
    }

    private fun cancelClearing() {
        clearing = null
        activePushTarget = null
        reservedBlocks = emptySet()
        preview = null
        AutoCrystalLite.clearHolePushCrystalClear()
        CombatManager.holePush = null
    }

    private fun clearActive() {
        active = null
        activePushTarget = null
        reservedBlocks = emptySet()
        preview = null
        AutoCrystalLite.clearHolePushCrystalClear()
        CombatManager.holePush = null
    }

    private fun SafeClientEvent.observe(plan: Plan) {
        val enemy = target
        if (enemy == null || !enemy.isAlive || enemy.isRemoved
            || player.distanceToSqr(enemy) > targetRange * targetRange) {
            clearActive()
            return
        }
        val step = plan.steps[stepIndex]
        val state = world.getBlockState(step.piston)
        val extended = state.block is PistonBaseBlock && state.getValue(PistonBaseBlock.FACING) == step.facing && state.getValue(PistonBaseBlock.EXTENDED)
        val headPos = step.piston.relative(step.facing)
        val pushedOut = resistantOverlap(enemy, enemy.boundingBox) <= EPSILON
        val strokeDone = tick - placedTick >= 2 && extended && (
            sameBox(enemy.boundingBox, step.to, POSITION_TOLERANCE) ||
                tick - placedTick >= 3 && world.getBlockState(headPos).isOf(Blocks.PISTON_HEAD) &&
                feet(enemy.boundingBox).distanceToSqr(feet(step.from)) > EPSILON
            )
        if (pushedOut || strokeDone) {
            // Let the current stroke settle, then hand over before starting another push.
            if (!pushedOut && yieldToPistonCrystal(enemy)) {
                clearActive()
                pushDamage = 0.0f
                nextCalcTick = tick + 1
                return
            }
            if (!pushedOut && stepIndex + 1 < plan.steps.size) {
                val next = plan.steps[stepIndex + 1]
                val piston = pistonItem()
                val usedPistons = plan.steps.take(stepIndex + 1).map { it.piston }.toSet()
                // Recheck the next stroke against server-confirmed blocks and the target's actual position.
                val candidates = if (piston == null) emptyList() else
                    steps(enemy, enemy.boundingBox, piston, excluded = usedPistons)
                val confirmed = candidates.firstOrNull {
                    it.piston == next.piston && it.facing == next.facing && it.power == next.power &&
                        it.powerState == next.powerState &&
                        resistantOverlap(enemy, it.to, it.states) <= plan.remainingOverlap + EPSILON
                } ?: candidates.filter { resistantOverlap(enemy, it.to, it.states) <= EPSILON }
                    .minByOrNull { player.eyePosition.distanceToSqr(it.piston.toVec3dCenter()) }
                val nextPlan = if (confirmed == null) null else plan.copy(steps = plan.steps.take(stepIndex + 1) + confirmed)
                if (nextPlan == null || !startStep(nextPlan, stepIndex + 1, piston!!)) {
                    clearActive()
                    nextCalcTick = tick + 1
                    return
                }
                return
            }
            if (PacketMine.isEnabled) {
                val powerState = world.getBlockState(step.power)
                if (powerState.isOf(Blocks.REDSTONE_BLOCK) || isTorch(powerState)) hookPos(step.power)
            }
            clearActive()
            nextActionAt = System.currentTimeMillis() + maxOf(delay, if (autoToggle) 0.0 else pushDelay).toLong()
            if (autoToggle) disable()
        } else if (tick - placedTick >= 20) {
            failed = step.piston to step.facing
            retryTick = tick + 20
            clearActive()
            nextActionAt = System.currentTimeMillis() + delay.toLong()
            if (debug) ChatUtil.sendMessage("[HolePush] Push timed out; recalculating.")
        }
    }

    private fun SafeClientEvent.unplacedBlocksOf(step: Step): Set<BlockPos> = buildSet {
        val pistonState = world.getBlockState(step.piston)
        if (!(pistonState.block is PistonBaseBlock && pistonState.getValue(PistonBaseBlock.FACING) == step.facing && !pistonState.getValue(PistonBaseBlock.EXTENDED))) {
            add(step.piston.immutable())
        }
        if (world.getBlockState(step.power) != step.powerState) {
            add(step.power.immutable())
        }
    }

    private fun SafeClientEvent.blockingCrystalsAt(
        pos: BlockPos,
        ignoredIds: Set<Int> = emptySet()
    ): List<EndCrystal> = world.getEntities(null, AABB(pos)) {
        it is EndCrystal && it.isAlive && !it.isRemoved && it.id !in ignoredIds
    }.filterIsInstance<EndCrystal>()

    private fun SafeClientEvent.blockingCrystalsOf(
        step: Step,
        ignoredIds: Set<Int> = emptySet()
    ): List<EndCrystal> {
        val seen = HashSet<Int>()
        val result = ArrayList<EndCrystal>()
        for (pos in unplacedBlocksOf(step)) {
            for (crystal in blockingCrystalsAt(pos, ignoredIds)) {
                if (seen.add(crystal.id)) result.add(crystal)
            }
        }
        return result
    }

    private fun SafeClientEvent.canBlock(
        pos: BlockPos,
        enemy: Player,
        from: AABB,
        states: Map<BlockPos, BlockState>,
        allowCrystals: Boolean = false,
        ignoredCrystalIds: Set<Int> = emptySet()
    ): Boolean = !world.isOutsideBuildHeight(pos) && world.worldBorder.isWithinBounds(pos)
        && (states[pos] ?: world.getBlockState(pos)).canBeReplaced() && !AABB(pos).intersects(from)
        && world.getEntities(enemy, AABB(pos)).none {
            it !is ItemEntity && it !is ExperienceOrb && it.isAlive && !it.isSpectator
                && !(it is EndCrystal && (allowCrystals || it.id in ignoredCrystalIds))
        }

    private fun SafeClientEvent.inRange(pos: Vec3): Boolean =
        player.eyePosition.distanceToSqr(pos) <= placeRange * placeRange

    private fun SafeClientEvent.placeHit(
        pos: BlockPos, states: Map<BlockPos, BlockState> = emptyMap()
    ): BlockHitResult? = getPlacementHit(pos, airPlace, strictDirection = false, states = states)

    private fun cells(box: AABB): List<BlockPos> = buildList {
        for (x in floor(box.minX).toInt() until ceil(box.maxX).toInt())
            for (y in floor(box.minY).toInt() until ceil(box.maxY).toInt())
                for (z in floor(box.minZ).toInt() until ceil(box.maxZ).toInt()) add(BlockPos(x, y, z))
    }

    private fun sameBox(first: AABB, second: AABB, tolerance: Double): Boolean =
        abs(first.minX - second.minX) <= tolerance && abs(first.maxX - second.maxX) <= tolerance &&
            abs(first.minY - second.minY) <= tolerance && abs(first.maxY - second.maxY) <= tolerance &&
            abs(first.minZ - second.minZ) <= tolerance && abs(first.maxZ - second.maxZ) <= tolerance

    private fun feet(box: AABB): Vec3 = Vec3((box.minX + box.maxX) * 0.5, box.minY, (box.minZ + box.maxZ) * 0.5)

    private fun overlap(box: AABB, other: AABB): Double =
        (minOf(box.maxX, other.maxX) - maxOf(box.minX, other.minX)).coerceAtLeast(0.0) *
            (minOf(box.maxY, other.maxY) - maxOf(box.minY, other.minY)).coerceAtLeast(0.0) *
            (minOf(box.maxZ, other.maxZ) - maxOf(box.minZ, other.minZ)).coerceAtLeast(0.0)

    internal data class PushTarget(
        val enemy: Player,
        val destPos: Vec3,
        val destBox: AABB,
        val fromBox: AABB,
        val states: Map<BlockPos, BlockState>,
        val piston: BlockPos,
        val head: BlockPos,
        val facing: Direction,
        val placedAtMs: Long,
        val preferredCrystalBase: BlockPos?
    )

    private data class Clearing(
        val plan: Plan,
        val piston: Item,
        val stepIndex: Int,
        val startedTick: Int,
        val crystalIds: Set<Int>,
        val reservedBlocks: Set<BlockPos>
    ) {
        val step: Step get() = plan.steps[stepIndex]
    }

    private data class CrystalPoint(
        val pos: BlockPos, val origin: Vec3, val existing: Boolean, val entityId: Int = -1
    )
    private data class Damage(val target: Float = 0.0f, val self: Float = 0.0f, val crystal: BlockPos? = null)
    private data class Step(
        val piston: BlockPos, val facing: Direction, val power: BlockPos, val powerFirst: Boolean,
        val from: AABB, val to: AABB, val states: Map<BlockPos, BlockState>, val pistonItems: Int, val powerItems: Int,
        val powerState: BlockState = Blocks.REDSTONE_BLOCK.defaultBlockState(), val powerHit: BlockHitResult? = null,
        val blockingCrystals: Set<Int> = emptySet()
    ) {
        val powerItem: Item get() = if (powerState.isOf(Blocks.REDSTONE_BLOCK)) Items.REDSTONE_BLOCK else Items.REDSTONE_TORCH
        val blocked: Boolean get() = blockingCrystals.isNotEmpty()
    }
    private data class Plan(
        val steps: List<Step>, val damage: Damage, val remainingOverlap: Double, val freed: Int, val distance: Double
    ) {
        val from: AABB get() = steps.first().from
        val cleared: Boolean get() = remainingOverlap <= EPSILON
        val blocked: Boolean get() = steps.any { it.blocked }
    }
}
