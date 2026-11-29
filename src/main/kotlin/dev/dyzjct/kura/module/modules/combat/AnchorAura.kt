package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.util.world.placeBlock
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.util.combat.TargetInfo
import dev.dyzjct.kura.util.combat.getPredictedTarget
import dev.dyzjct.kura.util.entity.EntityUtils.isBurrowBlock
import dev.dyzjct.kura.util.graphics.ESPRenderer
import dev.dyzjct.kura.util.math.DamageCalculator.anchorDamage
import dev.dyzjct.kura.util.math.distanceSqTo
import dev.dyzjct.kura.util.math.distanceSqToCenter
import dev.dyzjct.kura.util.math.toBlockPos
import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.util.player.getTargetSpeed
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.events.render.Render3DEvent
import dev.dyzjct.kura.manager.CrystalManager
import dev.dyzjct.kura.manager.EntityManager
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbarWithSetting
import dev.dyzjct.kura.manager.RotationManager.addRotations
import dev.dyzjct.kura.manager.SphereCalculatorManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.client.CombatSystem.swing
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator.anchorDamageNew
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.scaledHealth
import dev.dyzjct.kura.module.modules.crystal.PlaceInfo
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.animation.Easing
import dev.dyzjct.kura.util.extension.sq
import dev.dyzjct.kura.util.world.BlockUtil.getAnchorBlock
import dev.dyzjct.kura.util.world.BlockUtil.getNeighbor
import dev.dyzjct.kura.util.extension.sendSequencedPacket
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.RespawnAnchorBlock
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.world.InteractionHand
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.awt.Color
import java.util.concurrent.CopyOnWriteArrayList
import java.util.stream.Collectors

