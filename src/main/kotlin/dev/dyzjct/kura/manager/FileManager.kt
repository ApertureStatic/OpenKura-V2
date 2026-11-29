package dev.dyzjct.kura.manager

import com.google.gson.JsonElement
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.gui.clickgui.ClickGuiScreen
import dev.dyzjct.kura.gui.clickgui.HudEditorScreen
import dev.dyzjct.kura.gui.clickgui.component.Panel
import dev.dyzjct.kura.module.AbstractModule
import dev.dyzjct.kura.module.HUDModule
import dev.dyzjct.kura.module.HudPosition
import dev.dyzjct.kura.module.ModuleManager.getModules
import dev.dyzjct.kura.module.ModuleManager.hudModules
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.setting.*
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.util.player.KeyboardUtils
import java.awt.Color
import java.awt.Desktop
import java.io.*
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

object FileManager {
    const val DEFAULT_CONFIG_NAME = "default"

    data class ConfigEntry(
        val name: String,
        val file: File,
        val lastModified: Long,
        val sizeBytes: Long,
        val enabledModules: Int,
        val isDefault: Boolean
    )

    private var CLIENT_FILE: File? = null
    private var FRIEND_FILE: File? = null
    private val settingsFile = File(CONFIG_PATH, "settings.json")
    private val profilesDir = File(PROFILES_PATH)
    private var settingsLoaded = false

    @Volatile
    var activeConfigName: String = DEFAULT_CONFIG_NAME
        private set

    var changing = false

    fun onInit() {
        CLIENT_FILE = File(CLIENT_CONFIG)
        FRIEND_FILE = File(FRIEND_CONFIG)
        checkPath(File(NOTEBOT_PATH))
        checkPath(File(BACKGROUND_PATH))
        checkPath(profilesDir)
    }

    private fun saveClient() {
        try {
            checkFile(CLIENT_FILE)
            val father = JsonObject()
            val stuff = JsonObject()
            stuff.addProperty("CommandPrefix", Kura.commandPrefix.value)
            stuff.addProperty("ActiveConfig", activeConfigName)
            father.add("Client", stuff)
            val saveJson = PrintWriter(OutputStreamWriter(FileOutputStream(CLIENT_CONFIG), StandardCharsets.UTF_8))
            saveJson.println(gsonPretty!!.toJson(father))
            saveJson.close()
        } catch (e: Exception) {
            Kura.logger.error("Error while saving Client stuff!")
            e.printStackTrace()
        }
    }

    private fun saveFriend() {
        try {
            FRIEND_FILE?.let {
                if (!it.exists()) {
                    it.parentFile.mkdirs()
                    try {
                        it.createNewFile()
                    } catch (ignored: Exception) {
                    }
                }
                val father = JsonObject()
                for (friend in FriendManager.friends) {
                    val stuff = JsonObject()
                    stuff.addProperty("isFriend", friend.isFriend)
                    father.add(friend.name, stuff)
                }
                val saveJSon = PrintWriter(OutputStreamWriter(FileOutputStream(it), StandardCharsets.UTF_8))
                saveJSon.println(gsonPretty!!.toJson(father))
                saveJSon.close()
            }
        } catch (e: Exception) {
            Kura.logger.error("Error while saving friends!")
            e.printStackTrace()
        }
    }

    private fun loadNewUiConfig() {
        val file = File(NEW_UI_CONFIG_FILE_NAME)
        if (!file.exists()) return
        runCatching {
            val json = file.readText()
            val jsonObject = gsonPretty.fromJson(json, JsonObject::class.java) ?: return
            val layoutVersion = jsonObject["layoutVersion"]?.asInt ?: 1
            val useSavedCoords = layoutVersion >= 2

            (ClickGuiScreen.elements + HudEditorScreen.elements).mapNotNull { it as? Panel }
                .forEach { panel ->
                    val panelJsonObject = jsonObject.getAsJsonObject(panel.category.name)
                    if (panelJsonObject != null) {
                        panelJsonObject["isOpened"]?.asBoolean?.let { panel.isOpened = it }
                    }
                    panel.rearrange()
                }

            // Always center both ClickGUI and HUD Editor panels on every client launch
            ClickGuiScreen.hasCustomSavedLayout = false
            HudEditorScreen.hasCustomSavedLayout = false
        }.onFailure {
            Kura.logger.error("Error while loading NewUi config!", it)
        }
    }

