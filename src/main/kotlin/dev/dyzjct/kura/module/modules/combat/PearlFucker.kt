package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.system.render.pipeline.KuraRenderPipeline
import dev.dyzjct.kura.util.world.isOf
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbarWithSetting
import dev.dyzjct.kura.manager.RotationManager
import dev.dyzjct.kura.manager.SphereCalculatorManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.client.CombatSystem.swing
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator.calcDamage
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.util.graphics.ESPRenderer
import dev.dyzjct.kura.util.math.distanceSqTo
import dev.dyzjct.kura.util.math.sq
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.world.BlockUtil.canSee
import dev.dyzjct.kura.util.world.getBlock
import dev.dyzjct.kura.util.world.getClickSide
import dev.dyzjct.kura.util.world.getHitVec
import dev.dyzjct.kura.util.world.getPlacementHit
import dev.dyzjct.kura.util.world.placeBlock
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.ProjectileUtil
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl
import net.minecraft.world.item.Items
import net.minecraft.network.protocol.game.ServerboundUseItemPacket
import net.minecraft.tags.FluidTags
import net.minecraft.world.InteractionHand
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.core.Direction
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.ClipContext
import java.awt.Color

object PearlFucker : Module(
    name = "PearlFucker",
    description = "Predicts ender pearl landing spots to trap or crystal the thrower.",
    category = Category.COMBAT
) {
    private val mode = msetting("Mode", Mode.Crystal)
    private val targetRange by dsetting("TargetRange", 8.0, 1.0, 16.0)
    private val placeRange by dsetting("PlaceRange", 5.5, 1.0, 8.0)
    private val attackRange by dsetting("AttackRange", 5.5, 1.0, 8.0)
    private val strictDirection by bsetting("StrictDirection", false)
    internal val placeRangeValue: Double get() = placeRange
    private val predictTicks by isetting("PredictTicks", 60, 10, 120)
    private val rotate by bsetting("Rotation", false)
    private val ignore by bsetting("IgnoreSelf", true)
    private val ignoreTime by isetting("IgnoreTime", 500, 500, 1500).isTrue { ignore }
    private val ignoreFriends by bsetting("IgnoreFriends", true)
    private val delay by isetting("Delay", 25, 0, 500)

    private val attackTicks by isetting("AttackTicks", 2, 0, 10).enumIs(mode, Mode.Crystal)
    private val minDamage by fsetting("MinDamage", 4.0f, 0.0f, 20.0f).enumIs(mode, Mode.Crystal)
    private val maxSelfDamage by fsetting("MaxSelfDamage", 12.0f, 0.0f, 36.0f).enumIs(mode, Mode.Crystal)
    private val antiSuicide by bsetting("AntiSuicide", true).enumIs(mode, Mode.Crystal)

    private val airPlace by bsetting("AirPlace", false).enumIs(mode, Mode.WEB)
    private val antiSelfWeb by bsetting("AntiSelfWeb", true).enumIs(mode, Mode.WEB)

    private val render by bsetting("Render", true)
    private val renderColor by csetting("RenderColor", Color(180, 90, 255, 160)).isTrue { render }
    private val debug by bsetting("Debug", false)

    private const val PEARL_GRAVITY = 0.03
    private const val AIR_DRAG = 0.99
    private const val WATER_DRAG = 0.8
    private const val PLAYER_HALF_WIDTH = 0.3
    private const val PLAYER_HEIGHT = 1.8
    private const val MAX_SETTLE_DROP = 4.0
    private const val POST_LAND_WINDOW_MS = 150L
    private const val MAX_EXPLOSION_RANGE_SQ = 144.0

    private val timer = TimerUtils()
    val ignoreTimer = TimerUtils()

    private val renderer = ESPRenderer().apply { aFilled = 45; aOutline = 220 }
    private val ignoredPearlIds = HashSet<Int>()
    private val inferredOwners = HashMap<Int, LivingEntity>()
    private val trackedPearls = HashMap<Int, PearlPrediction>()
    private val recentLandings = ArrayList<RecentLanding>()
    private var activePredictions: List<PearlPrediction> = emptyList()

    override fun onEnable() = reset()

    override fun onDisable() = reset()

    override fun getHudInfo(): String {
        val next = activePredictions.firstOrNull() ?: return mode.value.toString()
        return "${mode.value} ${next.ticksToLand}t"
    }

    private fun reset() {
        ignoredPearlIds.clear()
        inferredOwners.clear()
        trackedPearls.clear()
        recentLandings.clear()
        activePredictions = emptyList()
        renderer.clear()
    }

    init {
        listener<ConnectionEvent.Disconnect> { reset() }
        listener<WorldEvent.Unload> { reset() }

        onPacketSend {
            if (ignore && it.packet is ServerboundUseItemPacket) {
                if (player.getItemInHand(it.packet.hand).isOf(Items.ENDER_PEARL)) {
                    ignoreTimer.reset()
                }
            }
        }

        onMotion {
            val now = System.currentTimeMillis()
            val predictions = collectPredictions(now)
            activePredictions = predictions

            if (!player.isAlive || player.isSpectator) return@onMotion
            if (CombatSystem.eating && player.isUsingItem) return@onMotion

            if (mode.value == Mode.Crystal && recentLandings.isNotEmpty()) {
                val iterator = recentLandings.iterator()
                while (iterator.hasNext()) {
                    val landing = iterator.next()
                    val targetEntity = landing.owner ?: findFallbackTarget(landing.landingPos) ?: player
                    val crystal = findTargetCrystal(landing.landingPos, landing.targetBox, targetEntity)
                    if (crystal != null && timer.tickAndReset(delay)) {
                        attackCrystal(crystal)
                        iterator.remove()
                        return@onMotion
                    }
                }
            }

            for (prediction in predictions) {
                if (mode.value == Mode.WEB) {
                    if (handleWebMode(prediction)) return@onMotion
                } else {
                    if (handleCrystalMode(prediction)) return@onMotion
                }
            }
        }

        onRender3D { event ->
            if (!render || !player.isAlive) return@onRender3D
            val predictions = activePredictions
            if (predictions.isEmpty()) return@onRender3D

            renderer.clear()
            for (prediction in predictions) {
                renderer.add(prediction.landingBlock, renderColor, renderColor)
            }
            renderer.render(event.matrices, true)




            for (prediction in predictions) {
                val path = prediction.path
                for (i in 0 until path.size - 1) {
                    KuraRenderPipeline.submitLine(path[i], path[i + 1], renderColor, width = 2f)
                }
            }

        }
    }

    private fun SafeClientEvent.collectPredictions(now: Long): List<PearlPrediction> {
        val currentPearls = world.entitiesForRendering().filterIsInstance<ThrownEnderpearl>()
        val activeIds = HashSet<Int>(currentPearls.size)
        for (pearl in currentPearls) {
            activeIds.add(pearl.id)
        }

        // Capture pearls that just vanished near landing so pre-placed crystals still detonate on arrival
        val prevIterator = trackedPearls.entries.iterator()
        while (prevIterator.hasNext()) {
            val (id, prev) = prevIterator.next()
            if (id !in activeIds) {
                if (mode.value == Mode.Crystal && prev.ticksToLand <= 5) {
                    recentLandings.add(
                        RecentLanding(
                            landingPos = prev.landingPos,
                            targetBox = playerBoxAt(prev.landingPos),
                            owner = prev.owner,
                            expireAtMs = now + POST_LAND_WINDOW_MS
                        )
                    )
                }
                prevIterator.remove()
            }
        }
        recentLandings.removeIf { now >= it.expireAtMs }
        ignoredPearlIds.retainAll(activeIds)
        inferredOwners.keys.retainAll(activeIds)

        val rangeSq = targetRange.sq
        val result = ArrayList<PearlPrediction>(currentPearls.size)

        for (pearl in currentPearls) {
            if (!pearl.isAlive || pearl.isRemoved) continue
            if (shouldIgnorePearl(pearl)) continue

            val prediction = predictPearlLanding(pearl) ?: continue
            if (player.position().distanceToSqr(prediction.landingPos) > rangeSq) continue

            trackedPearls[pearl.id] = prediction
            result.add(prediction)
        }

        result.sortBy { it.ticksToLand }
        return result
    }

    private fun SafeClientEvent.shouldIgnorePearl(pearl: ThrownEnderpearl): Boolean {
        if (pearl.id in ignoredPearlIds) return true

        val directOwner = pearl.owner
        if (directOwner != null) {
            if (ignore && directOwner == player) {
                ignoredPearlIds.add(pearl.id)
                return true
            }
            if (ignoreFriends && FriendManager.isTeammate(directOwner)) {
                ignoredPearlIds.add(pearl.id)
                return true
            }
            if (directOwner is LivingEntity) {
                inferredOwners[pearl.id] = directOwner
            }
            return false
        }

        if (pearl.id !in inferredOwners && pearl.tickCount <= 3) {
            val nearestPlayer = world.players()
                .filter {
                    it.level() === world && it.isAlive && !it.isRemoved && !it.isSpectator &&
                        it.eyePosition.distanceToSqr(pearl.position()) <= 6.25
                }
                .minByOrNull { it.eyePosition.distanceToSqr(pearl.position()) }

            if (nearestPlayer != null) {
                if (ignore && nearestPlayer == player) {
                    ignoredPearlIds.add(pearl.id)
                    return true
                }
                if (ignoreFriends && FriendManager.isTeammate(nearestPlayer)) {
                    ignoredPearlIds.add(pearl.id)
                    return true
                }
                inferredOwners[pearl.id] = nearestPlayer
            }
        }

        if (ignore && !ignoreTimer.passedMs(ignoreTime.toLong()) && pearl.id !in inferredOwners) {
            return true
        }
        return false
    }

    private fun SafeClientEvent.predictPearlLanding(pearl: ThrownEnderpearl): PearlPrediction? {
        var pos = pearl.position()
        var velocity = pearl.deltaMovement
        if (!pos.isFinite() || !velocity.isFinite() || velocity.lengthSqr() < 1.0e-8) return null

        val owner = (pearl.owner as? LivingEntity) ?: inferredOwners[pearl.id]
        val noGravity = pearl.isNoGravity
        val steps = predictTicks.coerceAtLeast(1)
        val path = ArrayList<Vec3>(steps + 1)
        path.add(pos)

        val checkBlock = BlockPos.MutableBlockPos()
        for (tick in 1..steps) {
            if (pos.y < world.minY - 16) return null
            val bx = Mth.floor(pos.x)
            val bz = Mth.floor(pos.z)
            if (!world.chunkSource.hasChunk(bx shr 4, bz shr 4)) return null

            val next = pos.add(velocity)
            if (!next.isFinite()) return null

            val blockHit = world.clip(
                ClipContext(
                    pos,
                    next,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    pearl
                )
            )

            val rayEnd = if (blockHit.type != HitResult.Type.MISS) blockHit.location else next
            val pearlBox = AABB(
                pos.x - 0.125, pos.y, pos.z - 0.125,
                pos.x + 0.125, pos.y + 0.25, pos.z + 0.125
            )
            val searchBox = pearlBox.expandTowards(velocity).inflate(1.0)
            val entityHit = ProjectileUtil.getEntityHitResult(
                world,
                pearl,
                pos,
                rayEnd,
                searchBox
            ) { entity ->
                !entity.isSpectator
                    && entity.canBeHitByProjectile()
                    && entity != pearl
                    && (owner == null || tick > 2 || !owner.isPassengerOfSameVehicle(entity))
            }

            if (entityHit != null) {
                val teleportPos = pos
                val landingPos = settleToGround(teleportPos, MAX_SETTLE_DROP)
                val landingBlock = BlockPos.containing(landingPos.x, landingPos.y + 0.05, landingPos.z)
                path.add(entityHit.location)
                return PearlPrediction(
                    pearl = pearl,
                    owner = owner,
                    teleportPos = teleportPos,
                    impactPos = entityHit.location,
                    landingPos = landingPos,
                    landingBlock = landingBlock,
                    impactBlock = BlockPos.containing(entityHit.location),
                    ticksToLand = tick,
                    path = path
                )
            }

            if (blockHit.type == HitResult.Type.BLOCK) {
                val teleportPos = pos
                val landingPos = settleToGround(teleportPos, MAX_SETTLE_DROP)
                val landingBlock = BlockPos.containing(landingPos.x, landingPos.y + 0.05, landingPos.z)
                val impactBlock = blockHit.blockPos.relative(blockHit.direction)
                path.add(blockHit.location)
                return PearlPrediction(
                    pearl = pearl,
                    owner = owner,
                    teleportPos = teleportPos,
                    impactPos = blockHit.location,
                    landingPos = landingPos,
                    landingBlock = landingBlock,
                    impactBlock = impactBlock,
                    ticksToLand = tick,
                    path = path
                )
            }

            checkBlock.set(bx, Mth.floor(pos.y), bz)
            val drag = if (world.getFluidState(checkBlock).`is`(FluidTags.WATER)) WATER_DRAG else AIR_DRAG
            pos = next
            path.add(pos)
            velocity = velocity.scale(drag)
            if (!noGravity) {
                velocity = velocity.add(0.0, -PEARL_GRAVITY, 0.0)
            }
        }

        return null
    }

    private fun SafeClientEvent.settleToGround(startPos: Vec3, maxDrop: Double): Vec3 {
        val probeHalfWidth = 0.25
        val minX = startPos.x - probeHalfWidth
        val maxX = startPos.x + probeHalfWidth
        val minZ = startPos.z - probeHalfWidth
        val maxZ = startPos.z + probeHalfWidth

        val minBlockX = Mth.floor(minX)
        val maxBlockX = Mth.floor(maxX)
        val minBlockZ = Mth.floor(minZ)
        val maxBlockZ = Mth.floor(maxZ)
        val startY = Mth.floor(startPos.y)
        val minY = Mth.floor(startPos.y - maxDrop)

        var bestFloorY = Double.NEGATIVE_INFINITY
        val checkPos = BlockPos.MutableBlockPos()

        for (y in startY downTo minY) {
            for (x in minBlockX..maxBlockX) {
                for (z in minBlockZ..maxBlockZ) {
                    checkPos.set(x, y, z)
                    val state = world.getBlockState(checkPos)
                    if (state.isAir) continue
                    val shape = state.getCollisionShape(world, checkPos)
                    if (shape.isEmpty) continue
                    for (box in shape.toAabbs()) {
                        val worldMinX = box.minX + x
                        val worldMaxX = box.maxX + x
                        val worldMaxY = box.maxY + y
                        val worldMinZ = box.minZ + z
                        val worldMaxZ = box.maxZ + z
                        if (worldMaxX > minX && worldMinX < maxX &&
                            worldMaxZ > minZ && worldMinZ < maxZ &&
                            worldMaxY <= startPos.y + 1.0e-4 &&
                            worldMaxY > bestFloorY
                        ) {
                            bestFloorY = worldMaxY
                        }
                    }
                }
            }
            if (bestFloorY > Double.NEGATIVE_INFINITY) {
                return Vec3(startPos.x, bestFloorY, startPos.z)
            }
        }
        return startPos
    }

    private fun SafeClientEvent.handleWebMode(prediction: PearlPrediction): Boolean {
        val candidates = LinkedHashSet<BlockPos>(3)
        candidates.add(prediction.landingBlock)
        prediction.impactBlock?.let { candidates.add(it) }
        candidates.add(BlockPos.containing(prediction.teleportPos.x, prediction.teleportPos.y + 0.05, prediction.teleportPos.z))

        if (world.getBlockState(prediction.landingBlock).block == Blocks.COBWEB) return false
        if (!spoofHotbarWithSetting(Items.COBWEB, true) {}) return false

        val range = placeRange
        for (pos in candidates) {
            if (world.isOutsideBuildHeight(pos) || !world.worldBorder.isWithinBounds(pos)) continue
            if (!world.getBlockState(pos).canBeReplaced()) continue
            if (antiSelfWeb && player.boundingBox.intersects(AABB(pos))) continue

            val hit = getPlacementHit(
                pos = pos,
                airPlace = airPlace,
                range = range,
                strictDirection = strictDirection
            ) ?: continue

            if (!timer.tickAndReset(delay)) return true

            if (placeBlock(Items.COBWEB, hit, rotate = rotate, renderPos = pos, sound = true)) {
                if (debug) {
                    ChatUtil.sendMessage("[PearlFucker] Web placed at $pos (land in ${prediction.ticksToLand}t)")
                }
                return true
            }
        }
        return false
    }

    private fun SafeClientEvent.handleCrystalMode(prediction: PearlPrediction): Boolean {
        val targetBox = playerBoxAt(prediction.landingPos)
        val targetEntity = prediction.owner ?: findFallbackTarget(prediction.landingPos) ?: player

        val existingCrystal = findTargetCrystal(prediction.landingPos, targetBox, targetEntity)
        if (existingCrystal != null) {
            if (prediction.ticksToLand <= attackTicks && timer.tickAndReset(delay)) {
                attackCrystal(existingCrystal)
                return true
            }
            // Crystal is already pre-placed at the landing spot; hold it until the pearl arrives
            return false
        }

        val placePos = findPlacePos(prediction.landingPos, targetBox, targetEntity) ?: return false
        val hasOffhandCrystal = player.offhandItem.isOf(Items.END_CRYSTAL)
        if (!hasOffhandCrystal && !spoofHotbarWithSetting(Items.END_CRYSTAL, true) {}) return false
        if (!timer.tickAndReset(delay)) return true

        val basePos = placePos.below()
        val clickSide = getClickSide(basePos, strictDirection, placeRange) ?: Direction.UP
        val hit = BlockHitResult(getHitVec(basePos, clickSide), clickSide, basePos, false)

        val placed = if (hasOffhandCrystal) {
            placeBlock(hit, InteractionHand.OFF_HAND, rotate = rotate, sneak = false, renderPos = placePos)
        } else {
            var sent = false
            spoofHotbarWithSetting(Items.END_CRYSTAL) {
                sent = placeBlock(hit, InteractionHand.MAIN_HAND, rotate = rotate, sneak = false, renderPos = placePos)
            } && sent
        }

        if (placed && debug) {
            ChatUtil.sendMessage("[PearlFucker] Crystal pre-placed at $placePos (land in ${prediction.ticksToLand}t)")
        }
        return placed
    }

    private fun SafeClientEvent.attackCrystal(crystal: EndCrystal) {
        if (debug) ChatUtil.sendMessage("[PearlFucker] Crystal attacking at ${crystal.blockPosition()}")
        if (rotate) RotationManager.rotateImmediately(crystal.position())
        playerController.attack(player, crystal)
        swing()
    }

    private fun SafeClientEvent.findPlacePos(
        landingPos: Vec3,
        targetBox: AABB,
        targetEntity: LivingEntity
    ): BlockPos? {
        val placeRangeSq = placeRange.sq
        val wallRangeSq = CombatSystem.wallRange.sq
        val selfHealth = player.health + player.absorptionAmount
        val mutablePos = BlockPos.MutableBlockPos()

        var bestPos: BlockPos? = null
        var bestScore = Float.NEGATIVE_INFINITY

        for (pos in SphereCalculatorManager.sphereList) {
            val cx = pos.x + 0.5
            val cy = pos.y.toDouble()
            val cz = pos.z + 0.5

            if (landingPos.distanceToSqr(cx, cy, cz) > MAX_EXPLOSION_RANGE_SQ) continue
            if (player.distanceSqTo(pos) > placeRangeSq) continue
            if (CombatSystem.oldVersion && player.distanceSqTo(pos) > wallRangeSq && !canSee(cx, cy, cz)) continue
            if (!canPlaceCrystal(pos)) continue

            val targetDmg = calcDamage(targetEntity, landingPos, targetBox, cx, cy, cz, mutablePos, true)
            if (targetDmg < minDamage) continue

            val selfDmg = calcDamage(player, player.position(), player.boundingBox, cx, cy, cz, mutablePos, true)
            if (selfDmg > maxSelfDamage) continue
            if (antiSuicide && selfDmg >= selfHealth - 1.0f) continue

            val score = targetDmg - selfDmg
            if (score > bestScore) {
                bestScore = score
                bestPos = pos
            }
        }
        return bestPos
    }

    private fun SafeClientEvent.findTargetCrystal(
        landingPos: Vec3,
        targetBox: AABB,
        targetEntity: LivingEntity
    ): EndCrystal? {
        val attackRangeSq = attackRange.sq
        val wallRangeSq = CombatSystem.wallRange.sq
        val selfHealth = player.health + player.absorptionAmount
        val mutablePos = BlockPos.MutableBlockPos()

        var bestCrystal: EndCrystal? = null
        var bestScore = Float.NEGATIVE_INFINITY

        for (crystal in world.entitiesForRendering().filterIsInstance<EndCrystal>()) {
            if (!crystal.isAlive || crystal.isRemoved) continue
            if (landingPos.distanceToSqr(crystal.x, crystal.y, crystal.z) > MAX_EXPLOSION_RANGE_SQ) continue
            if (player.distanceSqTo(crystal) > attackRangeSq) continue
            if (CombatSystem.oldVersion && player.distanceSqTo(crystal) > wallRangeSq &&
                !canSee(crystal.x, crystal.y, crystal.z)
            ) continue

            val targetDmg = calcDamage(
                targetEntity,
                landingPos,
                targetBox,
                crystal.x,
                crystal.y,
                crystal.z,
                mutablePos,
                true
            )
            if (targetDmg < minDamage) continue

            val selfDmg = calcDamage(
                player,
                player.position(),
                player.boundingBox,
                crystal.x,
                crystal.y,
                crystal.z,
                mutablePos,
                true
            )
            if (selfDmg > maxSelfDamage) continue
            if (antiSuicide && selfDmg >= selfHealth - 1.0f) continue

            val score = targetDmg - selfDmg
            if (score > bestScore) {
                bestScore = score
                bestCrystal = crystal
            }
        }
        return bestCrystal
    }

    private fun SafeClientEvent.findFallbackTarget(landingPos: Vec3): Player? {
        return world.players()
            .filter {
                it !== player && it.level() === world && it.isAlive && !it.isRemoved && !it.isSpectator &&
                    (!ignoreFriends || !FriendManager.isTeammate(it))
            }
            .minByOrNull { it.position().distanceToSqr(landingPos) }
    }

    private fun SafeClientEvent.canPlaceCrystal(pos: BlockPos): Boolean {
        if (!world.isInWorldBounds(pos) || !world.worldBorder.isWithinBounds(pos)) return false
        val baseBlock = world.getBlock(pos.below())
        if (baseBlock != Blocks.OBSIDIAN && baseBlock != Blocks.BEDROCK) return false
        if (!world.isEmptyBlock(pos) || (CombatSystem.oldVersion && !world.isEmptyBlock(pos.above()))) return false
        val crystalBox = AABB(
            pos.x.toDouble(),
            pos.y.toDouble(),
            pos.z.toDouble(),
            pos.x + 1.0,
            pos.y + 2.0,
            pos.z + 1.0
        )
        return world.entitiesForRendering().none { it.isAlive && !it.isRemoved && it.boundingBox.intersects(crystalBox) }
    }

    private fun playerBoxAt(pos: Vec3): AABB = AABB(
        pos.x - PLAYER_HALF_WIDTH,
        pos.y,
        pos.z - PLAYER_HALF_WIDTH,
        pos.x + PLAYER_HALF_WIDTH,
        pos.y + PLAYER_HEIGHT,
        pos.z + PLAYER_HALF_WIDTH
    )

    private fun Vec3.isFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()

    private data class PearlPrediction(
        val pearl: ThrownEnderpearl,
        val owner: LivingEntity?,
        val teleportPos: Vec3,
        val impactPos: Vec3,
        val landingPos: Vec3,
        val landingBlock: BlockPos,
        val impactBlock: BlockPos?,
        val ticksToLand: Int,
        val path: List<Vec3>
    )

    private data class RecentLanding(
        val landingPos: Vec3,
        val targetBox: AABB,
        val owner: LivingEntity?,
        val expireAtMs: Long
    )

    enum class Mode {
        Crystal, WEB
    }
}
