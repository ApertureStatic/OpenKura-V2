package dev.dyzjct.kura.module.modules.misc

import dev.dyzjct.kura.util.world.isOf
import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.manager.RotationManager
import dev.dyzjct.kura.mixins.IClientPlayerInteractionManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.combat.PearlFucker
import dev.dyzjct.kura.util.player.RotationUtils
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.shapes.EntityCollisionContext
import net.minecraft.world.phys.shapes.CollisionContext
import net.minecraft.client.player.LocalPlayer
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.world.inventory.ContainerInput
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.core.Direction
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.ClipContext

/** Ryucha-style activation: aim, throw once, restore items and turn off in this call. */
object PearlClip : Module("PearlClip", category = Category.MISC,
    description = "Immediately throws one pearl toward a nearby edge, corner or crawl exit.") {
    /** 0.001° 的差，肉眼与命中判定都不受影响，只用来避免两个包的角度完全相同。 */
    private const val LOOK_NUDGE = 0.001f
    private val lookBetter by bsetting("Look Better", true)
    private val bedRock by bsetting("Bed Rock", false)
    private val blastResistantOnly by bsetting("Blast Resistant Only", false)
    private val range by dsetting("Range", 3.0, 1.5..PearlClipPlanner.MAX_LOCAL_RANGE, 0.1)

    private var lastReason = "Ready"
    private var activating = false

    override fun onEnable() {
        if (activating) return
        activating = true
        try {
            lastReason = activate()
        } catch (failure: RuntimeException) {
            lastReason = "Pearl use interrupted"
            Kura.logger.warn("PearlClip activation failed", failure)
        } finally {
            activating = false
            disable()
        }
    }

    override fun getHudInfo(): String = lastReason

    internal fun plannerOptions() = PearlClipPlanner.Options(
        preferLook = lookBetter,
        allowBedrock = bedRock,
        blastResistantOnly = blastResistantOnly,
        range = range
    )

    private fun activate(): String {
        val currentPlayer = mc.player ?: return "Player unavailable"
        val currentWorld = mc.level ?: return "Level unavailable"
        if (mc.gameMode == null || !currentPlayer.isAlive || currentPlayer.isSpectator ||
            !currentPlayer.connection.connection.isConnected) return "Player unavailable"
        val slot = findPearl(currentPlayer) ?: return "No available pearl"
        if (currentPlayer.cooldowns.isOnCooldown(currentPlayer.inventory.getItem(slot))) return "Pearl cooldown"

        // One synchronous search. No readiness timer, repeated tick search,
        // queued rotation callback or delayed throw after the activation ends.
        val plan = PearlClipPlanner.find(currentPlayer, currentWorld, plannerOptions()) ?: return "No nearby clip"
        return if (usePearl(currentPlayer, currentWorld, slot, plan)) "Thrown" else "Pearl could not be used"
    }

    internal fun findPearl(currentPlayer: LocalPlayer): Int? {
        fun pearl(slot: Int) = currentPlayer.inventory.getItem(slot).let { !it.isEmpty && it.isOf(Items.ENDER_PEARL) }
        val selected = currentPlayer.inventory.selectedSlot
        if (pearl(selected)) return selected
        if (pearl(40)) return 40
        for (slot in 0..8) if (pearl(slot)) return slot
        // Container slot numbers differ. Only backpack SWAP needs this guard;
        // the hotbar/offhand and client-only screens do not delay activation.
        if (currentPlayer.containerMenu === currentPlayer.inventoryMenu &&
            currentPlayer.inventoryMenu.carried.isEmpty) {
            for (slot in 9..35) if (pearl(slot)) return slot
        }
        return null
    }

    internal fun usePearl(currentPlayer: LocalPlayer, currentWorld: ClientLevel,
                         slot: Int, plan: PearlClipPlanner.Plan? = null): Boolean {
        val yaw = plan?.yaw ?: currentPlayer.yRot
        val pitch = plan?.pitch ?: currentPlayer.xRot
        val manager = mc.gameMode ?: return false
        fun syncSelectedSlot() = (manager as IClientPlayerInteractionManager).syncSelected()
        fun selectSlot(index: Int) {
            if (mc.player !== currentPlayer || index !in 0..8) return
            currentPlayer.inventory.selectedSlot = index
            syncSelectedSlot()
        }
        fun swapWithHotbar(index: Int, hotbar: Int): Boolean {
            if (mc.player !== currentPlayer || index !in 9..35 || hotbar !in 0..8 ||
                currentPlayer.containerMenu !== currentPlayer.inventoryMenu) return false
            manager.handleContainerInput(currentPlayer.inventoryMenu.containerId, index, hotbar, ContainerInput.SWAP, currentPlayer)
            return true
        }
        fun interact(hand: InteractionHand): Boolean {
            syncSelectedSlot()
            val stack = currentPlayer.getItemInHand(hand)
            if (stack.isEmpty || !stack.isOf(Items.ENDER_PEARL) ||
                currentPlayer.cooldowns.isOnCooldown(stack)) return false
            // 一律以相机 yaw 为基准取等价角：delta 永远 < 180°。
            // 用 continuousYaw（以上一次发包角度为基准）时，基准一旦是上一轮珍珠/静默旋转留下的值，
            // 就会发出偏离相机接近一整圈的 yaw，Grim 的 AimModulo360 正好抓这个。
            val previous = RotationUtils.serverRotation
            val cameraYaw = currentPlayer.yRot
            val restoreYaw = cameraYaw + Mth.wrapDegrees(previous.yaw - cameraYaw)
            val restorePitch = previous.pitch
            val packetYaw = cameraYaw + Mth.wrapDegrees(yaw - cameraYaw)
            var aimed = false
            var accepted = false
            try {
                return RotationManager.withoutRotation {
                    // Via strips item-use angles for older protocols. Send the server
                    // look first so the native pearl launch uses the planned direction.
                    // 与随后的 useItem 包差一个极小角度：两个包携带同一组 yaw/pitch 时，
                    // Grim 的 AimDuplicateLook（oldYaw==newYaw && oldPitch==newPitch）会直接判定重复。
                    currentPlayer.connection.send(ServerboundMovePlayerPacket.Rot(
                        packetYaw, pitch + LOOK_NUDGE, currentPlayer.onGround(), currentPlayer.horizontalCollision
                    ))
                    aimed = true
                    manager.startPrediction(currentWorld) { sequence ->
                        // The client-side prediction reads the entity rotation, so feed it
                        // the throw angles while the pearl spawns; the camera is restored
                        // immediately and the movement pipeline never observes the write.
                        val savedYaw = currentPlayer.yRot
                        val savedPitch = currentPlayer.xRot
                        currentPlayer.setYRot(yaw)
                        currentPlayer.setXRot(pitch)
                        val result = try {
                            stack.use(currentWorld, currentPlayer, hand)
                        } finally {
                            currentPlayer.setYRot(savedYaw)
                            currentPlayer.setXRot(savedPitch)
                        }
                        if (result is InteractionResult.Success) {
                            val transformed = result.heldItemTransformedTo()
                            if (transformed != null && transformed !== stack && mc.player === currentPlayer) {
                                currentPlayer.setItemInHand(hand, transformed)
                            }
                        }
                        accepted = result.consumesAction()
                        PearlFucker.ignoreTimer.reset()
                        ServerboundUseItemPacket(hand, sequence, packetYaw, pitch)
                    }
                    accepted
                }
            } finally {
                if (aimed && mc.player === currentPlayer && mc.level === currentWorld &&
                    currentPlayer.connection.connection.isConnected) {
                    // Restore the server angle without moving the camera or
                    // replacing another module's pending rotation request.
                    RotationManager.withoutRotation {
                        currentPlayer.connection.send(ServerboundMovePlayerPacket.Rot(
                            restoreYaw, restorePitch, currentPlayer.onGround(), currentPlayer.horizontalCollision
                        ))
                    }
                }
            }
        }

        if (slot == 40) return interact(InteractionHand.OFF_HAND)
        val selected = currentPlayer.inventory.selectedSlot
        if (slot in 0..8) {
            selectSlot(slot)
            return try { interact(InteractionHand.MAIN_HAND) } finally {
                selectSlot(selected)
            }
        }
        if (slot !in 9..35 || currentPlayer.containerMenu !== currentPlayer.inventoryMenu ||
            !currentPlayer.inventoryMenu.carried.isEmpty) return false
        val handler = currentPlayer.inventoryMenu
        syncSelectedSlot()
        val originalHand = currentPlayer.mainHandItem.copy()
        val originalPearls = currentPlayer.inventory.getItem(slot).copy()
        val consumedPearls = originalPearls.copy().apply { consume(1, currentPlayer) }
        if (!swapWithHotbar(slot, selected)) return false
        return try {
            interact(InteractionHand.MAIN_HAND)
        } finally {
            val held = currentPlayer.inventory.getItem(selected)
            if (mc.player === currentPlayer && currentPlayer.containerMenu === handler &&
                ItemStack.matches(currentPlayer.inventory.getItem(slot), originalHand) &&
                (ItemStack.matches(held, originalPearls) || ItemStack.matches(held, consumedPearls))) {
                swapWithHotbar(slot, selected)
            }
        }
    }
}

/** Read-only, local PearlClip search for the 1.21.1 thrown-projectile physics. */
internal object PearlClipPlanner {
    internal const val MAX_LOCAL_RANGE = 25.0
    internal const val MAX_VIEW_RANGE = 100.0
    private const val MAX_TICKS = 8
    private const val MAX_ESCAPE_RISE = 2.5
    private const val MIN_DEPTH = 0.015
    private const val EPSILON = 1.0e-5
    private const val MAX_COARSE_CANDIDATES = 1024
    private const val MAX_STABILITY_CANDIDATES = 64
    private const val MAX_TRAJECTORIES = 2048

    data class Options(
        val preferLook: Boolean = true,
        val allowBedrock: Boolean = false,
        val autoPitch: Boolean = true,
        val pitch: Float = 89f,
        val cornerAim: Boolean = true,
        val crawlEscape: Boolean = true,
        val range: Double = 3.0,
        val cornerAngle: Float = 65f,
        val blastResistantOnly: Boolean = false
    )

