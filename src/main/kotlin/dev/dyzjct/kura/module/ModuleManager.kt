package dev.dyzjct.kura.module

import com.mojang.blaze3d.platform.InputConstants
import dev.dyzjct.kura.gui.clickgui.GuiScreen
import dev.dyzjct.kura.util.player.KeyboardUtils
import net.minecraft.client.Minecraft
import dev.dyzjct.kura.util.math.DamageCalculator
import dev.dyzjct.kura.Kura
import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.events.input.BindEvent
import dev.dyzjct.kura.module.hud.*
import dev.dyzjct.kura.module.modules.client.*
import dev.dyzjct.kura.module.modules.combat.*
import dev.dyzjct.kura.module.modules.crystal.AutoCrystalLite
import dev.dyzjct.kura.module.modules.misc.*
import dev.dyzjct.kura.module.modules.movement.*
import dev.dyzjct.kura.module.modules.player.*
import dev.dyzjct.kura.module.modules.render.*
import dev.dyzjct.kura.system.render.newfont.FontRenderers
import net.minecraft.client.gui.GuiGraphicsExtractor
import java.util.concurrent.CopyOnWriteArrayList
import java.util.stream.Collectors

object ModuleManager : AlwaysListening {
    private var sortedModules = CopyOnWriteArrayList<AbstractModule>()
    val moduleList = CopyOnWriteArrayList<AbstractModule>()

    // A GUI shortcut consumes its repeat/release too. Holds belong to the original press, not the current bind.
    private val pressedBinds = mutableMapOf<Int, Boolean>()
    private val heldModules = mutableMapOf<AbstractModule, Int>()

    init {
        listener<TickEvent.Pre>(true) {
            sortModules()
            updateBinds()
        }
    }


    private var initialized = false

    fun init() {
        if (initialized) return
        loadModules()
        loadHUDs()
        moduleList.sortWith(Comparator.comparing { it.moduleName })
        moduleList.filter { it.alwaysEnable}.forEach { it.enable() }
        initialized = true
        Kura.logger.info("Registered ${moduleList.size} modules and HUDs")
    }

    fun getToggleList(): ArrayList<Module> {
        val toggleList = ArrayList<Module>()
        toggleList.add(FakePlayer)
        toggleList.add(PortalESP)
        toggleList.add(Xray)
        return toggleList
    }

    private fun loadCategoryClient() {
        registerModule(ClickGui)
        registerModule(HUDEditor)
        registerModule(Colors)
        registerModule(UiSetting)
        registerModule(Cape)
        registerModule(LoadingMenu)
        registerModule(CombatSystem)
    }

    private fun loadCategoryCombat() {
        registerModule(AutoReplenish)
        registerModule(AntiRegear)
        registerModule(AutoOffHand)
        registerModule(Surround)
        registerModule(HoleFiller)
        registerModule(AnchorAura)
        registerModule(AutoTrap)
        registerModule(LogTrap)
        registerModule(FastUse)
        registerModule(HoleSnap)
        registerModule(SelfTrap)
        registerModule(AutoEXP)
        registerModule(KillAura)
//        registerModule(BedAura)
        registerModule(ManualCev)
        registerModule(HeadTrap)
        registerModule(HoleMiner)
        registerModule(HolePush)
        registerModule(PistonCrystalLite)
        registerModule(Burrow)
        registerModule(PearlFucker)
        registerModule(MainHandTotem)
    }

    private fun loadCategoryMisc() {
        registerModule(FastWeb)
        registerModule(FakePlayer)
        registerModule(AutoReconnect)
        registerModule(AutoRespawn)
        registerModule(MCF)
        registerModule(MCP)
        registerModule(TotemPopCounter)
        registerModule(AirPlace)
        registerModule(AutoCraftBed)
        registerModule(ChatSuffix)
        registerModule(PearlClip)
        registerModule(Spammer)
        registerModule(PacketLogger)
        registerModule(AntiPush)
    }

    private fun loadCategoryMovement() {
        registerModule(Velocity)
        registerModule(Strafe)
        registerModule(Speed)
        registerModule(AutoWalk)
        registerModule(Sprint)
        registerModule(Step)
        registerModule(GUIMove)
        registerModule(NoSlowDown)
        registerModule(ElytraFly)
        registerModule(Blink)
        registerModule(Flight)
    }

    private fun loadCategoryPlayer() {
        registerModule(PacketMine)
        registerModule(AutoArmor)
        registerModule(AutoSupply)
        registerModule(NoEntityTrace)
        registerModule(NoRotate)
        registerModule(Timer)
        registerModule(Reach)
        registerModule(BetterEat)
        registerModule(Scaffold)
        registerModule(FreeCam)
        registerModule(AntiMinePlace)
        registerModule(NoFall)
    }

    private fun loadCategoryRender() {
        registerModule(BlockHighlight)
        registerModule(NoRender)
        registerModule(CustomFov)
        registerModule(Brightness)
        registerModule(GameAnimation)
        registerModule(NameTags)
        registerModule(HoleESP)
        registerModule(ToolTips)
        registerModule(PortalESP)
        registerModule(CrystalRender)
        registerModule(ChestESP)
        registerModule(LogESP)
        registerModule(Chams)
        registerModule(CameraClip)
        registerModule(HandView)
        registerModule(PlaceRender)
        registerModule(BreakESP)
        registerModule(Aspect)
        registerModule(Xray)
        registerModule(PopChams)
        registerModule(PredictionChams)
        registerModule(Zoom)
        registerModule(AnimationRemover)
    }

