package dev.dyzjct.kura.util.player

import net.minecraft.client.MinecraftClient
import net.minecraft.client.util.InputUtil
import net.minecraft.util.Util
import org.lwjgl.glfw.GLFW
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor

object KeyboardUtils {
    private val keyMap = mutableMapOf<String, Int>()

    init {
        val prefix = "GLFW_KEY_"
        GLFW::class.java.declaredFields
            .filter { it.name.startsWith(prefix) }
            .forEach {
                keyMap[it.name.removePrefix(prefix)] = it.get(null) as Int
            }
    }

    fun parseToKeyCode(keyName: String): Int {
        return keyMap[keyName] ?: -1
    }

    fun getKeyName(keyCode: Int): String {
        val key = InputUtil.fromKeyCode(keyCode, -1)
        val translationKey = key.translationKey

        if (translationKey.startsWith("key.keyboard.")) {
            val startIndex = "key.keyboard.".length
            if (startIndex < translationKey.length) {
                return translationKey.substring(startIndex)
            }
        }
        return "Unknown"
    }

    private fun isKeyBindingDown(keyCode: Int): Boolean {
        return InputUtil.isKeyPressed(MinecraftClient.getInstance().window.handle, keyCode)
    }

    val isShiftDown: Boolean
        get() = isKeyBindingDown(42) || isKeyBindingDown(54)

    @JvmStatic
    val isCtrlDown: Boolean
        get() = if (Util.getOperatingSystem() == Util.OperatingSystem.OSX) {
            isKeyBindingDown(219) || isKeyBindingDown(220)
        } else isKeyBindingDown(29) || isKeyBindingDown(157)

    val isAltDown: Boolean
        get() = isKeyBindingDown(56) || isKeyBindingDown(184)

    @JvmStatic
    fun isDown(key: Int): Boolean {
        return isKeyBindingDown(key)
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