    enum class Kind { EDGE, CORNER, CRAWL_CORNER, CRAWL_ESCAPE }

    data class Plan(
        val target: BlockPos,
        val yaw: Float,
        val pitch: Float,
        val landing: Vec3,
        val flightTicks: Int,
        val score: Double,
        val kind: Kind = Kind.EDGE,
        val targets: List<BlockPos> = listOf(target),
        val sourceY: Double = landing.y,
        val sourcePosition: Vec3 = Vec3(landing.x, sourceY, landing.z),
        val exitPose: Pose = Pose.STANDING,
        val supportY: Double = sourceY,
        val sourceDepths: List<Double> = targets.map { 0.0 },
        val landingBounds: AABB = AABB(landing, landing).inflate(0.1),
        val options: Options = Options()
    )

    internal data class Impact(val position: Vec3, val ticks: Int)
    internal enum class Collision { CLEAR, BLOCK, REJECT }
    private data class Candidate(val plan: Plan, val depth: Double)
    private data class Route(val targets: List<BlockPos>, val kind: Kind, val yaws: List<Float>,
                             val anchors: List<Vec3> = emptyList(), val turn: Float = 180f,
                             val direct: Boolean = false)
    private data class Exit(val support: BlockPos, val area: Double, val top: Double, val pose: Pose)

    internal fun withinViewedRange(offset: Vec3, view: Vec3, range: Double = MAX_VIEW_RANGE): Boolean =
        range.isFinite() && range > 0.0 && offset.finite() && view.finite() &&
            offset.lengthSqr() in EPSILON..(range * range) &&
            view.dot(offset.normalize()) + EPSILON >= kotlin.math.cos(Math.toRadians(15.0))

    /** MCP: visible surfaces only, ordered by camera alignment before clip quality. */
    fun findViewed(player: LocalPlayer, world: ClientLevel, blastResistantOnly: Boolean = false,
                   range: Double = MAX_VIEW_RANGE): Plan? {
        if (!usablePlayer(player) || !player.yRot.isFinite() || !player.xRot.isFinite() || !range.isFinite()) return null
        val options = Options(preferLook = true, range = range.coerceIn(1.0, MAX_VIEW_RANGE),
            blastResistantOnly = blastResistantOnly)
        val scene = Scene(player, world, options, true)
        val origin = Vec3(player.x, player.eyeY - 0.1f, player.z)
        val eye = player.eyePosition
        val view = Vec3.directionFromRotation(player.xRot, player.yRot)
        val right = Vec3.directionFromRotation(0f, player.yRot + 90f)
        val up = right.cross(view).normalize()
        val hits = LinkedHashMap<BlockPos, BlockHitResult>()
        fun trace(direction: Vec3) {
            val hit = world.clip(ClipContext(eye, eye.add(direction.scale(options.range)),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.of(player)))
            if (hit.type == HitResult.Type.BLOCK) hits.putIfAbsent(hit.blockPos.immutable(), hit)
        }
        fun choose(hit: BlockHitResult): Plan? {
            if (!scene.hasBudget) return null
            if (blastResistantOnly && !isResistant(world.getBlockState(hit.blockPos))) return null
            val normal = Vec3(hit.direction.stepX.toDouble(), hit.direction.stepY.toDouble(), hit.direction.stepZ.toDouble())
            val anchors = listOf(hit.location.add(normal.scale(0.2)),
                Vec3(hit.location.x, hit.blockPos.y + 0.04, hit.location.z),
                Vec3(hit.blockPos.x + 0.5, hit.blockPos.y + 0.04, hit.blockPos.z + 0.5))
            val aims = anchors.flatMap { PearlClipAngles.toward(origin, it, 120, 120).take(12) }
                .distinctBy { (it.yaw * 100).toInt() to (it.pitch * 100).toInt() }
            val plans = aims.mapNotNull { aim -> scene.viewedPlan(hit, aim.yaw, aim.pitch, view) }
                .sortedByDescending { it.score }
            for (plan in plans.take(8)) {
                val divergence = 0.0172275 * 1.5
                var stable = true
                scatter@ for (x in listOf(-1.0, 1.0)) for (y in listOf(-1.0, 1.0)) for (z in listOf(-1.0, 1.0)) {
                    val sample = scene.viewedPlan(hit, plan.yaw, plan.pitch, view, Vec3(x, y, z).scale(divergence))
                    if (sample == null || plan.score >= 100000.0 && sample.score < 100000.0) {
                        stable = false
                        break@scatter
                    }
                }
                if (stable) return plan
            }
            return null
        }
        trace(view)
        // A usable crosshair hit has the highest view priority; only fan out
        // through the remaining cone when its complete stability check fails.
        val centered = hits.values.firstOrNull()
        centered?.let { choose(it)?.let { plan -> return plan } }
        for (angle in 3..15 step 3) for (index in 0 until 24) {
            val radians = Math.toRadians(angle.toDouble())
            val around = index * Math.PI / 12.0
            trace(view.scale(kotlin.math.cos(radians)).add(
                right.scale(kotlin.math.sin(radians) * kotlin.math.cos(around))).add(
                up.scale(kotlin.math.sin(radians) * kotlin.math.sin(around))).normalize())
        }
        val ordered = hits.values.filter { it !== centered }.sortedByDescending { view.dot(it.location.subtract(eye).normalize()) }
        for (hit in ordered) {
            if (!scene.hasBudget) break
            choose(hit)?.let { return it }
        }
        return null
    }

    /**
     * Searches local wall clips, trying viewed faces and corners first.
     * Every mode shares a finite trajectory budget, including launch scatter.
     * The search never moves the player or creates a projectile entity.
     */
    fun find(player: LocalPlayer, world: ClientLevel, options: Options): Plan? {
        if (!usablePlayer(player) || !options.pitch.isFinite() || !options.range.isFinite() ||
            !options.cornerAngle.isFinite()) return null
        val scene = Scene(player, world, options)
        if (options.crawlEscape && player.pose == Pose.SWIMMING) {
            // Clipping into an upper corner does not require an empty exit
            // behind it. Keep that operation separate from a clear crawl exit.
            if (options.cornerAim) {
                val corners = scene.upperCorners()
                val (facing, others) = corners.partition {
                    options.preferLook && it.turn <= options.cornerAngle.coerceIn(15f, 180f)
                }
                val floor = scene.remainingBudget - 768
                for (group in listOf(facing, others)) {
                    if (group.isEmpty()) continue
                    val routes = group.map { corner ->
                        Route(corner.targets, Kind.CRAWL_CORNER,
                            listOf(corner.yaw, corner.yaw - 1.5f, corner.yaw + 1.5f),
                            listOf(corner.point), corner.turn)
                    }
                    // A usable viewed corner always wins over a deeper corner
                    // behind the player; other quadrants remain a fallback.
                    val budget = if (group === facing && others.isNotEmpty()) 512
                        else scene.remainingBudget - floor
                    search(scene, routes, options.autoPitch, budget)?.let { return it }
                }
                scene.upperCornerAim(corners)?.let { return it }
            }
            // A higher supported crawl passage or a level opening that permits
            // crouching/standing is useful too. Never count an eye-height bump.
            val route = Route(emptyList(), Kind.CRAWL_ESCAPE, scene.escapeYaws())
            search(scene, listOf(route), options.autoPitch, scene.remainingBudget - 640)?.let { return it }
        }
        // Touching a wall or junction takes priority over camera-facing routes.
        // Search the immediate neighborhood before scanning the complete range.
        val nearby = scene.targets(2)
        val contactRoutes = scene.contactRoutes(nearby)
        val contactFloor = scene.remainingBudget - 1024
        for ((index, route) in contactRoutes.withIndex()) {
            val budget = min(512, (scene.remainingBudget - contactFloor) / (contactRoutes.size - index))
            search(scene, listOf(route), options.autoPitch, budget)?.let { return it }
        }
        val targets = if (options.range <= 2.0) nearby else scene.targets()
        if (options.preferLook && player.xRot < -20f) {
            scene.viewFallback()?.let { return it }
        }
        if (targets.isEmpty()) return scene.viewFallback()

        val routes = buildList {
            if (options.cornerAim) for (corner in scene.corners(targets)) {
                add(Route(corner.targets, Kind.CORNER,
                    listOf(corner.yaw, corner.yaw - 1.5f, corner.yaw + 1.5f),
                    listOf(corner.point), corner.turn))
            }
            for (target in targets) add(Route(listOf(target), Kind.EDGE, scene.yaws(target),
                turn = scene.viewTurn(target)))
        }
        if (!options.preferLook) return search(scene, routes, options.autoPitch) ?: scene.viewFallback()
        val (facing, others) = routes.partition {
            it.turn <= options.cornerAngle.coerceIn(15f, 180f)
        }
        if (facing.isNotEmpty()) {
            val closest = facing.minOf { it.turn }
            val (aligned, remaining) = facing.partition { it.turn <= closest + 15f }
            val reserve = if (others.isEmpty()) 0 else 512
            search(scene, aligned, options.autoPitch,
                if (remaining.isEmpty()) scene.remainingBudget - reserve else 640)?.let { return it }
            if (remaining.isNotEmpty()) {
                search(scene, remaining, options.autoPitch, scene.remainingBudget - reserve)?.let { return it }
            }
        }
        return search(scene, others, options.autoPitch) ?: scene.viewFallback()
    }

