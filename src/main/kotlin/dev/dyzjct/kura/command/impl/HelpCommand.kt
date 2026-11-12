package dev.dyzjct.kura.command.impl

import dev.dyzjct.kura.command.Command
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.command.CommandManager

object HelpCommand : Command("help", description = "Print commands description and usage.") {
    init {
        builder.executor {
            val helpMessage = CommandManager.getHelpMessage()
            ChatUtil.sendMessage(helpMessage)
        }
    }
}