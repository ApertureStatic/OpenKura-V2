package dev.dyzjct.kura.command.impl

import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.command.Command
import dev.dyzjct.kura.manager.FileManager
import dev.dyzjct.kura.module.modules.player.AutoSupply

object ConfigCommand : Command("config", description = "Config Command (save, load, reload, list)") {
    init {
        builder.literal {
            match("save") {
                executor {
                    FileManager.saveConfig(FileManager.activeConfigName)
                        .onSuccess { ChatUtil.sendMessage("Saved Config: $it") }
                        .onFailure { ChatUtil.sendMessage("Failed to save config: ${it.message}") }
                }
                any { name ->
                    executor {
                        FileManager.saveConfig(name.value())
                            .onSuccess { ChatUtil.sendMessage("Saved Config: $it") }
                            .onFailure { ChatUtil.sendMessage("Failed to save config: ${it.message}") }
                    }
                }
            }

            match("load") {
                any { name ->
                    executor {
                        FileManager.loadConfig(name.value())
                            .onSuccess { ChatUtil.sendMessage("Loaded Config: $it") }
                            .onFailure { ChatUtil.sendMessage("Failed to load config: ${it.message}") }
                    }
                }
            }

            match("reload") {
                executor {
                    FileManager.loadConfig(FileManager.activeConfigName)
                        .onSuccess { ChatUtil.sendMessage("Reloaded Config: $it") }
                        .onFailure { ChatUtil.sendMessage("Failed to reload config: ${it.message}") }
                }
            }

            match("list") {
                executor {
                    val names = FileManager.listConfigs().joinToString(", ") {
                        if (it.name.equals(FileManager.activeConfigName, ignoreCase = true)) "${it.name}*" else it.name
                    }
                    ChatUtil.sendMessage("Configs: $names")
                }
            }
        }
    }
}

object SaveInventoryCommand : Command("save", description = "Save an AutoSupply inventory template") {
    init {
        builder.literal {
            match("inv") {
                executor { AutoSupply.saveTemplate("default") }
                any { name ->
                    executor { AutoSupply.saveTemplate(name.value()) }
                }
            }
        }
    }
}