    private fun saveNewUiConfig() {
        runCatching {
            val jsonObject = JsonObject()
            jsonObject.addProperty("layoutVersion", 2)
            val file = File(NEW_UI_CONFIG_FILE_NAME)
            file.parentFile?.mkdirs()

            (ClickGuiScreen.elements + HudEditorScreen.elements).mapNotNull { it as? Panel }
                .forEach {
                    val panelJsonObject = JsonObject()
                    panelJsonObject.addProperty("x", it.x)
                    panelJsonObject.addProperty("y", it.y)
                    panelJsonObject.addProperty("isOpened", it.isOpened)
                    jsonObject.add(it.category.name, panelJsonObject)
                }

            val json = gsonPretty.toJson(jsonObject)
            file.writeText(json)
        }.onFailure {
            Kura.logger.error("Error while saving NewUi config!", it)
        }
    }

    private fun settingsDocument(modules: JsonObject, hud: JsonObject) = JsonObject().apply {
        addProperty("schemaVersion", SETTINGS_VERSION)
        add("modules", modules)
        add("hud", hud)
    }

    private fun snapshot(module: AbstractModule) = JsonObject().apply {
        addProperty("enabled", module.isEnabled && !module.holdToEnable)
        if (module !is HUDModule) addProperty("visible", module.isVisible)
        addProperty("bind", KeyboardUtils.encodeBind(module.bind))
        val values = JsonObject()
        for (setting in module.settingList) {
            values.add(setting.name, when (setting) {
                is KeySetting -> JsonPrimitive(KeyboardUtils.encodeBind(setting.value))
                is ColorSetting -> JsonPrimitive(setting.value.rgb)
                is ModeSetting<*> -> JsonPrimitive(setting.value.name)
                else -> gsonPretty.toJsonTree(setting.value)
            })
        }
        add("settings", values)
        if (module is HUDModule) add("position", JsonObject().apply {
            addProperty("x", module.x)
            addProperty("y", module.y)
            addProperty("screenWidth", module.exportedScreenWidth().toInt())
            addProperty("screenHeight", module.exportedScreenHeight().toInt())
            module.exportPosition()?.let {
                addProperty("horizontal", it.horizontal.name)
                addProperty("vertical", it.vertical.name)
                addProperty("offsetX", it.offsetX)
                addProperty("offsetY", it.offsetY)
            }
        })
        module.onConfigSave()
    }

