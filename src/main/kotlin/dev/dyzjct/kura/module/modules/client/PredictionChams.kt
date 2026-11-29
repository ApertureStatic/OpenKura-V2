package dev.dyzjct.kura.module.modules.client

import dev.dyzjct.kura.manager.CombatAdvisor
import dev.dyzjct.kura.manager.EnemyBehaviorManager
import dev.dyzjct.kura.manager.FriendManager
import dev.dyzjct.kura.module.Category
import dev.dyzjct.kura.module.Module
import dev.dyzjct.kura.system.render.pipeline.KuraRenderPipeline
import net.minecraft.client.renderer.entity.state.AvatarRenderState
import java.awt.Color

object PredictionChams : Module(name = "PredictionChams", description = "Shows predicted player positions as ghost models.", category = Category.CLIENT) {
    private val forecastColor by csetting("ForecastColor", Color(64, 220, 255, 105))
    private val showGoal by bsetting("ShowGoal", true)
    private val goalColor by csetting("GoalColor", Color(255, 164, 50, 78)).isTrue { showGoal }
    val showSelfMove by bsetting("ShowSelfMove", false)
    private val selfColor by csetting("SelfColor", Color(98, 240, 143, 94)).isTrue { showSelfMove }

    init {
        onRender3D { event ->
            val view = EnemyBehaviorManager.current ?: return@onRender3D
            val enemy = view.target
            if (enemy === player || FriendManager.isTeammate(enemy)) return@onRender3D
            if (mc.level !== world || enemy.level() !== world || world.getEntity(enemy.id) !== enemy || !enemy.isAlive || enemy.isSpectator) return@onRender3D
            val pose = mc.entityRenderDispatcher.extractEntity(enemy, event.tickDelta) as? AvatarRenderState ?: return@onRender3D
            KuraRenderPipeline.submitAvatar(pose, 1f, forecastColor, view.predictedPos)
            if (showGoal && view.intent == EnemyBehaviorManager.Intent.ApproachingHole) {
                view.hole?.center?.takeIf { it.distanceToSqr(view.predictedPos) > 0.25 }?.let {
                    KuraRenderPipeline.submitAvatar(pose, 1f, goalColor, it)
                }
            }
            if (showSelfMove) {
                val advice = view.advice ?: return@onRender3D
                if (advice.action != CombatAdvisor.Action.Move && advice.action != CombatAdvisor.Action.EnterHole) return@onRender3D
                val dest = advice.mark ?: return@onRender3D
                val self = mc.entityRenderDispatcher.extractEntity(player, event.tickDelta) as? AvatarRenderState ?: return@onRender3D
                KuraRenderPipeline.submitAvatar(self, 1f, selfColor, dest)
            }
        }
    }
}