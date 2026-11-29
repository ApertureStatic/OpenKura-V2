package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.util.world.placeBlock
import dev.dyzjct.kura.util.time.TickTimer
import dev.dyzjct.kura.util.concurrent.onMainThread
import dev.dyzjct.kura.util.concurrent.runSynchronized
import dev.dyzjct.kura.util.entity.EntityUtils.eyePosition
import dev.dyzjct.kura.util.entity.EntityUtils.preventEntitySpawning
import dev.dyzjct.kura.util.graphics.ESPRenderer
import dev.dyzjct.kura.util.world.hole.HoleType
import dev.dyzjct.kura.util.math.distance
import dev.dyzjct.kura.util.math.distanceSqToCenter
import dev.dyzjct.kura.util.math.isInSight
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.manager.CrystalManager
import dev.dyzjct.kura.manager.EnemyBehaviorManager
import dev.dyzjct.kura.manager.EntityManager
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.manager.HoleManager
import dev.dyzjct.kura.manager.HotbarManager.findItemSlot
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.player.AntiMinePlace
import dev.dyzjct.kura.util.color.ColorRGB
import dev.dyzjct.kura.util.animation.Easing
import dev.dyzjct.kura.util.extension.sq
import net.minecraft.world.item.Item
import dev.dyzjct.kura.util.runIf
import it.unimi.dsi.fastutil.longs.Long2LongMaps
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap
import it.unimi.dsi.fastutil.longs.LongOpenHashSet
import it.unimi.dsi.fastutil.objects.Object2FloatOpenHashMap
import it.unimi.dsi.fastutil.objects.Object2LongMaps
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.awt.Color
import java.util.*