    private fun writeSettings(json: JsonObject, targetFile: File = settingsFile) {
        val target = targetFile.toPath()
        Files.createDirectories(target.parent)
        val temp = Files.createTempFile(target.parent, "settings-", ".tmp")
        try {
            Files.newBufferedWriter(temp).use { gsonPretty.toJson(json, it) }
            try {
                Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, target, REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    private fun buildCurrentSettingsDocument(): JsonObject {
        fun collect(modules: List<AbstractModule>) = JsonObject().apply {
            for (module in modules) add(module.moduleName, snapshot(module))
        }
        return settingsDocument(collect(getModules()), collect(hudModules))
    }

    private fun saveSettings() {
        if (!settingsLoaded) return // Never overwrite an unreadable or newer config with defaults.
        runCatching { writeSettings(buildCurrentSettingsDocument(), settingsFile) }
            .onFailure { Kura.logger.error("Could not save $settingsFile", it) }
    }

    private fun loadClient() {
        CLIENT_FILE?.let {
            if (it.exists()) {
                try {
                    val loadJson = BufferedReader(InputStreamReader(FileInputStream(it), StandardCharsets.UTF_8))
                    val guiJason = jsonParser.parse(loadJson) as JsonObject
                    loadJson.close()
                    for ((key, value) in guiJason.entrySet()) {
                        if (key != "Client") continue
                        val json = value as JsonObject
                        trySetClient(json)
                    }
                } catch (e: IOException) {
                    Kura.logger.error("Error while loading Client stuff!")
                    e.printStackTrace()
                }
            }
        }
    }

    private fun loadFriend() {
        FRIEND_FILE?.let {
            if (it.exists()) {
                try {
                    val loadJson = BufferedReader(InputStreamReader(FileInputStream(it), StandardCharsets.UTF_8))
                    val friendJson = jsonParser.parse(loadJson) as JsonObject
                    loadJson.close()
                    FriendManager.friends.clear()
                    for ((name, value) in friendJson.entrySet()) {
                        if (name == null) continue
                        val nmsl = value as JsonObject
                        var isFriend = false
                        try {
                            isFriend = nmsl["isFriend"].asBoolean
                        } catch (e: Exception) {
                            Kura.logger.error("Can't set friend value for $name, unfriended!")
                        }
                        FriendManager.friends.add(FriendManager.Friend(name, isFriend))
                    }
                } catch (e: IOException) {
                    Kura.logger.error("Error while loading friends!")
                    e.printStackTrace()
                }
            }
        }
    }

    private fun File.readObject(): JsonObject = try {
        bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
    } catch (e: Exception) {
        throw IOException("Cannot read $this", e)
    }

    private fun loadSettings() {
        settingsLoaded = false
        runCatching {
            if (!settingsFile.exists()) {
                settingsLoaded = true
                return
            }
            val config = settingsFile.readObject()
            require(config["schemaVersion"] == JsonPrimitive(SETTINGS_VERSION)) { "Unsupported settings schema: ${config["schemaVersion"]}" }
            val modules = requireNotNull(config.getAsJsonObject("modules"))
            val hud = requireNotNull(config.getAsJsonObject("hud"))
            var complete = true
            fun restoreSection(entries: JsonObject, registered: List<AbstractModule>) {
                for (module in registered) entries[module.moduleName]?.let { entry ->
                    runCatching { restore(module, entry.asJsonObject) }.onFailure {
                        complete = false
                        Kura.logger.error("Could not restore ${module.moduleName}", it)
                    }
                }
            }
            restoreSection(hud, hudModules)
            restoreSection(modules, getModules())
            check(complete) { "Some entries could not be restored" }
            settingsLoaded = true
        }.onFailure { Kura.logger.error("Could not load settings; $settingsFile will not be overwritten", it) }
    }

    private fun restore(module: AbstractModule, json: JsonObject) {
        fun readBind(name: String, value: JsonElement, current: Int): Int {
            val bind = if (value.isJsonPrimitive && value.asJsonPrimitive.isString) KeyboardUtils.decodeBind(value.asString) else null
            if (bind == null) Kura.logger.warn("Ignoring invalid bind ${module.moduleName}.$name: $value")
            return bind ?: current
        }
        json["bind"]?.let { module.bind = readBind("bind", it, module.bind) }
        json["visible"]?.let { module.isVisible = it.asBoolean }
        json.getAsJsonObject("settings")?.let { values ->
            for (setting in module.settingList) values[setting.name]?.let { value ->
                runCatching {
                    when (setting) {
                        is StringSetting -> setting.value = value.asString
                        is ColorSetting -> setting.value = Color(value.asInt, true)
                        is BooleanSetting -> setting.value = value.asBoolean
                        is DoubleSetting -> setting.value = value.asDouble
                        is IntegerSetting -> setting.value = value.asInt
                        is KeySetting -> setting.value = readBind(setting.name, value, setting.value)
                        is FloatSetting -> setting.value = value.asFloat
                        is ModeSetting<*> -> setting.setValueByString(value.asString)
                    }
                }.onFailure { Kura.logger.warn("Ignoring invalid setting ${module.moduleName}.${setting.name}: $value", it) }
            }
        }
        if (module is HUDModule) json.getAsJsonObject("position")?.let { pos ->
            module.importPosition(
                readHudPosition(pos), pos.floatOrNull("x"), pos.floatOrNull("y"),
                savedScreenWidth = pos.floatOrNull("screenWidth") ?: 0f,
                savedScreenHeight = pos.floatOrNull("screenHeight") ?: 0f
            )
        }
        json["enabled"]?.asBoolean?.let { saved ->
            val enabled = saved && !module.holdToEnable
            if (enabled && !module.isEnabled) module.enable()
            if (!enabled && module.isEnabled) module.disable()
        }
        module.onConfigLoad()
    }

    private fun checkFile(file: File?) {
        try {
            file?.let {
                if (!it.exists()) {
                    it.parentFile.mkdirs()
                    it.createNewFile()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun checkPath(path: File) {
        try {
            if (!path.exists()) {
                path.mkdirs()
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun readHudPosition(json: JsonObject): HudPosition? {
        val horizontal = json.stringOrNull("horizontal")
            ?.let { runCatching { HudPosition.Horizontal.valueOf(it) }.getOrNull() }
            ?: return null
        val vertical = json.stringOrNull("vertical")
            ?.let { runCatching { HudPosition.Vertical.valueOf(it) }.getOrNull() }
            ?: return null
        val offsetX = json.floatOrNull("offsetX") ?: return null
        val offsetY = json.floatOrNull("offsetY") ?: return null

        return HudPosition(horizontal, vertical, offsetX, offsetY).takeIf { it.isUsable() }
    }

    private fun JsonObject.floatOrNull(name: String): Float? {
        val element = get(name) ?: return null
        if (!element.isJsonPrimitive) return null
        val primitive = element.asJsonPrimitive
        return if (primitive.isNumber) primitive.asFloat else null
    }

    private fun JsonObject.stringOrNull(name: String): String? {
        val element = get(name) ?: return null
        if (!element.isJsonPrimitive) return null
        val primitive = element.asJsonPrimitive
        return if (primitive.isString) primitive.asString else null
    }

    private fun trySetClient(json: JsonObject) {
        try {
            json["CommandPrefix"]?.asString?.let { Kura.commandPrefix.value = it }
            json["ActiveConfig"]?.asString?.takeIf { it.isNotBlank() }?.let {
                activeConfigName = if (it.equals(DEFAULT_CONFIG_NAME, ignoreCase = true) || resolveProfileFile(it).exists()) {
                    it
                } else {
                    DEFAULT_CONFIG_NAME
                }
            }
        } catch (e: Exception) {
            Kura.logger.error("Error while setting Client!")
        }
    }

    fun sanitizeConfigName(raw: String): String {
        return raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "")
            .replace(Regex("\\s+"), "-")
            .take(32)
    }

    private fun resolveProfileFile(name: String): File {
        return if (name.equals(DEFAULT_CONFIG_NAME, ignoreCase = true)) {
            settingsFile
        } else {
            File(profilesDir, "$name.json")
        }
    }

    private fun countEnabledModules(file: File): Int {
        if (!file.exists()) return 0
        return runCatching {
            val config = file.readObject()
            val modules = config.getAsJsonObject("modules") ?: return@runCatching 0
            modules.entrySet().count { (_, v) ->
                v.isJsonObject && v.asJsonObject["enabled"]?.asBoolean == true
            }
        }.getOrDefault(0)
    }

    fun listConfigs(): List<ConfigEntry> {
        checkPath(profilesDir)
        val entries = mutableListOf<ConfigEntry>()
        entries.add(
            ConfigEntry(
                name = DEFAULT_CONFIG_NAME,
                file = settingsFile,
                lastModified = if (settingsFile.exists()) settingsFile.lastModified() else 0L,
                sizeBytes = if (settingsFile.exists()) settingsFile.length() else 0L,
                enabledModules = countEnabledModules(settingsFile),
                isDefault = true
            )
        )
        val profileFiles = profilesDir.listFiles { f -> f.isFile && f.extension.equals("json", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()
        for (file in profileFiles) {
            val name = file.nameWithoutExtension
            if (name.isBlank() || name.equals(DEFAULT_CONFIG_NAME, ignoreCase = true)) continue
            entries.add(
                ConfigEntry(
                    name = name,
                    file = file,
                    lastModified = file.lastModified(),
                    sizeBytes = file.length(),
                    enabledModules = countEnabledModules(file),
                    isDefault = false
                )
            )
        }
        return entries
    }

    fun saveConfig(rawName: String): Result<String> {
        val clean = sanitizeConfigName(rawName)
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Config name cannot be empty"))
        val isDefault = clean.equals(DEFAULT_CONFIG_NAME, ignoreCase = true)
        val finalName = if (isDefault) DEFAULT_CONFIG_NAME else clean
        val target = resolveProfileFile(finalName)
        return runCatching {
            val doc = buildCurrentSettingsDocument()
            writeSettings(doc, target)
            if (!isDefault && settingsLoaded) {
                writeSettings(doc, settingsFile)
            }
            activeConfigName = finalName
            saveClient()
            NotificationManager.addNotification("Saved config: $finalName", "config_manager")
            finalName
        }.onFailure {
            Kura.logger.error("Failed to save config $finalName", it)
        }
    }

    fun loadConfig(rawName: String): Result<String> {
        val clean = sanitizeConfigName(rawName)
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Config name cannot be empty"))
        val isDefault = clean.equals(DEFAULT_CONFIG_NAME, ignoreCase = true)
        val finalName = if (isDefault) DEFAULT_CONFIG_NAME else clean
        val target = resolveProfileFile(finalName)
        if (!target.exists()) return Result.failure(FileNotFoundException("Config '$finalName' not found"))

        changing = true
        return try {
            runCatching {
                val config = target.readObject()
                require(config["schemaVersion"] == JsonPrimitive(SETTINGS_VERSION)) {
                    "Unsupported settings schema: ${config["schemaVersion"]}"
                }
                val modules = requireNotNull(config.getAsJsonObject("modules"))
                val hud = requireNotNull(config.getAsJsonObject("hud"))
                fun restoreSection(entries: JsonObject, registered: List<AbstractModule>) {
                    for (module in registered) entries[module.moduleName]?.let { entry ->
                        runCatching { restore(module, entry.asJsonObject) }.onFailure {
                            Kura.logger.error("Could not restore ${module.moduleName}", it)
                        }
                    }
                }
                restoreSection(hud, hudModules)
                restoreSection(modules, getModules())
                settingsLoaded = true
                activeConfigName = finalName
                saveClient()
                finalName
            }
        } finally {
            changing = false
        }.onSuccess {
            NotificationManager.addNotification("Loaded config: $it", "config_manager")
        }.onFailure {
            Kura.logger.error("Failed to load config $finalName", it)
        }
    }

    fun deleteConfig(name: String): Result<Unit> {
        if (name.equals(DEFAULT_CONFIG_NAME, ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Cannot delete default config"))
        }
        val target = resolveProfileFile(name)
        if (!target.exists()) return Result.failure(FileNotFoundException("Config '$name' not found"))
        return runCatching {
            if (!target.delete()) throw IOException("Failed to delete ${target.name}")
            if (activeConfigName.equals(name, ignoreCase = true)) {
                activeConfigName = DEFAULT_CONFIG_NAME
                saveClient()
            }
            NotificationManager.addNotification("Deleted config: $name", "config_manager")
        }
    }

    fun renameConfig(oldName: String, rawNewName: String): Result<String> {
        if (oldName.equals(DEFAULT_CONFIG_NAME, ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Cannot rename default config"))
        }
        val newName = sanitizeConfigName(rawNewName)
        if (newName.isEmpty()) return Result.failure(IllegalArgumentException("New name cannot be empty"))
        if (newName.equals(DEFAULT_CONFIG_NAME, ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Reserved name: default"))
        }
        val source = resolveProfileFile(oldName)
        if (!source.exists()) return Result.failure(FileNotFoundException("Config '$oldName' not found"))
        val dest = resolveProfileFile(newName)
        if (dest.exists() && !oldName.equals(newName, ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Config '$newName' already exists"))
        }
        return runCatching {
            Files.move(source.toPath(), dest.toPath(), REPLACE_EXISTING)
            if (activeConfigName.equals(oldName, ignoreCase = true)) {
                activeConfigName = newName
                saveClient()
            }
            NotificationManager.addNotification("Renamed $oldName -> $newName", "config_manager")
            newName
        }
    }

    fun openConfigFolder(): Boolean {
        return runCatching {
            checkPath(profilesDir)
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(profilesDir)
            } else {
                val os = System.getProperty("os.name").lowercase()
                val cmd = when {
                    os.contains("mac") -> listOf("open", profilesDir.absolutePath)
                    os.contains("win") -> listOf("explorer", profilesDir.absolutePath)
                    else -> listOf("xdg-open", profilesDir.absolutePath)
                }
                ProcessBuilder(cmd).start()
            }
            true
        }.getOrElse {
            Kura.logger.error("Failed to open config folder", it)
            false
        }
    }

    // Default
    private const val CONFIG_PATH = "${Kura.MOD_NAME}/config/"
    private const val PROFILES_PATH = "${Kura.MOD_NAME}/config/profiles/"
    private const val NOTEBOT_PATH = "${Kura.MOD_NAME}/notebot/"
    private const val BACKGROUND_PATH = "${Kura.MOD_NAME}/background/"
    private const val CLIENT_CONFIG = Kura.MOD_NAME + "/" + Kura.MOD_NAME + "-Client.json"
    private const val FRIEND_CONFIG = Kura.MOD_NAME + "/" + Kura.MOD_NAME + "-Friend.json"
    private const val NEW_UI_CONFIG_FILE_NAME = "${Kura.MOD_NAME}/${Kura.MOD_NAME}-NewUi.json"
    private const val SETTINGS_VERSION = 1
    private var gsonPretty = GsonBuilder().setPrettyPrinting().create()
    private var jsonParser = JsonParser()


    @JvmStatic
    fun saveAll() {
        if (changing) return
        saveClient()
        saveFriend()
        saveSettings()
        saveNewUiConfig()
        if (CombatSystem.debug) ChatUtil.sendMessage("Saved All")
    }

    @JvmStatic
    fun loadAll() {
        changing = true
        try {
            loadClient()
            loadFriend()
            loadSettings()
            loadNewUiConfig()
        } finally {
            changing = false
        }
        if (CombatSystem.debug) ChatUtil.sendMessage("Loaded All")
    }
}
