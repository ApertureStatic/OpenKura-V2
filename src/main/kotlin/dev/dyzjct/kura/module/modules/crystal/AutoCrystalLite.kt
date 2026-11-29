package dev.dyzjct.kura.module.modules.crystal

import dev.dyzjct.kura.util.inventory.isSword
import dev.dyzjct.kura.util.inventory.isTool
import dev.dyzjct.kura.util.inventory.armorItems
import dev.dyzjct.kura.util.world.isOf
import dev.dyzjct.kura.util.world.placeBlock
import dev.dyzjct.kura.util.chat.ChatUtil
import dev.dyzjct.kura.util.combat.CrystalUtils
import dev.dyzjct.kura.util.combat.CrystalUtils.crystalPlaceBoxIntersectsCrystalBox
import dev.dyzjct.kura.util.combat.ExposureSample
import dev.dyzjct.kura.util.concurrent.onMainThread
import dev.dyzjct.kura.util.concurrent.runSafe
import dev.dyzjct.kura.util.concurrent.runSynchronized
import dev.dyzjct.kura.util.graphics.ESPRenderer
import dev.dyzjct.kura.util.inventory.slot.firstBlock
import dev.dyzjct.kura.util.inventory.slot.hotbarSlots
import dev.dyzjct.kura.util.inventory.duraPercentage
import dev.dyzjct.kura.util.math.*
import dev.dyzjct.kura.util.math.vector.Vec2f
import dev.dyzjct.kura.util.world.getMiningSide
import dev.dyzjct.kura.event.eventbus.*
import dev.dyzjct.kura.event.events.RunGameLoopEvent
import dev.dyzjct.kura.event.events.TickEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.event.events.PacketEvents
import dev.dyzjct.kura.event.events.player.PlayerMotionEvent
import dev.dyzjct.kura.event.events.render.Render3DEvent
import dev.dyzjct.kura.manager.*
import dev.dyzjct.kura.manager.FriendManager.isTeammate
import dev.dyzjct.kura.manager.HotbarManager.serverSideItem
import dev.dyzjct.kura.manager.HotbarManager.spoofHotbarWithSetting
import dev.dyzjct.kura.manager.RotationManager.addRotations
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.module.hud.TargetHUD
import dev.dyzjct.kura.module.modules.client.CombatSystem
import dev.dyzjct.kura.module.modules.client.CombatSystem.swing
import dev.dyzjct.kura.module.modules.client.UiSetting
import dev.dyzjct.kura.module.modules.client.UiSetting.theme
import dev.dyzjct.kura.module.modules.combat.AnchorAura
import dev.dyzjct.kura.module.modules.combat.HoleMiner
import dev.dyzjct.kura.module.modules.combat.HoleMiner.activeMiningPositions
import dev.dyzjct.kura.module.modules.combat.HoleMiner.blocksMiningPos
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator.calcDamage
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator.calcBaseDamage
import dev.dyzjct.kura.module.modules.crystal.CrystalDamageCalculator.isResistant
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.calcCollidingCrystalDamage
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.checkBreakRange
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.crystalCheckEntities
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.isReplaceable
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.realSpeed
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.scaledHealth
import dev.dyzjct.kura.module.modules.crystal.CrystalHelper.totalHealth
import dev.dyzjct.kura.module.modules.player.PacketMine
import dev.dyzjct.kura.system.render.graphic.Render2DEngine
import dev.dyzjct.kura.system.render.graphic.Render3DEngine
import dev.dyzjct.kura.util.combat.CalcContext
import dev.dyzjct.kura.util.color.ColorRGB
import dev.dyzjct.kura.util.delegate.CachedValueN
import dev.dyzjct.kura.util.time.TimerUtils
import dev.dyzjct.kura.util.animation.Easing
import dev.dyzjct.kura.util.extension.sq
import dev.dyzjct.kura.util.world.BlockUtil.canSee
import dev.dyzjct.kura.util.world.FastRayTraceAction
import dev.dyzjct.kura.util.world.getHitVecOffset
import dev.dyzjct.kura.util.extension.ceilToInt
import dev.dyzjct.kura.util.extension.minePacket
import dev.dyzjct.kura.util.extension.sendSequencedPacket
import dev.dyzjct.kura.util.extension.synchronized
import dev.dyzjct.kura.util.extension.toDegree
import dev.dyzjct.kura.util.inventory.HotbarSlot
import dev.dyzjct.kura.util.inventory.InvUtils.getWeaponSlot
import dev.dyzjct.kura.util.player.isWeaknessActive
import dev.dyzjct.kura.util.player.RotationUtils
import dev.dyzjct.kura.util.player.RotationUtils.normalizeAngle
import it.unimi.dsi.fastutil.ints.Int2LongMaps
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap
import it.unimi.dsi.fastutil.objects.Object2ObjectArrayMap
import it.unimi.dsi.fastutil.objects.ObjectArrayList
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.FireBlock
import net.minecraft.world.level.block.piston.PistonBaseBlock
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.item.ItemEntity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.boss.enderdragon.EndCrystal
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.Items
import net.minecraft.network.protocol.game.ClientboundSoundPacket
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.InteractionHand
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.AABB
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import net.minecraft.world.level.ServerExplosion
import net.minecraft.network.protocol.game.ServerboundAttackPacket
import java.awt.Color
import java.util.concurrent.ConcurrentLinkedDeque
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import java.util.stream.Collectors
import kotlin.math.*

