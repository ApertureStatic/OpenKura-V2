package dev.dyzjct.kura.module.modules.misc

import dev.dyzjct.kura.util.world.placeBlock
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.entity.EntityUtils.boxCheck
import dev.dyzjct.kura.util.math.toBox
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbarWithSetting
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.world.BlockUtil.checkNearBlocksExtended
import dev.dyzjct.kura.util.world.BlockUtil.getNeighbor
import dev.dyzjct.kura.util.world.isFullBox
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction


object AutoDupe : Module(
    name = "AutoDupe",
    category = Category.MISC
) {
    private val delay by isetting("Delay", 50, 0, 150)
    private val rotate by bsetting("Rotate", false)
    private val airPlace by bsetting("AirPlace", false)
    private val helper by bsetting("Helper", false).isFalse { airPlace }
    private val debug by bsetting("Debug", false)

    private val placeTimer = TimerUtils()

    init {
        onMotion {
            check()
            if (PacketMine.isDisabled || PacketMine.blockData == null) return@onMotion
            PacketMine.blockData?.blockPos?.let { dupePos ->
                if (isDupePos(dupePos)) {
                    if (world.isEmptyBlock(dupePos)) {
                        if (placeTimer.tickAndReset(delay)) {
                            for (i in 0..9) {
                                val stack = player.inventory.getItem(i)
                                if (stack.item in SHULKER_BOXES) {
                                    player.inventory.selectedSlot = i
                                    placeBlock(dupePos, airPlace = airPlace, rotate = rotate)
                                    break
                                }
                            }
                        }
                    }
                } else {
                    if (spoofHotbarWithSetting(Items.OBSIDIAN, isCheck = true) {}) {
                        for (facing in Direction.entries) {
                            if (!boxCheck(dupePos.offset(facing).toBox()) || !world.isEmptyBlock(dupePos.offset(facing))) {
                                if (debug) ChatUtil.sendMessage("Checked.")
                                continue
                            }
                            fun doPlace(pos: BlockPos) {
                                if (debug) ChatUtil.sendMessage("PlacePos:$pos.")
                                if (!placeBlock(pos, Items.OBSIDIAN, airPlace = airPlace, rotate = rotate)) return
                                if (debug) ChatUtil.sendMessage("Placing Helper.")
                            }
                            if (placeTimer.tickAndReset(delay)) {
                                if (getNeighbor(dupePos.offset(facing)) == null && !airPlace) {
                                    if (helper) checkNearBlocksExtended(dupePos.offset(facing))?.let { helper ->
                                        doPlace(helper.position.offset(helper.facing))
                                    }
                                } else {
                                    doPlace(dupePos.offset(facing))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun SafeClientEvent.isDupePos(pos: BlockPos): Boolean {
        if (world.isEmptyBlock(pos.below()) || !world.getBlockState(pos.below()).isFullBox) return false
        var stage = 0
        for (facing in Direction.entries) {
            if (!world.isEmptyBlock(pos.offset(facing)) && world.getBlockState(pos.offset(facing)).isFullBox) stage++
        }
        return stage >= 5
    }

    override fun onEnable() {
        runSafe {
            check()
        }
    }

    private fun SafeClientEvent.check() {
        if (PacketMine.isDisabled) {
            ChatUtil.sendMessage("[${ChatUtil.RED}WARNING${ChatUtil.WHITE}] Please Toggle ON PacketMine!")
            toggle()
        }
        if (PacketMine.blockData == null) {
            ChatUtil.sendMessage("[${ChatUtil.RED}WARNING${ChatUtil.WHITE}] Please click on the square next to you!")
            toggle()
        } else {
            var isNotGoodPos = true
            for (facing in Direction.entries) {
                if (player.blockPosition().offset(facing) == PacketMine.blockData!!.blockPos ||
                    player.blockPosition().offset(facing).above() == PacketMine.blockData!!.blockPos
                ) isNotGoodPos = false
            }
            if (isNotGoodPos) toggle()
        }
    }

    private val SHULKER_BOXES: List<Item> = listOf(
        Items.SHULKER_BOX,
        Items.WHITE_SHULKER_BOX,
        Items.ORANGE_SHULKER_BOX,
        Items.MAGENTA_SHULKER_BOX,
        Items.LIGHT_BLUE_SHULKER_BOX,
        Items.YELLOW_SHULKER_BOX,
        Items.LIME_SHULKER_BOX,
        Items.PINK_SHULKER_BOX,
        Items.GRAY_SHULKER_BOX,
        Items.LIGHT_GRAY_SHULKER_BOX,
        Items.CYAN_SHULKER_BOX,
        Items.PURPLE_SHULKER_BOX,
        Items.BLUE_SHULKER_BOX,
        Items.BROWN_SHULKER_BOX,
        Items.GREEN_SHULKER_BOX,
        Items.RED_SHULKER_BOX,
        Items.BLACK_SHULKER_BOX,
    )
}
