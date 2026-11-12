package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.util.combat.getTarget
import dev.dyzjct.kura.util.entity.EntityUtils.boxCheck
import dev.dyzjct.kura.util.inventory.slot.firstBlock
import dev.dyzjct.kura.util.inventory.slot.hotbarSlots
import dev.dyzjct.kura.util.math.distanceSqToCenter
import dev.dyzjct.kura.util.math.toBox
import dev.dyzjct.kura.util.player.getTargetSpeed
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbar
import dev.dyzjct.kura.manager.HotbarManager.swapSpoof
import dev.dyzjct.kura.manager.RotationManager.applyRotation
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.util.time.TickTimer
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.world.BlockUtil.checkNearBlocksExtended
import dev.dyzjct.kura.util.extension.fastPos
import dev.dyzjct.kura.util.extension.sendSequencedPacket
import dev.dyzjct.kura.util.extension.sq
import net.minecraft.block.Blocks

object HeadTrap : Module(name = "HeadTrap", description = "1!5!", category = Category.COMBAT) {

    private var placeDelay = isetting("PlaceDelay", 10, 0, 1000)
    private var airPlace = bsetting("AirPlace", false)
    //private var rotate by bsetting("Rotate", false)
    private val rotationSpeed by dsetting("RotationSpeed", 10.0, 1.0, 10.0)//.isTrue { rotate }
    private var bypass = bsetting("SpoofBypass", true)
    private var topBlock = msetting("TopBlock", TopBlock.Obi)
    private var maxSpeed = dsetting("MaxSpeed", 2.0, 0.0, 20.0)
    private var placeTimer = TimerUtils()

    init {
        onMotion {
            var supportSlot = player.hotbarSlots.firstBlock(Blocks.OBSIDIAN)
            when (topBlock.value) {
                TopBlock.Obi -> {
                    supportSlot = player.hotbarSlots.firstBlock(Blocks.OBSIDIAN)
                }

                TopBlock.Anchor -> {
                    supportSlot = player.hotbarSlots.firstBlock(Blocks.RESPAWN_ANCHOR)
                }

                TopBlock.Web -> {
                    supportSlot = player.hotbarSlots.firstBlock(Blocks.COBWEB)
                }
            }

            supportSlot?.let { slot ->
                getTarget(CombatSystem.targetRange)?.let { target ->
                    if (getTargetSpeed(target) > maxSpeed.value) {
                        return@onMotion
                    }
                    if (airPlace.value) {
                        if (placeTimer.tickAndReset(placeDelay.value)) {
                            //if (rotate)
                             applyRotation(
                                vec3d = target.blockPos.up(2).toCenterPos(),
                                speed = rotationSpeed,
                                callback = { record ->

                                    if (record.isActive) {
                                        if (bypass.value) swapSpoof(slot) {
                                            sendSequencedPacket(world) { seq ->
                                                fastPos(pos = target.blockPos.up(2), sequence = seq)
                                            }
                                        } else {
                                            spoofHotbar(slot) {
                                                sendSequencedPacket(world) { seq ->
                                                    fastPos(pos = target.blockPos.up(2), sequence = seq)
                                                }
                                            }
                                        }
                                    }
                                })
                        }

                    } else if (boxCheck(target.blockPos.up(2).toBox(), true)) {
                        checkNearBlocksExtended(target.blockPos.up(2))?.let { block ->
                            if (player.distanceSqToCenter(block.position.offset(block.facing)) <= CombatSystem.placeRange.sq) {
                                if (!world.isAir(block.position.offset(block.facing))) return@onMotion
                                if (placeTimer.tickAndReset(placeDelay.value)) {
                                    //if (rotate)
                                    applyRotation(
                                        vec3d = block.position.offset(block.facing).toCenterPos(),
                                        speed = rotationSpeed,
                                        callback = { record ->

                                            if (record.isActive) {
                                                if (bypass.value) {
                                                    swapSpoof(slot) {
                                                        sendSequencedPacket(world) {
                                                            fastPos(block.position.offset(block.facing))
                                                        }
                                                    }
                                                } else {
                                                    spoofHotbar(slot) {
                                                        sendSequencedPacket(world) {
                                                            fastPos(block.position.offset(block.facing))
                                                        }
                                                    }
                                                }
                                            }

                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    enum class TopBlock {
        Obi, Anchor, Web
    }
}