    private fun search(scene: Scene, routes: List<Route>, refine: Boolean,
                       requestedBudget: Int = scene.remainingBudget): Plan? {
        val budget = min(requestedBudget, scene.remainingBudget)
        if (budget < 9) return null
        val floor = scene.remainingBudget - budget
        val validationReserve = min(128, max(8, budget / 4))
        val coarseLimit = min(MAX_COARSE_CANDIDATES, budget - validationReserve - min(144, budget / 6))
        val candidates = ArrayList<Candidate>()
        var evaluated = 0
        val angles = routes.map { scene.angles(it).iterator() }
        // Round-robin targets: a complex first block cannot consume the entire
        // coarse budget before a useful later shape or wall is considered.
        search@ while (evaluated < coarseLimit && angles.any { it.hasNext() }) for ((routeIndex, route) in routes.withIndex()) {
            val iterator = angles[routeIndex]
            if (!iterator.hasNext()) continue
            val angle = iterator.next()
            if (evaluated++ >= coarseLimit || !scene.hasBudget) break@search
            scene.evaluate(route.targets, route.kind, angle.yaw, angle.pitch)?.let(candidates::add)
        }
        if (candidates.isEmpty()) return null

        // Coarse candidates seed a small local refinement. A discrete tick can
        // turn a tiny angular change into a different teleport, so refine by
        // simulating the actual collisions rather than interpolating landings.
        if (refine) {
            val seeds = diverse(candidates, 12)
            refine@ for (seed in seeds) {
                for (yawOffset in listOf(-1.5f, 0f, 1.5f)) {
                    for (pitchOffset in listOf(-1f, -0.5f, 0.5f, 1f)) {
                        if (scene.remainingBudget <= floor + validationReserve) break@refine
                        scene.evaluate(
                            seed.plan.targets, seed.plan.kind, seed.plan.yaw + yawOffset,
                            (seed.plan.pitch + pitchOffset).coerceIn(-89.5f, 89.5f)
                        )?.let(candidates::add)
                    }
                }
            }
        }

        // The server chooses the random launch divergence. Verify representative
        // perturbations, then rank by the weakest remaining overlap. This is a
        // stability check, not a promise about every possible random outcome.
        val stable = ArrayList<Plan>()
        for (candidate in diverse(candidates, MAX_STABILITY_CANDIDATES)) {
            if (scene.remainingBudget < floor + 8) break
            scene.stablePlan(candidate)?.let(stable::add)
            if (stable.size >= 8) break
        }
        return stable.maxByOrNull { it.score }
            ?: if (routes.all { it.kind == Kind.CRAWL_CORNER }) candidates.maxByOrNull { it.plan.score }?.plan else null
    }

    /** Visit different landing regions before spending every check on one angular cluster. */
    private fun diverse(candidates: List<Candidate>, limit: Int): List<Candidate> {
        val groups = candidates.sortedByDescending { it.plan.score }.groupBy { candidate ->
            val p = candidate.plan
            listOf(p.kind, p.targets, p.flightTicks, Mth.floor(p.landing.x * 4),
                Mth.floor(p.landing.y * 4), Mth.floor(p.landing.z * 4))
        }.values.toList()
        val result = ArrayList<Candidate>()
        for (index in 0 until (groups.maxOfOrNull { it.size } ?: 0)) for (group in groups) {
            group.getOrNull(index)?.let(result::add)
            if (result.size >= limit) return result
        }
        return result
    }

    /** Rechecks the exact rotation against the current player, entities and blocks. */
    fun validate(player: LocalPlayer, world: ClientLevel, plan: Plan, options: Options): Plan? {
        if (!usablePlayer(player) || !plan.yaw.isFinite() || !plan.pitch.isFinite()) return null
        val scene = Scene(player, world, options)
        if (plan.kind == Kind.CRAWL_CORNER) {
            if (!options.crawlEscape || !options.cornerAim || player.pose != Pose.SWIMMING ||
                scene.upperCorners().none { it.targets.toSet() == plan.targets.toSet() }) return null
        } else if (plan.kind == Kind.CRAWL_ESCAPE) {
            if (!options.crawlEscape || player.pose != Pose.SWIMMING) return null
        } else {
            if (plan.targets.any { !scene.isTarget(it) }) return null
            if (plan.kind == Kind.CORNER && (!options.cornerAim ||
                scene.corners(plan.targets)
                    .none { it.targets.toSet() == plan.targets.toSet() })) return null
        }
        if (!options.autoPitch && abs(plan.pitch - options.pitch.coerceIn(-90f, 90f)) > 0.001f) return null
        return scene.evaluate(plan.targets, plan.kind, plan.yaw, plan.pitch.coerceIn(-90f, 90f))?.let(scene::stablePlan)
    }

    /** Evaluate the actual applied teleport using the selected operation's success condition. */
    fun isConfirmed(player: LocalPlayer, world: ClientLevel, plan: Plan): Boolean {
        if (plan.kind == Kind.CRAWL_CORNER) return Scene(player, world, plan.options).confirmedUpperClip(plan)
        if (plan.kind != Kind.CRAWL_ESCAPE) {
            if (player.position().subtract(plan.sourcePosition).horizontalDistanceSqr() <= 0.0001) return false
            return Scene(player, world, plan.options).confirmedClip(plan)
        }
        if (player.position().subtract(plan.sourcePosition).horizontalDistanceSqr() >
            plan.options.range.coerceIn(1.5, MAX_LOCAL_RANGE).let { it * it }) return false
        val exit = Scene(player, world, plan.options).exitClearance(player.position(), plan.sourceY - 0.05) ?: return false
        return usefulExit(plan.sourcePosition, player.position(), exit) &&
            (plan.supportY < plan.sourceY + 0.2 || exit.top >= plan.sourceY + 0.2)
    }

    private fun usefulExit(source: Vec3, landing: Vec3, exit: Exit): Boolean =
        landing.subtract(source).horizontalDistanceSqr() >= 0.16 &&
            landing.y - source.y in -0.05..MAX_ESCAPE_RISE && exit.top >= source.y - 0.05 &&
            (exit.top >= source.y + 0.2 || exit.pose != Pose.SWIMMING)

    fun isClipped(player: LocalPlayer, world: ClientLevel, target: BlockPos): Boolean =
        clipDepth(player.boundingBox, world.getBlockState(target)
            .getCollisionShape(world, target, CollisionContext.of(player)).toAabbs()
            .map { it.move(target) }) > 0.005

    private fun usablePlayer(player: LocalPlayer): Boolean =
        player.isAlive && !player.isSpectator && !player.isPassenger() &&
            !player.isInWater && !player.isInLava && !player.isFallFlying &&
            player.position().finite() && player.deltaMovement.finite()

