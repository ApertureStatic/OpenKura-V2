package dev.dyzjct.kura.module.modules.render

import dev.dyzjct.kura.util.chat.ChatUtil
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module


object AnimationRemover : Module(name = "AnimationRemover", category = Category.RENDER) {
    @JvmField
    val poseKey = RenderStateDataKey.create<Int> { "Kura avatar animation flags" }

    val fakeSneak by bsetting("FakeSneak", false)
    val arm by bsetting("Arm", false)
    val leg by bsetting("Leg", false)
    val removeSelf by bsetting("RemoveSelf", false)
    val debug by bsetting("Debug", false)

    init {
        onLoop {
            if (fakeSneak && debug) {
                val avatar = player.avatarState()
                ChatUtil.sendNoSpamMessage("Cape: ${avatar.getInterpolatedCloakX(1f)}, ${avatar.getInterpolatedCloakY(1f)}, ${avatar.getInterpolatedCloakZ(1f)}")
            }
        }
    }
}
