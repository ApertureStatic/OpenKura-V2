package dev.dyzjct.kura.manager

import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.util.entity.EntityUtils.preventEntitySpawning
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB

@Suppress("NOTHING_TO_INLINE")
object EntityManager : AlwaysListening {
    @Volatile
    private var entity0 = emptyList<Entity>()
    val entity: List<Entity>
        get() = entity0

    private var livingBase0 = emptyList<LivingEntity>()
    val livingBase: List<LivingEntity>
        get() = livingBase0

    private var players0 = emptyList<Player>()
    val players: List<Player>
        get() = players0

    fun onInit() {
        listener<ConnectionEvent.Disconnect>(Int.MAX_VALUE, true) {
            entity0 = emptyList()
            livingBase0 = emptyList()
            players0 = emptyList()
        }

        listener<WorldEvent.Entity.Add>(Int.MAX_VALUE, true) {
            entity0 = entity0 + it.entity

            if (it.entity is LivingEntity) {
                livingBase0 = livingBase0 + it.entity

                if (it.entity is LocalPlayer) {
                    players0 = players0 + it.entity
                }
            }
        }

        listener<WorldEvent.Entity.Remove>(Int.MAX_VALUE, true) {
            entity0 = entity0 - it.entity

            if (it.entity is LivingEntity) {
                livingBase0 = livingBase0 - it.entity

                if (it.entity is LocalPlayer) {
                    players0 = players0 - it.entity
                }
            }
        }

        safeEventListener<TickEvent.Post>(true) {
            val entities = world.entitiesForRendering().toList()
            entity0 = entities
            livingBase0 = entities.filterIsInstance<LivingEntity>()
            players0 = world.players().toList()
        }
    }

    inline fun checkEntityCollision(box: AABB, noinline predicate: (Entity) -> Boolean): Boolean {
        return entity.asSequence()
            .filter { it.isAlive }
            .filter { it.preventEntitySpawning }
            .filter { it.boundingBox.intersects(box) }
            .filter(predicate)
            .none()
    }

    inline fun checkEntityCollision(box: AABB, ignoreEntity: Entity): Boolean {
        return entity.asSequence()
            .filter { it.isAlive }
            .filter { it.preventEntitySpawning }
            .filter { it != ignoreEntity }
            .filter { it.boundingBox.intersects(box) }
            .none()
    }

    inline fun checkEntityCollision(box: AABB): Boolean {
        return entity.asSequence()
            .filter { it.isAlive }
            .filter { it.preventEntitySpawning }
            .filter { it.boundingBox.intersects(box) }
            .none()
    }

    inline fun checkAnyEntity(box: AABB, noinline predicate: (Entity) -> Boolean): Boolean {
        return entity.asSequence()
            .filter { it.isAlive }
            .filter { it.boundingBox.intersects(box) }
            .filter(predicate)
            .none()
    }

    inline fun checkAnyEntity(box: AABB, ignoreEntity: Entity): Boolean {
        return entity.asSequence()
            .filter { it.isAlive }
            .filter { it != ignoreEntity }
            .filter { it.boundingBox.intersects(box) }
            .none()
    }

    inline fun checkAnyEntity(box: AABB): Boolean {
        return entity.asSequence()
            .filter { it.isAlive }
            .filter { it.boundingBox.intersects(box) }
            .none()
    }
}