    private class Scene(
        val player: LocalPlayer,
        val world: ClientLevel,
        val options: Options,
        private val viewed: Boolean = false
    ) {
        private val states = Long2ObjectOpenHashMap<BlockState>()
        private val boxes = Long2ObjectOpenHashMap<List<AABB>>()
        private val sourceDepths = Long2DoubleOpenHashMap().apply { defaultReturnValue(Double.NaN) }
        private val impacts = HashMap<Vec3, Long2ObjectOpenHashMap<Impact?>>()
        private val scannedTargets = ArrayList<BlockPos>()
        private var scannedRadius = -1
        private val origin = Vec3(player.x, player.eyeY - 0.1f, player.z)
        private val playerBox = player.boundingBox
        private val shapeContext = CollisionContext.of(player)
        private val range = options.range.coerceIn(1.5, MAX_LOCAL_RANGE)
        private val flightTicks = max(MAX_TICKS, Mth.ceil(range / 1.5) + 4)
        private var remainingTrajectories = MAX_TRAJECTORIES
        val hasBudget: Boolean get() = remainingTrajectories > 0
        val remainingBudget: Int get() = remainingTrajectories

        fun viewedPlan(target: BlockHitResult, yaw: Float, pitch: Float, view: Vec3,
                       noise: Vec3 = Vec3.ZERO): Plan? {
            if (!hasBudget) return null
            remainingTrajectories--
            val impact = impact(yaw, pitch, noise) ?: return null
            val offset = impact.position.subtract(player.eyePosition)
            if (!withinViewedRange(offset, view, options.range) ||
                impact.position.distanceToSqr(target.location) > 4.0) return null
            val landed = playerBox.move(impact.position.subtract(player.position())).deflate(EPSILON)
            if (!world.worldBorder.isWithinBounds(landed) || !loaded(landed.inflate(0.6)) ||
                world.getEntities(player, landed) { !it.isSpectator && it.canBeHitByProjectile() }.isNotEmpty()) return null
            val occupied = positions(landed).map { it.immutable() }
            if (occupied.any { hazardous(state(it)) || state(it).isOf(Blocks.BEDROCK) &&
                    boxes(it).any { box -> box.intersects(landed) } }) return null
            val clipped = occupied.filter { clipDepth(landed, boxes(it)) > MIN_DEPTH }
            if (options.blastResistantOnly && clipped.any { !isResistant(state(it)) }) return null
            if (clipped.isEmpty() && exitClearance(impact.position, impact.position.y - 0.6) == null) return null
            val obsidianCount = clipped.count { it.y == player.blockPosition().y && state(it).isOf(Blocks.OBSIDIAN) }
            val depth = clipped.sumOf { clipDepth(landed, boxes(it)) }
            return Plan(target.blockPos.immutable(), yaw, pitch, impact.position, impact.ticks,
                (if (clipped.isNotEmpty()) 100000.0 else 0.0) + obsidianCount * 10000.0 + depth * 100.0 -
                    impact.position.distanceToSqr(target.location),
                targets = clipped.ifEmpty { listOf(target.blockPos.immutable()) },
                sourceY = player.y, sourcePosition = player.position(), exitPose = player.pose, options = options)
        }

        fun targets(radius: Int = Mth.ceil(range)): List<BlockPos> {
            val base = player.blockPosition()
            val limit = min(radius, Mth.ceil(range))
            for (dx in -limit..limit) for (dz in -limit..limit) {
                if (abs(dx) <= scannedRadius && abs(dz) <= scannedRadius) continue
                val x = (base.x + dx).toDouble()
                val z = (base.z + dz).toDouble()
                val gapX = player.x - player.x.coerceIn(x, x + 1.0)
                val gapZ = player.z - player.z.coerceIn(z, z + 1.0)
                if (gapX * gapX + gapZ * gapZ > range * range) continue
                for (dy in -1..1) {
                    val target = base.offset(dx, dy, dz)
                    if (isTarget(target)) scannedTargets.add(target)
                }
            }
            scannedRadius = max(scannedRadius, limit)
            // An expanded search only scans the new outer ring. Coordinate
            // tie-breakers preserve the original full-scan visitation order.
            return scannedTargets.sortedWith(compareBy<BlockPos> { horizontalDistanceSquared(player.position(), AABB(it)) }
                .thenBy { it.x }.thenBy { it.z }.thenBy { it.y }).take(32)
        }

        fun targetBoxes(targets: List<BlockPos>): Map<BlockPos, List<AABB>> = targets.associateWith(::boxes)

        fun viewTurn(target: BlockPos): Float = boxes(target).minOfOrNull { box ->
            val x = player.x.coerceIn(box.minX, box.maxX)
            val z = player.z.coerceIn(box.minZ, box.maxZ)
            val yaw = Math.toDegrees(atan2(z - player.z, x - player.x)).toFloat() - 90f
            abs(Mth.wrapDegrees(yaw - player.yRot))
        } ?: 180f

        fun corners(targets: List<BlockPos>) = PearlClipCorners.find(player.position(), player.yRot,
            targetBoxes(targets), range + player.bbWidth * 0.5,
            if (options.preferLook) options.cornerAngle.coerceIn(15f, 180f) else 180f)

        fun contactRoutes(targets: List<BlockPos>): List<Route> {
            val touching = targets.filter { target -> boxes(target).any { box ->
                box.maxY > player.y + 0.2 && box.minY < player.y + 1.0 &&
                    box.maxX >= playerBox.minX - 0.04 && box.minX <= playerBox.maxX + 0.04 &&
                    box.maxZ >= playerBox.minZ - 0.04 && box.minZ <= playerBox.maxZ + 0.04 &&
                    clipDepth(playerBox, listOf(box)) <= MIN_DEPTH
            } }
            val corners = if (options.cornerAim) PearlClipCorners.find(player.position(), player.yRot,
                targetBoxes(touching), range + player.bbWidth * 0.5, 180f).filter {
                abs(it.point.x - player.x) <= player.bbWidth * 0.5 + 0.04 &&
                    abs(it.point.z - player.z) <= player.bbWidth * 0.5 + 0.04
            }.sortedBy { it.distance } else emptyList()
            return (corners.map { corner ->
                Route(corner.targets, Kind.CORNER, listOf(corner.yaw), listOf(corner.point), direct = true)
            } + touching.sortedBy { target ->
                boxes(target).minOf { horizontalDistanceSquared(player.position(), it) }
            }.map { target ->
                val box = boxes(target).minBy { horizontalDistanceSquared(player.position(), it) }
                val point = Vec3(player.x.coerceIn(box.minX, box.maxX), player.y,
                    player.z.coerceIn(box.minZ, box.maxZ))
                val yaw = Math.toDegrees(atan2(point.z - player.z, point.x - player.x)).toFloat() - 90f
                Route(listOf(target), Kind.EDGE, listOf(yaw), listOf(point), direct = true)
            }).take(4)
        }

        fun upperCorners(): List<PearlClipCorners.Corner> {
            val base = player.blockPosition()
            val radius = Mth.ceil(range)
            val upper = LinkedHashMap<BlockPos, List<AABB>>()
            for (dx in -radius..radius) for (dz in -radius..radius) for (dy in 0..3) {
                val pos = base.offset(dx, dy, dz)
                if (!loaded(AABB(pos)) || hazardous(state(pos)) ||
                    options.blastResistantOnly && !isResistant(state(pos)) ||
                    !options.allowBedrock && state(pos).isOf(Blocks.BEDROCK)) continue
                val shapes = boxes(pos).filter {
                    it.maxY > playerBox.maxY + 0.05 && it.minY <= player.y + MAX_ESCAPE_RISE &&
                        horizontalDistanceSquared(player.position(), it) <= range * range
                }
                if (shapes.isNotEmpty()) upper[pos] = shapes
            }
            val corners = PearlClipCorners.findAbove(player.position(), player.yRot, upper,
                range + player.bbWidth * 0.5, MAX_ESCAPE_RISE)
            return (if (options.preferLook) corners else corners.sortedWith(
                compareBy<PearlClipCorners.Corner> { it.distance }.thenBy { it.turn })).take(8)
        }

        /** Last crawl-corner attempt: keep the throw aimed into the junction. */
        fun upperCornerAim(corners: List<PearlClipCorners.Corner>): Plan? {
            for (corner in corners) {
                val aims = PearlClipAngles.toward(origin, corner.point.add(0.0, 0.2, 0.0), flightTicks - 1, flightTicks - 1)
                for (aim in aims) {
                    if (!hasBudget) return null
                    if (aim.pitch >= 0f) continue
                    remainingTrajectories--
                    val velocity = launchVelocity(corner.yaw, aim.pitch, Vec3.ZERO, player.onGround())
                    val impact = simulate(origin, velocity, flightTicks, flightTicks) { from, to -> collision(from, to, range) } ?: continue
                    if (impact.position.y < player.y + 0.2 ||
                        impact.position.distanceToSqr(corner.point) > 1.0) continue
                    return Plan(corner.targets.first(), corner.yaw, aim.pitch, impact.position,
                        impact.ticks, -1.0, Kind.CRAWL_CORNER, corner.targets,
                        player.y, player.position(), Pose.SWIMMING,
                        sourceDepths = corner.targets.map { clipDepth(playerBox, boxes(it)) }, options = options)
                }
            }
            return null
        }

        /** Roof/ledge corners in all quadrants, plus the view and the eight compass headings. */
        fun escapeYaws(): List<Float> {
            val result = LinkedHashSet<Float>()
            result.add(Mth.wrapDegrees(player.yRot))
            for (yaw in -180 until 180 step 15) result.add(yaw.toFloat())
            val base = player.blockPosition()
            val points = ArrayList<Vec3>()
            val radius = Mth.ceil(range)
            for (dx in -radius..radius) for (dz in -radius..radius) for (dy in -1..2) {
                val pos = base.offset(dx, dy, dz)
                if (!loaded(AABB(pos)) || hazardous(state(pos))) continue
                for (box in boxes(pos)) {
                    if (box.maxY < player.y - 0.05 || box.maxY > player.y + MAX_ESCAPE_RISE) continue
                    points.add(Vec3((box.minX + box.maxX) / 2.0, box.maxY, (box.minZ + box.maxZ) / 2.0))
                    for (x in listOf(box.minX + 0.2, box.maxX - 0.2))
                        for (z in listOf(box.minZ + 0.2, box.maxZ - 0.2)) points.add(Vec3(x, box.maxY, z))
                }
            }
            for (point in points.sortedBy { it.distanceToSqr(player.position()) }) {
                val offset = point.subtract(player.position())
                if (offset.horizontalDistanceSqr() < 0.01 || offset.horizontalDistanceSqr() > range * range) continue
                result.add(Mth.wrapDegrees(Math.toDegrees(atan2(offset.z, offset.x)).toFloat() - 90f))
                if (result.size >= 40) break
            }
            return result.toList()
        }

        fun isTarget(target: BlockPos): Boolean {
            if (abs(target.x - player.blockPosition().x) > Mth.ceil(range) || abs(target.z - player.blockPosition().z) > Mth.ceil(range) ||
                abs(target.y - player.blockPosition().y) > 1 || !loaded(AABB(target))) return false
            // Most scanned positions are air or floor. Do not grow the scene
            // caches for thousands of blocks that cannot become targets.
            val state = world.getBlockState(target)
            if (state.isAir || (!options.allowBedrock && state.isOf(Blocks.BEDROCK)) || hazardous(state) ||
                options.blastResistantOnly && !isResistant(state)) return false
            val shape = state.getCollisionShape(world, target, shapeContext)
            if (shape.isEmpty || target.y + shape.max(Direction.Axis.Y) <= player.y + 0.2 ||
                target.y + shape.min(Direction.Axis.Y) >= player.y + 1.0) return false
            states.put(target.asLong(), state)
            val targetBoxes = boxes(target)
            return targetBoxes.any {
                it.maxY > player.y + 0.2 && it.minY < player.y + 1.0 &&
                    horizontalDistanceSquared(player.position(), it) <= range * range
            }
        }

        /** A viewed solid corner can be thrown into even when scatter samples find no stable route. */
        fun viewFallback(): Plan? {
            val yaw = player.yRot
            val pitch = player.xRot
            if (!yaw.isFinite() || !pitch.isFinite() || !hasBudget) return null
            val velocity = launchVelocity(yaw, pitch, Vec3.ZERO, player.onGround())
            val impact = simulate(origin, velocity, flightTicks, flightTicks) { from, to -> collision(from, to, range) } ?: return null
            if (impact.position.y - player.y !in -0.5..MAX_ESCAPE_RISE) return null
            val landed = playerBox.move(impact.position.subtract(player.position()))
            if (!world.worldBorder.isWithinBounds(landed) || !loaded(landed.inflate(0.1))) return null
            if (world.getEntities(player, landed) { entity ->
                    !entity.isSpectator && entity.canBeHitByProjectile() &&
                        !player.isPassengerOfSameVehicle(entity)
                }.isNotEmpty()) return null
            val occupied = positions(landed).map { it.immutable() }
            if (occupied.any { hazardous(state(it)) }) return null
            val target = occupied.mapNotNull { pos ->
                val state = state(pos)
                if (!options.allowBedrock && state.isOf(Blocks.BEDROCK)) return@mapNotNull null
                if (options.blastResistantOnly && !isResistant(state)) return@mapNotNull null
                val after = clipDepth(landed, boxes(pos))
                val before = clipDepth(playerBox, boxes(pos))
                if (after > before + MIN_DEPTH) pos.immutable() to after else null
            }.maxByOrNull { it.second } ?: return null
            return Plan(target.first, Mth.wrapDegrees(yaw), pitch, impact.position,
                impact.ticks, target.second * 100.0, sourceY = player.y, sourcePosition = player.position(),
                exitPose = player.pose, sourceDepths = listOf(sourceDepth(target.first)), options = options)
        }

        fun yaws(target: BlockPos): List<Float> {
            val result = LinkedHashSet<Float>()
            for (box in boxes(target)) {
                val insetX = min(0.02, box.xsize * 0.25)
                val insetZ = min(0.02, box.zsize * 0.25)
                val nearX = player.x.coerceIn(box.minX + insetX, box.maxX - insetX)
                val nearZ = player.z.coerceIn(box.minZ + insetZ, box.maxZ - insetZ)
                val points = listOf(
                    Vec3(nearX, 0.0, nearZ),
                    Vec3((box.minX + box.maxX) * 0.5, 0.0, (box.minZ + box.maxZ) * 0.5)
                )
                for (point in points) {
                    val yaw = Math.toDegrees(atan2(point.z - player.z, point.x - player.x)).toFloat() - 90f
                    for (offset in listOf(0f, -7.5f, 7.5f, -20f, 20f, -35f, 35f)) result.add(Mth.wrapDegrees(yaw + offset))
                }
            }
            return result.toList().let { all ->
                if (all.size <= 32) all else List(32) { all[it * all.size / 32] }
            }
        }

        /** Surface-derived seeds use the actual eye height instead of a standing-only pitch interval. */
        fun angles(route: Route): Sequence<PearlClipAngles.Aim> {
            val landings = when {
                route.kind == Kind.CRAWL_ESCAPE -> escapeLandings()
                route.kind == Kind.CRAWL_CORNER -> route.anchors.flatMap { point ->
                    // The pearl remains just in front of the two faces while
                    // the wider crawling body enters both. Aiming exactly at
                    // their intersection makes scatter hit a tick too early.
                    val sideX = if (player.x < point.x) -1.0 else 1.0
                    val sideZ = if (player.z < point.z) -1.0 else 1.0
                    listOf(0.08, 0.16, 0.24).flatMap { inset ->
                        listOf(0.04, 0.2, 0.4).map { height ->
                            point.add(sideX * inset, height, sideZ * inset)
                        }
                    }
                }
                route.anchors.isNotEmpty() -> route.anchors.flatMap { point ->
                    listOf(0.04, 0.2, 0.4).map { point.add(0.0, it, 0.0) }
                }
                else -> route.targets.flatMap { target -> boxes(target).take(16).flatMap { box ->
                    val nearX = player.x.coerceIn(box.minX - 0.12, box.maxX + 0.12)
                    val nearZ = player.z.coerceIn(box.minZ - 0.12, box.maxZ + 0.12)
                    val points = listOf(Vec3(nearX, player.y, nearZ),
                        Vec3((box.minX + box.maxX) * 0.5, player.y, nearZ),
                        Vec3(nearX, player.y, (box.minZ + box.maxZ) * 0.5))
                    points.flatMap { point -> listOf(0.04, 0.2, 0.4).map { point.add(0.0, it, 0.0) } }
                } }
            }
            val analytic = landings.distinct().flatMap { PearlClipAngles.toward(origin, it, flightTicks - 1, flightTicks - 1).take(6) }
                .sortedBy { it.error }
                .distinctBy { (it.yaw * 2).toInt() to (it.pitch * 2).toInt() }.take(384)
            if (!options.autoPitch) {
                return (route.yaws + analytic.map { it.yaw }).asSequence().distinct().map {
                    PearlClipAngles.Aim(it, options.pitch.coerceIn(-90f, 90f), 0.0)
                }
            }
            val pitches = when (route.kind) {
                Kind.CRAWL_CORNER -> (-85..-1 step 3).map(Int::toFloat)
                Kind.CRAWL_ESCAPE -> (-85..85 step 5).map(Int::toFloat)
                else -> (0..88 step 4).map(Int::toFloat)
            }
            // Stagger yaw/pitch pairing so a bounded prefix still visits steep,
            // shallow and level throws in every quadrant.
            val grid = sequence {
                for (offset in pitches.indices) for ((index, yaw) in route.yaws.withIndex()) {
                    yield(PearlClipAngles.Aim(yaw, pitches[(offset + index * 7) % pitches.size], 0.0))
                }
            }.take(640).iterator()
            // The trajectory budget usually consumes only a short prefix.
            // Keep the same round-robin order without constructing unused grid aims.
            return sequence {
                var index = 0
                while (index < analytic.size || grid.hasNext()) {
                    analytic.getOrNull(index++)?.let { yield(it) }
                    if (grid.hasNext()) yield(grid.next())
                }
            }.distinctBy { (it.yaw * 4).toInt() to (it.pitch * 4).toInt() }.filter {
                !route.direct || abs(Mth.wrapDegrees(it.yaw - route.yaws.first())) <= 5f
            }
        }

        private fun escapeLandings(): List<Vec3> {
            val base = player.blockPosition()
            val radius = Mth.ceil(range)
            val surfaces = ArrayList<AABB>()
            for (dx in -radius..radius) for (dz in -radius..radius) for (dy in -1..2) {
                val pos = base.offset(dx, dy, dz)
                if (!loaded(AABB(pos)) || hazardous(state(pos))) continue
                surfaces.addAll(boxes(pos).filter { it.maxY in (player.y - 0.05)..(player.y + MAX_ESCAPE_RISE) &&
                    horizontalDistanceSquared(player.position(), it) <= range * range })
            }
            val groups = surfaces.sortedBy { horizontalDistanceSquared(player.position(), it) }.take(48).map { box ->
                val insetX = min(0.18, box.xsize * 0.25)
                val insetZ = min(0.18, box.zsize * 0.25)
                val xs = listOf(player.x.coerceIn(box.minX + insetX, box.maxX - insetX),
                    (box.minX + box.maxX) / 2.0, box.minX + insetX, box.maxX - insetX).distinct()
                val zs = listOf(player.z.coerceIn(box.minZ + insetZ, box.maxZ - insetZ),
                    (box.minZ + box.maxZ) / 2.0, box.minZ + insetZ, box.maxZ - insetZ).distinct()
                buildList {
                    for (height in listOf(0.04, 0.16, 0.32, 0.52)) for (x in xs) for (z in zs)
                        if (Vec3(x, player.y, z).distanceToSqr(player.position()) in 0.16..(range * range))
                            add(Vec3(x, box.maxY + height, z))
                }
            }
            return buildList {
                collect@ for (index in 0 until (groups.maxOfOrNull { it.size } ?: 0)) for (group in groups) {
                    group.getOrNull(index)?.let(::add)
                    if (size >= 192) break@collect
                }
            }
        }

        fun evaluate(targets: List<BlockPos>, kind: Kind, yaw: Float, pitch: Float, noise: Vec3 = Vec3.ZERO): Candidate? {
            // The render thread also drives player ticks. Do not let numerous
            // corners or scatter-sensitive candidates multiply the search cost.
            if (!hasBudget || kind == Kind.CRAWL_CORNER && pitch >= 0f) return null
            remainingTrajectories--
            val maxDistance = range
            val impact = impact(yaw, pitch, noise) ?: return null
            val turn = abs(Mth.wrapDegrees(yaw - player.yRot)) / 180.0
            if (kind == Kind.CRAWL_ESCAPE) {
                if (impact.position.subtract(player.position()).horizontalDistanceSqr() > maxDistance * maxDistance) return null
                val exit = exitClearance(impact.position, player.y - 0.05) ?: return null
                if (!usefulExit(player.position(), impact.position, exit)) return null
                val rise = exit.top - player.y
                val posture = when (exit.pose) { Pose.STANDING -> 2; Pose.CROUCHING -> 1; else -> 0 }
                val score = (if (rise >= 0.2) 60.0 else 0.0) + rise * 35.0 + posture * 4.0 +
                    exit.area * 30.0 - impact.ticks * 0.5 - impact.position.distanceTo(player.position()) * 2.0 -
                    if (options.preferLook) turn * 8.0 else 0.0
                return Candidate(Plan(exit.support, Mth.wrapDegrees(yaw), pitch, impact.position,
                    impact.ticks, score, kind, listOf(exit.support), player.y, player.position(), exit.pose, exit.top,
                    options = options), exit.area)
            }
            val upper = kind == Kind.CRAWL_CORNER
            val depth = (if (upper) upperLandingDepth(targets, impact.position)
                else landingDepth(targets, impact.position)) ?: return null
            // Count the lower half at the actual landing, including fractional
            // feet heights and the dimensions of crawling/crouching players.
            // One extra block outweighs the depth and stability tie-breakers.
            val overlapPreference = if (!options.preferLook) {
                val landedBox = lowerBody(if (upper) player.getDimensions(Pose.SWIMMING).makeBoundingBox(impact.position)
                    else playerBox.move(impact.position.subtract(player.position()))).deflate(EPSILON)
                val obsidianCount = positions(landedBox).count { pos ->
                    state(pos).isOf(Blocks.OBSIDIAN) &&
                        boxes(pos).any { it.intersects(landedBox) }
                }
                obsidianCount * 10000.0
            } else 0.0
            val score = depth * 100.0 + (if (upper) (impact.position.y - player.y) * 8.0
                else -abs(impact.position.y - player.y) * 5.0) -
                impact.ticks * 0.25 + overlapPreference -
                if (options.preferLook) turn * (if (upper) 30.0 else 2.0) else 0.0
            return Candidate(Plan(targets.first().immutable(), Mth.wrapDegrees(yaw), pitch,
                impact.position, impact.ticks, score, kind, targets.map { it.immutable() }, player.y, player.position(),
                exitPose = if (upper) Pose.SWIMMING else player.pose,
                sourceDepths = targets.map(::sourceDepth), options = options), depth)
        }

        fun stablePlan(candidate: Candidate): Plan? {
            val plan = candidate.plan
            var weakestDepth = candidate.depth
            var landingBounds = AABB(plan.landing, plan.landing)
            // The launch divergence is triangular in each axis, with velocity
            // bounds +/-0.0172275 * 1.5. In particular, a downward sample can
            // turn an apparently good 89-degree throw into a first-tick floor
            // hit and teleport the player back to eye height. Test all eight
            // corners as a conservative sample, not a proof about every interior
            // trajectory through arbitrary collision shapes.
            val divergence = 0.0172275 * 1.5
            for (x in listOf(-1.0, 1.0)) for (y in listOf(-1.0, 1.0)) for (z in listOf(-1.0, 1.0)) {
                val noise = Vec3(x * divergence, y * divergence, z * divergence)
                val sample = evaluate(plan.targets, plan.kind, plan.yaw, plan.pitch, noise) ?: return null
                if (plan.kind == Kind.CRAWL_ESCAPE && plan.supportY >= plan.sourceY + 0.2 &&
                    sample.plan.supportY < plan.sourceY + 0.2) return null
                weakestDepth = min(weakestDepth, sample.depth)
                landingBounds = landingBounds.minmax(AABB(sample.plan.landing, sample.plan.landing))
            }
            return plan.copy(score = plan.score + weakestDepth * 150.0, landingBounds = landingBounds.inflate(0.1))
        }

        fun confirmedClip(plan: Plan): Boolean =
            landingDepth(plan.targets, player.position(), plan.sourcePosition, plan.sourceDepths) != null

        fun confirmedUpperClip(plan: Plan): Boolean =
            upperLandingDepth(plan.targets, player.position(), plan.sourcePosition, plan.sourceDepths) != null

        /** Upper wall overlap is intentional, including solids behind the junction. */
        private fun upperLandingDepth(targets: List<BlockPos>, landing: Vec3, source: Vec3 = player.position(),
                                      before: List<Double>? = null): Double? {
            if (!landing.finite() || landing.y - source.y !in 0.2..MAX_ESCAPE_RISE ||
                landing.subtract(source).horizontalDistanceSqr() > range * range ||
                targets.map { it.x to it.z }.distinct().size != 2) return null
            val dimensions = player.getDimensions(Pose.SWIMMING)
            val landedBox = dimensions.makeBoundingBox(landing)
            val depth = upwardClipDepth(dimensions.makeBoundingBox(source), landedBox,
                targets.map(::boxes), before) ?: return null
            if (!world.worldBorder.isWithinBounds(landedBox) || !loaded(landedBox.inflate(0.1))) return null
            if (world.getEntities(player, landedBox) { entity ->
                    !entity.isSpectator && entity.canBeHitByProjectile() &&
                        !player.isPassengerOfSameVehicle(entity)
                }.isNotEmpty()) return null
            for (pos in positions(landedBox)) {
                val state = state(pos)
                if (hazardous(state)) return null
            }
            return depth
        }

        private fun landingDepth(targets: List<BlockPos>, landing: Vec3, source: Vec3 = player.position(),
                                 before: List<Double>? = null): Double? {
            if (targets.isEmpty() || before != null && before.size != targets.size) return null
            if (!landing.finite() || abs(landing.y - source.y) > 0.5 ||
                landing.subtract(source).horizontalDistanceSqr() > range * range) return null
            val landedBox = playerBox.move(landing.subtract(player.position()))
            if (!world.worldBorder.isWithinBounds(landedBox) || !loaded(landedBox.inflate(0.6))) return null
            if (world.getEntities(player, landedBox) { entity ->
                    !entity.isSpectator && entity.canBeHitByProjectile() &&
                        !player.isPassengerOfSameVehicle(entity)
                }.isNotEmpty()) return null
            var depth = Double.POSITIVE_INFINITY
            for ((index, target) in targets.withIndex()) {
                val overlap = clipDepth(landedBox, boxes(target))
                if (overlap < MIN_DEPTH || overlap <= (before?.get(index) ?: sourceDepth(target)) + MIN_DEPTH) return null
                depth = min(depth, overlap)
            }

            val support = AABB(landedBox.minX + EPSILON, landedBox.minY - 0.55, landedBox.minZ + EPSILON,
                landedBox.maxX - EPSILON, landedBox.minY + 0.025, landedBox.maxZ - EPSILON)
            var supported = false
            for (pos in positions(landedBox.minmax(support))) {
                val state = state(pos)
                if (hazardous(state)) return null
                if (pos.y >= support.maxY) continue
                for (solid in boxes(pos)) {
                    if (solid.maxY <= landedBox.minY + 0.025 && solid.intersects(support)) supported = true
                }
            }
            return depth.takeIf { supported }
        }

        /** Check the actual crawl body through settling, then the best pose the exit permits. */
        fun exitClearance(landing: Vec3, minimumSupportY: Double): Exit? {
            if (!landing.finite()) return null
            val body = player.getDimensions(Pose.SWIMMING).makeBoundingBox(landing).deflate(EPSILON)
            if (!clear(body)) return null
            val support = AABB(body.minX, body.minY - 0.6, body.minZ,
                body.maxX, body.minY + EPSILON, body.maxZ)
            if (!loaded(support)) return null
            var bestSupport: BlockPos? = null
            var supportArea = 0.0
            var supportTop = Double.NEGATIVE_INFINITY
            for (pos in positions(support)) {
                if (hazardous(state(pos))) return null
                if (options.blastResistantOnly && !isResistant(state(pos))) continue
                for (solid in boxes(pos)) {
                    if (solid.maxY > body.minY + EPSILON || solid.maxY < minimumSupportY || !solid.intersects(support)) continue
                    val area = max(0.0, min(solid.maxX, body.maxX) - max(solid.minX, body.minX)) *
                        max(0.0, min(solid.maxZ, body.maxZ) - max(solid.minZ, body.minZ))
                    if (solid.maxY > supportTop + EPSILON ||
                        abs(solid.maxY - supportTop) <= EPSILON && area > supportArea) {
                        supportTop = solid.maxY; supportArea = area; bestSupport = pos.immutable()
                    }
                }
            }
            val supportPos = bestSupport?.takeIf { supportArea >= 0.02 } ?: return null
            val settled = Vec3(landing.x, supportTop, landing.z)
            val settledCrawl = player.getDimensions(Pose.SWIMMING).makeBoundingBox(settled).deflate(EPSILON)
            // A crawling player may arrive above a half-slab, then regain a
            // crouching/standing pose after settling. Check that whole descent.
            if (!clear(body.minmax(settledCrawl))) return null
            val pose = listOf(Pose.STANDING, Pose.CROUCHING, Pose.SWIMMING).firstOrNull {
                clear(player.getDimensions(it).makeBoundingBox(settled).deflate(EPSILON))
            } ?: return null
            return Exit(supportPos, supportArea, supportTop, pose)
        }

        private fun clear(body: AABB): Boolean {
            if (!world.worldBorder.isWithinBounds(body) || !loaded(body.inflate(0.1))) return false
            if (positions(body).any { hazardous(state(it)) || boxes(it).any { solid -> solid.intersects(body) } }) return false
            return world.getEntities(player, body) { entity ->
                !entity.isSpectator && entity.canBeHitByProjectile() && !player.isPassengerOfSameVehicle(entity)
            }.isEmpty()
        }

        private fun impact(yaw: Float, pitch: Float, noise: Vec3): Impact? {
            val samples = impacts.getOrPut(noise) { Long2ObjectOpenHashMap() }
            val key = (yaw.toRawBits().toLong() shl 32) or (pitch.toRawBits().toLong() and 0xffffffffL)
            if (samples.containsKey(key)) return samples[key]
            val ticks = if (viewed) 121 else flightTicks
            val distance = if (viewed) options.range else range
            // usePearl sends a positionless look before item use. The native
            // server records zero movement for that packet, even while walking.
            val velocity = launchVelocity(yaw, pitch, Vec3.ZERO, player.onGround(), noise)
            val result = simulate(origin, velocity, ticks, ticks) { from, to ->
                if (viewed && from.distanceToSqr(player.eyePosition) > distance * distance) Collision.REJECT
                else collision(from, to, distance)
            }
            samples.put(key, result)
            return result
        }

        private fun collision(position: Vec3, next: Vec3, maxDistance: Double): Collision {
            val movement = next.subtract(position)
            // This is a local clip search. Reject abnormal movement before it
            // can expand a block scan far beyond the bounded neighborhood.
            if (movement.lengthSqr() > 16.0 ||
                position.subtract(origin).horizontalDistanceSqr() > maxDistance * maxDistance) return Collision.REJECT
            val pearlBox = AABB(position.x - 0.125, position.y, position.z - 0.125,
                position.x + 0.125, position.y + 0.25, position.z + 0.125)
            val swept = pearlBox.expandTowards(movement)
            if (!loaded(swept.inflate(1.0)) || positions(swept).any { hazardous(state(it)) }) return Collision.REJECT
            val blockHit = world.clip(ClipContext(position, next, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, PearlShapeContext(position.y)))
            val end = if (blockHit.type == HitResult.Type.MISS) next else blockHit.location
            val entityHit = ProjectileUtil.getEntityHitResult(world, player, position, end, swept.inflate(1.0),
                { entity -> !entity.isSpectator && entity.canBeHitByProjectile() &&
                    !player.isPassengerOfSameVehicle(entity) }, 0.3f)
            if (entityHit != null) return Collision.REJECT
            return if (blockHit.type == HitResult.Type.BLOCK) Collision.BLOCK else Collision.CLEAR
        }

        private fun sourceDepth(pos: BlockPos): Double {
            val key = pos.asLong()
            val cached = sourceDepths.get(key)
            if (!cached.isNaN()) return cached
            return clipDepth(playerBox, boxes(pos)).also { sourceDepths.put(key, it) }
        }

        private fun state(pos: BlockPos): BlockState {
            val key = pos.asLong()
            return states[key] ?: world.getBlockState(pos).also { states.put(key, it) }
        }

        private fun boxes(pos: BlockPos): List<AABB> {
            val state = state(pos)
            if (state.isAir) return emptyList()
            val key = pos.asLong()
            return boxes[key] ?: state.getCollisionShape(world, pos, shapeContext).toAabbs()
                .map { it.move(pos) }.also { boxes.put(key, it) }
        }

        private fun loaded(box: AABB): Boolean = world.hasChunksAt(
            Mth.floor(box.minX), Mth.floor(box.minZ),
            Mth.ceil(box.maxX), Mth.ceil(box.maxZ)
        )
    }

