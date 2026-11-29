package dev.dyzjct.kura.util.world

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.manager.HotbarManager.serverSideItem
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbar
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbarWithSetting
import dev.dyzjct.kura.manager.RotationManager
import dev.dyzjct.kura.module.modules.client.CombatSystem.swing
import dev.dyzjct.kura.module.modules.render.PlaceRender
import dev.dyzjct.kura.util.entity.EntityUtils.spoofSneak
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.util.entity.EntityUtils.eyePosition
import dev.dyzjct.kura.util.extension.EnumSet
import dev.dyzjct.kura.util.extension.sendSequencedPacket
import dev.dyzjct.kura.util.extension.sq
import dev.dyzjct.kura.util.inventory.HotbarSlot
import dev.dyzjct.kura.util.math.distanceSqTo
import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.util.math.vector.Vec3f
import net.minecraft.world.level.block.RedstoneTorchBlock
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.context.BlockPlaceContext
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
import net.minecraft.sounds.SoundSource
import net.minecraft.world.InteractionHand
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.ClipContext
import java.util.*

fun SafeClientEvent.getNeighborSequence(
    pos: BlockPos,
    attempts: Int = 3,
    range: Float = 4.25f,
    visibleSideCheck: Boolean = false,
    entityCheck: Boolean = true,
    sides: Array<Direction> = Direction.values()
) =
    getNeighborSequence(
        player.eyePosition,
        pos,
        attempts,
        range,
        visibleSideCheck,
        entityCheck,
        sides,
        ArrayList(),
        pos,
        0
    )

private fun SafeClientEvent.getNeighborSequence(
    eyePos: Vec3,
    pos: BlockPos,
    attempts: Int,
    range: Float,
    visibleSideCheck: Boolean,
    entityCheck: Boolean,
    sides: Array<Direction>,
    sequence: ArrayList<PlaceInfo>,
    origin: BlockPos,
    lastDist: Int
): List<PlaceInfo>? {
    var fallback: PlaceInfo? = null
    for (side in sides) {
        checkNeighbor(eyePos, pos, side, range, visibleSideCheck, entityCheck, true, origin, lastDist)?.let {
            if (!world.getBlockState(it.pos).isInteractable) {
                sequence.add(it)
                sequence.reverse()
                return sequence
            }
            if (fallback == null) fallback = it
        }
    }
    fallback?.let {
        sequence.add(it)
        sequence.reverse()
        return sequence
    }

    if (attempts > 1) {
        for (side in sides) {
            val newPos = pos.relative(side)

            val placeInfo =
                checkNeighbor(eyePos, pos, side, range, visibleSideCheck, entityCheck, false, origin, lastDist)
                    ?: continue
            val newSequence = ArrayList(sequence)
            newSequence.add(placeInfo)

            return getNeighborSequence(
                eyePos,
                newPos,
                attempts - 1,
                range,
                visibleSideCheck,
                entityCheck,
                sides,
                newSequence,
                origin,
                lastDist + 1
            )
                ?: continue
        }
    }

    return null
}

fun SafeClientEvent.getNeighbor(
    pos: BlockPos,
    attempts: Int = 3,
    range: Float = 4.25f,
    visibleSideCheck: Boolean = false,
    entityCheck: Boolean = true,
    sides: Array<Direction> = Direction.values()
) =
    getNeighbor(player.eyePosition, pos, attempts, range, visibleSideCheck, entityCheck, sides, pos, 0)

private fun SafeClientEvent.getNeighbor(
    eyePos: Vec3,
    pos: BlockPos,
    attempts: Int,
    range: Float,
    visibleSideCheck: Boolean,
    entityCheck: Boolean,
    sides: Array<Direction>,
    origin: BlockPos,
    lastDist: Int
): PlaceInfo? {
    var fallback: PlaceInfo? = null
    for (side in sides) {
        val result = checkNeighbor(eyePos, pos, side, range, visibleSideCheck, entityCheck, true, origin, lastDist)
            ?: continue
        if (!world.getBlockState(result.pos).isInteractable) return result
        if (fallback == null) fallback = result
    }
    if (fallback != null) return fallback

    if (attempts > 1) {
        for (side in sides) {
            val newPos = pos.relative(side)
            if (!world.isPlaceable(newPos)) continue

            return getNeighbor(
                eyePos,
                newPos,
                attempts - 1,
                range,
                visibleSideCheck,
                entityCheck,
                sides,
                origin,
                lastDist + 1
            )
                ?: continue
        }
    }

    return null
}

