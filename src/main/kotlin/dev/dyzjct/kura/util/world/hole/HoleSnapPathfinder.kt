package dev.dyzjct.kura.util.world.hole

import dev.dyzjct.kura.util.combat.CrystalUtils
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import net.minecraft.world.level.block.Blocks
import net.minecraft.tags.FluidTags
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.core.Direction
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.Level
import java.util.PriorityQueue
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

object HoleSnapPathfinder {

    private const val MAX_EXPANDED_NODES = 2500
    private const val MAX_DROP_HEIGHT = 8
    private const val DOUBLE_HOLE_PENALTY = 0.15
    private const val OBBY_HOLE_PENALTY = 0.05

    private val CARDINAL_DIRS = arrayOf(
        1 to 0,
        -1 to 0,
        0 to 1,
        0 to -1
    )

    private val DIAGONAL_DIRS = arrayOf(
        1 to 1,
        1 to -1,
        -1 to 1,
        -1 to -1
    )

    data class TargetHole(
        val origin: BlockPos,
        val cells: List<BlockPos>,
        val center: Vec3,
        val isDouble: Boolean,
        val isBedrock: Boolean,
        val isPartiallyTrapped: Boolean
    ) {
        val boundingBox: AABB = if (cells.size == 1) {
            AABB(
                origin.x.toDouble(),
                center.y,
                origin.z.toDouble(),
                origin.x + 1.0,
                center.y + 1.8,
                origin.z + 1.0
            )
        } else {
            val second = cells[1]
            AABB(
                min(origin.x, second.x).toDouble(),
                center.y,
                min(origin.z, second.z).toDouble(),
                max(origin.x, second.x) + 1.0,
                center.y + 1.8,
                max(origin.z, second.z) + 1.0
            )
        }
    }

    data class Waypoint(
        val pos: Vec3,
        val nodePos: BlockPos,
        val isClimb: Boolean = false,
        val isDrop: Boolean = false,
        val isGapJump: Boolean = false
    )

    data class HolePath(
        val target: TargetHole,
        val waypoints: List<Waypoint>
    )

    private class SearchNode(
        val x: Int,
        val y: Int,
        val z: Int,
        val standY: Double,
        val g: Double,
        val parent: SearchNode?,
        val isClimb: Boolean,
        val isDrop: Boolean,
        val isGapJump: Boolean,
        val isAirborneStart: Boolean
    ) : Comparable<SearchNode> {
        override fun compareTo(other: SearchNode): Int = g.compareTo(other.g)
    }

