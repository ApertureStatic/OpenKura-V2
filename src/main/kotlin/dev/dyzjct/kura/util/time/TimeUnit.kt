package dev.dyzjct.kura.util.time

enum class TimeUnit(val multiplier: Long) {
    MILLISECONDS(1L),
    TICKS(50L),
    SECONDS(1000L),
    MINUTES(60000L),
    HOURS(3600000L);
}
