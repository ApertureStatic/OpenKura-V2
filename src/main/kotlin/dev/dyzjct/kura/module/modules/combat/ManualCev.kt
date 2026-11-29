package dev.dyzjct.kura.module.modules.combat

import dev.dyzjct.kura.util.math.toVec3dCenter
import dev.dyzjct.kura.util.world.placeBlock
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.util.math.distanceSqToCenter
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.player.PlayerMotionEvent
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbarWithSetting
import dev.dyzjct.kura.manager.RotationManager.addRotations
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.client.CombatSystem.swing
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.extension.sq
import dev.dyzjct.kura.util.world.BlockUtil.canBreak
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.item.Items
import dev.dyzjct.kura.util.world.getHitVec
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.core.Direction
import net.minecraft.world.InteractionHand

object ManualCev : Module(
    name = "ManualCev",
    description = "Place and attack crystal to MinePos.",
    category = Category.COMBAT
) {
    private val delay by isetting("Delay", 50, 0, 500)
    private val range by isetting("range", 5, 0, 10)
    private val rotation by bsetting("Rotation", false)
    private val debug by bsetting("Debug", false)

    private val timer = TimerUtils()

    var stage = CevStage.Mine

    override fun onEnable() {
        stage = CevStage.Block
    }

    init {
        safeEventListener<PlayerMotionEvent> {
            if (PacketMine.isDisabled) {
                PacketMine.enable()
            }

            PacketMine.blockData?.let { blockData ->
                if (player.distanceSqToCenter(blockData.blockPos) > range.sq) return@safeEventListener
                if (!world.isEmptyBlock(blockData.blockPos.above())) return@safeEventListener
                if (!canBreak(blockData.blockPos, true))
                    if (debug) ChatUtil.sendNoSpamMessage("DEBUG >> ${stage.name}")
                if (rotation) {
                    addRotations(blockData.blockPos.toVec3dCenter())
                }
                when (stage) {
                    CevStage.Block -> {
                        if (world.isEmptyBlock(blockData.blockPos)) {
                            if (timer.tickAndReset(delay)) {
                                placeBlock(blockData.blockPos, Items.OBSIDIAN, airPlace = true,
                                    rotate = rotation, range = range.toDouble())
                            }
                        } else {
                            stage = CevStage.Place
                        }
                    }

                    CevStage.Place -> {
                        if (!world.isEmptyBlock(blockData.blockPos)) {
                            if (timer.tickAndReset(delay)) {
                                val hit = BlockHitResult(getHitVec(blockData.blockPos, Direction.UP),
                                    Direction.UP, blockData.blockPos, false)
                                val sent = if (player.offhandItem.item == Items.END_CRYSTAL) {
                                    placeBlock(hit, InteractionHand.OFF_HAND, rotate = rotation, sneak = false)
                                } else {
                                    spoofHotbarWithSetting(Items.END_CRYSTAL) {
                                        placeBlock(hit, rotate = rotation, sneak = false)
                                    }
                                }
                                if (sent) stage = CevStage.Mine
                            }
                        } else {
                            stage = CevStage.Mine
                        }
                    }

                    CevStage.Mine -> {
                        if (world.isEmptyBlock(blockData.blockPos)) {
                            stage = CevStage.Attack
                        }
                    }

                    CevStage.Attack -> {
                        if (timer.tickAndReset(delay)) {
                            for (ent in world.entitiesForRendering()) {
                                if (ent !is EndCrystal) continue
                                playerController.attack(player, ent)
                                swing()
                            }
                            stage = CevStage.Block
                        }
                    }
                }
            }
        }
    }

    enum class CevStage {
        Block, Place, Attack, Mine
    }
}