    @JvmOverloads
    fun findBestPath(
        world: Level,
        startPos: Vec3,
        playerOnGround: Boolean,
        playerVelY: Double,
        range: Int,
        includeDouble: Boolean,
        maxClimbHeight: Double,
        maxNodes: Int = MAX_EXPANDED_NODES
    ): HolePath? {
        val rangeDouble = range.toDouble()
        val rangeSq = rangeDouble * rangeDouble
        val searchRadiusSq = (rangeDouble + 2.0) * (rangeDouble + 2.0)
        val maxDrop = min(range + 2, MAX_DROP_HEIGHT)

        val startX = Mth.floor(startPos.x)
        val startZ = Mth.floor(startPos.z)
        val startCellY = Mth.floor(startPos.y + 0.25)

        val groundedStandY = getStandY(world, startX, startCellY, startZ)
        val isAirborneStart = !playerOnGround || groundedStandY == null || abs(groundedStandY - startPos.y) > 0.65
        val startY = if (isAirborneStart) Mth.floor(startPos.y + 0.05) else startCellY
        val startStandY = if (isAirborneStart) startPos.y else groundedStandY!!

        val open = PriorityQueue<SearchNode>()
        val bestG = Long2DoubleOpenHashMap().apply { defaultReturnValue(Double.POSITIVE_INFINITY) }
        val holeCache = Long2ObjectOpenHashMap<TargetHole?>()

        val startNode = SearchNode(
            x = startX,
            y = startY,
            z = startZ,
            standY = startStandY,
            g = 0.0,
            parent = null,
            isClimb = false,
            isDrop = false,
            isGapJump = false,
            isAirborneStart = isAirborneStart
        )
        if (!isAirborneStart) {
            bestG.put(BlockPos.asLong(startX, startY, startZ), 0.0)
        }
        open.add(startNode)

        var bestGoalNode: SearchNode? = null
        var bestGoalHole: TargetHole? = null
        var bestGoalScore = Double.POSITIVE_INFINITY
        var expanded = 0

        val climbScanUp = ceil(maxClimbHeight).toInt().coerceAtLeast(1)
        val airborneRiseAllowance = if (isAirborneStart && playerVelY > 0.0) {
            min(1.25, playerVelY * 3.0)
        } else {
            0.25
        }

        val nodeLimit = min(maxNodes, MAX_EXPANDED_NODES)
        while (open.isNotEmpty() && expanded < nodeLimit) {
            val cur = open.poll()
            if (cur.g > bestGoalScore) break

            val curKey = BlockPos.asLong(cur.x, cur.y, cur.z)
            if (!cur.isAirborneStart && cur.g > bestG.get(curKey) + 1e-6) continue
            expanded++

            // Check whether current node is inside a valid target hole within range
            if (!cur.isAirborneStart || abs(cur.standY - cur.y) < 0.35) {
                val hole = if (holeCache.containsKey(curKey)) {
                    holeCache.get(curKey)
                } else {
                    findHoleContaining(world, BlockPos(cur.x, cur.y, cur.z), includeDouble).also {
                        holeCache.put(curKey, it)
                    }
                }
                if (hole != null && startPos.distanceToSqr(hole.center) <= rangeSq) {
                    val penalty = (if (hole.isDouble) DOUBLE_HOLE_PENALTY else 0.0) +
                        (if (hole.isBedrock) 0.0 else OBBY_HOLE_PENALTY)
                    val score = cur.g + penalty
                    if (score < bestGoalScore) {
                        bestGoalScore = score
                        bestGoalNode = cur
                        bestGoalHole = hole
                    }
                }
            }

            fun tryEnqueue(
                nx: Int,
                ny: Int,
                nz: Int,
                standYN: Double,
                edgeCost: Double,
                isClimb: Boolean,
                isDrop: Boolean,
                isGapJump: Boolean
            ) {
                val dx0 = (nx + 0.5) - startPos.x
                val dy0 = standYN - startPos.y
                val dz0 = (nz + 0.5) - startPos.z
                if (dx0 * dx0 + dy0 * dy0 + dz0 * dz0 > searchRadiusSq) return

                val ng = cur.g + edgeCost
                if (ng >= bestGoalScore) return

                val nKey = BlockPos.asLong(nx, ny, nz)
                if (ng + 1e-6 < bestG.get(nKey)) {
                    bestG.put(nKey, ng)
                    open.add(
                        SearchNode(
                            x = nx,
                            y = ny,
                            z = nz,
                            standY = standYN,
                            g = ng,
                            parent = cur,
                            isClimb = isClimb,
                            isDrop = isDrop,
                            isGapJump = isGapJump,
                            isAirborneStart = false
                        )
                    )
                }
            }

            // If airborne start, allow dropping straight down to the surface directly underneath
            if (cur.isAirborneStart) {
                val minDropY = max(world.minY + 1, cur.y - maxDrop)
                for (ny in cur.y downTo minDropY) {
                    val standYN = getStandY(world, cur.x, ny, cur.z)
                    if (standYN != null && standYN <= cur.standY + 0.1) {
                        if (canStandAt(world, cur.x, ny, cur.z, standYN) &&
                            isDropColumnClear(world, cur.x, cur.z, standYN, cur.standY)
                        ) {
                            val dropCost = 0.4 + (cur.standY - standYN) * 0.2 + getHazardPenalty(world, cur.x, ny, cur.z)
                            tryEnqueue(cur.x, ny, cur.z, standYN, dropCost, isClimb = false, isDrop = true, isGapJump = false)
                        }
                        break
                    }
                    if (hasSolidBlockAt(world, cur.x, ny, cur.z)) break
                }
            }

            val allowedClimb = if (cur.isAirborneStart) airborneRiseAllowance else maxClimbHeight

            // 1. Cardinal transitions
            for ((dx, dz) in CARDINAL_DIRS) {
                val nx = cur.x + dx
                val nz = cur.z + dz
                if (!world.chunkSource.hasChunk(nx shr 4, nz shr 4)) continue

                val maxY = min(world.maxY - 2, cur.y + climbScanUp)
                val minY = max(world.minY + 1, cur.y - maxDrop)

                for (ny in maxY downTo minY) {
                    val standYN = getStandY(world, nx, ny, nz)
                    if (standYN == null) {
                        // Stop falling through solid ceilings/blocks below current standing level
                        if (ny < cur.y && hasSolidBlockAt(world, nx, ny, nz)) break
                        continue
                    }

                    val dy = standYN - cur.standY
                    if (dy > allowedClimb) continue
                    if (dy < -maxDrop) break

                    if (canStandAt(world, nx, ny, nz, standYN)) {
                        val validTransition = when {
                            dy > 0.6 -> isHeadroomClear(world, cur.x, cur.z, cur.standY, standYN)
                            dy >= -0.6 -> {
                                val topStand = max(cur.standY, standYN)
                                if (dy > 0.01) isHeadroomClear(world, cur.x, cur.z, cur.standY, topStand)
                                else isDropColumnClear(world, nx, nz, standYN, cur.standY)
                            }
                            else -> isDropColumnClear(world, nx, nz, standYN, cur.standY)
                        }

                        if (validTransition) {
                            val hazard = getHazardPenalty(world, nx, ny, nz)
                            val cost = when {
                                dy > 0.6 -> 1.0 + dy * 0.45 + hazard
                                dy < -0.6 -> 1.0 + (-dy) * 0.2 + hazard
                                else -> 1.0 + abs(dy) * 0.2 + hazard
                            }
                            tryEnqueue(
                                nx = nx,
                                ny = ny,
                                nz = nz,
                                standYN = standYN,
                                edgeCost = cost,
                                isClimb = dy > 0.6,
                                isDrop = dy < -0.6,
                                isGapJump = false
                            )
                        }
                    }

                    // Once we've hit a solid surface at or below our standing height, we can't drop past it
                    if (standYN <= cur.standY + 0.6) break
                }
            }

            // 2. Diagonal transitions (with corner collision safety)
            val diagClimb = min(allowedClimb, 1.25)
            for ((dx, dz) in DIAGONAL_DIRS) {
                val nx = cur.x + dx
                val nz = cur.z + dz
                if (!world.chunkSource.hasChunk(nx shr 4, nz shr 4)) continue

                val c1x = cur.x + dx
                val c1z = cur.z
                val c2x = cur.x
                val c2z = cur.z + dz

                val maxY = min(world.maxY - 2, cur.y + 1)
                val minY = max(world.minY + 1, cur.y - maxDrop)

                for (ny in maxY downTo minY) {
                    val standYN = getStandY(world, nx, ny, nz)
                    if (standYN == null) {
                        if (ny < cur.y && hasSolidBlockAt(world, nx, ny, nz)) break
                        continue
                    }

                    val dy = standYN - cur.standY
                    if (dy > diagClimb) continue
                    if (dy < -maxDrop) break

                    if (canStandAt(world, nx, ny, nz, standYN)) {
                        val checkBase = max(cur.standY, standYN)
                        val cornersClear = isBoxClearOfBlocksAndLava(
                            world,
                            c1x + 0.2, checkBase + 0.01, c1z + 0.2,
                            c1x + 0.8, checkBase + 1.79, c1z + 0.8
                        ) && isBoxClearOfBlocksAndLava(
                            world,
                            c2x + 0.2, checkBase + 0.01, c2z + 0.2,
                            c2x + 0.8, checkBase + 1.79, c2z + 0.8
                        )

                        if (cornersClear) {
                            // When not dropping, ensure at least one adjacent corner has floor support
                            val hasCornerSupport = dy < -0.6 || cur.isAirborneStart ||
                                hasSupportNear(world, c1x, cur.standY, c1z) ||
                                hasSupportNear(world, c2x, cur.standY, c2z)

                            val verticalOk = when {
                                dy > 0.01 -> isHeadroomClear(world, cur.x, cur.z, cur.standY, standYN)
                                dy < -0.01 -> isDropColumnClear(world, nx, nz, standYN, cur.standY)
                                else -> true
                            }

                            if (hasCornerSupport && verticalOk) {
                                val hazard = getHazardPenalty(world, nx, ny, nz)
                                val cost = when {
                                    dy > 0.6 -> 1.4142 + dy * 0.55 + hazard
                                    dy < -0.6 -> 1.4142 + (-dy) * 0.2 + hazard
                                    else -> 1.4142 + abs(dy) * 0.2 + hazard
                                }
                                tryEnqueue(
                                    nx = nx,
                                    ny = ny,
                                    nz = nz,
                                    standYN = standYN,
                                    edgeCost = cost,
                                    isClimb = dy > 0.6,
                                    isDrop = dy < -0.6,
                                    isGapJump = false
                                )
                            }
                        }
                    }

                    if (standYN <= cur.standY + 0.6) break
                }
            }

            // 3. 1-block gap jump transitions (for pits, trenches, lava gaps)
            if (!cur.isAirborneStart) {
                val canTakeOff = isBoxClearOfBlocksAndLava(
                    world,
                    cur.x + 0.2, cur.standY + 0.01, cur.z + 0.2,
                    cur.x + 0.8, cur.standY + 2.8, cur.z + 0.8
                )
                if (canTakeOff) {
                    for ((dx, dz) in CARDINAL_DIRS) {
                        val mx = cur.x + dx
                        val mz = cur.z + dz
                        val nx = cur.x + dx * 2
                        val nz = cur.z + dz * 2
                        if (!world.chunkSource.hasChunk(nx shr 4, nz shr 4)) continue

                        // Only consider gap jump if middle cell doesn't already have normal walkable flat ground
                        val midFlat = getStandY(world, mx, cur.y, mz)
                        if (midFlat != null && abs(midFlat - cur.standY) <= 0.6 &&
                            canStandAt(world, mx, cur.y, mz, midFlat) &&
                            getHazardPenalty(world, mx, cur.y, mz) < 1.0
                        ) continue

                        // Check air arc over middle block
                        if (!isBoxClearOfBlocksAndLava(
                                world,
                                mx + 0.2, cur.standY + 0.25, mz + 0.2,
                                mx + 0.8, cur.standY + 2.8, mz + 0.8
                            )
                        ) continue

                        val maxLandingY = min(world.maxY - 2, cur.y + 1)
                        val minLandingY = max(world.minY + 1, cur.y - maxDrop)
                        for (ny in maxLandingY downTo minLandingY) {
                            val standYN = getStandY(world, nx, ny, nz)
                            if (standYN == null) {
                                if (ny < cur.y && hasSolidBlockAt(world, nx, ny, nz)) break
                                continue
                            }
                            val dy = standYN - cur.standY
                            if (dy > 0.5) continue
                            if (dy < -maxDrop) break

                            if (canStandAt(world, nx, ny, nz, standYN) &&
                                isBoxClearOfBlocksAndLava(
                                    world,
                                    nx + 0.2, standYN + 0.01, nz + 0.2,
                                    nx + 0.8, max(cur.standY + 2.3, standYN + 1.79), nz + 0.8
                                )
                            ) {
                                val cost = 2.6 + (if (dy < 0) -dy * 0.2 else dy * 0.5) + getHazardPenalty(world, nx, ny, nz)
                                tryEnqueue(
                                    nx = nx,
                                    ny = ny,
                                    nz = nz,
                                    standYN = standYN,
                                    edgeCost = cost,
                                    isClimb = dy > 0.05,
                                    isDrop = dy < -0.6,
                                    isGapJump = true
                                )
                            }
                            if (standYN <= cur.standY + 0.6) break
                        }
                    }
                }
            }
        }

        val goalNode = bestGoalNode ?: return null
        val goalHole = bestGoalHole ?: return null

        return buildPath(world, goalNode, goalHole)
    }

