package dev.dyzjct.kura.manager

import dev.dyzjct.kura.event.eventbus.AlwaysListening
import dev.dyzjct.kura.event.eventbus.listener
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.event.events.RunGameLoopEvent
import dev.dyzjct.kura.event.events.WorldEvent
import dev.dyzjct.kura.module.modules.combat.AnchorAura
import dev.dyzjct.kura.module.modules.combat.PearlFucker
import dev.dyzjct.kura.module.modules.misc.AutoCraftBed
import dev.dyzjct.kura.util.combat.CrystalUtils
import dev.dyzjct.kura.util.concurrent.BackgroundScope
import dev.dyzjct.kura.util.extension.fastFloor
import kotlinx.coroutines.launch
import net.minecraft.core.BlockPos
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

object SphereCalculatorManager : AlwaysListening {
    @Volatile
    var sphereList: List<BlockPos> = emptyList()
        private set

    private val updating = AtomicBoolean(false)

    @Volatile
    private var lastX = Int.MIN_VALUE

    @Volatile
    private var lastY = Int.MIN_VALUE

    @Volatile
    private var lastZ = Int.MIN_VALUE

    @Volatile
    private var lastRange = Double.NaN

    fun onInit() {
        listener<WorldEvent.Unload>(true) {
            lastX = Int.MIN_VALUE
            lastY = Int.MIN_VALUE
            lastZ = Int.MIN_VALUE
            lastRange = Double.NaN
            sphereList = emptyList()
        }

        safeEventListener<RunGameLoopEvent.Tick>(true) {
            val maxRange = maxOf(
                if (AutoCraftBed.isEnabled) AutoCraftBed.placeRange.value else 0.0,
                if (AnchorAura.isEnabled) AnchorAura.placeRangeValue else 0.0,
                if (PearlFucker.isEnabled) PearlFucker.placeRangeValue else 0.0,
                6.0
            )
            val center = CrystalManager.position
            val cx = center.x.fastFloor()
            val cy = center.y.fastFloor()
            val cz = center.z.fastFloor()

            if (cx == lastX && cy == lastY && cz == lastZ && maxRange == lastRange && sphereList.isNotEmpty()) {
                return@safeEventListener
            }
            if (!updating.compareAndSet(false, true)) return@safeEventListener

            BackgroundScope.launch {
                try {
                    sphereList = CrystalUtils.getSphereVec(
                        center,
                        maxRange,
                        maxRange,
                        hollow = false,
                        sphere = true,
                        yOffset = 0
                    )
                    lastX = cx
                    lastY = cy
                    lastZ = cz
                    lastRange = maxRange
                } finally {
                    updating.set(false)
                }
            }
        }
    }
}
