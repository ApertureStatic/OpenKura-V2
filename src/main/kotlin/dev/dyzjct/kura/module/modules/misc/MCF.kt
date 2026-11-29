package dev.dyzjct.kura.module.modules.misc

import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.event.events.input.MouseClickEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.util.screen.ScreenUtils.safeReturn
import net.minecraft.world.entity.player.Player

object MCF : Module(
    name = "MCF",
    description = "Middle click to add friends",
    category = Category.MISC
) {
    init {
        safeEventListener<MouseClickEvent> {
            val entity = mc.crosshairPickEntity
            if (it.button == MouseClickEvent.MouseButton.MIDDLE && it.action == MouseClickEvent.MouseAction.PRESS && entity != null && entity is Player) {
                if (mc.gui.screen().safeReturn()) return@safeEventListener
                val playerName = entity.name.string
                if (FriendManager.isFriend(playerName)) {
                    FriendManager.removeFriend(playerName)
                    ChatUtil.sendMessage("Your friend $playerName has been removed")
                } else {
                    FriendManager.addFriend(playerName)
                    ChatUtil.sendMessage("Added player $playerName as your friend")
                }
            }
        }
    }
}