    private fun buildPath(world: Level, goalNode: SearchNode, target: TargetHole): HolePath {
        val rawNodes = ArrayList<SearchNode>()
        var node: SearchNode? = goalNode
        while (node != null) {
            rawNodes.add(node)
            node = node.parent
        }
        rawNodes.reverse()

        // Already standing inside target hole cell
        if (rawNodes.size <= 1) {
            return HolePath(
                target = target,
                waypoints = listOf(
                    Waypoint(
                        pos = target.center,
                        nodePos = BlockPos(goalNode.x, goalNode.y, goalNode.z)
                    )
                )
            )
        }

        // Convert to waypoints (skipping start node index 0)
        val waypoints = ArrayList<Waypoint>(rawNodes.size + 1)
        for (i in 1 until rawNodes.size) {
            val n = rawNodes[i]
            waypoints.add(
                Waypoint(
                    pos = Vec3(n.x + 0.5, n.standY, n.z + 0.5),
                    nodePos = BlockPos(n.x, n.y, n.z),
                    isClimb = n.isClimb,
                    isDrop = n.isDrop,
                    isGapJump = n.isGapJump
                )
            )
        }

        // Smooth flat segments using swept-box line-of-sight checks so open terrain walks straight
        val smoothed = smoothFlatWaypoints(world, rawNodes[0], waypoints)

        // Finalize entry into the target hole center
        val lastIdx = smoothed.lastIndex
        val lastWp = smoothed[lastIdx]
        if (!target.isDouble) {
            smoothed[lastIdx] = lastWp.copy(pos = target.center)
        } else {
            val prevPos = if (lastIdx > 0) smoothed[lastIdx - 1].pos else Vec3(rawNodes[0].x + 0.5, rawNodes[0].standY, rawNodes[0].z + 0.5)
            val canDropDirectToCenter = !target.isPartiallyTrapped &&
                canSweepClear(world, prevPos, target.center, max(prevPos.y, target.center.y))

            if (canDropDirectToCenter) {
                smoothed[lastIdx] = lastWp.copy(pos = target.center)
            } else {
                // First enter the open cell, then slide to the exact double-hole midpoint
                smoothed[lastIdx] = lastWp.copy(pos = Vec3(lastWp.nodePos.x + 0.5, target.center.y, lastWp.nodePos.z + 0.5))
                if (smoothed[lastIdx].pos.distanceToSqr(target.center) > 0.01) {
                    smoothed.add(
                        Waypoint(
                            pos = target.center,
                            nodePos = target.origin,
                            isClimb = false,
                            isDrop = false,
                            isGapJump = false
                        )
                    )
                }
            }
        }

        return HolePath(target, smoothed)
    }