object AutoCrystalLite : Module(
    name = "AutoCrystalLite", description = "Help u play crystal pvp.", category = Category.COMBAT
) {
    private var p = msetting("Page", Page.GENERAL)

    // Ranges were global CombatSystem settings before 2.0.6; keep them module-local here.
    private val targetRange by dsetting("TargetRange", 8.0, 0.0, 12.0).enumIs(p, Page.GENERAL)
    private val placeRange by dsetting("PlaceRange", 6.0, 0.0, 8.0).enumIs(p, Page.PLACE)
    private val attackRange by dsetting("AttackRange", 6.0, 0.0, 8.0).enumIs(p, Page.BREAK)
    private val strictDirection by bsetting("StrictDirection", true).enumIs(p, Page.PLACE)

    //Page GENERAL
    var damageMode = msetting("DamageMode", DamageMode.PPBP).enumIs(p, Page.GENERAL)
    private var antiWeak = bsetting("AntiWeakness", true).enumIs(p, Page.GENERAL)
    private var rotate = bsetting("Rotate", false).enumIs(p, Page.GENERAL)
    private var rotateDiff = fsetting("RotationDiff", 1f, 0f, 2f).isTrue(rotate).enumIs(p, Page.GENERAL)

    //Page Place
    private var packetPlaceMode = msetting("PacketMode", PacketPlaceMode.Strong).enumIs(p, Page.PLACE)
    private var packetPlace0 = (packetPlaceMode.value as PacketPlaceMode)
    private var placeSwing = bsetting("PlaceSwing", false).enumIs(p, Page.PLACE)
    private var placeDelay = isetting("PlaceDelay", 45, 1, 1000).enumIs(p, Page.PLACE)
    private var placeMinDmg = dsetting("PlaceMinDmg", 4.0, 0.0, 36.0).enumIs(p, Page.PLACE)
    private var placeMaxSelf = isetting("PlaceMaxSelfDmg", 10, 0, 36).enumIs(p, Page.PLACE)
    private var placeBalance = fsetting("PlaceBalance", -3f, -10f, 10f).enumIs(p, Page.PLACE)

    //Page Break
    private var explodeMode = msetting("ExplodeMode", ExplodeMode.Both).enumIs(p, Page.BREAK)
    private var packetDelay by isetting(
        "PacketDelay", 10, 0, 50, 1
    ).isTrue { explodeMode.value == ExplodeMode.Sync || explodeMode.value == ExplodeMode.Both }.enumIs(p, Page.BREAK)
    private var hitDelay = isetting("HitDelay", 55, 0, 500, 1).enumIs(p, Page.BREAK)
    private var breakMinDmg = dsetting("BreakMinDmg", 1.0, 0.0, 36.0).enumIs(p, Page.BREAK)
    private var breakMaxSelf = isetting("BreakMaxSelf", 12, 0, 36).enumIs(p, Page.BREAK)
    private val breakBalance = fsetting("BreakBalance", -7.0f, -10.0f, 10.0f).enumIs(p, Page.BREAK)

    //Page Calculation
    private var debug = bsetting("Debug", false).enumIs(p, Page.CALCULATION)
    private var noSuicide = fsetting("NoSuicide", 2f, 0f, 20f).enumIs(p, Page.CALCULATION)
    private var predict = bsetting("Predict", true).enumIs(p, Page.CALCULATION)
    val predictEnabled: Boolean get() = predict.value
    private val webSync = bsetting("WebSync", false).enumIs(p, Page.CALCULATION)
    private val totemKill = bsetting("TotemKill", false).enumIs(p, Page.CALCULATION)
    private val totemKillWindow = isetting("TotemKillWindow", 250, 50, 450).isTrue(totemKill).enumIs(p, Page.CALCULATION)
    private val totemKillMargin = fsetting("TotemKillMargin", 0.5f, 0f, 3f).isTrue(totemKill).enumIs(p, Page.CALCULATION)

    //Page Force
    private var slowFP = bsetting("SlowFacePlace", true).enumIs(p, Page.FORCE)
    private var fpDelay = isetting("FacePlaceDelay", 350, 1, 750).isTrue(slowFP).enumIs(p, Page.FORCE)
    private val forcePlaceBalance = fsetting("ForcePlaceBalance", -1.5f, -10.0f, 10.0f).enumIs(p, Page.FORCE)
    private var forceHealth = isetting("ForceHealth", 6, 0, 20).enumIs(p, Page.FORCE)
    private var forcePlaceMotion = fsetting("ForcePlaceMotion", 5f, 0.25f, 10f).enumIs(p, Page.FORCE)
    var forcePlaceDmg = dsetting("ForcePlaceDamage", 0.5, 0.1, 10.0).enumIs(p, Page.FORCE)
    private var armorRate = isetting("ForceArmor%", 25, 0, 100).enumIs(p, Page.FORCE)
    private val armorDdos = bsetting("ArmorDdos", false).enumIs(p, Page.FORCE)
    private val ddosMinDamage = fsetting("DdosMinDamage", 1.5f, 0.0f, 10.0f).isTrue(armorDdos).enumIs(p, Page.FORCE)
    private val ddosQueueSize = isetting("DdosQueueSize", 5, 0, 10).isTrue(armorDdos).enumIs(p, Page.FORCE)
    private val ddosDamageStep = fsetting("DdosDamageStep", 0.1f, 0.1f, 5.0f).isTrue(armorDdos).enumIs(p, Page.FORCE)

    //Page Lethal



    //Page Render
    private var renderDamage = bsetting("RenderDamage", true).enumIs(p, Page.RENDER)
    private var render_break by bsetting("RenderBreak", false).enumIs(p, Page.RENDER)
    private var break_alpha_fill by isetting("BreakAlpha", 50, 0, 255).enumIs(p, Page.RENDER)
        .isTrue { render_break }
    private var break_alpha_outline by isetting("BreakLine", 200, 0, 255).enumIs(p, Page.RENDER)
        .isTrue { render_break }
    private var renderMode = msetting("RenderMode", RenderMode.Motion).enumIs(p, Page.RENDER)
    private var motionMode = msetting("MotionMode", MotionMode.Normal).enumIs(renderMode, RenderMode.Motion).enumIs(p, Page.RENDER)
    private var fadeAlpha = isetting("FadeAlpha", 80, 0, 255, 1).enumIs(renderMode, RenderMode.Fade).enumIs(p, Page.RENDER)
    private var fillColor =
        csetting("FillColor", Color(20, 225, 219, 50)).enumIs(p, Page.RENDER).isTrue { theme == UiSetting.Theme.Custom }
    private var outlineColor =
        csetting("LineColor", Color(20, 225, 219, 200)).enumIs(p, Page.RENDER)
            .isTrue { theme == UiSetting.Theme.Custom }
    private val movingLength = isetting("MovingLength", 400, 0, 1000).enumIs(p, Page.RENDER)
    private val fadeLength = isetting("FadeLength", 200, 0, 1000).enumIs(p, Page.RENDER)
    private var renderQueue = java.util.concurrent.ConcurrentHashMap<BlockPos, CrystalFadeRender>()
    private val attackedCrystalMap = Int2LongMaps.synchronize(Int2LongOpenHashMap())
    private var crystalList = CopyOnWriteArrayList<EndCrystal>()
    private var ddosQueue = ConcurrentLinkedDeque<BlockPos>()

    private var packetExplodeTimer = TimerUtils()
    private var packetBypassTimer = TimerUtils()
    private val timeoutTimer = TimerUtils()
    private var explodeTimer = TimerUtils()
    private var placeTimer = TimerUtils()
    private var calcTimer = TimerUtils()
    private var fpTimer = TimerUtils()

    private var crystalInteracting: EndCrystal? = null
    private var obiSlot: HotbarSlot? = null
    private var render: BlockPos? = null
    private var lastAnchorAuraState = false
    private var isFacePlacing = false
    private var bypassPacket = false
    private var ddosArmor = false
    private var flagged = false
    private var damageCA = 0.0
    private var crystalState = AtomicReference<CurrentState>().apply { CurrentState.Waiting }
    private var rotationInfo = RotationInfo(Vec2f.ZERO)
    private var renderEnt: LivingEntity? = null
    @Volatile
    var placeInfo: PlaceInfo? = null
        private set
    val cadamage: Double get() = placeInfo?.targetDamage ?: 0.0

    private data class TotemCrystal(
        val base: BlockPos, val pos: Vec3, val rawMin: Float, val rawMax: Float,
        val selfDamage: Float, val entity: EndCrystal? = null
    )

    private class TotemPlan(
        val target: Player, val first: TotemCrystal, val second: TotemCrystal,
        val followup: Float, val mode: DamageMode, val calculatedAt: Long
    ) {
        var startedAt = 0L
        @Volatile var firstAttackAt = 0L
        var placedAt = 0L
        var firstId = -1
        var firstRawMax = first.rawMax
        var secondRawMin = second.rawMin
        var selfHealthAfterFirst = 0f
        var popped = false
        var refilled = false
    }

    @Volatile private var pendingTotemPlan: TotemPlan? = null
    @Volatile private var activeTotemPlan: TotemPlan? = null
    @Volatile private var totemKillRetryAt = 0L

    @Volatile
    internal var isMiningBlockPlace = false
        private set

    @Volatile
    private var isHolePushPreAttack = false

    @Volatile
    private var holePushClearRequest: HolePushClearRequest? = null

    @Volatile
    private var holePushClearPlacePos: BlockPos? = null

    internal val isWorking: Boolean
        get() = !false && pistonPriorityDamage > 0.0

    internal val pistonPriorityDamage: Double
        get() {
            val plan = placeInfo ?: return 0.0
            return if (isEnabled && !isMiningBlockPlace && plan.target.isAlive && !plan.target.isRemoved
                && !plan.target.isSpectator && !isTeammate(plan.target) &&
                CombatSystem.isBestAura(CombatSystem.AuraType.Crystal)) plan.targetDamage else 0.0
        }

    private var attacking_position: BlockPos? = null

    private var lastBlockPos: BlockPos? = null
    private var lastRenderPos: Vec3? = null
    private var prevPos: Vec3? = null
    private var currentPos: Vec3? = null
    private var lastTargetDamage = 0.0
    private var lastUpdateTime = 0L
    private var startTime = 0L
    private var scale = 0.0f
    private val waterMotionRenderer = CrystalWaterMotionRenderer()

    private val rawPosList = CachedValueN(50L) {
        runSafe {
            getRawPosList()
        } ?: emptyList()
    }

    fun render() {
        when (theme) {
            UiSetting.Theme.Custom -> {
            }

            else -> {
                fillColor.value = TargetHUD.getTargetColor().color1
                outlineColor.value = TargetHUD.getTargetColor().color2
            }
        }

    }

    init {
        onRender3D {
            onRender3D(it, placeInfo)
        }

        onPacketSend { event ->
            when (event.packet) {
                is ServerboundAttackPacket -> {
                    world.getEntity(event.packet.entityId())?.let {
                        if (it is EndCrystal) {
                            crystalInteracting = it
                        }
                    }
                }
            }
        }

        onPacketReceive { event ->
            when (event.packet) {
                is ClientboundSoundPacket -> {
                    val placeInfo = placeInfo
                    if (event.packet.sound === SoundEvents.GENERIC_EXPLODE) {
                        if (placeInfo != null) {
                            placeInfo.let {
                                if (distanceSq(
                                        placeInfo.blockPos.x + 0.5,
                                        placeInfo.blockPos.y + 1.0,
                                        placeInfo.blockPos.z + 0.5,
                                        event.packet.x,
                                        event.packet.y,
                                        event.packet.z
                                    ) <= 144.0
                                ) {
                                    if (!false
                                        && packetPlace0.onRemove
                                        && activeTotemPlan == null && pendingTotemPlan == null
                                        && holePushClearRequest == null
                                        && !isBlockedByHolePush(it.blockPos, CombatManager.holePush?.reserved.orEmpty())
                                    ) {
                                        doPlace(it.blockPos, event) {
                                            doRotate(CurrentState.Placing, event = event)
                                        }
                                    }
                                    attackedCrystalMap.clear()
                                }
                            }
                        } else if (player.distanceSqTo(event.packet.x, event.packet.y, event.packet.z) <= 144.0) {
                            attackedCrystalMap.clear()
                        }
                    }
                }
            }
        }

        safeEventListener<PacketEvents.Receive> { event ->
            val plan = activeTotemPlan ?: return@safeEventListener
            val packet = event.packet
            val relevant = when (packet) {
                is ClientboundEntityEventPacket -> packet.entityId == plan.target.id && packet.eventId.toInt() == 35
                is ClientboundSetEquipmentPacket -> packet.entity == plan.target.id
                is ClientboundDamageEventPacket -> packet.entityId() == plan.target.id
                else -> false
            }
            if (!relevant) return@safeEventListener
            onMainThread {
                if (activeTotemPlan !== plan || plan.firstAttackAt == 0L) return@onMainThread
                when (packet) {
                    is ClientboundEntityEventPacket -> if (packet.entityId == plan.target.id && packet.eventId.toInt() == 35) {
                        plan.popped = true
                    }
                    is ClientboundSetEquipmentPacket -> if (plan.popped && packet.entity == plan.target.id) {
                        if (packet.slots.any {
                                (it.first == EquipmentSlot.MAINHAND || it.first == EquipmentSlot.OFFHAND) && it.second.item == Items.TOTEM_OF_UNDYING
                            }) plan.refilled = true
                    }
                    is ClientboundDamageEventPacket -> if (plan.popped && packet.entityId() == plan.target.id) {
                        clearTotemPlan()
                    }
                }
            }
        }

        listener<WorldEvent.Unload> {
            clearTotemPlan()
            placeInfo = null
            waterMotionRenderer.reset()
        }

        safeConcurrentListener<RunGameLoopEvent.Tick> {
            rawPosList.updateForce()
            placeInfo = calcPlaceInfo()
            crystalList = CopyOnWriteArrayList(getCrystalList())
        }

        safeConcurrentListener<PlayerMotionEvent> {
            if (false) {
                updateFade(null)
                pauseForPiston()
                return@safeConcurrentListener
            }
            updateFade(render)
            packetPlace0 = (packetPlaceMode.value as PacketPlaceMode)
            obiSlot = player.hotbarSlots.firstBlock(Blocks.OBSIDIAN)
            if (timeoutTimer.tickAndReset(5L)) {
                updateTimeouts()
            }
            if (processHolePushCrystalClear()) {
                clearTotemPlan()
                return@safeConcurrentListener
            }
            if (activeTotemPlan != null || pendingTotemPlan != null) {
                onMainThread { runSafe { processTotemPlan() } }
                return@safeConcurrentListener
            }
            placeInfo?.let { placeInfo ->
                placeInfo.target.let { target ->
                    if (target.isAlive && (!ddosArmor || System.currentTimeMillis() - CombatManager.getHurtTime(
                            target
                        ) !in 450L..500L)
                    ) {
                        if (!CombatSystem.isBestAura(CombatSystem.AuraType.Crystal)) return@safeConcurrentListener
                        doRotate(event = it)
                        doBreak(event = it)
                        doPlace(event = it)
                    }
                }
            } ?: run {
                val pushTarget = CombatManager.holePush?.preAttack?.takeIf { push ->
                    push.enemy.isAlive && !push.enemy.isRemoved && push.enemy != player
                        && !isTeammate(push.enemy) && canPreBreakPushTarget(push)
                } ?: return@safeConcurrentListener
                if (!CombatSystem.isBestAura(CombatSystem.AuraType.Crystal)) return@safeConcurrentListener
                val crystal = getCrystal(crystalList) ?: return@safeConcurrentListener
                if (rotateToVec(crystal.position(), CurrentState.Breaking) && explodeTimer.tickAndReset(hitDelay.value)) {
                    attacking_position = crystal.blockPosition().below()
                    breakDirect(crystal.x, crystal.y, crystal.z, crystal, it)
                    if (explodeMode.value == ExplodeMode.Sync) packetExplodeTimer.reset()
                }
            }
        }

        safeParallelListener<TickEvent.Pre> {
            updateDdosQueue()
        }

        safeEventListener<WorldEvent.ClientBlockUpdate>(114514) {
            if (player.distanceSqToCenter(it.pos) < (placeRange.sq.ceilToInt() + 1).sq && isResistant(it.oldState) != isResistant(
                    it.newState
                )
            ) {
                rawPosList.updateLazy()
                placeInfo = null
            }
        }

        safeEventListener<WorldEvent.Entity.Add> { event ->
            if (false || event.entity !is EndCrystal) return@safeEventListener
            if (handleHolePushClearSpawn(event.entity)) return@safeEventListener
            if (activeTotemPlan != null || pendingTotemPlan != null) {
                onMainThread { runSafe { processTotemPlan(event.entity) } }
                return@safeEventListener
            }
            if (flagged || placeInfo == null) return@safeEventListener
            ddosQueue.peekFirst()?.let {
                placeInfo?.let { placeInfo ->
                    if (placeInfo.blockPos == it && armorDdos.value) {
                        if (debug.value) {
                            ChatUtil.sendNoSpamMessage("DDOS")
                        }
                        ddosQueue.pollFirst()
                    }
                }
            }
            if (explodeMode.value == ExplodeMode.Sync || explodeMode.value == ExplodeMode.Both) {
                if ((packetExplodeTimer.tickAndReset(packetDelay))) {
                    placeInfo?.let {
                        val push = if (isHolePushPreAttack) CombatManager.holePush?.preAttack else null
                        val allowTargetBox = !isMiningBlockPlace
                            && (push == null || canPreBreakPushTarget(push))
                            && crystalPlaceBoxIntersectsCrystalBox(
                                it.blockPos, event.entity.x, event.entity.y, event.entity.z
                            )
                        if (allowTargetBox || checkBreakDamage(event.entity.x, event.entity.y, event.entity.z, BlockPos.MutableBlockPos())) {
                            breakDirect(event.entity.x, event.entity.y, event.entity.z, event.entity, event)
                            if (debug.value) {
                                ChatUtil.sendMessage("PacketExplode")
                            }
                        }
                    }
                }
            }
        }
    }

    private fun SafeClientEvent.doRotate(tempState: CurrentState? = null, tempPos: BlockPos? = null, event: Event) {
        tempState?.let {
            crystalState.set(it)
        }
        val rotation = when (crystalState.get()) {
            CurrentState.Placing -> {
                tempPos?.let {
                    getLegitRotations(it.toVec3dCenter())
                } ?: placeInfo?.let {
                    getLegitRotations(it.hitVec)
                }
            }

            CurrentState.Breaking -> {
                placeInfo?.let {
                    getLegitRotations(it.hitVec)
                } ?: crystalInteracting?.let {
                    getLegitRotations(it.position())
                }
            }

            CurrentState.Blocking -> {
                tempPos?.let {
                    getLegitRotations(tempPos.toVec3dCenter())
                }
            }

            else -> {
                rotationInfo.reset()
                null
            }
        }
        rotation?.let {
            val diff = RotationUtils.calcAngleDiff(it.x, CrystalManager.rotation.x)
            if (rotate.value) {
                rotationInfo.update(rotation)
                addRotations(it, prio = true)
                flagged = rotateDiff.value > 0 && abs(diff) > rotateDiff.value
            }
        }
    }

    private fun SafeClientEvent.getLegitRotations(vec3d: Vec3): Vec2f {
        val vec = vec3d.subtract(player.eyePosition)
        val xz = hypot(vec.x, vec.z)
        val yaw = normalizeAngle(atan2(vec.z, vec.x).toDegree() - 90.0)
        val pitch = normalizeAngle(-atan2(vec.y, xz).toDegree())
        return Vec2f(yaw, pitch)
    }

    private fun updateTimeouts() {
        val current = System.currentTimeMillis()
        attackedCrystalMap.runSynchronized {
            values.removeIf {
                it < current
            }
        }
    }

    private fun checkPlaceCollision(placeInfo: PlaceInfo): Boolean {
        return EntityManager.entity.asSequence().filterIsInstance<EndCrystal>().filter { it.isAlive }
            .filter { crystalPlaceBoxIntersectsCrystalBox(placeInfo.blockPos, it) }
            .filterNot { attackedCrystalMap.containsKey(it.id) }.none()
    }

    private fun SafeClientEvent.doPlace(tempPos: BlockPos? = null, event: Event, rotationInvoke: (() -> Unit)? = null) {
        if (false || activeTotemPlan != null || pendingTotemPlan != null) return
        if (placeInfo?.target?.let { isTeammate(it) } == true) return
        if (tempPos == null) {
            val normal = placeInfo
            render = if (armorDdos.value && (normal == null || normal.targetDamage < placeMinDmg.value)) {
                if (debug.value) {
                    ChatUtil.sendMessage("DDOS Try!")
                }
                ddosQueue.peekFirst()
            } else {
                normal?.blockPos
            }
            renderEnt = normal?.target
        } else {
            render = tempPos
        }
        if ((renderEnt == null && tempPos == null) || render == null) {
            renderEnt = null
            render = null
            crystalState.set(CurrentState.Waiting)
            return
        }
        val reserved = CombatManager.holePush?.reserved.orEmpty()
        if (reserved.isNotEmpty() && isBlockedByHolePush(render!!, reserved)) {
            return
        }
        rotationInvoke?.invoke() ?: doRotate(CurrentState.Placing, event = event)
        if (slowFP.value && isFacePlacing && renderEnt != null) {
            if (!fpTimer.passed(fpDelay.value)) {
                return
            }
            fpTimer.reset()
        }
        placeInfo?.let { placeInfo ->
            if (reserved.isNotEmpty() && isBlockedByHolePush(placeInfo.blockPos, reserved)) {
                return
            }
            fun SafeClientEvent.sendPacket() {
                placeBlock(
                    BlockHitResult(placeInfo.hitVec, placeInfo.side, placeInfo.blockPos, false),
                    if (player.offhandItem.item == Items.END_CRYSTAL) InteractionHand.OFF_HAND else InteractionHand.MAIN_HAND,
                    rotate = false, sneak = false, swing = false
                )
            }
            if (placeTimer.tickAndReset(placeDelay.value)) {
                onMainThread {
                    if (false) return@onMainThread
                    if (player.offhandItem.item == Items.END_CRYSTAL) {
                        sendPacket()
                    } else if (!spoofHotbarWithSetting(Items.END_CRYSTAL) { sendPacket() }) {
                        return@onMainThread
                    }
                    if (placeSwing.value) {
                        swing()
                    }
                }
            }
        }
    }

    fun SafeClientEvent.getPlaceSide(pos: BlockPos): Direction {
        return if (strictDirection) {
            getMiningSide(pos) ?: Direction.UP
        } else {
            Direction.UP
        }
    }

    private fun clearTotemPlan() {
        if (activeTotemPlan != null || pendingTotemPlan != null) placeInfo = null
        activeTotemPlan = null
        pendingTotemPlan = null
        totemKillRetryAt = System.currentTimeMillis() + 500L
    }

    private fun hasSingleTotem(target: Player): Boolean =
        listOf(target.mainHandItem, target.offhandItem).sumOf {
            if (it.item == Items.TOTEM_OF_UNDYING) it.count else 0
        } == 1

    private fun SafeClientEvent.hasComboCrystals(count: Int): Boolean =
        player.hotbarSlots.sumOf { if (it.item.item == Items.END_CRYSTAL) it.item.count else 0 } +
            (if (player.offhandItem.item == Items.END_CRYSTAL) player.offhandItem.count else 0) >= count

    private fun SafeClientEvent.hasTotemTime(): Boolean =
        (connection.getPlayerInfo(player.uuid)?.latency?.coerceAtLeast(0) ?: 0) +
            max(placeDelay.value, hitDelay.value) + (if (rotate.value) 150 else 50) <= totemKillWindow.value

    private fun SafeClientEvent.totemPlaceInfo(plan: TotemPlan, second: Boolean): PlaceInfo {
        val crystal = if (second) plan.second else plan.first
        return PlaceInfo.Mutable(plan.target).apply {
            update(blockPos = crystal.base, selfDamage = crystal.selfDamage.toDouble(), targetDamage = plan.followup.toDouble())
            calcPlacement(this@totemPlaceInfo)
        }
    }

    private fun SafeClientEvent.totemCrystal(
        target: Player, base: BlockPos, context: CalcContext, entity: EndCrystal? = null
    ): TotemCrystal? {
        val pos = entity?.position() ?: Vec3(base.x + 0.5, base.y + 1.0, base.z + 0.5)
        if (!checkBreakRange(pos.x, pos.y, pos.z, attackRange.toFloat(), CombatSystem.oldVersion, CombatSystem.wallRange)) return null
        val predicted = getPredictedTarget(target, if (predict.value) CombatSystem.predictTicks else 0)
        val placeBox = CrystalUtils.getCrystalPlacingBB(base)
        if (entity == null && (predicted.box.intersects(placeBox) || placeBox.intersects(predicted.pos, target.position()))) return null
        val mutablePos = BlockPos.MutableBlockPos()
        val currentRaw = calcBaseDamage(target, target.position(), target.boundingBox, pos.x, pos.y, pos.z, mutablePos, true)
        val predictedRaw = calcBaseDamage(target, predicted.pos, predicted.box, pos.x, pos.y, pos.z, mutablePos, true)
        val self = max(context.calcDamage(pos, false, mutablePos), context.calcDamage(pos, true, mutablePos))
        val limit = if (entity == null) min(placeMaxSelf.value, breakMaxSelf.value) else breakMaxSelf.value
        if (self > limit || player.scaledHealth - self <= noSuicide.value) return null
        return TotemCrystal(base.immutable(), pos, min(currentRaw, predictedRaw), max(currentRaw, predictedRaw), self, entity)
    }

    private fun SafeClientEvent.totemMotionSamples(target: Player, explosion: Vec3): List<Pair<Vec3, AABB>> {
        if (!predict.value) return listOf(target.position() to target.boundingBox)
        val offset = target.position().subtract(explosion)
        val horizontal = Vec3(offset.x, 0.0, offset.z).normalize()
        val power = 0.4 * (1.0 - target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE))
        val old = Vec3(target.x - target.xOld, target.y - target.yOld, target.z - target.zOld)
        val exposure = ServerExplosion.getSeenPercent(explosion, target)
        val blastPower = (1.0 - offset.length() / 12.0).coerceAtLeast(0.0) * exposure *
            (1.0 - target.getAttributeValue(Attributes.EXPLOSION_KNOCKBACK_RESISTANCE))
        val blast = target.eyePosition.subtract(explosion).normalize().scale(blastPower)
        var velocity = (if (power <= 0.0) old else Vec3(
            old.x / 2.0 + horizontal.x * power,
            if (target.onGround()) min(0.4, old.y / 2.0 + power) else old.y,
            old.z / 2.0 + horizontal.z * power
        )).add(blast)
        var box = target.boundingBox
        val samples = ArrayList<Pair<Vec3, AABB>>()
        repeat((totemKillWindow.value + 49) / 50) {
            val horizontalBox = box.move(velocity.x, 0.0, velocity.z)
            val verticalBox = box.move(0.0, velocity.y, 0.0)
            val moved = box.move(velocity)
            val next = when {
                world.noCollision(target, moved) -> moved
                world.noCollision(target, horizontalBox) -> horizontalBox
                world.noCollision(target, verticalBox) -> verticalBox
                else -> box
            }
            val movedY = next.minY != box.minY
            val movedXZ = next.minX != box.minX || next.minZ != box.minZ
            box = next
            samples.add(Vec3((box.minX + box.maxX) / 2.0, box.minY, (box.minZ + box.maxZ) / 2.0) to box)
            velocity = Vec3(
                if (movedXZ) velocity.x * 0.91 else 0.0,
                ((if (movedY) velocity.y else 0.0) - 0.08) * 0.98,
                if (movedXZ) velocity.z * 0.91 else 0.0
            )
        }
        return samples
    }

    private fun SafeClientEvent.totemFollowupRaw(target: Player, second: TotemCrystal, samples: List<Pair<Vec3, AABB>>): Float {
        val mutablePos = BlockPos.MutableBlockPos()
        var raw = second.rawMin
        for ((pos, box) in samples) {
            raw = min(raw, calcBaseDamage(target, pos, box, second.pos.x, second.pos.y, second.pos.z, mutablePos, true))
        }
        return raw
    }

    private fun SafeClientEvent.findTotemPlan(targets: List<TargetInfo>, bases: List<BlockPos>, context: CalcContext): TotemPlan? {
        val calculatedAt = System.currentTimeMillis()
        if (!hasTotemTime()) return null
        val crystals = crystalCheckEntities().asSequence().filterIsInstance<EndCrystal>()
            .filter { it.level() === world && it.isAlive && !it.isRemoved && !attackedCrystalMap.containsKey(it.id) }
            .toList()
        val reserved = CombatManager.holePush?.reserved.orEmpty()
        var best: TotemPlan? = null
        for (info in targets) {
            val target = info.entity as? Player ?: continue
            // Unknown server-side lastHurt cannot safely be reconstructed from a hurt animation.
            if (target.isCreative || target.isSpectator || target.isInvulnerable || target.isBlocking
                || target.damageCooldownTime > 10 || target.hurtTime > 0 || !hasSingleTotem(target)
            ) continue
            val reduction = CrystalDamageCalculator.DamageReduction(target)
            val placements = bases.asSequence().filter {
                canPlaceCrystal(it, CombatSystem.oldVersion) && !isBlockedByHolePush(it, reserved)
            }
                .mapNotNull { totemCrystal(target, it, context) }.toList()
            val firsts = placements.filter { first ->
                crystals.none { it.boundingBox.intersects(CrystalUtils.getCrystalPlacingBB(first.base)) }
            } + crystals.mapNotNull { totemCrystal(target, it.blockPosition().below(), context, it) }
            for (first in firsts) {
                if (!hasComboCrystals(if (first.entity == null) 2 else 1)) continue
                if (reduction.calcReductionDamage(first.rawMin) < target.totalHealth + totemKillMargin.value) continue
                val samples by lazy { totemMotionSamples(target, first.pos) }
                for (second in placements) {
                    if (player.scaledHealth - first.selfDamage - second.selfDamage <= noSuicide.value) continue
                    if (crystals.any { it.id != first.entity?.id && it.boundingBox.intersects(CrystalUtils.getCrystalPlacingBB(second.base)) }) continue
                    if (reduction.calcTotemFollowup(first.rawMin, first.rawMax, second.rawMin,
                            target.health, target.absorptionAmount, totemKillMargin.value) == 0f) continue
                    val raw = totemFollowupRaw(target, second, samples)
                    val followup = reduction.calcTotemFollowup(first.rawMin, first.rawMax, raw,
                        target.health, target.absorptionAmount, totemKillMargin.value)
                    if (followup == 0f) continue
                    val previous = best
                    if (previous == null || followup > previous.followup || followup == previous.followup &&
                        first.selfDamage + second.selfDamage < previous.first.selfDamage + previous.second.selfDamage
                    ) best = TotemPlan(target, first, second.copy(rawMin = raw), followup, damageMode.value as DamageMode, calculatedAt)
                }
            }
        }
        return best
    }

    private fun SafeClientEvent.attackTotemCrystal(crystal: EndCrystal): Boolean {
        if (!crystal.isAlive || crystal.isRemoved || !rotateToVec(crystal.position(), CurrentState.Breaking)
            || !checkBreakRange(crystal.x, crystal.y, crystal.z, attackRange.toFloat(), CombatSystem.oldVersion, CombatSystem.wallRange)
            || !explodeTimer.passed(hitDelay.value)
        ) return false
        fun attack() {
            playerController.attack(player, crystal)
            swing()
        }
        val sent = runCatching {
            if (player.isWeaknessActive() && !isHoldingTool()) {
                val weapon = if (antiWeak.value) getWeaponSlot() else null
                weapon != null && spoofHotbarWithSetting(weapon.item) { attack() }
            } else {
                attack()
                true
            }
        }.getOrDefault(false)
        if (!sent) return false
        explodeTimer.reset()
        attackedCrystalMap[crystal.id] = System.currentTimeMillis() + 1000L
        attacking_position = crystal.blockPosition().below()
        return true
    }

    private fun SafeClientEvent.processTotemPlan(spawned: EndCrystal? = null) {
        if (false) return
        val now = System.currentTimeMillis()
        val plan = activeTotemPlan ?: pendingTotemPlan ?: return
        if (activeTotemPlan == null && now - plan.calculatedAt > 150L) {
            clearTotemPlan()
            return
        }
        val target = plan.target
        if (!isEnabled || !totemKill.value || plan.mode != damageMode.value || !player.isAlive
            || target.isCreative || target.isSpectator || target.isInvulnerable || !target.isAlive || target.isRemoved
            || world.getEntity(target.id) !== target || isTeammate(target) || target.isBlocking
            || !CombatSystem.isBestAura(CombatSystem.AuraType.Crystal) || holePushClearRequest != null
            || target.distanceToSqr(player) > targetRange.sq || plan.refilled
            || (plan.firstAttackAt != 0L && now - plan.firstAttackAt >= totemKillWindow.value)
            || (plan.startedAt != 0L && plan.firstAttackAt == 0L && now - plan.startedAt > 1000L)
        ) {
            clearTotemPlan()
            return
        }
        val context = CombatManager.contextSelf ?: return
        if (activeTotemPlan == null) {
            plan.startedAt = now
            activeTotemPlan = plan
            pendingTotemPlan = null
            ddosQueue.clear()
            ddosArmor = false
        }
        fun crystalAt(candidate: TotemCrystal): EndCrystal? =
            spawned?.takeIf { it.id != plan.firstId && it.position().distanceToSqr(candidate.pos) < 0.01 }
                ?: world.entitiesForRendering().filterIsInstance<EndCrystal>().firstOrNull {
                    it.id != plan.firstId && it.isAlive && !it.isRemoved && it.position().distanceToSqr(candidate.pos) < 0.01
                }
        fun canPlace(candidate: TotemCrystal, ignoreId: Int = plan.firstId): Boolean =
            hasComboCrystals(1) && canPlaceCrystal(candidate.base, CombatSystem.oldVersion)
                && (player.offhandItem.item == Items.END_CRYSTAL || spoofHotbarWithSetting(Items.END_CRYSTAL, true) {})
                && player.distanceToSqr(candidate.pos) <= placeRange.sq
                && !isBlockedByHolePush(candidate.base, CombatManager.holePush?.reserved.orEmpty())
                && world.entitiesForRendering().filterIsInstance<EndCrystal>().none {
                    it.id != ignoreId && it.isAlive && !it.isRemoved && it.boundingBox.intersects(CrystalUtils.getCrystalPlacingBB(candidate.base))
                }
        fun place(candidate: TotemCrystal): Boolean {
            if (!canPlace(candidate)) return false
            val info = totemPlaceInfo(plan, plan.firstAttackAt != 0L)
            if (!rotateToVec(info.hitVec, CurrentState.Placing)) return false
            return placeCrystalAt(candidate.base, info.side, info.hitVec)
        }
        if (plan.firstAttackAt == 0L) {
            if (!hasTotemTime() || target.damageCooldownTime > 10 || target.hurtTime > 0 || !hasSingleTotem(target)) {
                clearTotemPlan()
                return
            }
            val firstEntity = crystalAt(plan.first)
            val first = totemCrystal(target, plan.first.base, context, firstEntity)
            val second = totemCrystal(target, plan.second.base, context)
            val reduction = CrystalDamageCalculator.DamageReduction(target)
            val raw = if (first != null && second != null) {
                totemFollowupRaw(target, second, totemMotionSamples(target, first.pos))
            } else 0f
            if (first == null || second == null || player.scaledHealth - first.selfDamage - second.selfDamage <= noSuicide.value
                || !canPlace(plan.second, firstEntity?.id ?: -1)
                || reduction.calcTotemFollowup(first.rawMin, first.rawMax, raw,
                    target.health, target.absorptionAmount, totemKillMargin.value) == 0f
            ) {
                clearTotemPlan()
                return
            }
            if (firstEntity == null) {
                if (plan.first.entity != null || !hasComboCrystals(2)) {
                    clearTotemPlan()
                    return
                }
                if (plan.placedAt == 0L && place(plan.first)) plan.placedAt = now
                return
            }
            plan.firstRawMax = first.rawMax
            plan.secondRawMin = raw
            plan.selfHealthAfterFirst = player.scaledHealth - first.selfDamage
            if (!attackTotemCrystal(firstEntity)) return
            plan.firstId = firstEntity.id
            plan.firstAttackAt = now
            plan.placedAt = 0L
        }
        render = plan.second.base
        renderEnt = target
        // The server processes the first attack before this placement, so its blast cannot remove the second crystal.
        if (plan.placedAt == 0L && place(plan.second)) plan.placedAt = now
        if (!plan.popped || plan.placedAt == 0L || target.health > 2f) return
        val secondEntity = crystalAt(plan.second) ?: return
        val second = totemCrystal(target, plan.second.base, context, secondEntity) ?: run {
            clearTotemPlan()
            return
        }
        val raw = min(second.rawMin, plan.secondRawMin)
        val damage = CrystalDamageCalculator.DamageReduction(target).calcOverrideDamage(raw, plan.firstRawMax, 20, true)
        if (damage < max(10f, target.totalHealth) + totemKillMargin.value
            || min(player.scaledHealth, plan.selfHealthAfterFirst) - second.selfDamage <= noSuicide.value
        ) {
            clearTotemPlan()
            return
        }
        if (attackTotemCrystal(secondEntity)) clearTotemPlan()
    }

    private fun SafeClientEvent.calcPlaceInfo(): PlaceInfo? {
        activeTotemPlan?.let { return totemPlaceInfo(it, it.firstAttackAt != 0L) }
        pendingTotemPlan?.takeIf { totemKill.value && damageMode.value == it.mode && System.currentTimeMillis() - it.calculatedAt <= 150L }
            ?.let { return totemPlaceInfo(it, false) }
        pendingTotemPlan = null
        val placeInfo: PlaceInfo.Mutable?
        val normal = PlaceInfo.Mutable(player)
        val miningBlock = PlaceInfo.Mutable(player)
        var bestMiningSimDamage = -1.0
        var usedPushPreAttack = false
        val targets = targetList.toList()
        val pushTarget = CombatManager.holePush?.preAttack?.takeIf {
            it.enemy.isAlive && !it.enemy.isRemoved && it.enemy != player && !isTeammate(it.enemy)
        }
        if (targets.isEmpty() && pushTarget == null) {
            isHolePushPreAttack = false
            return null
        }

        val context = CombatManager.contextSelf ?: return null

        val mutableBlockPos = BlockPos.MutableBlockPos()
        val targetBlocks = rawPosList.get()

        if (targetBlocks.isEmpty()) {
            isHolePushPreAttack = false
            return null
        }

        if (!spoofHotbarWithSetting(Items.END_CRYSTAL, true) {} && player.offhandItem.item != Items.END_CRYSTAL) {
            isHolePushPreAttack = false
            return null
        }

        val activeMinePositions = activeMiningPositions()
        val mineStates = if (activeMinePositions.isNotEmpty() && HoleMiner.antiReplace) {
            activeMinePositions.associateWith { Blocks.AIR.defaultBlockState() }
        } else {
            emptyMap()
        }
        val holePushReserved = CombatManager.holePush?.reserved.orEmpty()

        if (totemKill.value && System.currentTimeMillis() >= totemKillRetryAt
            && activeMinePositions.isEmpty() && pushTarget == null && holePushClearRequest == null
        ) {
            findTotemPlan(targets, targetBlocks, context)?.let {
                if (it.calculatedAt < totemKillRetryAt || System.currentTimeMillis() - it.calculatedAt > 150L) return@let
                activeTotemPlan?.let { active -> return totemPlaceInfo(active, active.firstAttackAt != 0L) }
                pendingTotemPlan = it
                isMiningBlockPlace = false
                isHolePushPreAttack = false
                isFacePlacing = false
                return totemPlaceInfo(it, false)
            }
        }

        for (blockPos in targetBlocks) {
            if (holePushReserved.isNotEmpty() && isBlockedByHolePush(blockPos, holePushReserved)) continue
            val placeBox = CrystalUtils.getCrystalPlacingBB(blockPos)
            val crystalX = blockPos.x + 0.5
            val crystalY = blockPos.y + 1.0
            val crystalZ = blockPos.z + 0.5
            val selfDamage = max(
                context.calcDamage(crystalX, crystalY, crystalZ, false, mutableBlockPos),
                context.calcDamage(crystalX, crystalY, crystalZ, true, mutableBlockPos)
            ).toDouble()
            val collidingDamage = calcCollidingCrystalDamage(placeBox, context, mutableBlockPos)
            if (player.scaledHealth - selfDamage <= noSuicide.value) continue
            if (player.scaledHealth - collidingDamage <= noSuicide.value) continue
            val blocksMining = mineStates.isNotEmpty() && blocksMiningPos(blockPos)

            for ((target, targetPos, targetBox, currentPos) in targets) {
                if (target != player && target is LivingEntity) {
                    if (targetBox.intersects(placeBox)) continue
                    if (placeBox.intersects(targetPos, currentPos)) continue

                    val targetDamage = calcDamage(
                        target,
                        targetPos,
                        targetBox,
                        blockPos.x + 0.5,
                        (blockPos.y + 1).toDouble(),
                        blockPos.z + 0.5,
                        mutableBlockPos,
                        true
                    ).toDouble()
                    if (selfDamage > placeMaxSelf.value) continue

                    if (world.getBlockState(blockPos).block is FireBlock) sendSequencedPacket(world) { id ->
                        minePacket(
                            PacketMine.PacketType.Stop,
                            PacketMine.BlockData(
                                blockPos,
                                Direction.UP,
                                null,
                                System.currentTimeMillis(),
                                0f
                            ), id
                        )
                    }
                    damageCA = targetDamage
                    val holeInfo = HoleManager.getHoleInfo(target)
                    isFacePlacing = holeInfo.isHole && !ddosArmor

                    val minDamage: Double
                    val balance: Float

                    if (shouldForcePlace(target)) {
                        minDamage = forcePlaceDmg.value
                        balance = forcePlaceBalance.value
                    } else {
                        minDamage = placeMinDmg.value
                        balance = placeBalance.value
                    }

                    if (targetDamage >= minDamage && targetDamage - selfDamage >= balance) {
                        if (targetDamage > normal.targetDamage) {
                            normal.update(target, blockPos, selfDamage, targetDamage)
                            usedPushPreAttack = false
                        }
                    }

                    if (blocksMining) {
                        val simDamage = calcDamage(
                            target,
                            targetPos,
                            targetBox,
                            crystalX,
                            crystalY,
                            crystalZ,
                            mutableBlockPos,
                            true,
                            mineStates
                        ).toDouble()
                        if ((simDamage >= minDamage && simDamage - selfDamage >= balance) || simDamage > 0.0) {
                            if (simDamage > bestMiningSimDamage || (simDamage == bestMiningSimDamage && targetDamage > miningBlock.targetDamage)) {
                                bestMiningSimDamage = simDamage
                                miningBlock.update(target, blockPos, selfDamage, max(targetDamage, simDamage))
                            }
                        }
                    }

                    if (!checkPlaceCollision(normal) && !checkPlaceCollision(miningBlock)) continue
                }
            }

            if (pushTarget != null && !isObstructedByPushStates(blockPos, pushTarget.states)
                && !pushTarget.destBox.intersects(placeBox)
            ) {
                val pushSelfDamage = max(
                    selfDamage,
                    calcSelfDamageWithStates(context, crystalX, crystalY, crystalZ, mutableBlockPos, pushTarget.states).toDouble()
                )
                if (pushSelfDamage <= placeMaxSelf.value && player.scaledHealth - pushSelfDamage > noSuicide.value) {
                    val pushDamage = calcDamage(
                        pushTarget.enemy,
                        pushTarget.destPos,
                        pushTarget.destBox,
                        crystalX,
                        crystalY,
                        crystalZ,
                        mutableBlockPos,
                        true,
                        pushTarget.states
                    ).toDouble()

                    val minDamage: Double
                    val balance: Float
                    if (shouldForcePlace(pushTarget.enemy)) {
                        minDamage = forcePlaceDmg.value
                        balance = forcePlaceBalance.value
                    } else {
                        minDamage = placeMinDmg.value
                        balance = placeBalance.value
                    }

                    if (pushDamage >= minDamage && pushDamage - pushSelfDamage >= balance) {
                        if (pushDamage > normal.targetDamage
                            || (pushDamage == normal.targetDamage && blockPos == pushTarget.preferredCrystalBase)
                        ) {
                            normal.update(pushTarget.enemy, blockPos, pushSelfDamage, pushDamage)
                            usedPushPreAttack = true
                        }
                    }
                }
            }
        }

        val normalValid = normal.takeValid()
        isHolePushPreAttack = normalValid != null && usedPushPreAttack
        if (isHolePushPreAttack) {
            isFacePlacing = false
        }
        isMiningBlockPlace = normalValid == null && miningBlock.takeValid() != null
        placeInfo = normalValid ?: miningBlock.takeValid()
        placeInfo?.calcPlacement(this)
        return placeInfo
    }

    internal fun SafeClientEvent.pushDamageFilter(entity: LivingEntity): (Float, Float, Boolean) -> Boolean {
        val force = shouldForcePlace(entity)
        val breakMin = if (force) forcePlaceDmg.value else breakMinDmg.value
        val placeMin = if (force) forcePlaceDmg.value else placeMinDmg.value
        val breakDifference = if (force) forcePlaceBalance.value else breakBalance.value
        val placeDifference = if (force) forcePlaceBalance.value else placeBalance.value
        val breakLimit = breakMaxSelf.value
        val placeLimit = placeMaxSelf.value
        val health = player.scaledHealth
        val survival = noSuicide.value
        return { damage, self, existing ->
            health - self > survival && self <= (if (existing) breakLimit else placeLimit) &&
                    damage >= (if (existing) breakMin else placeMin) &&
                    damage - self >= (if (existing) breakDifference else placeDifference)
        }
    }

    internal fun SafeClientEvent.acceptsPushDamage(
        entity: LivingEntity, targetDamage: Float, selfDamage: Float, existing: Boolean
    ): Boolean = pushDamageFilter(entity)(targetDamage, selfDamage, existing)

    internal fun clearHolePushCrystalClear() {
        holePushClearRequest = null
        holePushClearPlacePos = null
    }

    internal fun SafeClientEvent.findCrystalClearPlan(
        target: EndCrystal,
        reservedBlocks: Set<BlockPos>,
        maxSelfDamage: Float,
        antiSuicide: Boolean,
        firstValid: Boolean = false
    ): CrystalClearPlan? {
        if (!target.isAlive || target.isRemoved) return null
        val context = CombatManager.contextSelf ?: CalcContext(this, player, player.position())
        val mutablePos = BlockPos.MutableBlockPos()
        val breakSelfLimit = minOf(maxSelfDamage, breakMaxSelf.value.toFloat())
        val placeSelfLimit = minOf(breakSelfLimit, placeMaxSelf.value.toFloat())

        fun safeSelfDamage(x: Double, y: Double, z: Double, forPlace: Boolean): Float? {
            val selfDamage = max(
                context.calcDamage(x, y, z, false, mutablePos),
                context.calcDamage(x, y, z, true, mutablePos)
            )
            val limit = if (forPlace) placeSelfLimit else breakSelfLimit
            if (selfDamage > limit) return null
            if (player.scaledHealth - selfDamage <= noSuicide.value) return null
            if (antiSuicide && selfDamage + 1.0f >= player.health + player.absorptionAmount) return null
            return selfDamage
        }

        // 1. Direct break via AutoCrystal
        if (checkBreakRange(target, attackRange.toFloat(), CombatSystem.oldVersion, CombatSystem.wallRange)
            && safeSelfDamage(target.x, target.y, target.z, forPlace = false) != null
        ) {
            return CrystalClearPlan.Direct(target.id, target)
        }

        val liveCrystals = crystalCheckEntities().asSequence()
            .filterIsInstance<EndCrystal>()
            .filter { it.level() === world && it.isAlive && !it.isRemoved }
            .toList()

        // 2. Indirect break via an existing nearby crystal (chain explosion destroys target crystal without detonating it)
        var bestCatalyst: EndCrystal? = null
        var bestCatalystExposed = false
        var bestCatalystSelf = Float.MAX_VALUE
        for (catalyst in liveCrystals) {
            if (catalyst.id == target.id) continue
            if (!checkBreakRange(catalyst, attackRange.toFloat(), CombatSystem.oldVersion, CombatSystem.wallRange)) continue
            if (target.position().distanceToSqr(catalyst.position()) > INDIRECT_BLAST_RANGE_SQ) continue
            val self = safeSelfDamage(catalyst.x, catalyst.y, catalyst.z, forPlace = false) ?: continue
            if (firstValid) return CrystalClearPlan.IndirectExisting(target.id, catalyst)
            val exposed = ServerExplosion.getSeenPercent(catalyst.position(), target) > 0.0f
            if (bestCatalyst == null
                || (exposed && !bestCatalystExposed)
                || (exposed == bestCatalystExposed && self < bestCatalystSelf)
            ) {
                bestCatalyst = catalyst
                bestCatalystExposed = exposed
                bestCatalystSelf = self
            }
        }
        bestCatalyst?.let {
            return CrystalClearPlan.IndirectExisting(target.id, it)
        }

        // 3. Indirect break by placing and exploding a safe nearby crystal
        val hasCrystal = player.offhandItem.item == Items.END_CRYSTAL
            || spoofHotbarWithSetting(Items.END_CRYSTAL, true) {}
        if (!hasCrystal) return null

        val candidates = if (isEnabled) rawPosList.get() else getRawPosList()
        var bestBase: BlockPos? = null
        var bestBaseExposed = false
        var bestBaseBlocksReserved = true
        var bestBaseSelf = Float.MAX_VALUE
        for (base in candidates) {
            val origin = Vec3(base.x + 0.5, base.y + 1.0, base.z + 0.5)
            if (target.position().distanceToSqr(origin) > INDIRECT_BLAST_RANGE_SQ) continue
            if (!checkBreakRange(origin.x, origin.y, origin.z, attackRange.toFloat(), CombatSystem.oldVersion, CombatSystem.wallRange)) {
                continue
            }
            val placeBox = CrystalUtils.getCrystalPlacingBB(base)
            if (liveCrystals.any { it.boundingBox.intersects(placeBox) }) continue
            val self = safeSelfDamage(origin.x, origin.y, origin.z, forPlace = true) ?: continue
            val colliding = calcCollidingCrystalDamage(placeBox, context, mutablePos)
            if (player.scaledHealth - colliding <= noSuicide.value) continue
            if (firstValid) return CrystalClearPlan.IndirectPlace(target.id, base.immutable())
            val exposed = ServerExplosion.getSeenPercent(origin, target) > 0.0f
            val blocksReserved = reservedBlocks.isNotEmpty() && isBlockedByHolePush(base, reservedBlocks)
            val better = bestBase == null
                || (exposed != bestBaseExposed && exposed)
                || (exposed == bestBaseExposed && blocksReserved != bestBaseBlocksReserved && !blocksReserved)
                || (exposed == bestBaseExposed && blocksReserved == bestBaseBlocksReserved && self < bestBaseSelf)
            if (better) {
                bestBase = base.immutable()
                bestBaseExposed = exposed
                bestBaseBlocksReserved = blocksReserved
                bestBaseSelf = self
            }
        }
        return bestBase?.let { CrystalClearPlan.IndirectPlace(target.id, it) }
    }

    internal fun SafeClientEvent.requestHolePushCrystalClear(
        target: EndCrystal,
        reservedBlocks: Set<BlockPos>,
        maxSelfDamage: Float,
        antiSuicide: Boolean
    ): CrystalClearPlan? {
        val plan = findCrystalClearPlan(target, reservedBlocks, maxSelfDamage, antiSuicide) ?: run {
            clearHolePushCrystalClear()
            return null
        }
        holePushClearRequest = HolePushClearRequest(
            target.id,
            reservedBlocks,
            maxSelfDamage,
            antiSuicide,
            System.currentTimeMillis() + 300L
        )
        holePushClearPlacePos = (plan as? CrystalClearPlan.IndirectPlace)?.basePos
        executeHolePushCrystalClear(plan, allowWhenDisabled = !isEnabled)
        return plan
    }

    internal fun SafeClientEvent.triggerHolePushPreAttack() {
        if (!isEnabled || !CombatSystem.isBestAura(CombatSystem.AuraType.Crystal)) return
        if (false) return
        if (holePushClearRequest != null) return
        rawPosList.updateForce()
        val nextPlace = calcPlaceInfo()
        placeInfo = nextPlace
        if (nextPlace != null && isHolePushPreAttack) {
            if (rotateToVec(nextPlace.hitVec, CurrentState.Placing)) {
                doPlace(nextPlace.blockPos, TickEvent.Post) {}
            }
        }
    }

    private fun SafeClientEvent.processHolePushCrystalClear(): Boolean {
        val req = holePushClearRequest ?: return false
        if (System.currentTimeMillis() > req.expiresAtMs) {
            clearHolePushCrystalClear()
            return false
        }
        val target = world.getEntity(req.targetCrystalId) as? EndCrystal
        if (target == null || !target.isAlive || target.isRemoved) {
            clearHolePushCrystalClear()
            return false
        }
        val pendingBase = holePushClearPlacePos
        if (pendingBase != null) {
            val spawnedCatalyst = crystalCheckEntities().asSequence()
                .filterIsInstance<EndCrystal>()
                .firstOrNull {
                    it.level() === world && it.isAlive && !it.isRemoved && it.id != target.id
                        && crystalPlaceBoxIntersectsCrystalBox(pendingBase, it)
                        && checkBreakRange(it, attackRange.toFloat(), CombatSystem.oldVersion, CombatSystem.wallRange)
                }
            if (spawnedCatalyst != null) {
                executeHolePushCrystalClear(CrystalClearPlan.IndirectExisting(target.id, spawnedCatalyst), allowWhenDisabled = false)
                return true
            }
        }
        val plan = findCrystalClearPlan(target, req.reservedBlocks, req.maxSelfDamage, req.antiSuicide)
        if (plan == null) {
            clearHolePushCrystalClear()
            return false
        }
        holePushClearPlacePos = (plan as? CrystalClearPlan.IndirectPlace)?.basePos
        executeHolePushCrystalClear(plan, allowWhenDisabled = false)
        return true
    }

    private fun SafeClientEvent.handleHolePushClearSpawn(entity: EndCrystal): Boolean {
        val req = holePushClearRequest ?: return false
        if (System.currentTimeMillis() > req.expiresAtMs) {
            clearHolePushCrystalClear()
            return false
        }
        val pendingBase = holePushClearPlacePos
        val matchesTarget = entity.id == req.targetCrystalId
        val matchesCatalyst = pendingBase != null && crystalPlaceBoxIntersectsCrystalBox(pendingBase, entity.x, entity.y, entity.z)
        if (!matchesTarget && !matchesCatalyst) return false
        if (flagged || !checkBreakRange(entity, attackRange.toFloat(), CombatSystem.oldVersion, CombatSystem.wallRange)) {
            return true
        }
        val context = CombatManager.contextSelf ?: CalcContext(this, player, player.position())
        val mutablePos = BlockPos.MutableBlockPos()
        val selfDamage = max(
            context.calcDamage(entity.x, entity.y, entity.z, false, mutablePos),
            context.calcDamage(entity.x, entity.y, entity.z, true, mutablePos)
        )
        val limit = minOf(req.maxSelfDamage, breakMaxSelf.value.toFloat())
        if (selfDamage > limit
            || player.scaledHealth - selfDamage <= noSuicide.value
            || (req.antiSuicide && selfDamage + 1.0f >= player.health + player.absorptionAmount)
        ) {
            return true
        }
        if ((explodeMode.value == ExplodeMode.Sync || explodeMode.value == ExplodeMode.Both)
            && packetExplodeTimer.tickAndReset(packetDelay)
        ) {
            attacking_position = entity.blockPosition().below()
            breakCrystalOnly(entity)
        }
        return true
    }

    private fun SafeClientEvent.executeHolePushCrystalClear(
        plan: CrystalClearPlan,
        allowWhenDisabled: Boolean
    ): Boolean {
        when (plan) {
            is CrystalClearPlan.Direct -> {
                if (!rotateToVec(plan.crystal.position(), CurrentState.Breaking, allowWhenDisabled)) return false
                if (explodeTimer.tickAndReset(hitDelay.value)) {
                    attacking_position = plan.crystal.blockPosition().below()
                    breakCrystalOnly(plan.crystal)
                    if (explodeMode.value == ExplodeMode.Sync) packetExplodeTimer.reset()
                    return true
                }
            }

            is CrystalClearPlan.IndirectExisting -> {
                if (!rotateToVec(plan.catalyst.position(), CurrentState.Breaking, allowWhenDisabled)) return false
                if (explodeTimer.tickAndReset(hitDelay.value)) {
                    attacking_position = plan.catalyst.blockPosition().below()
                    breakCrystalOnly(plan.catalyst)
                    if (explodeMode.value == ExplodeMode.Sync) packetExplodeTimer.reset()
                    return true
                }
            }

            is CrystalClearPlan.IndirectPlace -> {
                val side = getPlaceSide(plan.basePos)
                val hitVec = if (strictDirection) {
                    val offset = getHitVecOffset(side)
                    Vec3(plan.basePos.x + offset.x.toDouble(), plan.basePos.y + offset.y.toDouble(), plan.basePos.z + offset.z.toDouble())
                } else {
                    Vec3(plan.basePos.x + 0.5, plan.basePos.y + 1.0, plan.basePos.z + 0.5)
                }
                if (!rotateToVec(hitVec, CurrentState.Placing, allowWhenDisabled)) return false
                return placeCrystalAt(plan.basePos, side, hitVec)
            }
        }
        return false
    }

    private fun SafeClientEvent.rotateToVec(
        vec: Vec3,
        state: CurrentState,
        allowWhenDisabled: Boolean = false
    ): Boolean {
        crystalState.set(state)
        if (!rotate.value || allowWhenDisabled) {
            flagged = false
            return true
        }
        val rotation = getLegitRotations(vec)
        val diff = RotationUtils.calcAngleDiff(rotation.x, CrystalManager.rotation.x)
        rotationInfo.update(rotation)
        addRotations(rotation, prio = true)
        flagged = rotateDiff.value > 0 && abs(diff) > rotateDiff.value
        return !flagged
    }

    private fun SafeClientEvent.breakCrystalOnly(endCrystal: EndCrystal) {
        if (player.isWeaknessActive() && !isHoldingTool() && antiWeak.value) {
            onMainThread {
                getWeaponSlot()?.let { stack ->
                    spoofHotbarWithSetting(stack.item) {
                        runExplode(endCrystal)
                    }
                }
            }
        } else {
            runExplode(endCrystal)
        }
        attackedCrystalMap[endCrystal.id] = System.currentTimeMillis() + 1000L
    }

    private fun SafeClientEvent.placeCrystalAt(basePos: BlockPos, side: Direction, hitVec: Vec3): Boolean {
        if (!placeTimer.tickAndReset(placeDelay.value)) return false
        val immediate = mc.isSameThread
        var sent = false
        fun SafeClientEvent.sendPacket() {
            placeBlock(
                BlockHitResult(hitVec, side, basePos, false),
                if (player.offhandItem.item == Items.END_CRYSTAL) InteractionHand.OFF_HAND else InteractionHand.MAIN_HAND,
                rotate = false, sneak = false, swing = false
            )
        }
        onMainThread {
            if (player.offhandItem.item == Items.END_CRYSTAL) {
                sendPacket()
            } else if (!spoofHotbarWithSetting(Items.END_CRYSTAL) { sendPacket() }) {
                return@onMainThread
            }
            sent = true
            if (placeSwing.value) {
                swing()
            }
        }
        return !immediate || sent
    }

    private fun isBlockedByHolePush(basePos: BlockPos, reserved: Set<BlockPos>): Boolean {
        if (reserved.isEmpty()) return false
        val crystalBox = CrystalUtils.getCrystalBB(basePos)
        return reserved.any { crystalBox.intersects(AABB(it)) }
    }

    private fun SafeClientEvent.isObstructedByPushStates(basePos: BlockPos, states: Map<BlockPos, BlockState>): Boolean {
        if (states.isEmpty()) return false
        val up = states[basePos.above()]
        if (up != null && !up.isAir && !isReplaceable(up.block)) return true
        if (CombatSystem.oldVersion) {
            val up2 = states[basePos.above(2)]
            if (up2 != null && !up2.isAir) return true
        }
        return false
    }

    private fun calcSelfDamageWithStates(
        context: CalcContext,
        x: Double,
        y: Double,
        z: Double,
        mutablePos: BlockPos.MutableBlockPos,
        states: Map<BlockPos, BlockState>
    ): Float {
        if (states.isEmpty()) return 0.0f
        val origin = Vec3(x, y, z)
        fun at(predict: Boolean) = context.calcDamage(origin, predict, mutablePos) { pos, state ->
            val planned = states[pos]
            when {
                !CrystalUtils.isResistant(planned ?: state) -> FastRayTraceAction.SKIP
                planned != null -> FastRayTraceAction.HIT
                else -> FastRayTraceAction.CALC
            }
        }
        return max(at(false), at(true))
    }

    private fun SafeClientEvent.canPreBreakPushTarget(push: CombatManager.PushTarget): Boolean {
        if (System.currentTimeMillis() - push.placedAtMs >= 45L) return true
        val pistonState = world.getBlockState(push.piston)
        if (pistonState.block is PistonBaseBlock && pistonState.getValue(PistonBaseBlock.EXTENDED)) return true
        val headState = world.getBlockState(push.head)
        if (headState.isOf(Blocks.MOVING_PISTON) || headState.isOf(Blocks.PISTON_HEAD)) return true
        return push.enemy.boundingBox != push.fromBox
    }

    private const val INDIRECT_BLAST_RANGE_SQ = 11.9 * 11.9

    internal sealed class CrystalClearPlan {
        abstract val targetCrystalId: Int

        data class Direct(
            override val targetCrystalId: Int,
            val crystal: EndCrystal
        ) : CrystalClearPlan()

        data class IndirectExisting(
            override val targetCrystalId: Int,
            val catalyst: EndCrystal
        ) : CrystalClearPlan()

        data class IndirectPlace(
            override val targetCrystalId: Int,
            val basePos: BlockPos
        ) : CrystalClearPlan()
    }

    private data class HolePushClearRequest(
        val targetCrystalId: Int,
        val reservedBlocks: Set<BlockPos>,
        val maxSelfDamage: Float,
        val antiSuicide: Boolean,
        val expiresAtMs: Long
    )

    private fun SafeClientEvent.shouldForcePlace(entity: LivingEntity): Boolean {
        return !player.mainHandItem.item.isSword && (entity.totalHealth <= forceHealth.value || entity.realSpeed >= forcePlaceMotion.value || entity.getMinArmorRate() <= armorRate.value)
    }

    private fun LivingEntity.getMinArmorRate(): Int {
        var minDura = 100

        for (armor in armorItems.toList()) {
            if (!armor.isDamageableItem) continue
            val dura = armor.duraPercentage
            if (dura < minDura) {
                minDura = dura
            }
        }

        return minDura
    }

    private val SafeClientEvent.targetList: Sequence<TargetInfo>
        get() {
            val rangeSq = targetRange.sq
            val list = ObjectArrayList<TargetInfo>().synchronized()
            val eyePos = CrystalManager.eyePosition

            for (target in EntityManager.players) {
                if (target === player) continue
                if (target.level() !== world) continue
                if (!target.isAlive || target.isRemoved || target.isSpectator) continue
                if (target.distanceSqTo(eyePos) > rangeSq) continue
                if (isTeammate(target)) continue

                list.add(getPredictedTarget(target, if (predict.value) CombatSystem.predictTicks else 0))
            }

            return list.asSequence().filter { it.entity.isAlive }
                .sortedWith(compareByDescending<TargetInfo> { (it.entity as LivingEntity).scaledHealth }.thenBy {
                    player.distanceSqTo(
                        it.predictMotion
                    )
                }).take(CombatSystem.maxTargets)
        }

    private fun SafeClientEvent.doBreak(event: Event) {
        if (placeInfo?.target?.let { isTeammate(it) } == true) return
        val crystal = getTargetCrystal(crystalList) ?: getCrystal(crystalList) ?: getFinalCrystal(crystalList)

        crystal?.let {
            if (!flagged && explodeTimer.tickAndReset(hitDelay.value)) {
                attacking_position = it.blockPosition().below()
                breakDirect(it.x, it.y, it.z, it, event)
                if (explodeMode.value == ExplodeMode.Sync) packetExplodeTimer.reset()
            }
        }
    }

    private fun SafeClientEvent.breakDirect(
        x: Double, y: Double, z: Double, endCrystal: EndCrystal, event: Event
    ) {
        if (player.isWeaknessActive() && !isHoldingTool() && antiWeak.value) {
            onMainThread {
                getWeaponSlot()?.let { stack ->
                    spoofHotbarWithSetting(stack.item) {
                        runExplode(endCrystal)
                    }
                }
            }
        } else {
            runExplode(endCrystal)
        }

        placeInfo?.let {
            if (packetPlace0.onBreak
                && holePushClearRequest == null
                && !isBlockedByHolePush(it.blockPos, CombatManager.holePush?.reserved.orEmpty())
                && crystalPlaceBoxIntersectsCrystalBox(it.blockPos, x, y, z)
            ) {
                doPlace(it.blockPos, event) {
                    doRotate(CurrentState.Placing, it.blockPos, event = event)
                }
            }
        }
        attackedCrystalMap[endCrystal.id] = System.currentTimeMillis() + 1000L
    }

    private fun SafeClientEvent.getFinalCrystal(crystalList: List<EndCrystal>): EndCrystal? {
        return crystalList.filter { checkBreakDamage(it.x, it.y, it.z, BlockPos.MutableBlockPos()) }
            .minByOrNull { player.distanceSqToCenter(it.blockPosition()) }
    }

    private fun SafeClientEvent.getTargetCrystal(crystalList: List<EndCrystal>): EndCrystal? {
        if (isMiningBlockPlace) return null
        placeInfo?.let { placeInfo ->
            val push = if (isHolePushPreAttack) CombatManager.holePush?.preAttack else null
            if (push != null && !canPreBreakPushTarget(push)) {
                return crystalList.firstOrNull {
                    crystalPlaceBoxIntersectsCrystalBox(placeInfo.blockPos, it.x, it.y, it.z)
                        && checkBreakDamage(it.x, it.y, it.z, BlockPos.MutableBlockPos(), includePushTarget = false)
                }
            }
            return crystalList.firstOrNull {
                crystalPlaceBoxIntersectsCrystalBox(placeInfo.blockPos, it.x, it.y, it.z)
            }
        }
        return null
    }

    private fun SafeClientEvent.getCrystalList(): List<EndCrystal> {
        return EntityManager.entity.asSequence().filterIsInstance<EndCrystal>().filter { it.isAlive }.filter {
            checkBreakRange(
                it, attackRange.toFloat(), CombatSystem.oldVersion, CombatSystem.wallRange
            )
        }.toList()
    }

    private fun SafeClientEvent.getCrystal(crystalList: List<EndCrystal>): EndCrystal? {
        val max = BreakInfo.Mutable()
        val targets = targetList.toList()
        val pushTarget = CombatManager.holePush?.preAttack?.takeIf {
            it.enemy.isAlive && !it.enemy.isRemoved && it.enemy != player && !isTeammate(it.enemy)
                && canPreBreakPushTarget(it)
        }

        val noSuicide = noSuicide.value
        val mutableBlockPos = BlockPos.MutableBlockPos()
        val context = CombatManager.contextSelf ?: return null

        if (targets.isNotEmpty() || pushTarget != null) {
            for (crystal in crystalList) {
                val selfDamage = max(
                    context.calcDamage(crystal.x, crystal.y, crystal.z, false, mutableBlockPos),
                    context.calcDamage(crystal.x, crystal.y, crystal.z, true, mutableBlockPos)
                )
                if (player.scaledHealth - selfDamage <= noSuicide) continue

                for ((entity, entityPos, entityBox) in targets) {
                    if (entity !is LivingEntity) continue
                    val targetDamage = calcDamage(
                        entity, entityPos, entityBox, crystal.x, crystal.y, crystal.z, mutableBlockPos, true
                    ).toDouble()

                    if (selfDamage > breakMaxSelf.value) continue

                    val minDamage: Double
                    val balance: Float

                    if (shouldForcePlace(entity)) {
                        minDamage = forcePlaceDmg.value
                        balance = forcePlaceBalance.value
                    } else {
                        minDamage = breakMinDmg.value
                        balance = breakBalance.value
                    }

                    if (targetDamage >= minDamage && targetDamage - selfDamage >= balance) {
                        if (targetDamage > max.targetDamage) {
                            max.update(crystal, selfDamage, targetDamage)
                        }
                    }
                }

                if (pushTarget != null) {
                    val pushSelfDamage = max(
                        selfDamage,
                        calcSelfDamageWithStates(context, crystal.x, crystal.y, crystal.z, mutableBlockPos, pushTarget.states)
                    )
                    if (pushSelfDamage <= breakMaxSelf.value && player.scaledHealth - pushSelfDamage > noSuicide) {
                        val pushDamage = calcDamage(
                            pushTarget.enemy,
                            pushTarget.destPos,
                            pushTarget.destBox,
                            crystal.x,
                            crystal.y,
                            crystal.z,
                            mutableBlockPos,
                            true,
                            pushTarget.states
                        ).toDouble()

                        val minDamage: Double
                        val balance: Float
                        if (shouldForcePlace(pushTarget.enemy)) {
                            minDamage = forcePlaceDmg.value
                            balance = forcePlaceBalance.value
                        } else {
                            minDamage = breakMinDmg.value
                            balance = breakBalance.value
                        }

                        if (pushDamage >= minDamage && pushDamage - pushSelfDamage >= balance) {
                            if (pushDamage > max.targetDamage) {
                                max.update(crystal, pushSelfDamage, pushDamage)
                            }
                        }
                    }
                }
            }
        }

        val valid = max.takeValid()

        return valid?.crystal
    }

    private fun SafeClientEvent.runExplode(
        endCrystal: EndCrystal, rotationInvoke: (() -> Unit)? = null
    ) {
        runCatching {
            onMainThread {
                if (false) return@onMainThread
                crystalState.set(CurrentState.Breaking)
                rotationInvoke?.invoke()
                playerController.attack(player, endCrystal)
                swing()
            }
        }
    }

    private fun onRender3D(event: Render3DEvent, placeInfo: PlaceInfo?) {
        val filled = fillColor.value.alpha > 0
        val outline = outlineColor.value.alpha > 0
        val flag = filled || outline

        val renderer = ESPRenderer()

        if (render_break) {
            attacking_position?.let { pos ->
                renderer.aFilled = break_alpha_fill
                renderer.aOutline = break_alpha_outline
                renderer.add(pos.toBox(), fillColor.value, outlineColor.value)
                renderer.render(event.matrices, false)
            }
        }

        if (renderMode.value != RenderMode.Fade) {
            if (flag) {
                try {
                    update(placeInfo)
                    scale = if (placeInfo != null) {
                        Easing.OUT_CUBIC.inc(Easing.toDelta(startTime, fadeLength.value))
                    } else {
                        Easing.IN_CUBIC.dec(Easing.toDelta(startTime, fadeLength.value))
                    }

                    prevPos?.let { prevPos ->
                        currentPos?.let { currentPos ->
                            val isMotion = renderMode.value == RenderMode.Motion
                            if (isMotion && motionMode.value == MotionMode.Water) {
                                val waterBox = waterMotionRenderer.render(
                                    targetPos = currentPos,
                                    hasTarget = placeInfo != null,
                                    scale = scale,
                                    movingLengthMs = movingLength.value,
                                    fillColor = fillColor.value,
                                    outlineColor = outlineColor.value,
                                    fallbackPos = lastRenderPos
                                )
                                if (waterBox != null) {
                                    lastRenderPos = waterBox.center
                                    renderDamageText(waterBox)
                                }
                            } else {
                                val multiplier = Easing.OUT_QUART.inc(Easing.toDelta(lastUpdateTime, movingLength.value))
                                val motionRenderPos =
                                    prevPos.add(currentPos.subtract(prevPos).scale(multiplier.toDouble()))
                                val staticRenderPos = currentPos

                                val finalPos = if (isMotion) motionRenderPos else staticRenderPos
                                val box = toRenderBox(finalPos, if (isMotion) scale else 1f)

                                renderer.aFilled = (fillColor.value.alpha * scale).toInt()
                                renderer.aOutline = (outlineColor.value.alpha * scale).toInt()
                                renderer.add(box, fillColor.value, outlineColor.value)
                                renderer.render(event.matrices, false)
                                renderDamageText(box)

                                lastRenderPos = finalPos
                                waterMotionRenderer.syncPosition(finalPos)
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
        } else {
            if (renderQueue.isNotEmpty()) {
                renderQueue.forEach {
                    it.value.blockPos?.let { pos ->
                        if (placeInfo != pos) {
                            if (it.value.alpha > 0) {
                                it.value.alpha -= 1
                            } else {
                                renderQueue.remove(it.key, it.value)
                            }
                        } else {
                            lastRenderPos = pos.toVec3dCenter()
                            if (it.value.alpha < it.value.oriAlpha) {
                                it.value.alpha += 1
                            }
                        }
                        val renderer = ESPRenderer()

                        renderer.aFilled = it.value.alpha
                        renderer.aOutline = it.value.alpha
                        renderer.add(pos, fillColor.value, outlineColor.value)
                        renderer.render(event.matrices, false)
                        renderDamageText(AABB(pos))
                    }
                }
            }
        }
    }


    private fun renderDamageText(box: AABB) {
        if (renderDamage.value && scale != 0.0f) {
            lastRenderPos?.let { lastPos ->
                val text = buildString {
                    append("%.1f".format(lastTargetDamage))
                }
                var alpha = (255.0f * scale).toInt()
                var color = if (scale == 1.0f) ColorRGB(255, 255, 255) else ColorRGB(255, 255, 255, alpha)
                if (renderMode.value != RenderMode.Fade) {
                    alpha = (255.0f * scale).toInt()
                    color = if (scale == 1.0f) ColorRGB(255, 255, 255) else ColorRGB(255, 255, 255, alpha)
                } else {
                    if (renderQueue.isNotEmpty()) {
                        renderQueue.forEach { (_: BlockPos, fade: CrystalFadeRender) ->
                            if (lastPos == fade.blockPos) {
                                alpha = fade.alpha
                                color = if (fade.alpha == fade.oriAlpha) ColorRGB(255, 255, 255) else ColorRGB(
                                    255, 255, 255, fade.alpha
                                )
                            }
                        }
                    }
                }
                Render3DEngine.drawTextIn3D(
                    text, box.center, 0.0, 0.2, 0.0, Render2DEngine.injectAlpha(Color(color.r, color.g, color.b), alpha)
                )
            }
        }
    }

    private fun toRenderBox(vec3d: Vec3, scale: Float): AABB {
        val halfSize = 0.5 * scale
        return AABB(
            vec3d.x - halfSize,
            vec3d.y - halfSize,
            vec3d.z - halfSize,
            vec3d.x + halfSize,
            vec3d.y + halfSize,
            vec3d.z + halfSize
        )
    }

    private fun updateFade(blockPos: BlockPos?) {
        if (renderMode.value == RenderMode.Fade) {
            blockPos?.let {
                if (!renderQueue.containsKey(it)) {
                    renderQueue[it] = CrystalFadeRender(it, fadeAlpha.value, fadeAlpha.value)
                }
            }
        }
    }

    private fun update(placeInfo: PlaceInfo?) {
        val newBlockPos = placeInfo?.blockPos
        if (newBlockPos != lastBlockPos && CombatSystem.isBestAura(CombatSystem.AuraType.Crystal)) {
            if (newBlockPos != null) {
                currentPos = placeInfo.blockPos.toVec3dCenter()
                prevPos = lastRenderPos ?: currentPos
                lastUpdateTime = System.currentTimeMillis()
                if (lastBlockPos == null) startTime = System.currentTimeMillis()
            } else {
                lastUpdateTime = System.currentTimeMillis()
                if (lastBlockPos != null) startTime = System.currentTimeMillis()
            }

            lastBlockPos = newBlockPos
        }

        placeInfo?.let {
            lastTargetDamage = it.targetDamage
        }
    }

    private fun SafeClientEvent.checkBreakDamage(
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        mutableBlockPos: BlockPos.MutableBlockPos,
        includePushTarget: Boolean = true
    ): Boolean {
        val context = CombatManager.contextSelf ?: return false
        val selfDamage = max(
            context.calcDamage(crystalX, crystalY, crystalZ, false, mutableBlockPos),
            context.calcDamage(crystalX, crystalY, crystalZ, true, mutableBlockPos)
        )
        if (player.scaledHealth - selfDamage <= noSuicide.value) return false
        if (targetList.toList().any {
                checkBreakDamage(crystalX, crystalY, crystalZ, selfDamage, it, mutableBlockPos)
            }
        ) return true
        if (includePushTarget) {
            val pushTarget = CombatManager.holePush?.preAttack?.takeIf {
                it.enemy.isAlive && !it.enemy.isRemoved && it.enemy != player && !isTeammate(it.enemy)
                    && canPreBreakPushTarget(it)
            }
            if (pushTarget != null) {
                val pushSelfDamage = max(
                    selfDamage,
                    calcSelfDamageWithStates(context, crystalX, crystalY, crystalZ, mutableBlockPos, pushTarget.states)
                )
                if (pushSelfDamage <= breakMaxSelf.value && player.scaledHealth - pushSelfDamage > noSuicide.value) {
                    val pushDamage = calcDamage(
                        pushTarget.enemy,
                        pushTarget.destPos,
                        pushTarget.destBox,
                        crystalX,
                        crystalY,
                        crystalZ,
                        mutableBlockPos,
                        true,
                        pushTarget.states
                    )
                    val minDamage: Double
                    val balance: Float
                    if (shouldForcePlace(pushTarget.enemy)) {
                        minDamage = forcePlaceDmg.value
                        balance = forcePlaceBalance.value
                    } else {
                        minDamage = breakMinDmg.value
                        balance = breakBalance.value
                    }
                    if (pushDamage >= minDamage && pushDamage - pushSelfDamage >= balance) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun SafeClientEvent.checkBreakDamage(
        crystalX: Double,
        crystalY: Double,
        crystalZ: Double,
        selfDamage: Float,
        targetInfo: TargetInfo,
        mutableBlockPos: BlockPos.MutableBlockPos
    ): Boolean {
        if (targetInfo.entity is LivingEntity) {
            val targetDamage = calcDamage(
                targetInfo.entity, targetInfo.pos, targetInfo.box, crystalX, crystalY, crystalZ, mutableBlockPos, true
            )

            if (selfDamage > breakMaxSelf.value) return false

            val minDamage: Double
            val balance: Float

            if (shouldForcePlace(targetInfo.entity)) {
                minDamage = forcePlaceDmg.value
                balance = forcePlaceBalance.value
            } else {
                minDamage = breakMinDmg.value
                balance = breakBalance.value
            }

            return targetDamage >= minDamage && targetDamage - selfDamage >= balance
        } else if (targetInfo.entity is ItemEntity) {
            return true
        }
        return false
    }

    private fun SafeClientEvent.isHoldingTool(): Boolean {
        val item = player.serverSideItem.item
        return item.isTool
    }

    private fun SafeClientEvent.getRawPosList(): List<BlockPos> {
        val positions = CopyOnWriteArrayList<BlockPos>()

        positions.addAll(
            SphereCalculatorManager.sphereList.stream().filter {
                world.isInWorldBounds(it) && world.worldBorder.isWithinBounds(it)
            }.filter {
                val crystalX = it.x + 0.5
                val crystalY = it.y + 1.0
                val crystalZ = it.z + 0.5
                player.distanceSqTo(
                    crystalX, crystalY, crystalZ
                ) <= placeRange.sq && (!CombatSystem.oldVersion || player.distanceSqTo(it.toVec3dCenter()) <= CombatSystem.wallRange.sq || canSee(
                    it.x.toDouble(), it.y.toDouble(), it.z.toDouble()
                ))
            }.filter { canPlaceCrystal(it, CombatSystem.oldVersion) }.collect(Collectors.toList())
        )

        return positions
    }

    private fun SafeClientEvent.canPlaceCrystal(
        blockPos: BlockPos, oldPlace: Boolean = false
    ): Boolean {
        val boost = blockPos.offset(0, 1, 0)
        val base = world.getBlockState(blockPos).block
        val b1 = world.getBlockState(boost).block
        if (world.getBlockState(blockPos.above()).block is FireBlock) return false
        if (base !== Blocks.BEDROCK && base !== Blocks.OBSIDIAN) {
            return false
        }
        if (b1 !== Blocks.AIR && !isReplaceable(b1)) return false
        if (!world.isEmptyBlock(blockPos.above(2)) && oldPlace) return false
        val box = AABB(
            blockPos.x.toDouble(),
            blockPos.y + 1.0,
            blockPos.z.toDouble(),
            blockPos.x + 1.0,
            blockPos.y + 3.0,
            blockPos.z + 1.0
        )
        val upBox = AABB(
            blockPos.above().x.toDouble(),
            blockPos.above().y + 1.0,
            blockPos.above().z.toDouble(),
            blockPos.above().x + 1.0,
            blockPos.above().y + 3.0,
            blockPos.above().z + 1.0
        )
        for (entity in crystalCheckEntities()) {
            if (entity is EndCrystal || entity.level() !== world || entity.isRemoved) continue
            if (entity.boundingBox.intersects(box)) return false
            if (entity.boundingBox.intersects(upBox)) return false
        }
        return true
    }

    private fun pauseForPiston() {
        clearTotemPlan()
        render = null
        renderEnt = null
        attacking_position = null
        ddosQueue.clear()
        ddosArmor = false
        crystalState.set(CurrentState.Waiting)
        rotationInfo.reset()
    }

    private fun SafeClientEvent.updateDdosQueue() {
        if (activeTotemPlan != null || pendingTotemPlan != null) {
            ddosQueue.clear()
            ddosArmor = false
            return
        }
        if (false) {
            ddosQueue.clear()
            ddosArmor = false
            return
        }
        val target = placeInfo?.target
        val mutableBlockPos = BlockPos.MutableBlockPos()
        val placeList = rawPosList.get()
        ddosArmor = armorDdos.value && target != null && placeInfo.let {
            (it == null || it.targetDamage < placeMinDmg.value)
        }

        if (target == null || !ddosArmor) {
            ddosQueue.clear()
            return
        }

        val diff = System.currentTimeMillis() - CombatManager.getHurtTime(target)

        if (diff > 500L) {
            if (ddosArmor && ddosQueue.isEmpty() && shouldForcePlace(target)) {
                val last = 0f

                if (last < placeMinDmg.value) {
                    val contextSelf = CombatManager.contextSelf ?: return
                    val sequence = placeList.asSequence().filter {
                        calcDamage(
                            target,
                            target.position(),
                            target.boundingBox,
                            it.x + 0.5,
                            (it.y + 1).toDouble(),
                            it.z + 0.5,
                            mutableBlockPos,
                            true
                        ).toDouble() > ddosMinDamage.value
                    }.filter {
                        player.scaledHealth - max(
                            contextSelf.calcDamage(
                                it.x + 0.5, (it.y + 1).toDouble(), it.z + 0.5, false, mutableBlockPos
                            ), contextSelf.calcDamage(
                                it.x + 0.5, (it.y + 1).toDouble(), it.z + 0.5, true, mutableBlockPos
                            )
                        ) > noSuicide.value
                    }

                    ddosQueue.clear()
                    var lastDamage = Int.MAX_VALUE

                    for (crystalDamage in sequence) {
                        val targetDamage = calcDamage(
                            target,
                            target.position(),
                            target.boundingBox,
                            crystalDamage.x + 0.5,
                            (crystalDamage.y + 1).toDouble(),
                            crystalDamage.z + 0.5,
                            mutableBlockPos,
                            true
                        ).toDouble()
                        val roundedDamage = (targetDamage / ddosDamageStep.value).roundToInt()
                        if (lastDamage == roundedDamage || lastDamage - roundedDamage < ddosDamageStep.value) continue
                        ddosQueue.addFirst(crystalDamage)
                        lastDamage = roundedDamage

                        if (ddosQueue.size >= ddosQueueSize.value) break
                    }
                }
            }
        } else if (diff > 450L) {
            ddosQueue.clear()
        }
    }

    override fun onEnable() {
        clearTotemPlan()
        totemKillRetryAt = 0L
        runSafe {
            isFacePlacing = false
            bypassPacket = false
            flagged = false
            packetExplodeTimer.reset()
            packetBypassTimer.reset()
            explodeTimer.reset()
            placeTimer.reset()
            calcTimer.reset()
            fpTimer.reset()
            if (CombatSystem.autoToggle && AnchorAura.isEnabled && !CombatSystem.smartAura) {
                if (CombatSystem.mainToggle != CombatSystem.MainToggle.Crystal) lastAnchorAuraState = true
                AnchorAura.disable()
            }
        }
    }

    override fun onDisable() {
        clearTotemPlan()
        placeInfo = null
        isMiningBlockPlace = false
        isHolePushPreAttack = false
        holePushClearRequest = null
        holePushClearPlacePos = null
        runSafe {
            renderQueue.clear()
            ddosQueue.clear()
            renderEnt = null
            render = null
            prevPos = null
            currentPos = null
            lastRenderPos = null
            lastBlockPos = null
            lastTargetDamage = 0.0
            lastUpdateTime = 0L
            startTime = 0L
            scale = 0.0f
            waterMotionRenderer.reset()
            if (lastAnchorAuraState) {
                lastAnchorAuraState = false
                AnchorAura.enable()
            }
        }
    }

    override fun getHudInfo(): String {
        return renderEnt?.let {
            ChatUtil.GREEN + ChatUtil.BOLD + it.name.string
        } ?: ""
    }

    @Suppress("unused")
    enum class PacketPlaceMode(val onRemove: Boolean, val onBreak: Boolean) {
        Off(false, false), Weak(true, false), Strong(true, true)
    }

    enum class DamageMode {
        Auto, PPBP, BBBB
    }

    enum class Page {
        GENERAL, CALCULATION, PLACE, BREAK, FORCE, RENDER
    }

    enum class ExplodeMode {
        Normal, Sync, Both
    }

    enum class SwingMode {
        Offhand, Mainhand, Auto, Off
    }

    enum class CurrentState {
        Placing, Breaking, Blocking, Waiting
    }

    enum class RenderMode {
        Motion, Fade, Normal
    }

    enum class MotionMode {
        Normal, Water
    }

    private fun SafeClientEvent.getPredictedTarget(entity: Player, ticks: Int): TargetInfo {
        val pos = entity.position()
        val motion = if (predict.value && ticks > 0) {
            Vec3(
                (entity.x - entity.xOld).coerceIn(-0.6, 0.6) * ticks,
                (entity.y - entity.yOld).coerceIn(-0.5, 0.5) * ticks,
                (entity.z - entity.zOld).coerceIn(-0.6, 0.6) * ticks
            )
        } else {
            Vec3.ZERO
        }
        val predictedPos = pos.add(motion)
        val targetBox = entity.boundingBox.move(motion)

        return TargetInfo(
            entity,
            predictedPos,
            targetBox,
            pos,
            motion,
            ExposureSample.getExposureSample(entity.bbWidth, entity.bbHeight)
        )
    }

    data class TargetInfo(
        val entity: Entity,
        val pos: Vec3,
        val box: AABB,
        val currentPos: Vec3,
        val predictMotion: Vec3,
        val exposureSample: ExposureSample
    )
}
