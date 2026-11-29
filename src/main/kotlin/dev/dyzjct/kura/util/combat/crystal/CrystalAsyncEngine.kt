package dev.dyzjct.kura.util.combat.crystal

import dev.dyzjct.kura.util.concurrent.CountingThreadFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

object CrystalAsyncEngine {
    private val calcExecutor = Executors.newSingleThreadExecutor(
        CountingThreadFactory("<Kura> StereoCrystal-Calc") {
            isDaemon = true
            priority = Thread.NORM_PRIORITY
        }
    )

    private val auxExecutor = Executors.newSingleThreadExecutor(
        CountingThreadFactory("<Kura> StereoCrystal-Aux") {
            isDaemon = true
            priority = Thread.NORM_PRIORITY
        }
    )

    private val scope = CoroutineScope(SupervisorJob() + calcExecutor.asCoroutineDispatcher())
    private val results = Channel<Result>(Channel.CONFLATED)

    @Volatile
    private var running: Job? = null

    private val submitted = AtomicLong()
    private val cancelled = AtomicLong()
    private val completed = AtomicLong()
    private val lastCostNanos = AtomicLong()

    private val calcRunning = AtomicBoolean(false)
    private val calcDirty = AtomicBoolean(false)
    private val latestTask = AtomicReference<(() -> Unit)?>(null)

    data class Result(val generation: Long, val payload: Any?)

    /**
     * Single-flight conflated scheduling on the dedicated StereoCrystal calculation thread.
     * At most one calculation runs at a time; if new triggers arrive while busy, exactly
     * one follow-up pass runs immediately when the current pass completes.
     */
    fun scheduleLatest(task: () -> Unit) {
        latestTask.set(task)
        calcDirty.set(true)
        if (!calcRunning.compareAndSet(false, true)) return

        submitted.incrementAndGet()
        calcExecutor.execute {
            try {
                while (calcDirty.getAndSet(false)) {
                    val run = latestTask.get() ?: break
                    val start = System.nanoTime()
                    try {
                        run()
                        completed.incrementAndGet()
                    } catch (_: Throwable) {
                    } finally {
                        lastCostNanos.set(System.nanoTime() - start)
                    }
                }
            } finally {
                calcRunning.set(false)
                if (calcDirty.get()) {
                    latestTask.get()?.let { scheduleLatest(it) }
                }
            }
        }
    }

    /**
     * Runs a lightweight secondary calculation off the main thread (e.g. spawn crystal check,
     * HolePush pre-attack recalculation) without blocking the main StereoCrystal calc loop.
     */
    fun submitAux(task: () -> Unit) {
        auxExecutor.execute {
            try {
                task()
            } catch (_: Throwable) {
            }
        }
    }

    fun clearPending() {
        calcDirty.set(false)
        latestTask.set(null)
    }

    fun submit(generation: Long, onDone: (() -> Unit)? = null, task: () -> Any?) {
        submitted.incrementAndGet()

        running?.let {
            if (it.isActive) {
                it.cancel()
                cancelled.incrementAndGet()
            }
        }

        val job = scope.launch {
            val start = System.nanoTime()
            try {
                val payload = task()
                lastCostNanos.set(System.nanoTime() - start)
                completed.incrementAndGet()
                results.trySend(Result(generation, payload))
            } catch (_: CancellationException) {
            } catch (_: Throwable) {
                lastCostNanos.set(System.nanoTime() - start)
            }
        }
        if (onDone != null) {
            job.invokeOnCompletion { onDone() }
        }
        running = job
    }

    fun poll(): Result? = results.tryReceive().getOrNull()

    fun isBusy(): Boolean = calcRunning.get() || running?.isActive == true

    fun stats(): String {
        val cost = lastCostNanos.get() / 1_000_000.0
        return "提交 ${submitted.get()} / 取消 ${cancelled.get()} / 完成 ${completed.get()} / 耗时 %.2fms".format(cost)
    }
}
