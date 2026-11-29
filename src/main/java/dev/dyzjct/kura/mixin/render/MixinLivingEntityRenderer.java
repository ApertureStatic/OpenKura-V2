package dev.dyzjct.kura.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.dyzjct.kura.module.modules.render.Chams;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.awt.Color;

@Mixin(LivingEntityRenderer.class)
public class MixinLivingEntityRenderer {
    @Unique private static final RenderStateDataKey<Integer> KURA_TINT = RenderStateDataKey.create(() -> "Kura living entity tint");

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V", at = @At("TAIL"))
    private void kura$extractTint(LivingEntity entity, LivingEntityRenderState state, float partialTick, CallbackInfo info) {
        Color tint = null;
        if (entity instanceof Player && Chams.INSTANCE.isEnabled() && Chams.INSTANCE.getPlayers()) {
            tint = Chams.INSTANCE.getEntityColor(entity);
        }
        state.setData(KURA_TINT, tint == null ? null : tint.getRGB());
    }

    @ModifyArg(method = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/UvMapping;I)V"), index = 6)
    private int kura$applyTint(Model<?> model, Object state, PoseStack pose, RenderType type,
                              int light, int overlay, int color, UvMapping uv, int outline) {
        Integer tint = ((LivingEntityRenderState) state).getData(KURA_TINT);
        if (tint == null) return color;
        int alpha = (color >>> 24) * (tint >>> 24) / 255;
        return (alpha << 24) | (tint & 0xFFFFFF);
    }
}