    /** Vanilla teleports before advancing along the segment that hit the block. */
    internal fun simulate(
        origin: Vec3,
        launch: Vec3,
        maxTicks: Int = MAX_TICKS,
        tickLimit: Int = MAX_TICKS,
        collide: (Vec3, Vec3) -> Collision
    ): Impact? {
        if (!origin.finite() || !launch.finite()) return null
        var position = origin
        var velocity = launch
        repeat(maxTicks.coerceIn(0, tickLimit.coerceIn(0, 121))) { tick ->
            val next = position.add(velocity)
            if (!next.finite()) return null
            when (collide(position, next)) {
                Collision.BLOCK -> return Impact(position, tick + 1)
                Collision.REJECT -> return null
                Collision.CLEAR -> Unit
            }
            position = next
            velocity = velocity.scale(0.99f.toDouble()).add(0.0, -0.03, 0.0)
        }
        return null
    }

    internal fun launchVelocity(
        yaw: Float,
        pitch: Float,
        movement: Vec3,
        onGround: Boolean,
        noise: Vec3 = Vec3.ZERO
    ): Vec3 {
        val radians = Math.PI / 180.0
        return Vec3(
            (-Mth.sin(yaw * radians) * Mth.cos(pitch * radians)).toDouble(),
            (-Mth.sin(pitch * radians)).toDouble(),
            (Mth.cos(yaw * radians) * Mth.cos(pitch * radians)).toDouble()
        ).normalize().scale(1.5).add(noise)
            .add(movement.x, if (onGround) 0.0 else movement.y, movement.z)
    }