private fun SafeClientEvent.checkNeighbor(
    eyePos: Vec3,
    pos: BlockPos,
    side: Direction,
    range: Float,
    visibleSideCheck: Boolean,
    entityCheck: Boolean,
    checkReplaceable: Boolean,
    origin: BlockPos,
    lastDist: Int
): PlaceInfo? {
    val offsetPos = pos.relative(side)
    val oppositeSide = side.opposite

    val distToOrigin = (offsetPos.x - origin.x).sq + (offsetPos.y - origin.y).sq + (offsetPos.z - origin.z).sq
    if (distToOrigin <= lastDist.sq) return null

    val hitVec = getHitVec(offsetPos, oppositeSide)
    val dist = eyePos.distanceTo(hitVec)

    if (dist > range) return null
    if (visibleSideCheck && !getVisibleSides(offsetPos, true).contains(oppositeSide)) return null
    if (checkReplaceable) {
        val state = world.getBlockState(offsetPos)
        if (state.isReplaceable || state.getCollisionShape(world, offsetPos).isEmpty) return null
    }
    if (!world.getBlockState(pos).isReplaceable) return null
    if (entityCheck && !world.noCollision(pos)) return null

    val hitVecOffset = getHitVecOffset(oppositeSide)
    return PlaceInfo(offsetPos, oppositeSide, dist, hitVecOffset, hitVec, pos)
}

fun SafeClientEvent.getClickSide(pos: BlockPos, strict: Boolean, range: Double = 6.0): Direction? {
    val eyePos = player.eyePosition
    val rangeSq = range.sq

    var bestVisible: Direction? = null
    var bestVisibleDist = Double.MAX_VALUE
    var bestFallback: Direction? = null
    var bestFallbackExposed = false
    var bestFallbackDist = Double.MAX_VALUE

    for (side in Direction.entries) {
        if (strict && side !in getVisibleSides(pos, true)) continue
        val dist = eyePos.distanceToSqr(getHitVec(pos, side))
        if (dist > rangeSq) continue

        if (canSee(pos, side)) {
            if (dist < bestVisibleDist) {
                bestVisibleDist = dist
                bestVisible = side
            }
            continue
        }

        val exposed = !world.getBlockState(pos.relative(side)).isFullBox
        if (bestFallback == null || (exposed && !bestFallbackExposed) || (exposed == bestFallbackExposed && dist < bestFallbackDist)) {
            bestFallback = side
            bestFallbackExposed = exposed
            bestFallbackDist = dist
        }
    }
    return bestVisible ?: bestFallback
}

fun SafeClientEvent.canSee(pos: BlockPos, side: Direction): Boolean {
    val eyePos = player.eyePosition
    val vec = side.step
    val testVec = Vec3(
        pos.x + 0.5 + vec.x * 0.499,
        pos.y + 0.5 + vec.y * 0.499,
        pos.z + 0.5 + vec.z * 0.499
    )
    val result = world.clip(
        ClipContext(
            eyePos,
            testVec,
            ClipContext.Block.OUTLINE,
            ClipContext.Fluid.NONE,
            player
        )
    )
    return when (result.type) {
        HitResult.Type.MISS -> true
        HitResult.Type.BLOCK -> result.blockPos == pos && result.direction == side
        else -> false
    }
}

fun SafeClientEvent.canSeeBlock(pos: BlockPos): Boolean =
    Direction.entries.any { canSee(pos, it) }

fun SafeClientEvent.getMiningSide(pos: BlockPos, raytrace: Boolean = false): Direction? {
    val eyePos = player.eyePosition
    val visible = getVisibleSides(pos)
    if (visible.isEmpty()) return null

    var bestRaytraced: Direction? = null
    var bestRaytracedDist = Double.MAX_VALUE
    var bestExposed: Direction? = null
    var bestExposedDist = Double.MAX_VALUE
    var bestAny: Direction? = null
    var bestAnyDist = Double.MAX_VALUE

    for (side in visible) {
        val dist = eyePos.distanceToSqr(getHitVec(pos, side))
        if (canSee(pos, side)) {
            if (dist < bestRaytracedDist) {
                bestRaytracedDist = dist
                bestRaytraced = side
            }
        }
        if (raytrace) continue
        if (!world.getBlockState(pos.relative(side)).isFullBox && dist < bestExposedDist) {
            bestExposedDist = dist
            bestExposed = side
        }
        if (dist < bestAnyDist) {
            bestAnyDist = dist
            bestAny = side
        }
    }

    return if (raytrace) bestRaytraced else (bestRaytraced ?: bestExposed ?: bestAny)
}

