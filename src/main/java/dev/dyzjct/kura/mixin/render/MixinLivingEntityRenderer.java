package dev.dyzjct.kura.mixin.render;

import dev.dyzjct.kura.module.modules.render.Chams;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.awt.*;

@Mixin(LivingEntityRenderer.class)
public class MixinLivingEntityRenderer<T extends LivingEntity> {
    @Unique
    private LivingEntity lastEntity;

    @Inject(method = "render*", at = @At("HEAD"))
    public void onRenderPre(T livingEntity, float f, float g, MatrixStack matrixStack, VertexConsumerProvider vertexConsumerProvider, int i, CallbackInfo ci) {
        lastEntity = livingEntity;
    }

    @Redirect(method = "render*", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/entity/model/EntityModel;render(Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumer;III)V"))
    private void onRenderModel(EntityModel<?> entityModel, MatrixStack matrices, VertexConsumer vertices, int light, int overlay, int color) {
        int finalColor = color;
        if (Chams.INSTANCE.isEnabled() && Chams.INSTANCE.getPlayers() && lastEntity instanceof PlayerEntity) {
            Color tint = Chams.INSTANCE.getEntityColor(lastEntity);
            int alpha = (color >>> 24) * tint.getAlpha() / 255;
            finalColor = (alpha << 24) | (tint.getRGB() & 0xFFFFFF);
        }
        entityModel.render(matrices, vertices, light, overlay, finalColor);
    }
}
