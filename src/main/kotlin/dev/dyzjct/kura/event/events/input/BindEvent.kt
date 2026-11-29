package dev.dyzjct.kura.event.events.input

import com.mojang.blaze3d.platform.InputConstants
import dev.dyzjct.kura.event.eventbus.*

class BindEvent(val key: Int, val keycode: Int, val i: Int) : Event, ICancellable by Cancellable(), IEventPosting by Companion {
    val pressed = i == InputConstants.PRESS
    companion object : EventBus()
}