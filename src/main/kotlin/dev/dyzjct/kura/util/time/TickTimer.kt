package dev.dyzjct.kura.util.time

open class TickTimer(val timeUnit: TimeUnit = TimeUnit.MILLISECONDS) {
    var time = System.currentTimeMillis()

    val passedTimeMs: Long
        get() = System.currentTimeMillis() - time

    private fun convertToNS(time: Long): Long {
        return time * 1000000L
    }

    fun tick(delay: Int): Boolean = tick(delay.toLong())

    fun tick(delay: Long): Boolean {
        return System.currentTimeMillis() - time >= delay * timeUnit.multiplier
    }

    fun tick(delay: Int, unit: TimeUnit): Boolean = tick(delay.toLong(), unit)

    fun tick(delay: Long, unit: TimeUnit): Boolean {
        return System.currentTimeMillis() - time >= delay * unit.multiplier
    }

    fun tickAndReset(delay: Int): Boolean = tickAndReset(delay.toLong())

    fun tickAndReset(delay: Long): Boolean {
        val current = System.currentTimeMillis()
        return if (current - time >= delay * timeUnit.multiplier || delay * timeUnit.multiplier < 0) {
            time = current
            true
        } else {
            false
        }
    }

    fun tickAndReset(delay: Double): Boolean = tickAndReset(delay.toLong())

    fun tickAndReset(delay: Float): Boolean = tickAndReset(delay.toLong())

    fun tickAndReset(delay: Int, unit: TimeUnit): Boolean = tickAndReset(delay.toLong(), unit)

    fun tickAndReset(delay: Long, unit: TimeUnit): Boolean {
        val current = System.currentTimeMillis()
        return if (current - time >= delay * unit.multiplier || delay * unit.multiplier < 0) {
            time = current
            true
        } else {
            false
        }
    }

    fun passed(ms: Long): Boolean {
        return System.currentTimeMillis() - time >= ms * timeUnit.multiplier
    }

    fun passed(ms: Double): Boolean = passed(ms.toLong())

    fun passed(ms: Float): Boolean = passed(ms.toLong())

    fun passed(ms: Int): Boolean = passed(ms.toLong())

    fun passedMs(ms: Long): Boolean = passed(ms)

    fun setMs(ms: Long) {
        time = System.nanoTime() - convertToNS(ms)
    }

    fun reset() {
        time = System.currentTimeMillis()
    }

    fun reset(offset: Long) {
        time = System.currentTimeMillis() + offset
    }

    fun reset(offset: Int) {
        time = System.currentTimeMillis() + offset
    }

    fun getPassedTime(): Long = passedTimeMs
}

typealias TimerUtils = TickTimer