    private fun smoothFlatWaypoints(
        world: Level,
        startNode: SearchNode,
        waypoints: List<Waypoint>
    ): ArrayList<Waypoint> {
        if (waypoints.size <= 1) return ArrayList(waypoints)

        val result = ArrayList<Waypoint>(waypoints.size)
        var anchorPos = Vec3(startNode.x + 0.5, startNode.standY, startNode.z + 0.5)
        var i = 0

        while (i < waypoints.size) {
            val current = waypoints[i]
            if (current.isClimb || current.isDrop || current.isGapJump || abs(current.pos.y - anchorPos.y) > 0.05) {
                result.add(current)
                anchorPos = current.pos
                i++
                continue
            }

            // Try to jump ahead along contiguous flat waypoints while swept box + floor remain clear
            var furthest = i
            var j = i + 1
            while (j < waypoints.size) {
                val candidate = waypoints[j]
                if (candidate.isClimb || candidate.isDrop || candidate.isGapJump ||
                    abs(candidate.pos.y - anchorPos.y) > 0.05
                ) break
                if (canWalkStraightFlat(world, anchorPos, candidate.pos)) {
                    furthest = j
                }
                j++
            }

            result.add(waypoints[furthest])
            anchorPos = waypoints[furthest].pos
            i = furthest + 1
        }

        return result
    }

