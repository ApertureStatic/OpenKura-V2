package dev.dyzjct.kura.module.modules.player

import dev.dyzjct.kura.util.world.placeBlock
import dev.dyzjct.kura.util.world.BlockUtil
import dev.dyzjct.kura.util.world.BlockUtil.checkNearBlocksExtended
import dev.dyzjct.kura.util.inventory.slot.firstItem
import dev.dyzjct.kura.util.inventory.slot.hotbarSlots
import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.StageType
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.player.PlayerMoveEvent
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.hud.SpeedHUD.speed
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.graphic.Render3DEngine
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.world.getHitVec
import net.minecraft.world.phys.BlockHitResult
import dev.dyzjct.kura.util.inventory.HotbarSlot
import dev.dyzjct.kura.util.player.RotationUtils.getRotationToVec2f
import net.minecraft.world.item.BlockItem
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import java.awt.Color

object Scaffold : Module(name = "Scaffold", category = Category.PLAYER) {
    private var color by csetting("Color", Color(-0x77ff0100))
    private var rotate = bsetting("Rotate", true)
    private var strictRotate by bsetting("StrictRotate", false).isTrue(rotate)
    private var rotateSide by bsetting("RotateSide", false).isTrue(rotate)
    private var allowShift by bsetting("AllowShift", false)
    private var tower by bsetting("Tower", true)
    private var telly by bsetting("Telly", false)
    private var tellyTick by isetting("TellyTick", 300, 100, 500).isTrue { telly }

    //    private var tellyStartTick by isetting("Telly start", 3, 0, 11, 1).isTrue { telly }
//    private var tellyStopTick by isetting("Telly stop", 8, 0, 11, 1).isTrue { telly }

    private var safewalk by bsetting("SafeWalk", true)
    private var render by bsetting("Render", true)
    private var ignorer by bsetting("IgnorerRender", true)
    private var currentblock: BlockUtil.BlockPosWithFacing? = null
    private var spoofSlot: HotbarSlot? = null
    private var towerTick = 0
    private var tellyTickTimer = TimerUtils()
    private var lastPos: BlockPos? = null

    private var tellyed = false

    override fun onEnable() {
        spoofSlot = null
        lastPos = null
        tellyed = false
        towerTick = 0
    }

    init {
        onMotion { event ->
            if (player.onGround) {
                if (speed() > 20) {
                    player.deltaMovement.x = 0.0
                    player.deltaMovement.z = 0.0
                }
                tellyTickTimer.reset()
            }
            if (telly && !tellyTickTimer.passedMs(tellyTick.toLong())) return@onMotion
            lastPos?.let {
                if (rotate.value) {
                    event.setRotation(
                        getRotationToVec2f(it.toVec3dCenter(), side = rotateSide).x,
                        getRotationToVec2f(it.toVec3dCenter(), side = rotateSide).y
                    )
                }
            }
            when (event.stageType) {
                StageType.START -> {
                    spoofSlot = getBlockSlot() ?: return@onMotion
                    if (strictRotate) player.isSprinting = false
                    if (countValidBlocks() <= 0) {
                        currentblock = null
                        return@onMotion
                    }
                    currentblock = null
                    if (player.isShiftKeyDown && !allowShift) return@onMotion

                    val pos = player.blockPosition().below()

                    if (!world.getBlockState(pos).canBeReplaced()) return@onMotion
                    checkNearBlocksExtended(pos)?.let {
                        if (lastPos == null || it.position.y <= lastPos!!.y || it.position == lastPos!!.above() || !telly) currentblock =
                            it
                    } ?: return@onMotion

                    currentblock = checkNearBlocksExtended(pos)?.apply {
                        lastPos = position
                    } ?: return@onMotion
                    if (world.getBlockCollisions(
                            player,
                            player.boundingBox.inflate(-0.2, 0.0, -0.2).move(0.0, -0.5, 0.0)
                        ).iterator().hasNext()
                    ) return@onMotion
                    if (player.input.keyPresses.jump() && tower) {
                        player.needsSync = true
                        if (++towerTick < 10) {
                            player.jumpFromGround()
                        } else {
                            towerTick = 0
                        }
                    }
                }

                StageType.END -> {
                    currentblock?.let { currentblock ->
                        spoofSlot?.let { slot ->
                            dev.dyzjct.kura.manager.HotbarManager.run {
                                spoofHotbar(slot) {
                                    placeBlock(
                                        BlockHitResult(getHitVec(currentblock.position, currentblock.facing),
                                            currentblock.facing, currentblock.position, false),
                                        rotate = rotate.value,
                                        renderPos = if (ignorer) null else currentblock.position.relative(currentblock.facing)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        safeEventListener<PlayerMoveEvent> { event ->
            if (safewalk) doSafeWalk(event)
        }

        onRender3D { event ->
            if (render) {
                currentblock?.let {
                    Render3DEngine.drawFilledBox(
                        event.matrices,
                        AABB(it.position.relative(it.facing)),
                        Render2DEngine.injectAlpha(color, color.alpha)
                    )
                    Render3DEngine.drawBoxOutline(
                        AABB(it.position.relative(it.facing)),
                        Render2DEngine.injectAlpha(color, color.alpha),
                        2f
                    )
                }
            }
        }
    }

    private fun SafeClientEvent.isOffsetBBEmpty(x: Double, z: Double): Boolean {
        return !world.getBlockCollisions(player, player.boundingBox.inflate(-0.1, 0.0, -0.1).move(x, -2.0, z))
            .iterator().hasNext()
    }

    private fun SafeClientEvent.doSafeWalk(event: PlayerMoveEvent) {
        var x = event.vec.x
        val y = event.vec.y
        var z = event.vec.z
        if (player.onGround() && !player.noPhysics) {
            val increment = 0.05
            while (x != 0.0 && isOffsetBBEmpty(x, 0.0)) {
                if (x < increment && x >= -increment) {
                    x = 0.0
                } else if (x > 0.0) {
                    x -= increment
                } else {
                    x += increment
                }
            }
            while (z != 0.0 && isOffsetBBEmpty(0.0, z)) {
                if (z < increment && z >= -increment) {
                    z = 0.0
                } else if (z > 0.0) {
                    z -= increment
                } else {
                    z += increment
                }
            }
            while (x != 0.0 && z != 0.0 && isOffsetBBEmpty(x, z)) {
                if (x < increment && x >= -increment) {
                    x = 0.0
                } else if (x > 0.0) {
                    x -= increment
                } else {
                    x += increment
                }
                if (z < increment && z >= -increment) {
                    z = 0.0
                } else if (z > 0.0) {
                    z -= increment
                } else {
                    z += increment
                }
            }
        }
        event.vec.x = x
        event.vec.y = y
        event.vec.z = z
        event.cancelled = true
    }

    private fun SafeClientEvent.countValidBlocks(): Int {
        var n = 36
        var n2 = 0
        while (n < 45) {
            if (!player.inventory.getItem(if (n >= 36) n - 36 else n).isEmpty) {
                val itemStack = player.inventory.getItem(if (n >= 36) n - 36 else n)
                if (itemStack.item is BlockItem) {
                    if ((itemStack.item as BlockItem).block.defaultBlockState().isSolid) n2 += itemStack.count
                }
            }
            n++
        }
        return n2
    }

    private fun SafeClientEvent.getBlockSlot(): HotbarSlot? {
        return player.hotbarSlots.firstItem<BlockItem, HotbarSlot>()
    }
}
