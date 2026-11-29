package dev.dyzjct.kura.event.eventbus

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import dev.dyzjct.kura.util.system.ArrayMap
import net.minecraft.util.profiling.Profiler
import dev.dyzjct.kura.util.concurrent.ConcurrentScope
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

open class NamedProfilerEventBus(private val profilerName: String) : ProfilerEventBus() {
    override fun post(event: Any) {
        val profiler = Profiler.get()
        profiler.push(profilerName)
        try {
            super.post(event)
        } finally {
            profiler.pop()
        }
    }
}

open class ProfilerEventBus : EventBus() {
    override fun post(event: Any) {
        val profiler = Profiler.get()
        profiler.push("serial/concurrent")
        try {
            for (listener in listeners) {
                profiler.push(listener.ownerName)
                try {
                    listener.function.invoke(event)
                } finally {
                    profiler.pop()
                }
            }
        } finally {
            profiler.pop()
        }
        profiler.push("parallel")
        try {
            invokeParallel(event)
        } finally {
            profiler.pop()
        }
    }
}

@Suppress("LeakingThis")
open class EventBus : IEventPosting {
    override val eventBus: EventBus
        get() = this

    val busID = id.getAndIncrement()

    init {
        eventBusMap[busID] = this
    }

    protected val listeners = CopyOnWriteArrayList<Listener>()
    private val parallelListeners = CopyOnWriteArrayList<ParallelListener>()

    override fun post(event: Any) {

        for (listener in listeners) {
            listener.function.invoke(event)
        }

        invokeParallel(event)
    }

    protected fun invokeParallel(event: Any) {
        if (!parallelListeners.isEmpty()) {
            runBlocking {
                for (listener in parallelListeners) {
                    launch(ConcurrentScope.context) {
                        listener.function.invoke(event)
                    }
                }
            }
        }
    }

    fun subscribe(listener: Listener) {
        for (i in listeners.indices) {
            val other = listeners[i]
            if (listener == other) {
                return
            } else if (listener.priority > other.priority) {
                if (listener != other) listeners.add(i, listener)
                return
            }
        }

        listeners.add(listener)
    }

    fun subscribe(listener: ParallelListener) {
        for (i in parallelListeners.indices) {
            val other = parallelListeners[i]
            if (listener == other) {
                return
            } else if (listener.priority > other.priority) {
                if (listener != other) parallelListeners.add(i, listener)
                return
            }
        }

        parallelListeners.add(listener)
    }

    fun unsubscribe(listener: Listener) {
        listeners.removeIf {
            it == listener
        }
    }

    fun unsubscribe(listener: ParallelListener) {
        parallelListeners.removeIf {
            it == listener
        }
    }

    companion object {
        private val id = AtomicInteger()
        private val eventBusMap = ArrayMap<EventBus>()

        operator fun get(busID: Int): EventBus {
            return eventBusMap[busID]!!
        }
    }
}