fun SafeClientEvent.getClosestVisibleSide(pos: BlockPos): Direction? {
    val eyePos = player.eyePosition

    return getVisibleSides(pos)
        .minByOrNull { eyePos.distanceToSqr(getHitVec(pos, it)) }
}

/**
 * Get the "visible" sides related to player's eye position
 */
fun SafeClientEvent.getVisibleSides(pos: BlockPos, assumeAirAsFullBox: Boolean = false): Set<Direction> {
    val state = world.getBlockState(pos)
    return visibleSides(pos, assumeAirAsFullBox && state.isAir || state.isFullBox)
}

private fun SafeClientEvent.visibleSides(pos: BlockPos, isFullBox: Boolean): Set<Direction> {
    val eye = player.eyePosition
    val center = pos.toVec3dCenter()
    return EnumSet<Direction>()
        .checkAxis(eye.x - center.x, Direction.WEST, Direction.EAST, !isFullBox)
        .checkAxis(eye.y - center.y, Direction.DOWN, Direction.UP, !isFullBox)
        .checkAxis(eye.z - center.z, Direction.NORTH, Direction.SOUTH, !isFullBox)
}

fun SafeClientEvent.getEmptyVisibleSides(pos: BlockPos): Direction? {
    var directionFound: Direction? = null
    for (direction in Direction.values()) {
        val offsetPos = pos.relative(direction)
        if (!world.isAir(offsetPos)) continue
        directionFound = direction
    }

    return directionFound
}

private fun EnumSet<Direction>.checkAxis(
    diff: Double,
    negativeSide: Direction,
    positiveSide: Direction,
    bothIfInRange: Boolean
) =
    this.apply {
        when {
            diff < -0.5 -> {
                add(negativeSide)
            }

            diff > 0.5 -> {
                add(positiveSide)
            }

            else -> {
                if (bothIfInRange) {
                    add(negativeSide)
                    add(positiveSide)
                }
            }
        }
    }

fun getHitVec(pos: BlockPos, facing: Direction): Vec3 {
    val vec = facing.step
    return Vec3(vec.x * 0.5 + 0.5 + pos.x, vec.y * 0.5 + 0.5 + pos.y, vec.z * 0.5 + 0.5 + pos.z)
}

fun getHitVecOffset(facing: Direction): Vec3f {
    val vec = facing.step
    return Vec3f(vec.x * 0.5f + 0.5f, vec.y * 0.5f + 0.5f, vec.z * 0.5f + 0.5f)
}

/** Resolve the clicked support and face, including terrain planned earlier in this tick. */
fun SafeClientEvent.getPlacementHit(
    pos: BlockPos,
    airPlace: Boolean = false,
    range: Double = 5.0,
    strictDirection: Boolean = false,
    supports: Set<BlockPos> = emptySet(),
    states: Map<BlockPos, BlockState> = emptyMap()
): BlockHitResult? {
    val eye = player.eyePosition
    var best: BlockHitResult? = null
    var bestInteractable = true
    var bestDist = Double.POSITIVE_INFINITY
    for (side in Direction.entries) {
        val neighbor = pos.relative(side)
        val state = states[neighbor] ?: world.getBlockState(neighbor)
        if (side.axis.isHorizontal && state.block is RedstoneTorchBlock) continue
        if (neighbor !in supports && (state.isReplaceable || state.getCollisionShape(world, neighbor).isEmpty)) continue
        val face = side.opposite
        if (strictDirection && face !in getVisibleSides(neighbor, true)) continue
        val hit = getHitVec(neighbor, face)
        val dist = eye.distanceToSqr(hit)
        if (dist > range * range) continue
        val interactable = state.isInteractable
        if (best != null && (interactable && !bestInteractable || interactable == bestInteractable && dist >= bestDist)) continue
        best = BlockHitResult(hit, face, neighbor, false)
        bestInteractable = interactable
        bestDist = dist
    }
    if (best != null) return best
    return if (airPlace && player.eyePosition.distanceToSqr(pos.toVec3dCenter()) <= range * range)
        BlockHitResult(pos.toVec3dCenter(), Direction.UP, pos, false) else null
}