object HoleFiller :
    Module(name = "HoleFiller", description = "Auto Hole Filling.", category = Category.COMBAT) {
    private var bedrockHole = bsetting("BedrockHole", true)
    private var obbyHole = bsetting("ObbyHole", true)
    private var twoBlocksHole = bsetting("2BlocksHole", true)
    private var fourBlocksHole = bsetting("4BlocksHole", true)
    private var placeRange = dsetting("PlaceRange", 5.5, 1.0, 8.0)
    private var detectRange = fsetting("DetectRange", 5.0f, 0.0f, 16.0f)
    private var hRange = fsetting("HRange", 0.5f, 0.0f, 4.0f)
    private var vRange = fsetting("VRange", 3.0f, 0.0f, 8.0f)
    private var distanceBalance = fsetting("DistanceBalance", 1.0f, -5.0f, 5.0f)
    private var fillDelay = isetting("FillDelay", 50, 0, 1000)
    private var fillTimeout = isetting("FillTimeout", 100, 0, 1000)
    private var predict = bsetting("Predict", true)
    val predictEnabled: Boolean get() = predict.value
    val trackingRange: Double get() = detectRange.value.toDouble()
    private var rotation = bsetting("Rotation", true)
    private var webFill = bsetting("WebFill", false)
    private var targetColor = csetting("TargetColor", Color(32, 255, 32, 50))
    private var otherColor = csetting("OtherColor", Color(255, 222, 32, 50))
    private var filledColor = csetting("FilledColor", Color(255, 32, 32, 50))

    private val placeMap = Long2LongMaps.synchronize(Long2LongOpenHashMap())
    private val updateTimer = TickTimer()
    private val placeTimer = TickTimer()

    private var holeInfos = emptyList<IntermediateHoleInfo>()
    private var nextHole: BlockPos? = null
    private val renderBlockMap = Object2LongMaps.synchronize(Object2LongOpenHashMap<BlockPos>())
    private val renderer = ESPRenderer().apply { aFilled = 33; aOutline = 233 }

    override fun onDisable() {
        holeInfos = emptyList()
        nextHole = null
        renderBlockMap.clear()
        renderer.replaceAll(Collections.emptyList())
    }

    init {
        listener<WorldEvent.ClientBlockUpdate> {
            if (!it.newState.canBeReplaced()) {
                placeMap.remove(it.pos.asLong())
                if (it.pos == nextHole) nextHole = null
                renderBlockMap.runSynchronized {
                    replace(it.pos, System.currentTimeMillis())
                }
            }
        }

        onRender3D { event ->
            val list = ArrayList<ESPRenderer.Info>()
            renderBlockMap.runSynchronized {
                object2LongEntrySet().mapTo(list) {
                    val color = when {
                        it.key == nextHole -> targetColor.value
                        it.longValue == -1L -> otherColor.value
                        else -> filledColor.value
                    }
                    val c = ColorRGB(color)
                    if (it.longValue == -1L) {
                        ESPRenderer.Info(it.key, c)
                    } else {
                        val progress = Easing.IN_CUBIC.dec(Easing.toDelta(it.longValue, 1000L))
                        val size = progress * 0.5
                        val n = 0.5 - size
                        val p = 0.5 + size
                        val box = AABB(
                            it.key.x + n, it.key.y + n, it.key.z + n,
                            it.key.x + p, it.key.y + p, it.key.z + p,
                        )
                        ESPRenderer.Info(box, c.alpha((255.0f * progress).toInt()))
                    }
                }
            }
            renderer.replaceAll(list)
            renderer.render(event.matrices, false)
        }

        onLoop {
            val slot = if (webFill.value && findItemSlot(Blocks.COBWEB.asItem()) != null) Blocks.COBWEB.asItem()
                else Blocks.OBSIDIAN.asItem().takeIf { findItemSlot(it) != null } ?: return@onLoop
            val place = placeTimer.tick(fillDelay.value)

            if (place || updateTimer.tickAndReset(25L)) {
                val newHoleInfo = getHoleInfos()
                holeInfos = newHoleInfo

                val current = System.currentTimeMillis()
                placeMap.runSynchronized {
                    values.removeIf { it <= current }
                    nextHole?.let {
                        if (!containsKey(it.asLong())) nextHole = null
                    }
                }

                if (place) {
                    getPos(newHoleInfo, rotation.value)?.let {
                        fun doPlace() {
                            nextHole = it
                            placeBlock(slot, it)
                        }
                        AntiMinePlace.mineMap[it]?.let { mine ->
                            if (System.currentTimeMillis() - mine.start < mine.mine) doPlace()
                        } ?: doPlace()
                    }
                } else {
                    updatePosRender(newHoleInfo)
                }
            }
        }
    }

    private fun SafeClientEvent.updatePosRender(holeInfos: List<IntermediateHoleInfo>) {
        val sqRange = detectRange.value.sq
        val set = LongOpenHashSet()

        for (entity in EntityManager.players) {
            if (entity === player) continue
            if (entity.level() !== world) continue
            if (!entity.isAlive || entity.isRemoved || entity.isSpectator) continue
            if (FriendManager.isTeammate(entity)) continue
            if (player.distanceToSqr(entity) > sqRange) continue

            val current = entity.position()
            val predictPos = entity.calcPredict(current)
            val trajectory = entity.calcPredictTrajectory()

            for (holeInfo in holeInfos) {
                if (entity.y <= holeInfo.blockPos.y + 0.5) continue
                if (holeInfo.toward && holeInfo.playerDist - entity.horizontalDist(holeInfo.center) < distanceBalance.value) continue

                if (holeInfo.detectBox.contains(current)
                    || !holeInfo.toward && predict.value
                    && (holeInfo.detectBox.contains(predictPos)
                        || trajectory.any { holeInfo.detectBox.contains(it) }
                        || AABB.clip(
                            entity.inBlockState.getCollisionShape(world, entity.blockPosition()).toAabbs(),
                            current,
                            predictPos,
                            entity.blockPosition()
                        ) != null)
                ) {
                    set.add(holeInfo.blockPos.asLong())
                    renderBlockMap.putIfAbsent(holeInfo.blockPos, -1L)
                }
            }
        }

        renderBlockMap.runSynchronized {
            object2LongEntrySet().removeIf {
                it.longValue == -1L && !placeMap.containsKey(it.key.asLong()) && !set.contains(it.key.asLong())
            }
        }
    }

    private fun SafeClientEvent.getPos(holeInfos: List<IntermediateHoleInfo>, checkRotation: Boolean): BlockPos? {
        val sqRange = detectRange.value.sq

        val placeable = Object2FloatOpenHashMap<BlockPos>()

        for (entity in EntityManager.players) {
            if (entity === player) continue
            if (entity.level() !== world) continue
            if (!entity.isAlive || entity.isRemoved || entity.isSpectator) continue
            if (FriendManager.isTeammate(entity)) continue
            if (player.distanceToSqr(entity) > sqRange) continue

            val current = entity.position()
            val predictPos = entity.calcPredict(current)
            val trajectory = entity.calcPredictTrajectory()

            for (holeInfo in holeInfos) {
                if (entity.y <= holeInfo.blockPos.y + 0.5) continue
                val dist = entity.horizontalDist(holeInfo.center)
                if (holeInfo.toward && holeInfo.playerDist - dist < distanceBalance.value) continue

                if (holeInfo.detectBox.contains(current)
                    || !holeInfo.toward && predict.value
                    && (holeInfo.detectBox.contains(predictPos)
                        || trajectory.any { holeInfo.detectBox.contains(it) }
                        || AABB.clip(
                            entity.inBlockState.getCollisionShape(world, entity.blockPosition()).toAabbs(),
                            current,
                            predictPos,
                            entity.blockPosition()
                        ) != null)
                ) {

                    placeable[holeInfo.blockPos] = dist.toFloat()
                    renderBlockMap.putIfAbsent(holeInfo.blockPos, -1L)
                }
            }
        }

        val eyePos = CrystalManager.position.add(0.0, player.getEyeHeight(player.pose).toDouble(), 0.0)

        val targetPos = placeable.object2FloatEntrySet().asSequence()
            .runIf(checkRotation) {
                filter {
                    AABB(
                        it.key.x.toDouble(), it.key.y - 1.0, it.key.z.toDouble(),
                        it.key.x + 1.0, it.key.y.toDouble(), it.key.z + 1.0,
                    ).isInSight(eyePos, CrystalManager.rotation)
                }
            }
            .minByOrNull { it.floatValue }
            ?.key

        renderBlockMap.runSynchronized {
            object2LongEntrySet().removeIf {
                it.longValue == -1L && !placeMap.containsKey(it.key.asLong()) && !placeable.containsKey(it.key)
            }
        }

        return targetPos
    }

    private fun SafeClientEvent.getRotationPos(holeInfos: List<IntermediateHoleInfo>): BlockPos? {
        val sqRange = detectRange.value.sq

        var minDist = Double.MAX_VALUE
        var minDistPos: BlockPos? = null

        for (entity in EntityManager.players) {
            if (entity === player) continue
            if (entity.level() !== world) continue
            if (!entity.isAlive || entity.isRemoved || entity.isSpectator) continue
            if (FriendManager.isTeammate(entity)) continue
            if (player.distanceToSqr(entity) > sqRange) continue

            val current = entity.position()
            val predictPos = entity.calcPredict(current)
            val trajectory = entity.calcPredictTrajectory()

            for (holeInfo in holeInfos) {
                if (entity.y <= holeInfo.blockPos.y + 0.5) continue

                val dist = entity.horizontalDist(holeInfo.center)
                if (dist >= minDist) continue
                if (holeInfo.toward && holeInfo.playerDist - dist < distanceBalance.value) continue

                if (holeInfo.detectBox.contains(current)
                    || !holeInfo.toward && predict.value
                    && (holeInfo.detectBox.contains(predictPos)
                        || trajectory.any { holeInfo.detectBox.contains(it) }
                        || AABB.clip(
                            entity.inBlockState.getCollisionShape(world, entity.blockPosition()).toAabbs(),
                            current,
                            predictPos,
                            entity.blockPosition()
                        ) != null)
                ) {

                    minDistPos = holeInfo.blockPos
                    minDist = dist
                }
            }
        }

        return minDistPos
    }

    private fun SafeClientEvent.getHoleInfos(): List<IntermediateHoleInfo> {
        val eyePos = player.eyePosition
        val rangeSq = placeRange.value.sq
        val entities = EntityManager.entity.filter {
            it.preventEntitySpawning && it.isAlive
        }

        return HoleManager.holeInfos.asSequence()
            .filterNot {
                it.isFullyTrapped
            }
            .filter {
                when (it.type) {
                    HoleType.BEDROCK -> bedrockHole.value
                    HoleType.OBBY -> obbyHole.value
                    HoleType.TWO -> twoBlocksHole.value
                    HoleType.FOUR -> fourBlocksHole.value
                    else -> false
                }
            }
            .filter { holeInfo ->
                holeInfo.holePos.any {
                    eyePos.distanceSqToCenter(it) <= rangeSq
                }
            }
            .filter { holeInfo ->
                entities.none {
                    it.boundingBox.intersects(holeInfo.boundingBox)
                }
            }
            .mapNotNull { holeInfo ->
                holeInfo.holePos.asSequence()
                    .filter { !placeMap.containsKey(it.asLong()) }
                    .minByOrNull { eyePos.distanceSqToCenter(it) }
                    ?.let {
                        val box = AABB(
                            holeInfo.boundingBox.minX - hRange.value,
                            holeInfo.boundingBox.minY,
                            holeInfo.boundingBox.minZ - hRange.value,
                            holeInfo.boundingBox.maxX + hRange.value,
                            holeInfo.boundingBox.maxY + vRange.value,
                            holeInfo.boundingBox.maxZ + hRange.value
                        )

                        if (player.boundingBox.intersects(holeInfo.boundingBox)) {
                            null
                        } else {
                            val dist = player.horizontalDist(holeInfo.center)
                            val prevDist =
                                distance(player.xOld, player.zOld, holeInfo.center.x, holeInfo.center.z)
                            IntermediateHoleInfo(
                                holeInfo.center,
                                it,
                                box,
                                dist,
                                dist - prevDist < -0.15
                            )
                        }
                    }
            }
            .toList()
    }

    private fun Entity.horizontalDist(vec3d: Vec3): Double {
        return distance(this.x, this.z, vec3d.x, vec3d.z)
    }

    private fun Entity.calcPredict(current: Vec3): Vec3 {
        if (!predict.value || CombatSystem.predictTicks <= 0) return current
        return if (this is Player) {
            EnemyBehaviorManager.predictPos(this)
        } else {
            current
        }
    }

    private fun Entity.calcPredictTrajectory(): List<Vec3> {
        if (!predict.value || CombatSystem.predictTicks <= 0) return emptyList()
        return if (this is Player) {
            EnemyBehaviorManager.predictTrajectory(this)
        } else {
            emptyList()
        }
    }

    private fun SafeClientEvent.placeBlock(slot: Item, pos: BlockPos) {
        onMainThread {
            if (!placeBlock(pos, slot, airPlace = true, rotate = rotation.value)) return@onMainThread
            placeMap[pos.asLong()] = System.currentTimeMillis() + fillTimeout.value
            placeTimer.reset()
        }
    }

    private class IntermediateHoleInfo(
        val center: Vec3,
        val blockPos: BlockPos,
        val detectBox: AABB,
        val playerDist: Double,
        val toward: Boolean
    )
}
