package dev.dyzjct.kura.manager

import dev.dyzjct.kura.module.hud.NotificationHUD
import dev.dyzjct.kura.system.render.m3.SpringSpec
import dev.dyzjct.kura.system.render.m3.SpringValue
import dev.dyzjct.kura.util.animation.Easing
import java.util.concurrent.CopyOnWriteArrayList

object NotificationManager {
    private const val MAX_NOTIFICATIONS = 8
    val taskList = CopyOnWriteArrayList<NewNotification>()

    @JvmOverloads
    fun addNotification(message: String, key: String? = null) {
        if (FileManager.changing || !NotificationHUD.isEnabled) return
        val now = System.currentTimeMillis()
        synchronized(taskList) {
            if (key != null) {
                val existing = taskList.lastOrNull { it.key == key && !it.isExpired(now) }
                if (existing != null) {
                    existing.refresh(message, now)
                    return
                }
            }
            while (taskList.size >= MAX_NOTIFICATIONS) {
                taskList.removeAt(0)
            }
            taskList.add(NewNotification(message, key, now))
        }
    }

    data class AnimationSample(
        val slideOffset: Float,
        val scale: Float,
        val iconScale: Float,
        val alpha: Float,
        val progress: Float,
        val slotWeight: Float,
        val isFinished: Boolean
    )

    class NewNotification(
        @Volatile var message: String,
        val key: String? = null,
        initialTime: Long = System.currentTimeMillis()
    ) {
        @Volatile
        private var createdAt: Long = initialTime
        private var totalDuration = NotificationHUD.duration.toFloat().coerceAtLeast(350f)
        private var fadeDuration = NotificationHUD.animationLength.toFloat()
            .coerceIn(60f, totalDuration * 0.4f)
        private var fadeOutStart = (totalDuration - fadeDuration).coerceAtLeast(fadeDuration)

        private var baseAlpha = 0f
        private var lastAlpha = 0f
        private var lastSlideOffset = 1f

        private val enterSpring = SpringValue(0f, { SpringSpec.spatialDefault() }, epsilon = 0.002f)
        private val iconSpring = SpringValue(0.35f, { SpringSpec.spatialBounce() }, epsilon = 0.002f)
        private val slotSpring = SpringValue(0f, { SpringSpec.spatialFast() }, epsilon = 0.002f)
        private val widthSpring = SpringValue(0f, { SpringSpec.spatialFast() }, epsilon = 0.06f)
        private var slotInitialized = false
        private var widthInitialized = false

        fun isExpired(now: Long): Boolean {
            return (now - createdAt) >= totalDuration
        }

        fun animateWidth(targetWidth: Float): Float {
            if (!widthInitialized) {
                widthSpring.snapTo(targetWidth)
                widthInitialized = true
                return targetWidth
            }
            return widthSpring.animateTo(targetWidth)
        }

        fun refresh(newMessage: String, now: Long = System.currentTimeMillis()) {
            message = newMessage
            totalDuration = NotificationHUD.duration.toFloat().coerceAtLeast(350f)
            fadeDuration = NotificationHUD.animationLength.toFloat().coerceIn(60f, totalDuration * 0.4f)
            fadeOutStart = (totalDuration - fadeDuration).coerceAtLeast(fadeDuration)

            // Preserve current visual alpha & slide position, and give card + icon a lively tactile pop!
            baseAlpha = lastAlpha.coerceIn(0f, 1f)
            val currentInProgress = (1f - lastSlideOffset).coerceIn(0f, 1.05f)
            enterSpring.snapTo(currentInProgress)
            enterSpring.impulse(if (currentInProgress > 0.85f) 1.35f else 2.2f)
            iconSpring.snapTo(0.55f)
            iconSpring.impulse(4.8f)
            createdAt = now
        }

        fun sample(now: Long): AnimationSample {
            val elapsed = (now - createdAt).coerceAtLeast(0L).toFloat()
            if (elapsed >= totalDuration) {
                lastAlpha = 0f
                lastSlideOffset = 1f
                return AnimationSample(
                    slideOffset = 1f,
                    scale = 0.85f,
                    iconScale = 0.6f,
                    alpha = 0f,
                    progress = 0f,
                    slotWeight = 0f,
                    isFinished = true
                )
            }

            val remainingProgress = (1f - elapsed / totalDuration).coerceIn(0f, 1f)
            val springIn = enterSpring.animateTo(1f)
            val iconIn = iconSpring.animateTo(1f).coerceIn(0.3f, 1.32f)

            return when {
                elapsed < fadeOutStart -> {
                    val alphaT = (elapsed / (fadeDuration * 0.65f)).coerceIn(0f, 1f)
                    val alpha = (baseAlpha + (1f - baseAlpha) * Easing.OUT_QUAD.inc(alphaT)).coerceIn(0f, 1f)
                    val slideOffset = 1f - springIn
                    lastAlpha = alpha
                    lastSlideOffset = slideOffset
                    AnimationSample(
                        slideOffset = slideOffset,
                        scale = (0.88f + 0.12f * springIn).coerceIn(0.78f, 1.08f),
                        iconScale = iconIn,
                        alpha = alpha,
                        progress = remainingProgress,
                        slotWeight = springIn.coerceIn(0f, 1f),
                        isFinished = false
                    )
                }

                else -> {
                    val t = ((elapsed - fadeOutStart) / fadeDuration).coerceIn(0f, 1f)
                    val alpha = (1f - Easing.IN_OUT_QUAD.inc(t)).coerceIn(0f, 1f)
                    val slideOffset = Easing.IN_CUBIC.inc(t)
                    lastAlpha = alpha
                    lastSlideOffset = slideOffset
                    AnimationSample(
                        slideOffset = slideOffset,
                        scale = 1f - 0.10f * Easing.IN_QUAD.inc(t),
                        iconScale = iconIn * (1f - 0.25f * t),
                        alpha = alpha,
                        progress = remainingProgress,
                        slotWeight = 1f - Easing.IN_OUT_CUBIC.inc(t),
                        isFinished = false
                    )
                }
            }
        }

        fun updateSlot(targetSlot: Float, now: Long): Float {
            if (!slotInitialized) {
                slotSpring.snapTo(targetSlot)
                slotInitialized = true
                return targetSlot
            }
            return slotSpring.animateTo(targetSlot)
        }
    }
}
