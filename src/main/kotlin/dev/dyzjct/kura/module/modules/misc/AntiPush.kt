package dev.dyzjct.kura.module.modules.misc

import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.piston.PistonBaseBlock
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min

/**
 * Ported from Lalahack's AntiPushModule.
 *
 * Detects a piston that is about to push the player (extending moving piston, or an unextended
 * piston powered by adjacent redstone) and sends a small vertical position offset to the server so
 * the push is evaded. The offset is applied incrementally ([stepSize] per tick) and split across
 * several position packets ([maxPackets]) so the server accepts it as normal movement.
 */
object AntiPush : Module(
    name = "AntiPush",
    description = "Evades piston pushes with minimal vertical position spoofing.",
    category = Category.MISC
) {
    private val skipHeight by dsetting("SkipHeight", 0.02, 0.001, 1.5, 0.001)
    private val maxPackets by isetting("MaxPackets", 3, 1, 10)
    private val gradualReturn by bsetting("GradualReturn", true)
    private val stepSize by dsetting("StepSize", 0.0624, 0.01, 1.5, 0.01)
    private val movePause by bsetting("MovePause", true)

    private var flagged = false
    private var ratio = 0.0
    private var axis: Direction.Axis? = null
    private var axisSign = 1

    private data class PistonCandidate(val blockPos: BlockPos, val direction: Direction)

    private data class PushOffset(val axis: Direction.Axis, val sign: Int, val ratio: Double)

    init {
        safeEventListener<TickEvent.Pre> {
            if (!isEnabled) return@safeEventListener
            when {
                // Keep manual movement authoritative: drop the correction while the player is walking.
                movePause && isMovementKeyPressed() -> resetState()
                !isCollidingWithBlock() -> resetState()
                else -> {
                    val candidate = findPistonCandidate()
                    if (candidate == null) {
                        if (flagged) {
                            if (gradualReturn) tickPushRecovery() else resetState()
                        }
                    } else {
                        calcPushOffset(candidate)?.let { setTargetOffset(it) }
                    }
                }
            }
        }
    }

    override fun onEnable() = resetState()

    override fun onDisable() = resetState()

    override fun onLogout() = resetState()

    override fun getHudInfo(): String? =
        if (!flagged) null else String.format(Locale.ROOT, "%.3f %s", ratio, axis?.name ?: "")

    private fun SafeClientEvent.setTargetOffset(offset: PushOffset) {
        if (axis != null && axis != offset.axis) resetState()
        axis = offset.axis
        axisSign = offset.sign
        if (ratio < offset.ratio) ratio = min(ratio + stepSize, offset.ratio)
        sendPushCorrection()
        flagged = true
    }

    private fun SafeClientEvent.tickPushRecovery() {
        ratio -= stepSize
        if (ratio <= MIN_RATIO) {
            resetState()
        } else {
            sendPushCorrection()
        }
    }

    private fun SafeClientEvent.sendPushCorrection() {
        val currentAxis = axis ?: return
        if (!connection.connection.isConnected) return

        val amount = ratio * axisSign
        val dx = if (currentAxis == Direction.Axis.X) amount else 0.0
        val dy = if (currentAxis == Direction.Axis.Y) amount else 0.0
        val dz = if (currentAxis == Direction.Axis.Z) amount else 0.0

        val packets = min(maxPackets, ceil(abs(amount) / PACKET_STEP).toInt()).coerceAtLeast(1)
        val pos = player.position()
        val onGround = player.onGround()
        val horizontalCollision = player.horizontalCollision

        if (packets == 1) {
            connection.send(
                ServerboundMovePlayerPacket.Pos(
                    pos.x + dx, pos.y + dy, pos.z + dz, onGround, horizontalCollision
                )
            )
            return
        }
        for (i in 1..packets) {
            val progress = i.toDouble() / packets
            connection.send(
                ServerboundMovePlayerPacket.Pos(
                    pos.x + dx * progress,
                    pos.y + dy * progress,
                    pos.z + dz * progress,
                    onGround,
                    horizontalCollision
                )
            )
        }
    }

    private fun SafeClientEvent.calcPushOffset(candidate: PistonCandidate): PushOffset? {
        val box = player.boundingBox
        val pushBox = pushBox(candidate)
        if (!box.intersects(pushBox)) return null
        return calcEscapeOffset(box, pushBox)
    }

    /**
     * Picks the smallest vertical escape distance. Up is preferred unless going down is strictly
     * shorter; both need to be positive overlaps with the push box.
     */
    private fun calcEscapeOffset(box: AABB, pushBox: AABB): PushOffset? {
        val up = axisOverlap(box, pushBox, Direction.Axis.Y, 1)
        val down = axisOverlap(box, pushBox, Direction.Axis.Y, -1)
        return when {
            up > 0.0 && (down <= 0.0 || up < down) -> PushOffset(Direction.Axis.Y, 1, up)
            down > 0.0 -> PushOffset(Direction.Axis.Y, -1, down)
            else -> null
        }
    }

    private fun axisOverlap(box: AABB, pushBox: AABB, axis: Direction.Axis, sign: Int): Double {
        val boxMin: Double
        val boxMax: Double
        val pushMin: Double
        val pushMax: Double
        when (axis) {
            Direction.Axis.X -> {
                boxMin = box.minX
                boxMax = box.maxX
                pushMin = pushBox.minX
                pushMax = pushBox.maxX
            }

            Direction.Axis.Y -> {
                boxMin = box.minY
                boxMax = box.maxY
                pushMin = pushBox.minY
                pushMax = pushBox.maxY
            }

            Direction.Axis.Z -> {
                boxMin = box.minZ
                boxMax = box.maxZ
                pushMin = pushBox.minZ
                pushMax = pushBox.maxZ
            }
        }
        if (boxMax <= pushMin || boxMin >= pushMax) return -1.0
        return if (sign > 0) pushMax - boxMin + skipHeight else boxMax - pushMin + skipHeight
    }

    /**
     * The block in front of the piston, stretched half a block along the push direction: the volume
     * the piston head is going to occupy. Overlapping it is what actually gets the player pushed.
     */
    private fun pushBox(candidate: PistonCandidate): AABB {
        val base = AABB(candidate.blockPos.relative(candidate.direction))
        val stretched = base.expandTowards(
            candidate.direction.stepX * 0.5,
            candidate.direction.stepY * 0.5,
            candidate.direction.stepZ * 0.5
        )
        return stretched.minmax(base)
    }

    private fun SafeClientEvent.findPistonCandidate(): PistonCandidate? {
        val playerPos = player.position()
        val origin = player.blockPosition()
        var best: PistonCandidate? = null
        var bestDistanceSq = Double.MAX_VALUE
        val pos = BlockPos.MutableBlockPos()

        for (dx in -PISTON_SCAN_RADIUS..PISTON_SCAN_RADIUS) {
            for (dy in -PISTON_SCAN_RADIUS..PISTON_SCAN_RADIUS) {
                for (dz in -PISTON_SCAN_RADIUS..PISTON_SCAN_RADIUS) {
                    pos.set(origin.x + dx, origin.y + dy, origin.z + dz)
                    val state = world.getBlockState(pos)
                    val block = state.block

                    if (block === Blocks.MOVING_PISTON) {
                        val moving = world.getBlockEntity(pos) as? PistonMovingBlockEntity ?: continue
                        if (!moving.isExtending || moving.getProgress(0.0f) >= 1.0f) continue
                        val distanceSq = Vec3.atCenterOf(pos).distanceToSqr(playerPos)
                        if (distanceSq < bestDistanceSq) {
                            bestDistanceSq = distanceSq
                            best = PistonCandidate(pos.immutable(), moving.movementDirection)
                        }
                        continue
                    }

                    if (block is PistonBaseBlock && !state.getValue(PistonBaseBlock.EXTENDED)) {
                        if (!isPistonPushable(pos, state)) continue
                        val distanceSq = Vec3.atCenterOf(pos).distanceToSqr(playerPos)
                        if (distanceSq < bestDistanceSq) {
                            bestDistanceSq = distanceSq
                            best = PistonCandidate(pos.immutable(), state.getValue(PistonBaseBlock.FACING))
                        }
                    }
                }
            }
        }
        return best
    }

    /** An unextended piston only fires when powered; redstone directly adjacent is a good enough tell. */
    private fun SafeClientEvent.isPistonPushable(pos: BlockPos, state: BlockState): Boolean {
        val facing = state.getValue(PistonBaseBlock.FACING)
        for (direction in Direction.entries) {
            if (direction == facing) continue
            val neighbor = world.getBlockState(pos.relative(direction))
            if (neighbor.`is`(Blocks.REDSTONE_BLOCK) ||
                neighbor.`is`(Blocks.REDSTONE_TORCH) ||
                neighbor.`is`(Blocks.REDSTONE_WALL_TORCH)
            ) {
                return true
            }
        }
        return false
    }

    private fun SafeClientEvent.isMovementKeyPressed(): Boolean {
        val options = mc.options
        if (options.keyUp.isDown || options.keyDown.isDown ||
            options.keyLeft.isDown || options.keyRight.isDown
        ) {
            return true
        }
        val moveVector = player.input.moveVector
        return moveVector.x != 0.0f || moveVector.y != 0.0f
    }

    private fun SafeClientEvent.isCollidingWithBlock(): Boolean =
        !world.noBlockCollision(player, player.boundingBox.deflate(1.0e-7))

    private fun resetState() {
        flagged = false
        ratio = 0.0
        axis = null
        axisSign = 1
    }

    private const val PISTON_SCAN_RADIUS = 6
    private const val PACKET_STEP = 0.0624
    private const val MIN_RATIO = 0.001
}
