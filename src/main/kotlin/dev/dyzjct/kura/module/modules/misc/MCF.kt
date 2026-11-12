package dev.dyzjct.kura.module.modules.misc

import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.event.events.input.MouseClickEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.util.screen.ScreenUtils.safeReturn
import net.minecraft.entity.player.PlayerEntity

object MCF : Module(
    name = "MCF",
    description = "Middle click to add friends",
    category = Category.MISC
) {
    init {
        safeEventListener<MouseClickEvent> {
            val entity = mc.targetedEntity
            if (it.button == MouseClickEvent.MouseButton.MIDDLE && it.action == MouseClickEvent.MouseAction.PRESS && entity != null && entity is PlayerEntity) {
                if (mc.currentScreen.safeReturn()) return@safeEventListener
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