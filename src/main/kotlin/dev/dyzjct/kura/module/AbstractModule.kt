package dev.dyzjct.kura.module

import dev.dyzjct.kura.util.interfaces.Wrapper
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.util.sound.SoundPlayer
import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.event.eventbus.ListenerOwner
import dev.dyzjct.kura.event.eventbus.SafeClientEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.ModuleEvent
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.event.events.RunGameLoopEvent
import dev.dyzjct.kura.event.events.input.BindEvent
import dev.dyzjct.kura.event.events.player.PlayerMotionEvent
import dev.dyzjct.kura.event.events.render.Render2DEvent
import dev.dyzjct.kura.event.events.render.Render3DEvent
import dev.dyzjct.kura.manager.NotificationManager
import dev.dyzjct.kura.module.hud.NotificationHUD
import dev.dyzjct.kura.module.modules.client.ClickGui
import dev.dyzjct.kura.setting.*
import dev.dyzjct.kura.util.system.IDRegistry
import dev.dyzjct.kura.util.color.ColorRGB
import net.minecraft.client.gui.GuiGraphicsExtractor
import com.mojang.blaze3d.platform.InputConstants
import java.awt.Color
import java.util.*

abstract class AbstractModule : ListenerOwner() {
    val settingList = ArrayList<Setting<*>>()
    var moduleName = ""
    var moduleCategory = Category.HIDDEN
    var alwaysEnable = false
    var isEnabled = false
        private set

    var isVisible = false
        set(value) {
            field = value
            ModuleEvent.VisibleChange(this).post()
        }
    var description: String = ""

    private val idRegistry = IDRegistry()
    val id = idRegistry.register()
    val holdToEnable by bsetting("HoldEnable", false)
    var bind: Int = 0

    fun enable() {
        if (isEnabled) return
        isEnabled = true
        if (laoded) {
            if (ClickGui.chat.value) ChatUtil.sendMessageWithID(
                moduleName + " is " + ChatUtil.GREEN + "Enabled!",
                11451
            )
            if (NotificationHUD.isEnabled) NotificationManager.addNotification(
                (NotificationHUD.defaultFontColor() + "[ " + ChatUtil.RED + moduleName) + NotificationHUD.defaultFontColor() + " ] " + "has been " + ChatUtil.GREEN + "Enable!",
                key = "module_toggle:$moduleName"
            )
        }
        ModuleEvent.Toggle(this).post()
        if (isEnabled) onEnable()
        if (isEnabled) subscribe()
    }

    fun disable() {
        if (alwaysEnable) {
            return
        }
        isEnabled = false
        if (laoded) {
            if (ClickGui.chat.value) ChatUtil.sendMessageWithID(moduleName + " is " + ChatUtil.RED + "Disabled!", 11451)
            if (NotificationHUD.isEnabled) NotificationManager.addNotification(
                (NotificationHUD.defaultFontColor() + "[ " + ChatUtil.RED + moduleName) + NotificationHUD.defaultFontColor() + " ] " + "has been " + ChatUtil.RED + "Disable!",
                key = "module_toggle:$moduleName"
            )
        }
        ModuleEvent.Toggle(this).post()
        onDisable()
        unsubscribe()
    }

    fun safeDisable() {
        if (isEnabled) {
            disable()
        }
    }

    inline fun onRender3D(crossinline safeEvent: SafeClientEvent.(Render3DEvent) -> Unit) {
        safeEventListener<Render3DEvent> { event ->
            if (isEnabled) {
                safeEvent.invoke(this@safeEventListener, event)
            }
        }
    }

    inline fun onRender2D(crossinline safeEvent: SafeClientEvent.(Render2DEvent) -> Unit) {
        safeEventListener<Render2DEvent> { event ->
            if (isEnabled) {
                safeEvent.invoke(this@safeEventListener, event)
            }
        }
    }

    inline fun onPacketSend(crossinline safeEvent: SafeClientEvent.(PacketEvents.Send) -> Unit) {
        safeEventListener<PacketEvents.Send> { event ->
            if (isEnabled) {
                safeEvent.invoke(this@safeEventListener, event)
            }
        }
    }

    inline fun onPacketReceive(crossinline safeEvent: SafeClientEvent.(PacketEvents.Receive) -> Unit) {
        safeEventListener<PacketEvents.Receive> { event ->
            if (isEnabled) {
                safeEvent.invoke(this@safeEventListener, event)
            }
        }
    }

    inline fun onMotion(crossinline safeEvent: SafeClientEvent.(PlayerMotionEvent) -> Unit) {
        safeEventListener<PlayerMotionEvent> { event ->
            if (isEnabled) {
                safeEvent.invoke(this@safeEventListener, event)
            }
        }
    }

