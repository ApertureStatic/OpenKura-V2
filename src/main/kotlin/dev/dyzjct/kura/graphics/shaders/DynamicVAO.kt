package dev.dyzjct.kura.graphics.shaders

import com.mojang.blaze3d.platform.GlStateManager
import dev.dyzjct.kura.util.extension.ceilToInt
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.util.time.TickTimer
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.time.TimeUnit
import org.lwjgl.opengl.GL11.GL_FLOAT
import org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE
import org.lwjgl.opengl.GL15.*
import org.lwjgl.opengl.GL20.glEnableVertexAttribArray
import org.lwjgl.opengl.GL20.glVertexAttribPointer
import org.lwjgl.opengl.GL30.glBindVertexArray
import org.lwjgl.opengl.GL30.GL_VERTEX_ARRAY_BINDING
import org.lwjgl.opengl.GL11.glGetInteger
import java.nio.Buffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.contracts.InvocationKind
import kotlin.contracts.contract

enum class DynamicVAO(private val vertexSize: Int, private val buildVAO: () -> Unit) {
    POS2_COLOR(12, {
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 12, 0L)
        glVertexAttribPointer(1, 4, GL_UNSIGNED_BYTE, true, 12, 8L)

        glEnableVertexAttribArray(0)
        glEnableVertexAttribArray(1)
    }),
    POS3_COLOR(16, {
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 16, 0L)
        glVertexAttribPointer(1, 4, GL_UNSIGNED_BYTE, true, 16, 12L)

        glEnableVertexAttribArray(0)
        glEnableVertexAttribArray(1)
    });

    val vaoID = GlStateManager._glGenVertexArrays()
    val vboID = glGenBuffers()

    private var bufferSize = 0

    init {
        allocateBuffer(64)
    }

    inline fun useVbo(block: DynamicVAO.() -> Unit) {
        contract { callsInPlace(block, InvocationKind.EXACTLY_ONCE) }

        val previous = glGetInteger(GL_ARRAY_BUFFER_BINDING)
        glBindBuffer(GL_ARRAY_BUFFER, vboID)
        try {
            block.invoke(this)
        } finally {
            glBindBuffer(GL_ARRAY_BUFFER, previous)
        }
    }

    inline fun useVao(block: DynamicVAO.() -> Unit) {
        contract { callsInPlace(block, InvocationKind.EXACTLY_ONCE) }

        val previous = glGetInteger(GL_VERTEX_ARRAY_BINDING)
        glBindVertexArray(vaoID)
        try {
            block.invoke(this)
        } finally {
            glBindVertexArray(previous)
        }
    }

    fun upload(size: Int) {
        (buffer as Buffer).flip()
        ensureCapacity(size * vertexSize)

        useVbo { glBufferSubData(GL_ARRAY_BUFFER, 0, buffer) }

        (buffer as Buffer).clear()
    }

    private fun ensureCapacity(size: Int) {
        if (size > bufferSize) {
            allocateBuffer((size / 64.0).ceilToInt() * 64)
        }
    }

    private fun allocateBuffer(size: Int) {
        if (size == bufferSize) return

        useVao {
            useVbo {
                glBufferData(GL_ARRAY_BUFFER, size.toLong(), GL_DYNAMIC_DRAW)
                buildVAO.invoke()
            }
        }
        bufferSize = size
    }

    companion object : AlwaysListening {
        val buffer = ByteBuffer.allocateDirect(0x800000).order(ByteOrder.nativeOrder())
        private val timer = TickTimer(TimeUnit.SECONDS)

        init {
            listener<TickEvent.Post> {
                if (timer.tick(5)) {
                    entries.forEach { it.allocateBuffer(64) }
                }
            }
        }
    }
}