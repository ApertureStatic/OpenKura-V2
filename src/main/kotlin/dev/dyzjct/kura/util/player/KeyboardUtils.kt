package dev.dyzjct.kura.util.player

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.util.Util
import org.lwjgl.sdl.SDLMouse.SDL_GetMouseState
import org.lwjgl.sdl.SDLScancode.SDL_SCANCODE_COUNT
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor

object KeyboardUtils {
    private val keyMap = mutableMapOf<String, Int>()

    init {
        val prefix = "KEY_"
        InputConstants::class.java.fields
            .filter { it.name.startsWith(prefix) }
            .forEach {
                keyMap[it.name.removePrefix(prefix)] = it.get(null) as Int
            }
    }

    private val namesByCode = keyMap.entries.associate { (name, code) -> code to "keyboard:${name.lowercase()}" }

    val bindNames = (keyMap.keys.sorted() + (1..8).map { "mouse:$it" } + "none")

    fun encodeBind(bind: Int): String = when (bind) {
        in 1 until SDL_SCANCODE_COUNT -> namesByCode[bind] ?: "scancode:$bind"
        in mouseBind(1)..mouseBind(8) -> "mouse:${bind - mouseBind(0)}"
        else -> "none"
    }

    fun decodeBind(id: String): Int? = when {
        id == "none" -> 0
        id.startsWith("keyboard:") -> keyMap[id.substringAfter(':').uppercase()]
        id.startsWith("scancode:") -> id.substringAfter(':').toIntOrNull()?.takeIf { it in 1 until SDL_SCANCODE_COUNT }
        id.startsWith("mouse:") -> id.substringAfter(':').toIntOrNull()?.takeIf { it in 1..8 }?.let(::mouseBind)
        else -> null
    }

    fun parseToKeyCode(keyName: String): Int {
        val name = keyName.lowercase()
        val id = when {
            name.startsWith("mouse_") -> "mouse:${name.removePrefix("mouse_")}"
            ':' in name || name == "none" -> name
            else -> "keyboard:$name"
        }
        return decodeBind(id) ?: -1
    }

    fun getKeyName(keyCode: Int): String {
        if (keyCode <= 0) return "None"
        if (keyCode >= 1000) return "MOUSE_${keyCode - 1000}"
        return InputConstants.Type.KEYBOARD.getOrCreate(keyCode).displayName.string
    }

    private fun isKeyBindingDown(keyCode: Int): Boolean = keyCode in 1 until SDL_SCANCODE_COUNT && InputConstants.isKeyDown(keyCode)

    @JvmStatic
    fun mouseBind(button: Int): Int = 1000 + button

    val isShiftDown: Boolean
        get() = isKeyBindingDown(InputConstants.KEY_LSHIFT) || isKeyBindingDown(InputConstants.KEY_RSHIFT)

    @JvmStatic
    val isCtrlDown: Boolean
        get() = if (Util.getPlatform() == Util.OS.OSX) {
            isKeyBindingDown(InputConstants.KEY_LGUI) || isKeyBindingDown(InputConstants.KEY_RGUI)
        } else isKeyBindingDown(InputConstants.KEY_LCONTROL) || isKeyBindingDown(InputConstants.KEY_RCONTROL)

    val isAltDown: Boolean
        get() = isKeyBindingDown(InputConstants.KEY_LALT) || isKeyBindingDown(InputConstants.KEY_RALT)

    @JvmStatic
    fun isDown(key: Int): Boolean {
        return if (key in mouseBind(1)..mouseBind(8)) {
            SDL_GetMouseState(null, null) and (1 shl (key - mouseBind(1))) != 0
        } else isKeyBindingDown(key)
    }

    @JvmStatic
    val clipboardString: String
        get() {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            return runCatching {
                clipboard.getData(DataFlavor.stringFlavor).toString()
            }.getOrElse { "" }
        }
}

typealias KeyUtil = KeyboardUtils