    inline fun onLoop(crossinline safeEvent: SafeClientEvent.(RunGameLoopEvent.Tick) -> Unit) {
        safeEventListener<RunGameLoopEvent.Tick> { event ->
            if (isEnabled) {
                safeEvent.invoke(this@safeEventListener, event)
            }
        }
    }

    fun bsetting(name: String, defaultValue: Boolean): BooleanSetting {
        val value = BooleanSetting(name, this, defaultValue)
        settingList.add(value)
        return value
    }

//TODO Integer Settings

    fun isetting(name: String, defaultValue: Int, minValue: Int, maxValue: Int, modifyValue: Int = 0): IntegerSetting {
        val value = IntegerSetting(name, this, defaultValue, minValue, maxValue, modifyValue)
        settingList.add(value)
        return value
    }

//TODO Float Settings

    fun fsetting(
        name: String, defaultValue: Float, minValue: Float, maxValue: Float, modifyValue: Float = 0f
    ): FloatSetting {
        val value = FloatSetting(name, this, defaultValue, minValue, maxValue, modifyValue)
        settingList.add(value)
        return value
    }

    fun fsetting(
        name: String, defaultValue: Float, range: ClosedFloatingPointRange<Float>, modifyValue: Float = 0f
    ): FloatSetting {
        val value = FloatSetting(name, this, defaultValue, range.start, range.endInclusive, modifyValue)
        settingList.add(value)
        return value
    }

//TODO Double Settings

    fun dsetting(
        name: String, defaultValue: Double, minValue: Double, maxValue: Double, modifyValue: Double = 0.0
    ): DoubleSetting {
        val value = DoubleSetting(name, this, defaultValue, minValue, maxValue, modifyValue)
        settingList.add(value)
        return value
    }

    fun dsetting(
        name: String, defaultValue: Double, range: ClosedFloatingPointRange<Double>, modifyValue: Double = 0.0
    ): DoubleSetting {
        val value = DoubleSetting(name, this, defaultValue, range.start, range.endInclusive, modifyValue)
        settingList.add(value)
        return value
    }

    fun msetting(name: String, modes: Enum<*>): ModeSetting<*> {
        val value: ModeSetting<*> = ModeSetting(name, this, modes)
        settingList.add(value)
        return value
    }

    fun ssetting(settingName: String, defaultSettingValue: String): StringSetting {
        val setting = StringSetting(settingName, this, defaultSettingValue)
        settingList.add(setting)
        return setting
    }

    fun ksetting(name: String, defaultValue: Int): KeySetting {
        val setting = KeySetting(name, this, defaultValue)
        settingList.add(setting)
        return setting
    }

    fun csetting(name: String, defaultValue: Color): ColorSetting {
        val value = ColorSetting(name, this, defaultValue)
        settingList.add(value)
        return value
    }

    fun csetting(name: String, defaultValue: ColorRGB): ColorSetting {
        val value = ColorSetting(name, this, Color(defaultValue.r, defaultValue.g, defaultValue.b))
        settingList.add(value)
        return value
    }

    fun getBindName(): String = dev.dyzjct.kura.util.player.KeyboardUtils.getKeyName(bind).uppercase(Locale.ROOT)

    val isDisabled: Boolean
        get() = !isEnabled

    open fun getHudInfo(): String? = null
    open fun onConfigLoad() {}
    open fun onConfigSave() {}
    open fun onEnable() {}
    open fun onDisable() {}
    open fun onLogout() {}
    open fun onRender(context: GuiGraphicsExtractor) {}

    open fun getName(): String {
        return moduleName
    }

    fun toggle() {
        if (alwaysEnable) return
        if (isEnabled) {
            disable()
        } else {
            enable()
        }
    }

    @Suppress("UNUSED")
    fun onKey(event: BindEvent) {
    }

    fun setEnable(toggled: Boolean) {
        if (toggled) enable() else safeDisable()
    }

    fun isHidden(): Boolean {
        return moduleCategory.isHidden
    }

    fun getArrayList(): String {
        return moduleName + if (getHudInfo() == null || getHudInfo() == "") "" else " " + ChatUtil.SECTIONSIGN + "7" + (if (getHudInfo() == "" || getHudInfo() == null) "" else "[") + ChatUtil.SECTIONSIGN + "f" + getHudInfo() + '\u00a7' + "7" + if (getHudInfo() == "") "" else "]"
    }

    companion object {
        @JvmField
        val mc = Wrapper.minecraft
        var laoded = false
    }
}