object AnchorAura : Module(
    name = "AnchorAura", description = "Auto using crystals for pvp.", category = Category.COMBAT
) {
    private var targetRange by dsetting("TargetRange", 8.0, 1.0, 12.0)
    private var placeRange by dsetting("PlaceRange", 5.5, 1.0, 8.0)
    private var strictDirection by bsetting("StrictDirection", false)
    internal val targetRangeValue: Double get() = targetRange
    internal val placeRangeValue: Double get() = placeRange
    private var minDamage by dsetting("MinDamage", 4.0, 0.0, 36.0)
    private var maxSelfDamage by isetting("MaxSelfDamage", 10, 0, 36)
    private var noSuicide by fsetting("NoSuicide", 2f, 0f, 20f)
    private val glowDelay by isetting("GlowDelay", 50, 0, 500)
    private val anchorDelay by isetting("AnchorDelay", 50, 0, 500)
    private val clickDelay by isetting("ClickDelay", 50, 0, 500)
    private val damageMode by msetting("DamageMode", DamageMode.Thunder)
    private var predict by bsetting("Predict", true)
    val predictEnabled: Boolean get() = predict
    private var airPlace by bsetting("AirPlace", false)
    //private val rotate by bsetting("Rotation", false)
    private val fillColor by csetting("FillColor", Color(255, 255, 255, 50))
    private val lineColor by csetting("LineColor", Color(255, 255, 255, 255))
    private val movingLength by isetting("MovingLength", 400, 0, 1000)
    private val fadeLength by isetting("FadeLength", 200, 0, 1000)
    private val debug by bsetting("Debug", false)

    private var lastBlockPos: BlockPos? = null
    private var lastRenderPos: Vec3? = null
    private var prevPos: Vec3? = null
    private var currentPos: Vec3? = null
    var placeInfo: PlaceInfo? = null
    private val glowTimer = TimerUtils()
    private val anchorTimer = TimerUtils()
    private val clickTimer = TimerUtils()
    private var rawPosList = CopyOnWriteArrayList<BlockPos>()

    private var lastTargetDamage = 0.0
    private var lastUpdateTime = 0L
    private var startTime = 0L
    private var scale = 0.0f

    var anchorDamage = 0.0

    override fun onEnable() {
        prevPos = null
        currentPos = null
        lastRenderPos = null
        lastBlockPos = null
        lastTargetDamage = 0.0
        lastUpdateTime = 0L
        startTime = 0L
        scale = 0.0f
    }

    private fun update(placeInfo: PlaceInfo?) {
        if (placeInfo?.blockPos != lastBlockPos) {
            if (placeInfo?.blockPos != null && CombatSystem.isBestAura(CombatSystem.AuraType.Anchor)) {
                currentPos = placeInfo.blockPos.toVec3dCenter()
                prevPos = lastRenderPos ?: currentPos
                lastUpdateTime = System.currentTimeMillis()
                if (lastBlockPos == null) startTime = System.currentTimeMillis()
            } else {
                lastUpdateTime = System.currentTimeMillis()
                if (lastBlockPos != null) startTime = System.currentTimeMillis()
            }

            lastBlockPos = placeInfo?.blockPos
        }

        placeInfo?.let {
            lastTargetDamage = it.targetDamage
        }
    }

    init {
        onMotion {
            if (CombatSystem.eating && player.isUsingItem) return@onMotion
            if (!spoofHotbarWithSetting(Items.GLOWSTONE, true) {} || !spoofHotbarWithSetting(
                    Items.RESPAWN_ANCHOR,
                    true
                ) {}) {
                anchorDamage = 0.0
                return@onMotion
            }
            rawPosList = getPlaceablePos()
            placeInfo = calcPlaceInfo()
            if (!CombatSystem.isBestAura(CombatSystem.AuraType.Anchor)) return@onMotion
            placeInfo?.let { placeInfo ->
                //if (rotate)
                addRotations(vec3d = placeInfo.hitVec)
                globalPlace(placeInfo, true)
                checkGlowPlaceable(placeInfo, Items.GLOWSTONE)
                globalPlace(placeInfo, false)
                if (getTargetSpeed(placeInfo.target) < 10) {
                    globalPlace(placeInfo, true)
                }
            }
        }

        onRender3D { event ->
            onRender3D(event, placeInfo)
        }
    }

    private fun toRenderBox(vec3d: Vec3, scale: Float): AABB {
        val halfSize = 0.5 * scale
        return AABB(
            vec3d.x - halfSize,
            vec3d.y - halfSize,
            vec3d.z - halfSize,
            vec3d.x + halfSize,
            vec3d.y + halfSize,
            vec3d.z + halfSize
        )
    }

    private fun onRender3D(event: Render3DEvent, placeInfo: PlaceInfo?) {
        val filled = fillColor.alpha > 0
        val outline = lineColor.alpha > 0
        val flag = filled || outline

        if (flag) {
            try {
                update(placeInfo)
                scale = if (placeInfo != null) {
                    Easing.OUT_CUBIC.inc(Easing.toDelta(startTime, fadeLength))
                } else {
                    Easing.IN_CUBIC.dec(Easing.toDelta(startTime, fadeLength))
                }

                prevPos?.let { prevPos ->
                    currentPos?.let { currentPos ->
                        val multiplier = Easing.OUT_QUART.inc(
                            Easing.toDelta(
                                lastUpdateTime, movingLength
                            )
                        )
                        val motionRenderPos = prevPos.add(currentPos.subtract(prevPos).scale(multiplier.toDouble()))

                        val box = toRenderBox(motionRenderPos, scale)
                        val renderer = ESPRenderer()

                        renderer.aFilled = (fillColor.alpha * scale).toInt()
                        renderer.aOutline = (lineColor.alpha * scale).toInt()
                        renderer.add(box, fillColor, lineColor)
                        renderer.render(event.matrices, false)

                        lastRenderPos = motionRenderPos
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun SafeClientEvent.getPlaceablePos(): CopyOnWriteArrayList<BlockPos> {
        val positions = CopyOnWriteArrayList<BlockPos>()
        positions.addAll(
            SphereCalculatorManager.sphereList.stream()
                .filter { world.isInWorldBounds(it.above()) && world.worldBorder.isWithinBounds(it.above()) }
                .filter { player.distanceSqToCenter(it.above()) <= placeRange.sq }
                .filter { world.isEmptyBlock(it.above()) || world.getBlockState(it.above()).block is RespawnAnchorBlock }.filter {
                    if (airPlace) {
                        true
                    } else {
                        getNeighbor(it.above()) != null
                    }
                }.sorted(Comparator.comparingInt { interactPriority(it.above()) }).collect(Collectors.toList())
        )
        return positions
    }

    private fun SafeClientEvent.interactPriority(blockPos: BlockPos): Int {
        var priority = 0
        if (world.getBlockState(blockPos).block is RespawnAnchorBlock) {
            priority++
        }
        return priority
    }

    private fun SafeClientEvent.calcPlaceInfo(): PlaceInfo? {
        val placeInfo: PlaceInfo.Mutable?
        val normal = PlaceInfo.Mutable(player)

        val targets = targetList.toList()
        if (targets.isEmpty()) return null

        if (rawPosList.isEmpty()) return null
        outerList@ for (pos in rawPosList) {
            val blockPos = pos.toVec3dCenter().add(0.0, 0.5, 0.0).toBlockPos()
            val placeBox = AABB(blockPos)
            if (!world.entitiesForRendering().none {
                    it !is ItemEntity; it.isAlive; it.boundingBox.intersects(
                    placeBox
                )
                } && world.isEmptyBlock(pos)) continue
            val selfDamage = when (damageMode) {
                DamageMode.Thunder -> {
                    anchorDamageNew(blockPos, player).toDouble()
                }

                else -> {
                    anchorDamage(player, player.position(), player.boundingBox, blockPos)
                }
            }

            if (player.scaledHealth - selfDamage <= noSuicide) continue
            if (selfDamage > maxSelfDamage) continue

            for ((target, targetPos, targetBox, currentPos) in targets) {
                if (targetBox.intersects(placeBox)) continue
                if (placeBox.intersects(targetPos, currentPos.toVec3dCenter())) continue
                val targetDamage = when (damageMode) {
                    DamageMode.Thunder -> {
                        anchorDamageNew(blockPos, target, targetPos, targetBox).toDouble()
                    }

                    else -> {
                        anchorDamage(target, targetPos, targetBox, blockPos)
                    }
                }
                val minDamage = minDamage
                val headPos = target.blockPosition().above(2)
                if (!isBurrowBlock(target.blockPosition(), target)) {
                    if (world.entitiesForRendering().none {
                            it !is ItemEntity; it.isAlive; it.boundingBox.intersects(
                            AABB(headPos)
                        )
                        } && (world.isEmptyBlock(
                            headPos
                        ) || world.getBlockState(
                            headPos
                        ).block is RespawnAnchorBlock) && if (airPlace) true else (if (!strictDirection) getNeighbor(
                            headPos
                        ) != null else getAnchorBlock(headPos, true) != null) && player.distanceSqToCenter(
                            headPos
                        ) <= placeRange.sq && (world.isEmptyBlock(target.blockPosition().above()) || world.getBlockState(
                            target.blockPosition().above()
                        ).block == Blocks.COBWEB)) {
                        normal.update(
                            target, headPos, selfDamage, targetDamage
                        )
                        anchorDamage = 255.0
                    } else {
                        if (targetDamage >= minDamage && (if (!strictDirection) getNeighbor(
                                blockPos
                            ) != null else getAnchorBlock(blockPos, true) != null || airPlace)
                        ) {
                            if (targetDamage > normal.targetDamage) {
                                normal.update(
                                    target, blockPos, selfDamage, targetDamage
                                )
                                anchorDamage = targetDamage
                            }
                        }
                    }
                }
            }
        }
        placeInfo = normal.takeValid()
        placeInfo?.calcPlacement(this, strictDirection)
        return placeInfo
    }

    private fun SafeClientEvent.globalPlace(placeInfo: PlaceInfo, explode: Boolean) {
        if (explode) {
            if (anchorTimer.tickAndReset(anchorDelay) && world.isEmptyBlock(placeInfo.blockPos)) {

                placeBlock(placeInfo.blockPos, Items.RESPAWN_ANCHOR, airPlace = true, range = placeRange, strictDirection = strictDirection)

            }
        } else {
            if (clickTimer.tickAndReset(clickDelay)) {
                //if (rotate)
                addRotations(vec3d = placeInfo.hitVec)
                sendSequencedPacket(world) {
                    ServerboundUseItemOnPacket(
                        InteractionHand.MAIN_HAND, BlockHitResult(
                            placeInfo.blockPos.toVec3dCenter(),
                            getAnchorBlock(placeInfo.blockPos, strictDirection)?.clickFace
                                ?: placeInfo.side,
                            placeInfo.blockPos,
                            true
                        ), it
                    )
                }
                swing()
            }
        }
    }

    private fun SafeClientEvent.checkGlowPlaceable(
        placeInfo: PlaceInfo, item: Item, ignore: Boolean = false
    ) {
        val currentBlockState = world.getBlockState(placeInfo.blockPos)
        if ((currentBlockState.block == Blocks.RESPAWN_ANCHOR && currentBlockState.getValue(RespawnAnchorBlock.CHARGE) < 1) || ignore) {
            if (glowTimer.tickAndReset(glowDelay)) {

                //if (rotate)
                addRotations(vec3d = placeInfo.hitVec)
                spoofHotbarWithSetting(item) {
                    sendSequencedPacket(world) {
                        ServerboundUseItemOnPacket(
                            InteractionHand.MAIN_HAND, BlockHitResult(
                                placeInfo.blockPos.toVec3dCenter(),
                                getAnchorBlock(placeInfo.blockPos, strictDirection)?.clickFace
                                    ?: placeInfo.side,
                                placeInfo.blockPos,
                                true
                            ), it
                        )
                    }
                    if (debug) ChatUtil.sendMessage(
                        "[ANCHOR -> glowSide = ${
                            getAnchorBlock(
                                placeInfo.blockPos,
                                strictDirection
                            )?.clickFace ?: placeInfo.side
                        }"
                    )
                    swing()
                }
            }
        }
    }

    private val SafeClientEvent.targetList: Sequence<TargetInfo>
        get() {
            val rangeSq = targetRange.sq
            val list = CopyOnWriteArrayList<TargetInfo>()
            val eyePos = CrystalManager.eyePosition

            for (target in EntityManager.players) {
                if (target === player) continue
                if (target.level() !== world) continue
                if (!target.isAlive || target.isRemoved || target.isSpectator) continue
                if (target.distanceSqTo(eyePos) > rangeSq) continue
                if (FriendManager.isTeammate(target)) continue

                list.add(getPredictedTarget(target, if (predict) CombatSystem.predictTicks else 0))
            }

            return list.asSequence().filter { it.entity.isAlive }
                .sortedWith(compareByDescending<TargetInfo> { it.entity.scaledHealth }).take(CombatSystem.maxTargets)
        }

    @Suppress("UNUSED")
    enum class DamageMode {
        Melon, Thunder
    }
}