    /** Horizontal penetration of the player's body into real shape boxes. */
    internal fun clipDepth(player: AABB, solids: List<AABB>): Double = solids.maxOfOrNull { solid ->
        val vertical = min(player.maxY, solid.maxY) - max(player.minY, solid.minY)
        if (vertical <= 0.05) 0.0 else max(0.0, min(
            min(player.maxX, solid.maxX) - max(player.minX, solid.minX),
            min(player.maxZ, solid.maxZ) - max(player.minZ, solid.minZ)
        ))
    } ?: 0.0

    /** Both upper walls must gain overlap; rear space and standing clearance are irrelevant. */
    internal fun upwardClipDepth(source: AABB, landed: AABB, targets: List<List<AABB>>,
                                 before: List<Double>? = null): Double? {
        if (targets.size != 2 || before != null && before.size != targets.size ||
            landed.minY - source.minY !in 0.2..MAX_ESCAPE_RISE) return null
        var depth = Double.POSITIVE_INFINITY
        for ((index, shapes) in targets.withIndex()) {
            val overlap = clipDepth(landed, shapes)
            val previous = before?.get(index) ?: clipDepth(source, shapes)
            if (overlap < MIN_DEPTH || overlap <= previous + MIN_DEPTH) return null
            depth = min(depth, overlap)
        }
        return depth
    }

