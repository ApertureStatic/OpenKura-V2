package dev.dyzjct.kura.graphics.shaders.impl

import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.KuraIdentifier
import dev.dyzjct.kura.graphics.shaders.GLSLSandbox
import dev.dyzjct.kura.util.interfaces.tickDelta

object ParticleShader : GLSLSandbox(KuraIdentifier("shaders/particle.fsh")), AlwaysListening {
    private val initTime = System.currentTimeMillis()
    private var prevMouseX = 0.0f
    private var prevMouseY = 0.0f
    private var mouseX = 0.0f
    private var mouseY = 0.0f

    init {
        listener<TickEvent.Post>(true) {
            prevMouseX = mouseX
            prevMouseY = mouseY

            mouseX = (mc.mouse.x * mc.window.framebufferWidth / mc.window.width.coerceAtLeast(1)).toFloat()
            mouseY = (mc.mouse.y * mc.window.framebufferHeight / mc.window.height.coerceAtLeast(1)).toFloat()
        }
    }

    fun render() {
        val deltaTicks = mc.tickDelta
        val width = mc.window.framebufferWidth.toFloat()
        val height = mc.window.framebufferHeight.toFloat()
        val mouseX = prevMouseX + (mouseX - prevMouseX) * deltaTicks
        val mouseY = prevMouseY + (mouseY - prevMouseY) * deltaTicks

        render(width, height, mouseX, mouseY, initTime)
    }
}