    private fun canWalkStraightFlat(world: Level, from: Vec3, to: Vec3): Boolean {
        val dist = hypot(to.x - from.x, to.z - from.z)
        if (dist < 0.05) return true
        val steps = ceil(dist / 0.25).toInt().coerceAtLeast(1)
        val y = from.y
        for (s in 1..steps) {
            val t = s.toDouble() / steps
            val sx = from.x + (to.x - from.x) * t
            val sz = from.z + (to.z - from.z) * t
            // Body clearance with slight safety margin so corners are never snagged
            if (!isBoxClearOfBlocksAndLava(world, sx - 0.31, y + 0.01, sz - 0.31, sx + 0.31, y + 1.79, sz + 0.31)) {
                return false
            }
            // Floor support check so we never shortcut across a pit or gap
            val floorBox = AABB(sx - 0.25, y - 0.55, sz - 0.25, sx + 0.25, y + 0.05, sz + 0.25)
            if (!world.getBlockCollisions(null, floorBox).iterator().hasNext()) {
                return false
            }
            val bp = BlockPos(Mth.floor(sx), Mth.floor(y), Mth.floor(sz))
            if (getHazardPenalty(world, bp.x, bp.y, bp.z) >= 1.0) return false
        }
        return true
    }

    private fun canSweepClear(world: Level, from: Vec3, to: Vec3, checkY: Double): Boolean {
        val dist = hypot(to.x - from.x, to.z - from.z)
        if (dist < 0.05) return true
        val steps = ceil(dist / 0.25).toInt().coerceAtLeast(1)
        for (s in 1..steps) {
            val t = s.toDouble() / steps
            val sx = from.x + (to.x - from.x) * t
            val sz = from.z + (to.z - from.z) * t
            if (!isBoxClearOfBlocksAndLava(world, sx - 0.31, checkY + 0.01, sz - 0.31, sx + 0.31, checkY + 1.79, sz + 0.31)) {
                return false
            }
        }
        return true
    }

