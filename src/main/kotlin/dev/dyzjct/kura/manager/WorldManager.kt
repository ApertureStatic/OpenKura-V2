package dev.dyzjct.kura.manager

import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap
import dev.dyzjct.kura.event.events.ConnectionEvent
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.event.events.RunGameLoopEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket
import net.minecraft.core.BlockPos
import java.util.function.Function

object WorldManager : AlwaysListening {
    private val lock = Any()
    private val oldBlockStateMap = Object2ObjectOpenHashMap<BlockPos, BlockState>()
    private val newBlockStateMap = Object2ObjectOpenHashMap<BlockPos, BlockState>()
    private val timeoutMap = Object2LongOpenHashMap<BlockPos>()

    fun onInit() {
        listener<ConnectionEvent.Disconnect> {
            synchronized(lock) {
                oldBlockStateMap.clear()
                oldBlockStateMap.trim()
                newBlockStateMap.clear()
                newBlockStateMap.trim()
                timeoutMap.clear()
                timeoutMap.trim()
            }
        }

        safeEventListener<PacketEvents.Receive> { event ->
            if (event.packet !is ClientboundBlockUpdatePacket) return@safeEventListener
            synchronized(lock) {
                event.packet.pos?.let { pos ->
                    oldBlockStateMap.computeIfAbsent(pos,
                        Function {
                            world.getBlockState(it)
                        })
                    newBlockStateMap[pos] = event.packet.blockState
                    timeoutMap[pos] = System.currentTimeMillis() + 5L
                }
            }
        }

        listener<RunGameLoopEvent.Tick> {
            val updates = synchronized(lock) {
                if (timeoutMap.isEmpty()) return@listener
                buildList {
                    val iterator = timeoutMap.object2LongEntrySet().fastIterator()
                    val now = System.currentTimeMillis()
                    while (iterator.hasNext()) {
                        val entry = iterator.next()
                        if (now <= entry.longValue) continue
                        val pos = entry.key
                        iterator.remove()
                        val old = oldBlockStateMap.remove(pos)
                        val new = newBlockStateMap.remove(pos)
                        if (old != null && new != null) add(WorldEvent.ServerBlockUpdate(pos, old, new))
                    }
                }
            }
            updates.forEach { it.post() }
        }
    }
}