    fun lowerBody(body: AABB): AABB = AABB(body.minX, body.minY, body.minZ,
        body.maxX, (body.minY + body.maxY) * 0.5, body.maxZ)

    private fun horizontalDistanceSquared(position: Vec3, box: AABB): Double {
        val dx = max(max(box.minX - position.x, position.x - box.maxX), 0.0)
        val dz = max(max(box.minZ - position.z, position.z - box.maxZ), 0.0)
        return dx * dx + dz * dz
    }

    // The iterator reuses its position. Retained positions must be copied at the call site.
    private fun positions(box: AABB): Iterable<BlockPos> = BlockPos.betweenClosed(
        Mth.floor(box.minX), Mth.floor(box.minY), Mth.floor(box.minZ),
        Mth.ceil(box.maxX) - 1, Mth.ceil(box.maxY) - 1, Mth.ceil(box.maxZ) - 1)

    @Suppress("DEPRECATION")
    private fun isResistant(state: BlockState) = !state.liquid() && state.block.explosionResistance >= 600

    private fun hazardous(state: BlockState): Boolean = !state.fluidState.isEmpty ||
        state.isOf(Blocks.NETHER_PORTAL) || state.isOf(Blocks.END_PORTAL) || state.isOf(Blocks.END_GATEWAY) ||
        state.isOf(Blocks.FIRE) || state.isOf(Blocks.SOUL_FIRE) || state.isOf(Blocks.MAGMA_BLOCK) ||
        state.isOf(Blocks.CAMPFIRE) || state.isOf(Blocks.SOUL_CAMPFIRE) || state.isOf(Blocks.CACTUS) ||
        state.isOf(Blocks.SWEET_BERRY_BUSH) || state.isOf(Blocks.WITHER_ROSE) ||
        state.isOf(Blocks.POWDER_SNOW) || state.isOf(Blocks.POINTED_DRIPSTONE)

    private fun Vec3.finite() = x.isFinite() && y.isFinite() && z.isFinite()

    private class PearlShapeContext(y: Double) :
        EntityCollisionContext(false, false, y, ItemStack.EMPTY, false, null)
}

/** Bounded aim seeds for possible pearl positions before a later collision tick. */
internal object PearlClipAngles {
    private const val SPEED = 1.5
    private const val GRAVITY = 0.03
    private const val MAX_TICKS = 7
    private val drag = 0.99f.toDouble()
    private val distanceScales = DoubleArray(120)
    private val gravityOffsets = DoubleArray(120)

    init {
        var velocityScale = 1.0
        var distance = 0.0
        var gravityVelocity = 0.0
        var gravity = 0.0
        for (tick in distanceScales.indices) {
            distance += velocityScale
            gravity += gravityVelocity
            distanceScales[tick] = distance
            gravityOffsets[tick] = gravity
            velocityScale *= drag
            gravityVelocity = gravityVelocity * drag - GRAVITY
        }
    }

    /** [error] is the distance, in blocks, from a simulated tick position to the requested landing. */
    data class Aim(val yaw: Float, val pitch: Float, val error: Double)

    /**
     * Tries each possible flight duration instead of selecting one ballistic arc.
     * These are direction seeds, not promises that a trajectory clears the world
     * or collides on the following tick; the caller must simulate those facts.
     */
    fun toward(origin: Vec3, landing: Vec3, maxTicks: Int = MAX_TICKS,
               tickLimit: Int = MAX_TICKS): List<Aim> {
        if (!origin.finite() || !landing.finite() || maxTicks <= 0) return emptyList()
        val displacement = landing.subtract(origin)
        if (!displacement.finite()) return emptyList()
        val horizontal = hypot(displacement.x, displacement.z)
        if (!horizontal.isFinite()) return emptyList()
        val yaw = if (horizontal <= 1e-12) 0f else Mth.wrapDegrees(
            Math.toDegrees(atan2(displacement.z, displacement.x)).toFloat() - 90f
        )

        val seeds = LinkedHashMap<Int, Aim>()
        repeat(maxTicks.coerceIn(0, tickLimit.coerceIn(0, 120))) { tick ->
            // After n ticks: displacement = launch * sum(drag^k) + gravity displacement.
            val displacementScale = distanceScales[tick]
            val gravityDisplacement = gravityOffsets[tick]
            val requiredHorizontal = horizontal / displacementScale
            val requiredVertical = (displacement.y - gravityDisplacement) / displacementScale

            fun add(pitch: Double) {
                if (!pitch.isFinite()) return
                val angle = pitch.toFloat().coerceIn(-90f, 90f)
                // Evaluate with the same float trigonometry and normalized launch
                // as the real planner, not ideal double-precision trigonometry.
                val launch = PearlClipPlanner.launchVelocity(yaw, angle, Vec3.ZERO, true)
                val error = hypot(hypot(launch.x * displacementScale - displacement.x,
                    launch.z * displacementScale - displacement.z),
                    launch.y * displacementScale + gravityDisplacement - displacement.y)
                if (!error.isFinite()) return
                val key = (angle * 10_000f).roundToInt()
                val existing = seeds[key]
                if (existing == null || error < existing.error) seeds[key] = Aim(yaw, angle, error)
            }

            // Normalize the complete required velocity to vanilla's fixed speed.
            // Its angle remains defined even when this particular duration is unreachable.
            if (requiredHorizontal > 1e-12 || kotlin.math.abs(requiredVertical) > 1e-12) {
                add(-Math.toDegrees(atan2(requiredVertical, requiredHorizontal)))
            }

            // A second seed preserves the requested height at this tick while
            // accepting a horizontal miss. It often finds thin ledges and low gaps.
            val sine = requiredVertical / SPEED
            if (sine in -1.0..1.0) add(-Math.toDegrees(asin(sine)))

        }
        return seeds.values.sortedBy { it.error }
    }

    private fun Vec3.finite() = x.isFinite() && y.isFinite() && z.isFinite()
}

/** Finds nearby concave wall junctions; the caller still validates the complete pearl flight and landing. */
internal object PearlClipCorners {
    private const val EPSILON = 1.0e-6
    private const val MAX_BLOCKS = 32
    private const val MAX_BOXES_PER_BLOCK = 16
    private const val MAX_SHAPES = 128
    private const val MAX_CORNERS = 32
    private const val MAX_UPPER_LAYERS = 8
    private const val CRAWL_HEIGHT = 0.6

    data class Corner(
        val point: Vec3,
        val targets: List<BlockPos>,
        val yaw: Float,
        val turn: Float,
        val distance: Double
    )

    private data class Shape(val target: BlockPos, val box: AABB)

    /**
     * [blocks] contains world-space collision boxes of already permitted targets.
     * Two different wall columns must present perpendicular faces toward the
     * player and join without a gap. A lone block's outside edge is not a corner.
     * Only wall intersections in the first block above the player's feet count.
     */
    fun find(
        position: Vec3,
        yaw: Float,
        blocks: Map<BlockPos, List<AABB>>,
        maxDistance: Double = 1.35,
        maxTurn: Float = 35f
    ): List<Corner> = findAt(position, yaw, blocks, maxDistance, maxTurn, true)