    fun isHoleValid(world: Level, target: TargetHole, includeDouble: Boolean): Boolean {
        if (target.isDouble && !includeDouble) return false
        val refreshed = if (!target.isDouble) {
            checkSingleHole(world, target.origin)
        } else {
            val second = target.cells[1]
            if (second.x == target.origin.x + 1) {
                checkDoubleHoleX(world, target.origin)
            } else {
                checkDoubleHoleZ(world, target.origin)
            }
        }
        return refreshed != null
    }

    fun isPathStillClear(world: Level, path: HolePath, fromIndex: Int): Boolean {
        for (i in fromIndex until path.waypoints.size) {
            val wp = path.waypoints[i]
            val p = wp.pos
            if (!isBoxClearOfBlocksAndLava(world, p.x - 0.28, p.y + 0.01, p.z - 0.28, p.x + 0.28, p.y + 1.79, p.z + 0.28)) {
                return false
            }
        }
        return true
    }

    fun findHoleAt(world: Level, pos: Vec3, includeDouble: Boolean): TargetHole? {
        val bp = BlockPos(Mth.floor(pos.x), Mth.floor(pos.y + 0.25), Mth.floor(pos.z))
        return findHoleContaining(world, bp, includeDouble)
    }

    fun findHoleContaining(world: Level, pos: BlockPos, includeDouble: Boolean): TargetHole? {
        if (pos.y <= world.minY || pos.y >= world.maxY - 2) return null
        if (!isHoleBottomPassable(world, pos)) return null

        checkSingleHole(world, pos)?.let { return it }

        if (includeDouble) {
            checkDoubleHoleX(world, pos)?.let { return it }
            checkDoubleHoleX(world, pos.west())?.let { return it }
            checkDoubleHoleZ(world, pos)?.let { return it }
            checkDoubleHoleZ(world, pos.north())?.let { return it }
        }
        return null
    }

    private fun checkSingleHole(world: Level, pos: BlockPos): TargetHole? {
        if (!isHoleBottomPassable(world, pos) || !isHoleHeadPassable(world, pos.above())) return null

        val down = pos.below()
        val north = pos.north()
        val south = pos.south()
        val east = pos.east()
        val west = pos.west()

        if (!isHoleSurroundBlock(world, down) ||
            !isHoleSurroundBlock(world, north) ||
            !isHoleSurroundBlock(world, south) ||
            !isHoleSurroundBlock(world, east) ||
            !isHoleSurroundBlock(world, west)
        ) return null

        val isBedrock = world.getBlockState(down).block == Blocks.BEDROCK &&
            world.getBlockState(north).block == Blocks.BEDROCK &&
            world.getBlockState(south).block == Blocks.BEDROCK &&
            world.getBlockState(east).block == Blocks.BEDROCK &&
            world.getBlockState(west).block == Blocks.BEDROCK

        val floorTop = getHoleFloorTopY(world, pos)
        val trapped = !isHoleHeadPassable(world, pos.above(2))

        return TargetHole(
            origin = pos.immutable(),
            cells = listOf(pos.immutable()),
            center = Vec3(pos.x + 0.5, floorTop, pos.z + 0.5),
            isDouble = false,
            isBedrock = isBedrock,
            isPartiallyTrapped = trapped
        )
    }

