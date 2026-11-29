package dev.dyzjct.kura.event.events.input

import com.mojang.blaze3d.platform.InputConstants
import dev.dyzjct.kura.event.eventbus.Event
import dev.dyzjct.kura.event.eventbus.EventBus
import dev.dyzjct.kura.event.eventbus.IEventPosting

class MouseClickEvent(
    actionCode: Int,
    val buttonCode: Int
) : Event, IEventPosting by Companion {
    val action = if (actionCode == InputConstants.RELEASE) MouseAction.RELEASE else MouseAction.PRESS
    val button = when (buttonCode) {
        InputConstants.MOUSE_BUTTON_LEFT -> MouseButton.LEFT
        InputConstants.MOUSE_BUTTON_RIGHT -> MouseButton.RIGHT
        InputConstants.MOUSE_BUTTON_MIDDLE -> MouseButton.MIDDLE
        else -> MouseButton.UNKNOWN
    }

    enum class MouseAction {
        PRESS,
        RELEASE
    }

    enum class MouseButton {
        RIGHT,
        LEFT,
        MIDDLE,
        UNKNOWN
    }

    companion object : EventBus()
}
