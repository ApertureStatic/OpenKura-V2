package dev.dyzjct.kura.setting

import dev.dyzjct.kura.util.math.MathUtils

abstract class NumberSetting<T : Number>(
    name: String,
    contain: dev.dyzjct.kura.module.AbstractModule?,
    defaultValue: T,
) : Setting<T>(name, contain, defaultValue) {
    abstract var max: T
    abstract var min: T

    var percent: Float
        get() {
            val range = max.toFloat() - min.toFloat()
            if (range <= 0f) return 0f
            return ((value.toFloat() - min.toFloat()) / range).coerceIn(0f, 1f)
        }
        set(percent) {
            val clamped = percent.coerceIn(0f, 1f)
            val value = ((max.toFloat() - min.toFloat()) * clamped) + min.toFloat()
            setValueFromString(MathUtils.round(value, 2))
        }

    abstract fun setValueFromString(value: Float)
}