    private fun checkDoubleHoleX(world: Level, origin: BlockPos): TargetHole? {
        val east = origin.east()
        if (!isHoleBottomPassable(world, origin) || !isHoleHeadPassable(world, origin.above())) return null
        if (!isHoleBottomPassable(world, east) || !isHoleHeadPassable(world, east.above())) return null

        val surround = arrayOf(
            origin.below(),
            east.below(),
            origin.west(),
            origin.north(),
            origin.south(),
            east.east(),
            east.north(),
            east.south()
        )
        var allBedrock = true
        for (bp in surround) {
            if (!isHoleSurroundBlock(world, bp)) return null
            if (world.getBlockState(bp).block != Blocks.BEDROCK) allBedrock = false
        }

        val floorTop = max(getHoleFloorTopY(world, origin), getHoleFloorTopY(world, east))
        val trapped0 = !isHoleHeadPassable(world, origin.above(2))
        val trapped1 = !isHoleHeadPassable(world, east.above(2))

        return TargetHole(
            origin = origin.immutable(),
            cells = listOf(origin.immutable(), east.immutable()),
            center = Vec3(origin.x + 1.0, floorTop, origin.z + 0.5),
            isDouble = true,
            isBedrock = allBedrock,
            isPartiallyTrapped = trapped0 || trapped1
        )
    }

    private fun checkDoubleHoleZ(world: Level, origin: BlockPos): TargetHole? {
        val south = origin.south()
        if (!isHoleBottomPassable(world, origin) || !isHoleHeadPassable(world, origin.above())) return null
        if (!isHoleBottomPassable(world, south) || !isHoleHeadPassable(world, south.above())) return null

        val surround = arrayOf(
            origin.below(),
            south.below(),
            origin.north(),
            origin.west(),
            origin.east(),
            south.south(),
            south.west(),
            south.east()
        )
        var allBedrock = true
        for (bp in surround) {
            if (!isHoleSurroundBlock(world, bp)) return null
            if (world.getBlockState(bp).block != Blocks.BEDROCK) allBedrock = false
        }

        val floorTop = max(getHoleFloorTopY(world, origin), getHoleFloorTopY(world, south))
        val trapped0 = !isHoleHeadPassable(world, origin.above(2))
        val trapped1 = !isHoleHeadPassable(world, south.above(2))

        return TargetHole(
            origin = origin.immutable(),
            cells = listOf(origin.immutable(), south.immutable()),
            center = Vec3(origin.x + 0.5, floorTop, origin.z + 1.0),
            isDouble = true,
            isBedrock = allBedrock,
            isPartiallyTrapped = trapped0 || trapped1
        )
    }

    private fun getHoleFloorTopY(world: Level, cell: BlockPos): Double {
        val bottomMax = getCollisionMaxY(world, cell.x, cell.y, cell.z)
        if (bottomMax > 0.0) return cell.y + bottomMax
        val floorMax = getCollisionMaxY(world, cell.x, cell.y - 1, cell.z)
        return if (floorMax > 0.0) (cell.y - 1) + floorMax else cell.y.toDouble()
    }

    private fun isHoleBottomPassable(world: Level, pos: BlockPos): Boolean {
        val state = world.getBlockState(pos)
        if (!state.fluidState.isEmpty) return false
        val block = state.block
        if (block == Blocks.COBWEB || block == Blocks.POWDER_SNOW || block == Blocks.SWEET_BERRY_BUSH) return false
        val shape = state.getCollisionShape(world, pos)
        return shape.isEmpty || shape.max(Direction.Axis.Y) <= 0.125
    }

    private fun isHoleHeadPassable(world: Level, pos: BlockPos): Boolean {
        val state = world.getBlockState(pos)
        if (!state.fluidState.isEmpty) return false
        val block = state.block
        if (block == Blocks.COBWEB || block == Blocks.POWDER_SNOW || block == Blocks.SWEET_BERRY_BUSH) return false
        return state.getCollisionShape(world, pos).isEmpty
    }

    private fun isHoleSurroundBlock(world: Level, pos: BlockPos): Boolean {
        val state = world.getBlockState(pos)
        if (state.block == Blocks.BEDROCK) return true
        if (!CrystalUtils.isResistant(state)) return false
        return !state.getCollisionShape(world, pos).isEmpty
    }

