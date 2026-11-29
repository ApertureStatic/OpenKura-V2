package dev.dyzjct.kura.manager

import dev.dyzjct.kura.util.interfaces.Wrapper
import net.minecraft.world.entity.Entity

object FriendManager {
    var friends = ArrayList<Friend>()

    fun checkExist(name: String): Boolean {
        for (friend in friends) {
            if (!friend.name.equals(name, true)) continue
            return true
        }
        return false
    }

    fun getFriendByName(name: String): Friend? {
        for (friend in friends) {
            if (!friend.name.equals(name, true)) continue
            return friend
        }
        return null
    }

    fun addFriend(name: String) {
        if (!checkExist(name)) {
            friends.add(Friend(name, true))
        } else {
            getFriendByName(name)?.isFriend = true
        }
    }

    fun removeFriend(name: String) {
        if (checkExist(name)) {
            getFriendByName(name)?.isFriend = false
        }
    }

    fun isFriend(name: String): Boolean {
        Wrapper.player?.let {
            if (name == it.name.string) return true
        }
        return if (!checkExist(name)) {
            false
        } else getFriendByName(name)?.isFriend ?: false
    }

    fun isFriend(entity: Entity): Boolean {
        return isFriend(entity.name.string)
    }

    /**
     * True for the local player, configured friends, and scoreboard allies.
     * This is the single check combat target selection must use so prediction and
     * aura modules never treat ourselves or a teammate as an enemy.
     */
    fun isTeammate(entity: Entity): Boolean {
        val self = Wrapper.player ?: return isFriend(entity)
        // Some client paths hand out a second Entity instance for the same player
        // (respawn / fake player / re-tracked entity). Identity alone is not enough.
        return entity === self || entity.id == self.id || entity.uuid == self.uuid ||
            isFriend(entity) || self.isAlliedTo(entity) || entity.isAlliedTo(self)
    }

    val friendStringList: List<String>
        get() {
            val stringList = ArrayList<String>()
            friends.forEach { stringList.add(it.name) }
            return stringList
        }


    class Friend(var name: String, var isFriend: Boolean)
}
