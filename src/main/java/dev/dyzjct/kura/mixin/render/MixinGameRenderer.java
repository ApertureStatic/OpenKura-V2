package dev.dyzjct.kura.mixin.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.dyzjct.kura.module.modules.player.FreeCam;
import dev.dyzjct.kura.module.modules.render.Brightness;
import dev.dyzjct.kura.module.modules.render.NoRender;
import dev.dyzjct.kura.system.render.graphic.Render2DEngine;
import dev.dyzjct.kura.system.render.pipeline.KuraRenderPipeline;
import net.minecraft.client.CameraType;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GameRenderer.class)
public class MixinGameRenderer {
    @Inject(method = "nightVisionScale", at = @At("HEAD"), cancellable = true)
    private static void kura$nightVisionScale(CallbackInfoReturnable<Float> info) {
        if (Brightness.INSTANCE.isEnabled()) info.setReturnValue(1.0f);
    }

    @ModifyExpressionValue(method = "extractOptions", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Options;getCameraType()Lnet/minecraft/client/CameraType;"))
    private CameraType extractCameraType(CameraType cameraType) {
        return cameraType.isFirstPerson() && FreeCam.INSTANCE.getCameraActive() ? CameraType.THIRD_PERSON_BACK : cameraType;
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void postHudRenderHook(CallbackInfo ci) {
        Render2DEngine.INSTANCE.endFrame();
    }

    @Inject(method = "close", at = @At("RETURN"))
    private void onGameRendererClose(CallbackInfo ci) {
        KuraRenderPipeline.INSTANCE.close();
    }

    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
    private void bobHurtHook(CameraRenderState camera, PoseStack poseStack, CallbackInfo ci) {
        if (NoRender.INSTANCE.isEnabled() && NoRender.INSTANCE.getNoHurtCam().getValue()) {
            ci.cancel();
        }
    }
}