    private fun loadModules() {
        loadCategoryCombat()
        loadCategoryClient()
        loadCategoryMisc()
        loadCategoryMovement()
        loadCategoryRender()
        loadCategoryPlayer()
        registerModule(AutoCrystalLite)
        DamageCalculator
    }

    private fun loadHUDs() {
        registerModule(ArmorHUD)
        registerModule(CoordsHUD)
        registerModule(ModuleListHUD)
        registerModule(FpsHUD)
        registerModule(FriendListHUD)
        registerModule(PingHUD)
        registerModule(RamHUD)
        registerModule(ServerHUD)
        registerModule(SpeedHUD)
        registerModule(TimerHUD)
        registerModule(PlayerListHUD)
        registerModule(TpsHUD)
        registerModule(WaterMarkHUD)
        registerModule(Image)
        registerModule(NotificationHUD)
        registerModule(TargetHUD)
        registerModule(CommandHUD)
    }

    @Suppress("UNUSED")
    fun onKey(event: BindEvent) {
        moduleList.forEach {
            if (it.isEnabled) {
                it.onKey(event)
            }
        }
    }

    private fun registerModule(module: AbstractModule) {
        check(module.moduleName.isNotBlank() && moduleList.none { it.moduleName.equals(module.moduleName, true) }) {
            "Invalid or duplicate module name: ${module.moduleName}"
        }
        moduleList.add(module)
    }

    @JvmStatic
    fun getModules(): List<AbstractModule> {
        return moduleList.stream().filter { it is Module }.collect(Collectors.toList())
    }

    private fun sortModules() {
        sortedModules = CopyOnWriteArrayList(
            getEnabledModules().stream()
                .sorted(Comparator.comparing { FontRenderers.lexend.getStringWidth(it.getArrayList()) * -1 })
                .collect(Collectors.toList())
        )
    }

    private fun getEnabledModules(): ArrayList<AbstractModule> {
        val enabledModules = ArrayList<AbstractModule>()
        for (module in moduleList) {
            if (!module.isEnabled) continue
            enabledModules.add(module)
        }
        return enabledModules
    }

    @JvmStatic
    val hudModules: List<HUDModule>
        get() = moduleList.filterIsInstance<HUDModule>().toList()

    @JvmStatic
    fun getModuleByName(targetName: String?): Module {
        for (iModule in moduleList.filterIsInstance<Module>()) {
            if (!iModule.moduleName.equals(targetName, ignoreCase = true)) continue
            return iModule
        }
        return NullModule
    }

    @JvmStatic
    fun getModuleByClass(targetName: Class<out Module>): Module {
        for (iModule in moduleList.filterIsInstance<Module>()) {
            if (iModule.javaClass != targetName) continue
            return iModule
        }
        return NullModule
    }

    @JvmStatic
    fun getHUDByName(targetName: String?): HUDModule {
        for (iModule in hudModules) {
            if (!iModule.moduleName.equals(targetName, ignoreCase = true)) continue
            return iModule
        }
        return NullHUD
    }

    fun releaseAllBinds() {
        pressedBinds.keys.toList().forEach(::releaseBind)
    }

    private fun updateBinds() {
        if (pressedBinds.isEmpty()) return
        val mc = Minecraft.getInstance()
        if (!mc.isWindowActive || mc.player == null || mc.level == null) {
            releaseAllBinds()
            return
        }
        pressedBinds.keys.filterNot(KeyboardUtils::isDown).forEach(::releaseBind)
        for (module in heldModules.filter { (module, key) -> key != module.bind || !module.holdToEnable || !module.isEnabled }.keys) {
            heldModules.remove(module)
            module.safeDisable()
        }
    }

    private fun releaseBind(key: Int): Boolean {
        val consumed = pressedBinds.remove(key) ?: return false
        for (module in heldModules.filterValues { it == key }.keys) {
            heldModules.remove(module)
            module.safeDisable()
        }
        return consumed
    }

    fun onBindInput(key: Int, action: Int, allowPress: Boolean): Boolean {
        if (key <= 0) return false
        if (action == InputConstants.RELEASE) return releaseBind(key)
        pressedBinds[key]?.let { return it }
        val mc = Minecraft.getInstance()
        if (!mc.isWindowActive) return false
        val screen = mc.gui.screen() as? GuiScreen
        if (screen?.binding != null) {
            if (action == InputConstants.PRESS) {
                screen.captureBind(key)
                pressedBinds[key] = true
            }
            return true
        }
        if (!allowPress || action != InputConstants.PRESS) return false
        val matches = moduleList.filter { it.bind == key && !it.alwaysEnable }
        if (matches.isEmpty()) return false
        val gui = matches.firstOrNull { it is ClickGui || it is HUDEditor }
        pressedBinds[key] = gui != null
        for (module in gui?.let(::listOf) ?: matches) {
            if (!module.holdToEnable) module.toggle()
            else if (!module.isEnabled) {
                heldModules[module] = key
                module.enable()
            }
        }
        return gui != null
    }

    fun onLogout() {
        moduleList.forEach {
            if (it.isEnabled) {
                it.onLogout()
            }
        }
    }

    fun onRenderHUD(context: GuiGraphicsExtractor) {
        if (dev.dyzjct.kura.util.interfaces.Wrapper.minecraft.gui.screen() is dev.dyzjct.kura.gui.clickgui.HudEditorScreen) {
            return
        }
        hudModules.forEach {
            if (it.isEnabled) {
                it.renderDelegateOnGame(context)
            }
        }
    }
}