    private fun getStandY(world: Level, x: Int, y: Int, z: Int): Double? {
        if (y <= world.minY || y >= world.maxY - 1) return null
        val h0 = getCollisionMaxY(world, x, y, z)
        if (h0 > 0.0) {
            return if (h0 <= 0.6) y + h0 else null
        }
        val hBelow = getCollisionMaxY(world, x, y - 1, z)
        return if (hBelow > 0.6) (y - 1) + hBelow else null
    }

    private fun getCollisionMaxY(world: Level, x: Int, y: Int, z: Int): Double {
        val pos = BlockPos(x, y, z)
        val state = world.getBlockState(pos)
        if (state.isAir) return -1.0
        val shape = state.getCollisionShape(world, pos)
        if (shape.isEmpty) return -1.0
        return shape.max(Direction.Axis.Y)
    }

    private fun hasSolidBlockAt(world: Level, x: Int, y: Int, z: Int): Boolean {
        return getCollisionMaxY(world, x, y, z) > 0.0
    }

    private fun hasSupportNear(world: Level, x: Int, standY: Double, z: Int): Boolean {
        val box = AABB(x + 0.15, standY - 0.65, z + 0.15, x + 0.85, standY + 0.05, z + 0.85)
        return world.getBlockCollisions(null, box).iterator().hasNext()
    }

    private fun canStandAt(world: Level, x: Int, y: Int, z: Int, standY: Double): Boolean {
        if (isLavaAt(world, x, y, z) || isLavaAt(world, x, y + 1, z)) return false
        val box = AABB(x + 0.2, standY + 0.01, z + 0.2, x + 0.8, standY + 1.79, z + 0.8)
        return !world.getBlockCollisions(null, box).iterator().hasNext()
    }

    private fun isHeadroomClear(world: Level, x: Int, z: Int, fromStandY: Double, toStandY: Double): Boolean {
        return isBoxClearOfBlocksAndLava(
            world,
            x + 0.2, fromStandY + 0.01, z + 0.2,
            x + 0.8, toStandY + 1.79, z + 0.8
        )
    }

    private fun isDropColumnClear(world: Level, x: Int, z: Int, bottomStandY: Double, topStandY: Double): Boolean {
        return isBoxClearOfBlocksAndLava(
            world,
            x + 0.2, bottomStandY + 0.01, z + 0.2,
            x + 0.8, topStandY + 1.79, z + 0.8
        )
    }

    private fun isBoxClearOfBlocksAndLava(
        world: Level,
        minX: Double,
        minY: Double,
        minZ: Double,
        maxX: Double,
        maxY: Double,
        maxZ: Double
    ): Boolean {
        val box = AABB(minX, minY, minZ, maxX, maxY, maxZ)
        if (world.getBlockCollisions(null, box).iterator().hasNext()) return false

        val bx0 = Mth.floor(minX)
        val bx1 = Mth.floor(maxX)
        val by0 = Mth.floor(minY)
        val by1 = Mth.floor(maxY)
        val bz0 = Mth.floor(minZ)
        val bz1 = Mth.floor(maxZ)
        val mutable = BlockPos.MutableBlockPos()
        for (x in bx0..bx1) {
            for (y in by0..by1) {
                for (z in bz0..bz1) {
                    mutable.set(x, y, z)
                    if (world.getBlockState(mutable).fluidState.`is`(FluidTags.LAVA)) return false
                }
            }
        }
        return true
    }

    private fun isLavaAt(world: Level, x: Int, y: Int, z: Int): Boolean {
        return world.getBlockState(BlockPos(x, y, z)).fluidState.`is`(FluidTags.LAVA)
    }

    private fun getHazardPenalty(world: Level, x: Int, y: Int, z: Int): Double {
        var penalty = 0.0
        for (dy in 0..1) {
            val state = world.getBlockState(BlockPos(x, y + dy, z))
            when {
                state.block == Blocks.COBWEB || state.block == Blocks.POWDER_SNOW || state.block == Blocks.SWEET_BERRY_BUSH -> penalty += 8.0
                state.block == Blocks.FIRE || state.block == Blocks.SOUL_FIRE -> penalty += 5.0
                state.fluidState.`is`(FluidTags.WATER) -> penalty += 2.5
            }
        }
        return penalty
    }
}
