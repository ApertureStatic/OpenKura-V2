package dev.dyzjct.kura.module.modules.misc

import com.mojang.authlib.GameProfile
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.client.player.RemotePlayer
import net.minecraft.world.effect.MobEffectInstance
import net.minecraft.world.entity.Entity
import java.util.UUID

object FakePlayer : Module(
    name = "FakePlayer",
    description = "Spawns a fake Player",
    category = Category.MISC
) {
    private var health by isetting("Health", 12, 0, 36)
    private var fpName by ssetting("Name", "Ab_noJB")
    private var fakePlayer: RemotePlayer? = null

    init {
        listener<TickEvent.Post> {
            val entity = fakePlayer ?: return@listener
            if (entity.isRemoved || entity.level() !== mc.level) safeDisable()
        }
    }

    override fun getHudInfo(): String = fpName

    override fun onEnable() {
        val world = mc.level
        val player = mc.player
        if (world == null || player == null || player.level() !== world) {
            disable()
            return
        }
        if (fakePlayer != null) return

        // Client-created entities start at ID 0 in 26.3.
        var entityId = -1
        while (world.getEntity(entityId) != null) entityId--

        val entity = RemotePlayer(world, GameProfile(UUID.randomUUID(), fpName)).apply {
            id = entityId
            copyPosition(player)
            syncPacketPositionCodec(player.x, player.y, player.z)
            yBodyRot = player.yBodyRot
            yBodyRotO = yBodyRot
            yHeadRot = player.yHeadRot
            yHeadRotO = yHeadRot
            setShiftKeyDown(player.isShiftKeyDown)
            pose = player.pose
            setOnGround(player.onGround())
            player.activeEffects.forEach { addEffect(MobEffectInstance(it)) }
            health = this@FakePlayer.health.toFloat()
            inventory.replaceWith(player.inventory)
        }
        fakePlayer = entity
        world.addEntity(entity)
    }

    override fun onDisable() {
        val entity = fakePlayer ?: return
        fakePlayer = null
        val world = entity.level() as ClientLevel
        if (world.getEntity(entity.id) === entity) {
            world.removeEntity(entity.id, Entity.RemovalReason.DISCARDED)
        }
    }
}
