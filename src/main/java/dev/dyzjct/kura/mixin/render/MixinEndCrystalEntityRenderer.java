package dev.dyzjct.kura.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.dyzjct.kura.module.modules.render.Chams;
import net.fabricmc.fabric.api.client.rendering.v1.RenderStateDataKey;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EndCrystalRenderer;
import net.minecraft.client.renderer.entity.state.EndCrystalRenderState;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EndCrystalRenderer.class)
public class MixinEndCrystalEntityRenderer {
    @Unique private static final RenderStateDataKey<Integer> KURA_TINT = RenderStateDataKey.create(() -> "Kura crystal tint");

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/boss/enderdragon/EndCrystal;Lnet/minecraft/client/renderer/entity/state/EndCrystalRenderState;F)V", at = @At("TAIL"))
    private void kura$extractTint(EndCrystal entity, EndCrystalRenderState state, float partialTick, CallbackInfo info) {
        Chams chams = Chams.INSTANCE;
        state.setData(KURA_TINT, chams.isEnabled() && chams.getCrystals() ? chams.getEntityColor(entity).getRGB() : null);
    }

    @WrapOperation(method = "submit(Lnet/minecraft/client/renderer/entity/state/EndCrystalRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/resources/Identifier;III)V"))
    private <S> void kura$submitTintedCrystal(SubmitNodeCollector collector, Model<? super S> model, S state, PoseStack pose,
                                              Identifier texture, int light, int overlay, int outline, Operation<Void> original) {
        Integer tint = ((EndCrystalRenderState) state).getData(KURA_TINT);
        if (tint == null) {
            original.call(collector, model, state, pose, texture, light, overlay, outline);
        } else {
            collector.submitModel(model, state, pose, model.renderType(texture), light, overlay, tint, null, outline);
        }
    }
}