/** True means the interaction was sent/accepted locally, not confirmed by the server. */
fun SafeClientEvent.placeBlock(
    hit: BlockHitResult,
    hand: InteractionHand = InteractionHand.MAIN_HAND,
    rotate: Boolean = true,
    facing: Direction? = null,
    packet: Boolean = true,
    sneak: Boolean = true,
    swing: Boolean = true,
    renderPos: BlockPos? = null,
    sound: Boolean = false
): Boolean {
    if (player.getItemInHand(hand).isEmpty) return false
    if (rotate) {
        if (facing == null) RotationManager.rotateImmediately(hit.location)
        else RotationManager.rotateImmediately(facing.opposite.toYRot(), 5.0f)
    }
    var accepted = false
    val interact = {
        if (packet) {
            sendSequencedPacket(world) { ServerboundUseItemOnPacket(hand, hit, it) }
            accepted = true
        } else {
            accepted = playerController.useItemOn(player, hand, hit).consumesAction()
        }
    }
    val clickedState = world.getBlockState(hit.blockPos)
    val shouldSneak = clickedState.isInteractable || (sneak && clickedState.isReplaceable)
    if (shouldSneak) player.spoofSneak(interact) else interact()
    if (!accepted) return false
    if (swing) swing()
    if (renderPos != null) PlaceRender.renderBlocks[renderPos] = System.currentTimeMillis()
    if (sound && packet) {
        val stack = if (hand == InteractionHand.OFF_HAND) player.offhandItem else player.serverSideItem
        val block = (stack.item as? BlockItem)?.block
        val state = block?.getStateForPlacement(BlockPlaceContext(world, player, hand, stack, hit))
        state?.soundType?.let {
            world.playSound(player, renderPos ?: hit.blockPos, it.placeSound, SoundSource.BLOCKS,
                (it.volume + 1.0f) / 2.0f, it.pitch * 0.8f)
        }
    }
    return true
}

fun SafeClientEvent.placeBlock(
    item: Item,
    hit: BlockHitResult,
    rotate: Boolean = true,
    facing: Direction? = null,
    renderPos: BlockPos? = null,
    sound: Boolean = false
): Boolean {
    var sent = false
    return spoofHotbarWithSetting(item) {
        sent = placeBlock(hit, rotate = rotate, facing = facing, renderPos = renderPos, sound = sound)
    } && sent
}

fun SafeClientEvent.placeBlock(
    pos: BlockPos,
    item: Item? = null,
    airPlace: Boolean = false,
    rotate: Boolean = true,
    range: Double = 5.0,
    strictDirection: Boolean = false
): Boolean {
    if (!world.getBlockState(pos).isReplaceable || world.isOutsideBuildHeight(pos) || !world.worldBorder.isWithinBounds(pos)) return false
    val hit = getPlacementHit(pos, airPlace, range, strictDirection) ?: return false
    return if (item == null) placeBlock(hit, rotate = rotate, renderPos = pos)
    else placeBlock(item, hit, rotate = rotate, renderPos = pos)
}

fun SafeClientEvent.placeBlock(placeInfo: PlaceInfo, hand: InteractionHand = InteractionHand.MAIN_HAND): Boolean {
    if (!world.isPlaceable(placeInfo.placedPos)) return false
    return placeBlock(placeInfo.hitResult, hand, renderPos = placeInfo.placedPos, sound = true)
}

fun SafeClientEvent.placeBlock(placeInfo: PlaceInfo, slot: HotbarSlot): Boolean {
    var sent = false
    return spoofHotbar(slot) { sent = placeBlock(placeInfo) } && sent
}

fun SafeClientEvent.isStrictDirection(pos: BlockPos, side: Direction, strict: Boolean = true): Boolean =
    !strict || side in getVisibleSides(pos, true)

fun SafeClientEvent.isStrictDirection(pos: BlockPos, side: Direction, isFullBox: Boolean, strict: Boolean = true): Boolean =
    !strict || side in visibleSides(pos, isFullBox)