    /**
     * Upper wall junctions are measured from collision shapes above the crawl
     * body. A horizontal trace at that height can cross the eave over the
     * player's starting position even when the rising pearl passes its edge,
     * so the caller must validate the actual flight instead of a projected ray.
     * Solid backing beyond the junction does not remove either inside face.
     */
    fun findAbove(
        position: Vec3,
        yaw: Float,
        blocks: Map<BlockPos, List<AABB>>,
        maxDistance: Double = 1.35,
        maxRise: Double = 2.5
    ): List<Corner> {
        if (!position.finite() || !yaw.isFinite() || !maxDistance.isFinite() || maxDistance <= 0.0 ||
            !maxRise.isFinite() || maxRise < CRAWL_HEIGHT) return emptyList()
        val distanceSquared = maxDistance * maxDistance
        val minimumY = position.y + CRAWL_HEIGHT
        val maximumY = position.y + maxRise
        fun layer(box: AABB): Double = max(minimumY, box.minY)
        fun upperShape(box: AABB): Boolean = layer(box) <= maximumY &&
            usable(box, Vec3(position.x, layer(box), position.z), distanceSquared, 0.05)
        val upperBlocks = blocks.entries.asSequence().filter { (_, boxes) -> boxes.any(::upperShape) }
            .sortedWith(compareBy<Map.Entry<BlockPos, List<AABB>>> {
            it.value.asSequence().filter(::upperShape)
                .minOfOrNull { box -> horizontalDistanceSquared(position, box) } ?: Double.MAX_VALUE
        }.thenBy { it.key.x }.thenBy { it.key.z }.thenBy { it.key.y }).take(MAX_BLOCKS).toList()
        val layers = upperBlocks.asSequence().flatMap { (_, boxes) ->
            boxes.asSequence().filter(::upperShape)
                .sortedWith(compareBy<AABB> { it.minY }.thenBy { it.minX }.thenBy { it.minZ })
                .take(MAX_BOXES_PER_BLOCK)
        }.take(MAX_SHAPES).map(::layer).distinct().sorted().take(MAX_UPPER_LAYERS).toList()
        return layers.flatMap { y ->
            findAt(Vec3(position.x, y, position.z), yaw, blocks, maxDistance, 180f, false, true)
        }.filter { it.point.y in minimumY..maximumY }
            .distinctBy { it.point to it.targets }
            .sortedWith(compareBy<Corner> { it.turn }.thenBy { it.distance }.thenBy { it.point.y }
                .thenBy { it.point.x }.thenBy { it.point.z })
            .take(MAX_CORNERS)
    }

    private fun findAt(
        position: Vec3,
        yaw: Float,
        blocks: Map<BlockPos, List<AABB>>,
        maxDistance: Double,
        maxTurn: Float,
        checkOcclusion: Boolean,
        upperCorner: Boolean = false
    ): List<Corner> {
        if (!position.finite() || !yaw.isFinite() || !maxDistance.isFinite() || maxDistance <= 0.0 ||
            !maxTurn.isFinite() || maxTurn < 0f) return emptyList()
        val distanceSquared = maxDistance * maxDistance
        val minimumHeight = if (upperCorner) 0.05 else 0.2
        val shapes = blocks.entries.asSequence()
            .filter { (_, boxes) -> boxes.any { usable(it, position, distanceSquared, minimumHeight) } }
            .sortedWith(compareBy<Map.Entry<BlockPos, List<AABB>>> {
                it.value.asSequence().filter { box -> usable(box, position, distanceSquared, minimumHeight) }
                    .minOfOrNull { box -> horizontalDistanceSquared(position, box) } ?: Double.MAX_VALUE
            }.thenBy { it.key.x }.thenBy { it.key.z }.thenBy { it.key.y })
            .take(MAX_BLOCKS)
            .flatMap { (target, boxes) ->
                boxes.asSequence().filter { usable(it, position, distanceSquared, minimumHeight) }
                    .sortedBy { horizontalDistanceSquared(position, it) }
                    .take(MAX_BOXES_PER_BLOCK)
                    .map { Shape(target.immutable(), it) }
            }
            .take(MAX_SHAPES)
            .toList()
        if (shapes.size < 2) return emptyList()

        val order = compareBy<Corner> { it.turn }.thenBy { it.distance }
            .thenBy { it.point.x }.thenBy { it.point.z }
        val result = ArrayList<Corner>()
        for (xWall in shapes) {
            val x = visibleFace(position.x, xWall.box.minX, xWall.box.maxX) ?: continue
            for (zWall in shapes) {
                if (xWall.target.x == zWall.target.x && xWall.target.z == zWall.target.z) continue
                val z = visibleFace(position.z, zWall.box.minZ, zWall.box.maxZ) ?: continue
                if (!contains(xWall.box.minZ, xWall.box.maxZ, z) ||
                    !contains(zWall.box.minX, zWall.box.maxX, x)) continue

                // Each face must continue toward the player from the junction.
                // Otherwise these are two outside edges, or adjacent coplanar blocks.
                if (!extendsToward(position.z, z, xWall.box.minZ, xWall.box.maxZ) ||
                    !extendsToward(position.x, x, zWall.box.minX, zWall.box.maxX)) continue
                val lower = max(max(xWall.box.minY, zWall.box.minY), position.y)
                val upper = min(min(xWall.box.maxY, zWall.box.maxY), position.y + 1.0)
                if (upper - lower <= EPSILON || upper <= position.y + minimumHeight) continue

                val dx = x - position.x
                val dz = z - position.z
                val squared = dx * dx + dz * dz
                if (!squared.isFinite() || squared <= EPSILON * EPSILON || squared > distanceSquared + EPSILON) continue
                val cornerYaw = wrapDegrees(Math.toDegrees(atan2(-dx, dz)).toFloat())
                val turn = abs(wrapDegrees(cornerYaw - yaw))
                if (turn > min(maxTurn, 180f) + EPSILON) continue

                val traceY = (position.y + 0.3).coerceIn(lower + EPSILON * 0.25, upper - EPSILON * 0.25)
                if (checkOcclusion && shapes.any { occludes(it.box, position.x, traceY, position.z, dx, dz) }) continue
                // The approach quadrant must expose the two inside faces.
                // Otherwise tiled roof seams look like concave wall corners.
                // Only inspect the junction itself: the eave near the player
                // and solid backing beyond the junction remain permitted.
                val entryY = if (upperCorner) {
                    val insetX = min(EPSILON * 16.0, abs(dx) * 0.5)
                    val insetZ = min(EPSILON * 16.0, abs(dz) * 0.5)
                    exposedCornerY(blocks, x + if (dx > 0.0) -insetX else insetX,
                        z + if (dz > 0.0) -insetZ else insetZ, lower, upper) ?: continue
                } else position.y
                val targets = listOf(xWall.target, zWall.target)
                    .sortedWith(compareBy<BlockPos> { it.x }.thenBy { it.z }.thenBy { it.y })
                if (result.any { existing ->
                        abs(existing.point.x - x) <= EPSILON && abs(existing.point.z - z) <= EPSILON &&
                            (!upperCorner || abs(existing.point.y - entryY) <= EPSILON) &&
                            existing.targets.zip(targets).all { (a, b) ->
                                if (upperCorner) a == b else a.x == b.x && a.z == b.z
                            }
                    }) continue
                result.add(Corner(Vec3(x, entryY, z), targets, cornerYaw, turn, sqrt(squared)))
                if (result.size > MAX_CORNERS) result.removeAt(result.indices.maxWithOrNull { a, b ->
                    order.compare(result[a], result[b])
                }!!)
            }
        }
        return result.sortedWith(order)
    }

    private fun usable(box: AABB, position: Vec3, maxDistanceSquared: Double, minimumHeight: Double): Boolean =
        box.minX.isFinite() && box.minY.isFinite() && box.minZ.isFinite() &&
            box.maxX.isFinite() && box.maxY.isFinite() && box.maxZ.isFinite() &&
            box.xsize > EPSILON && box.ysize > EPSILON && box.zsize > EPSILON &&
            box.maxY > position.y + minimumHeight && box.minY < position.y + 1.0 &&
            horizontalDistanceSquared(position, box) <= maxDistanceSquared

    private fun visibleFace(position: Double, lower: Double, upper: Double): Double? = when {
        position < lower - EPSILON -> lower
        position > upper + EPSILON -> upper
        else -> null
    }

    private fun extendsToward(position: Double, junction: Double, lower: Double, upper: Double): Boolean =
        if (position < junction) junction - lower > EPSILON else upper - junction > EPSILON

    private fun contains(lower: Double, upper: Double, value: Double): Boolean =
        value >= lower - EPSILON && value <= upper + EPSILON

    /** Find an exposed part of both faces, without dropping partial-height junctions. */
    private fun exposedCornerY(blocks: Map<BlockPos, List<AABB>>, x: Double, z: Double,
                               lower: Double, upper: Double): Double? {
        // Include every input shape, not only the bounded candidate-wall list.
        val filled = blocks.values.asSequence().flatMap { it.asSequence() }
            .filter { x > it.minX && x < it.maxX && z > it.minZ && z < it.maxZ }
            .map { max(lower, it.minY) to min(upper, it.maxY) }
            .filter { (bottom, top) -> top > bottom }.sortedBy { it.first }
        var bottom = lower
        for ((start, end) in filled) {
            if (start - bottom > 0.05 + EPSILON) return bottom
            bottom = max(bottom, end)
        }
        return bottom.takeIf { upper - it > 0.05 + EPSILON }
    }

    /** True only for an obstruction strictly before the junction, ignoring the shared endpoint. */
    private fun occludes(box: AABB, x: Double, y: Double, z: Double, dx: Double, dz: Double): Boolean {
        if (y <= box.minY + EPSILON * 0.1 || y >= box.maxY - EPSILON * 0.1) return false
        var enter = 0.0
        var exit = 1.0 - EPSILON
        for ((origin, delta, lower, upper) in listOf(
            doubleArrayOf(x, dx, box.minX, box.maxX),
            doubleArrayOf(z, dz, box.minZ, box.maxZ)
        )) {
            if (abs(delta) <= EPSILON) {
                if (origin <= lower + EPSILON || origin >= upper - EPSILON) return false
            } else {
                val first = (lower - origin) / delta
                val second = (upper - origin) / delta
                enter = max(enter, min(first, second))
                exit = min(exit, max(first, second))
                if (exit <= enter + EPSILON) return false
            }
        }
        return exit > max(enter, 0.0) + EPSILON
    }

    private fun horizontalDistanceSquared(position: Vec3, box: AABB): Double {
        val dx = position.x - position.x.coerceIn(box.minX, box.maxX)
        val dz = position.z - position.z.coerceIn(box.minZ, box.maxZ)
        return dx * dx + dz * dz
    }

    private fun wrapDegrees(value: Float): Float {
        var wrapped = value % 360f
        if (wrapped >= 180f) wrapped -= 360f
        if (wrapped < -180f) wrapped += 360f
        return wrapped
    }

    private fun Vec3.finite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()
}
