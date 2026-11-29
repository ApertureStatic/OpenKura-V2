package dev.dyzjct.kura.setting

import dev.dyzjct.kura.module.AbstractModule
import dev.dyzjct.kura.util.player.KeyboardUtils
import java.util.Locale

class KeySetting(
    name: String,
    contain: AbstractModule?,
    defaultValue: Int
) : Setting<Int>(name, contain, defaultValue), SettingVisibility<KeySetting> {
    fun getKeyName(): String = KeyboardUtils.getKeyName(value).uppercase(Locale.ROOT)
}
