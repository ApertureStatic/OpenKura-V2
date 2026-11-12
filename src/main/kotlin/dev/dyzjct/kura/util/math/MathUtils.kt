package dev.dyzjct.kura.util.math

import kotlin.math.*

object MathUtils {
    @JvmStatic
    fun ceilToPOT(valueIn: Int): Int {
        var i = valueIn
        i--
        i = i or (i shr 1)
        i = i or (i shr 2)
        i = i or (i shr 4)
        i = i or (i shr 8)
        i = i or (i shr 16)
        i++
        return i
    }

    @JvmStatic
    fun rad(angle: Float): Float {
        return (angle * Math.PI / 180.0).toFloat()
    }

    @JvmStatic
    fun random(min: Int, max: Int): Int {
        return min + (Math.random() * ((max - min) + 1)).toInt()
    }

    @JvmStatic
    fun random(min: Float, max: Float): Float {
        return (Math.random() * (max - min) + min).toFloat()
    }

    @JvmStatic
    fun random(min: Double, max: Double): Double {
        return Math.random() * (max - min) + min
    }

    @JvmStatic
    fun random(value: Float, places: Int): Float {
        val scale = 10.0f.pow(places)
        return kotlin.math.round(value * scale) / scale
    }

    @JvmStatic
    fun round(value: Float, places: Int): Float {
        val scale = 10.0f.pow(places)
        return kotlin.math.round(value * scale) / scale
    }

    @JvmStatic
    fun round(value: Double, places: Int): Double {
        val scale = 10.0.pow(places)
        return kotlin.math.round(value * scale) / scale
    }

    @JvmStatic
    fun roundToDecimal(n: Double, point: Int): Double {
        if (point == 0) return floor(n)
        val factor = 10.0.pow(point.toDouble())
        return kotlin.math.round(n * factor) / factor
    }

    @JvmStatic
    fun decimalPlaces(value: Double) = value.toString().split('.').getOrElse(1) { "0" }.length

    @JvmStatic
    fun decimalPlaces(value: Float) = value.toString().split('.').getOrElse(1) { "0" }.length

    @JvmStatic
    fun isNumberEven(i: Int): Boolean = i and 1 == 0

    @JvmStatic
    fun reverseNumber(num: Int, min: Int, max: Int): Int = max + min - num

    @JvmStatic
    fun convertRange(valueIn: Int, minIn: Int, maxIn: Int, minOut: Int, maxOut: Int): Int {
        return convertRange(
            valueIn.toDouble(),
            minIn.toDouble(),
            maxIn.toDouble(),
            minOut.toDouble(),
            maxOut.toDouble()
        ).toInt()
    }

    @JvmStatic
    fun convertRange(valueIn: Float, minIn: Float, maxIn: Float, minOut: Float, maxOut: Float): Float {
        return convertRange(
            valueIn.toDouble(),
            minIn.toDouble(),
            maxIn.toDouble(),
            minOut.toDouble(),
            maxOut.toDouble()
        ).toFloat()
    }

    @JvmStatic
    fun convertRange(valueIn: Double, minIn: Double, maxIn: Double, minOut: Double, maxOut: Double): Double {
        val rangeIn = maxIn - minIn
        val rangeOut = maxOut - minOut
        val convertedIn = (valueIn - minIn) * (rangeOut / rangeIn) + minOut
        val actualMin = min(minOut, maxOut)
        val actualMax = max(minOut, maxOut)
        return min(max(convertedIn, actualMin), actualMax)
    }

    @JvmStatic
    fun lerp(from: Double, to: Double, delta: Double): Double = from + (to - from) * delta

    @JvmStatic
    fun lerp(from: Double, to: Double, delta: Float): Double = from + (to - from) * delta

    @JvmStatic
    fun lerp(from: Float, to: Float, delta: Double): Float = (from + (to - from) * delta).toFloat()

    @JvmStatic
    fun lerp(from: Float, to: Float, delta: Float): Float = from + (to - from) * delta

    @JvmStatic
    fun interpolate(previous: Double, current: Double, delta: Double): Double = previous + (current - previous) * delta

    @JvmStatic
    fun interpolate(previous: Float, current: Float, delta: Float): Float = previous + (current - previous) * delta

    @JvmStatic
    fun clamp(value: Double, min: Double, max: Double): Double = value.coerceIn(min, max)

    @JvmStatic
    fun clamp(value: Float, min: Float, max: Float): Float = value.coerceIn(min, max)

    @JvmStatic
    fun clamp(value: Int, min: Int, max: Int): Int = value.coerceIn(min, max)

    @JvmStatic
    fun approxEq(a: Double, b: Double, epsilon: Double = 0.0001): Boolean = abs(a - b) < epsilon

    @JvmStatic
    fun approxEq(a: Float, b: Float, epsilon: Float = 0.0001f): Boolean = abs(a - b) < epsilon

    @JvmStatic
    fun frac(value: Double): Double = value - floor(value)

    @JvmStatic
    fun frac(value: Float): Float = value - floor(value)

    @JvmStatic
    fun square(input: Double): Double = input * input
}

const val PI_FLOAT = 3.1415927f

inline val Double.sq: Double get() = this * this
inline val Float.sq: Float get() = this * this
inline val Int.sq: Int get() = this * this

inline fun Float.toRadians(): Float = this / 180.0f * PI_FLOAT
inline fun Double.toRadians(): Double = this / 180.0 * Math.PI

typealias MathUtil = MathUtils
