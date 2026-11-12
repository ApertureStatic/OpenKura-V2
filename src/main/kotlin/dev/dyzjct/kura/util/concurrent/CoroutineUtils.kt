package dev.dyzjct.kura.util.concurrent

import dev.dyzjct.kura.Kura
import kotlinx.coroutines.*
import net.minecraft.client.MinecraftClient
import net.minecraft.util.crash.CrashReport
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledThreadPoolExecutor
import kotlin.math.max

// Scopes
val defaultScope = CoroutineScope(Dispatchers.Default)
val IOScope = CoroutineScope(Dispatchers.IO)

inline fun runAsyncThread(crossinline task: () -> Unit) {
    val service = Executors.newScheduledThreadPool((Runtime.getRuntime().availableProcessors() / 2).coerceAtMost(2).coerceAtLeast(1))
    service.execute { task() }
}

object ConcurrentScope : CoroutineScope by CoroutineScope(concurrentContext) {
    val context = concurrentContext
}

object BackgroundScope : CoroutineScope by CoroutineScope(backgroundContext) {
    val pool = backgroundPool
    val context = backgroundContext

    private val jobs = LinkedHashMap<BackgroundJob, Job?>()
    private var started = false

    fun start() {
        started = true
        for ((job, _) in jobs) {
            jobs[job] = startJob(job)
        }
    }

    fun launchLooping(name: String, delay: Long, block: suspend CoroutineScope.() -> Unit): BackgroundJob {
        return launchLooping(BackgroundJob(name, delay, block))
    }

    fun launchLooping(job: BackgroundJob): BackgroundJob {
        if (!started) {
            jobs[job] = null
        } else {
            jobs[job] = startJob(job)
        }
        return job
    }

    fun cancel(job: BackgroundJob) = jobs.remove(job)?.cancel()

    private fun startJob(job: BackgroundJob): Job {
        return launch {
            while (isActive) {
                try {
                    job.block(this)
                } catch (e: Exception) {
                    Kura.logger.warn("Error occurred while running background job ${job.name}", e)
                }
                delay(job.delay)
            }
        }
    }
}

// Contexts
private val defaultContext =
    CoroutineName("<Kura> Default") + Dispatchers.Default + CoroutineExceptionHandler { _, throwable ->
        MinecraftClient.getInstance().setCrashReportSupplier(CrashReport.create(throwable, "<Kura> Default Scope"))
    }

@OptIn(ExperimentalCoroutinesApi::class)
private val concurrentContext = CoroutineName("<Kura> Concurrent") + Dispatchers.Default.limitedParallelism(
    max(Runtime.getRuntime().availableProcessors() / 2, 1)
) + CoroutineExceptionHandler { _, throwable ->
    MinecraftClient.getInstance().setCrashReportSupplier(CrashReport.create(throwable, "<Kura> Concurrent Scope"))
}

suspend inline fun delay(timeMillis: Int) {
    delay(timeMillis.toLong())
}

private val backgroundPool =
    ScheduledThreadPoolExecutor(Runtime.getRuntime().availableProcessors(), CountingThreadFactory("<Kura> Background") {
        isDaemon = true
        priority = 3
    })

private val backgroundContext =
    CoroutineName("<Kura> Background") + backgroundPool.asCoroutineDispatcher() + CoroutineExceptionHandler { _, throwable ->
        MinecraftClient.getInstance().setCrashReportSupplier(CrashReport.create(throwable, "<Kura> Background Scope"))
    }

inline val Job?.isActiveOrFalse get() = this?.isActive ?: false
