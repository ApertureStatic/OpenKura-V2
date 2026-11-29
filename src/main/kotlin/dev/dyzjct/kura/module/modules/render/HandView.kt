package dev.dyzjct.kura.module.modules.render

import dev.dyzjct.kura.event.events.render.ItemRenderEvent
import dev.dyzjct.kura.event.eventbus.safeEventListener
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.util.time.TimerUtils
import net.minecraft.world.InteractionHand


object HandView : Module(name = "HandView", category = Category.RENDER) {

    val swingSpeed by isetting("SlowVL", 6, 0, 20)
    val oldSwing by bsetting("OldSwing", true)
    val rotateOnly by bsetting("RotateOnly", false)
    val swingTranslate by fsetting("SwingTranslate", 1.0f, 0.0f, 2.0f)
    val eatTranslate by fsetting("EatTranslate", 1.0f, 0.0f, 2.0f)
    private val resetSwing = bsetting("ResetSwing", false)
    private val delay by isetting("ResetDelay", 100, 0, 1000).isTrue(resetSwing)
    private val tick by isetting("ResetTick", 0, 0, 5).isTrue(resetSwing)
    private val mainHand = bsetting("MainHand", true)
    private val scaleX by fsetting("MainScaleX", 1.0f, 0.0f, 2.0f).isTrue(mainHand)
    private val scaleY by fsetting("MainScaleY", 1.0f, 0.0f, 2.0f).isTrue(mainHand)
    private val scaleZ by fsetting("MainScaleZ", 1.0f, 0.0f, 2.0f).isTrue(mainHand)
    private val offHand = bsetting("OffHand", true)
    private val offScaleX by fsetting("OffScaleX", 1.0f, 0.0f, 2.0f).isTrue(offHand)
    private val offScaleY by fsetting("OffScaleY", 1.0f, 0.0f, 2.0f).isTrue(offHand)
    private val offScaleZ by fsetting("OffScaleZ", 1.0f, 0.0f, 2.0f).isTrue(offHand)
    private val timer = TimerUtils()

    fun swingResetTick(): Int? = if (isEnabled && resetSwing.value && timer.tickAndReset(delay)) tick else null

    init {
        onMotion {
            val hands = player.firstPersonHandsAndItems()
            if (oldSwing) {
                hands.mainHandHeight = 1f
                hands.offHandHeight = 1f
            }
            hands.mainHandItem = player.mainHandItem
            hands.offHandItem = player.offhandItem
        }
        safeEventListener<ItemRenderEvent> {
            if (mainHand.value) {
                if (it.hand == InteractionHand.MAIN_HAND) {
                    it.matrices.scale(scaleX, scaleY, scaleZ)
                }
            }
            if (offHand.value) {
                if (it.hand == InteractionHand.OFF_HAND) {
                    it.matrices.scale(offScaleX, offScaleY, offScaleZ)
                }
            }
        }
    }
}
