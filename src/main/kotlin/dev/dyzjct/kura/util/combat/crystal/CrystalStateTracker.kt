package dev.dyzjct.kura.util.combat.crystal

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import java.util.concurrent.ConcurrentHashMap

class CrystalStateTracker {
    enum class SyncMode {
        NORMAL,
        SPAM,
        IGNORE,
        MULTI
    }

    private val placedPos = ConcurrentHashMap<Long, Long>()
    private val explodedPos = ConcurrentHashMap<Long, Long>()
    private val placedBox = ConcurrentHashMap<Long, LongArray>()
    private val spawnTime = ConcurrentHashMap<Long, Long>()
    private val attackedId = ConcurrentHashMap<Int, Long>()
    private val ignoredId = ConcurrentHashMap<Int, Long>()

    private var lastCleanup = 0L

    fun onPlaced(base: BlockPos, timeoutMs: Long) {
        val now = System.currentTimeMillis()
        val key = base.asLong()
        placedPos[key] = now + timeoutMs
        placedBox[key] = longArrayOf(now + timeoutMs)
        spawnTime.putIfAbsent(key, now)
    }

    fun onExploded(base: BlockPos, timeoutMs: Long) {
        val key = base.asLong()
        explodedPos[key] = System.currentTimeMillis() + timeoutMs
        placedBox.remove(key)
        ignoredId.clear()
        spawnTime.remove(key)
    }

    fun clearPlaced(base: BlockPos) {
        val key = base.asLong()
        placedPos.remove(key)
        placedBox.remove(key)
    }

    fun onAttacked(entityId: Int, timeoutMs: Long) {
        attackedId[entityId] = System.currentTimeMillis() + timeoutMs
    }

    fun markIgnored(entityId: Int, timeoutMs: Long) {
        ignoredId[entityId] = System.currentTimeMillis() + timeoutMs
        attackedId.remove(entityId)
    }

    fun onCrystalSpawned(base: BlockPos) {
        val key = base.asLong()
        spawnTime.putIfAbsent(key, System.currentTimeMillis())
        placedBox.remove(key)
    }

    fun isPlacedAt(base: BlockPos): Boolean = alive(placedPos[base.asLong()])

    fun isExplodedAt(base: BlockPos): Boolean = alive(explodedPos[base.asLong()])

    fun isAttacked(entityId: Int): Boolean = alive(attackedId[entityId])

    fun isIgnored(entityId: Int): Boolean = alive(ignoredId[entityId])

    fun spawnAge(base: BlockPos): Long {
        val t = spawnTime[base.asLong()] ?: return Long.MAX_VALUE
        return System.currentTimeMillis() - t
    }

    fun canPlaceAt(base: BlockPos, mode: SyncMode, occupiedByCrystal: Boolean): Boolean {
        if (!occupiedByCrystal) return true
        return when (mode) {
            SyncMode.SPAM -> true
            SyncMode.NORMAL -> false
            SyncMode.IGNORE -> isExplodedAt(base) || isPlacedAt(base)
            SyncMode.MULTI -> !overlapsHistoricalBox(base)
        }
    }

    private fun overlapsHistoricalBox(base: BlockPos): Boolean {
        val mine = AABB(
            base.x.toDouble(), base.y + 1.0, base.z.toDouble(),
            base.x + 1.0, base.y + 2.0, base.z + 1.0
        )

        for (entry in placedBox.entries) {
            if (!alive(entry.value[0])) continue
            val other = BlockPos.of(entry.key)
            if (other == base) return false
            val box = AABB(
                other.x.toDouble(), other.y + 1.0, other.z.toDouble(),
                other.x + 1.0, other.y + 2.0, other.z + 1.0
            )
            if (box.intersects(mine)) return true
        }
        return false
    }

    fun cleanup() {
        val now = System.currentTimeMillis()
        if (now - lastCleanup < 1000L) return
        lastCleanup = now

        placedPos.values.removeIf { it < now }
        explodedPos.values.removeIf { it < now }
        placedBox.values.removeIf { it[0] < now }
        attackedId.values.removeIf { it < now }
        ignoredId.values.removeIf { it < now }
        spawnTime.values.removeIf { now - it > 5000L }
    }

    fun clearAll() {
        placedPos.clear()
        explodedPos.clear()
        placedBox.clear()
        spawnTime.clear()
        attackedId.clear()
        ignoredId.clear()
    }

    private fun alive(expireAt: Long?): Boolean = expireAt != null && expireAt > System.currentTimeMillis()
}
