package dev.dyzjct.kura.mixin.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.dyzjct.kura.module.modules.movement.Strafe;
import dev.dyzjct.kura.module.modules.player.FreeCam;
import dev.dyzjct.kura.module.modules.render.CameraClip;
import dev.dyzjct.kura.module.modules.render.Aspect;
import dev.dyzjct.kura.module.modules.render.CustomFov;
import dev.dyzjct.kura.module.modules.render.Zoom;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(Camera.class)
public abstract class MixinCamera {

    @Shadow
    private boolean detached;

    @Shadow protected abstract void setRotation(float yaw, float pitch);
    @Shadow protected abstract void setPosition(double x, double y, double z);
    @Shadow public abstract boolean isPanoramicMode();

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void alignFreeCamera(float tickDelta, CallbackInfo ci) {
        if (FreeCam.INSTANCE.getCameraActive() && !isPanoramicMode()) {
            detached = true;
            setRotation(FreeCam.INSTANCE.getFakeYaw(), FreeCam.INSTANCE.getFakePitch());
            setPosition(FreeCam.INSTANCE.getFakeX(), FreeCam.INSTANCE.getFakeY(), FreeCam.INSTANCE.getFakeZ());
        }
    }

    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/CameraType;isFirstPerson()Z"))
    private boolean extractFirstPerson(boolean firstPerson) {
        return firstPerson && !FreeCam.INSTANCE.getCameraActive();
    }

    @ModifyArgs(method = "setupPerspective", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/Projection;setupPerspective(FFFFF)V"))
    private void applyAspect(Args args) {
        if (Aspect.INSTANCE.isEnabled() && !isPanoramicMode()) args.set(3, (float) args.get(4) * Aspect.INSTANCE.getRatio());
    }

    @ModifyArg(method = "createProjectionMatrixForCulling", at = @At(value = "INVOKE", target = "Lorg/joml/Matrix4f;perspective(FFFFZ)Lorg/joml/Matrix4f;"), index = 1)
    private float applyCullingAspect(float aspect) {
        return Aspect.INSTANCE.isEnabled() && !isPanoramicMode() ? Aspect.INSTANCE.getRatio() : aspect;
    }

    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void applyWorldFov(float tickDelta, CallbackInfoReturnable<Float> info) {
        if (isPanoramicMode()) return;
        if (Zoom.INSTANCE.isEnabled()) info.setReturnValue(clampFov(Zoom.INSTANCE.getFov(), info.getReturnValue()));
        else if (CustomFov.INSTANCE.isEnabled()) info.setReturnValue(clampFov(CustomFov.INSTANCE.getFov().getValue(), info.getReturnValue()));
    }

    @Inject(method = "calculateHudFov", at = @At("RETURN"), cancellable = true)
    private void applyItemFov(float tickDelta, CallbackInfoReturnable<Float> info) {
        if (CustomFov.INSTANCE.isEnabled() && CustomFov.INSTANCE.getItemFov().getValue()) {
            info.setReturnValue(clampFov(CustomFov.INSTANCE.getItemFovModifier().getValue(), info.getReturnValue()));
        }
    }

    @Unique
    private static float clampFov(double value, float fallback) {
        return Double.isFinite(value) ? (float) Math.clamp(value, 1.0, 179.0) : fallback;
    }

    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getEyeHeight()F"))
    private float getStandingEyeHeightHook(Entity entity) {
        return entity.getEyeHeight();
    }

    @ModifyArg(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"))
    private float applyCameraDistance(float desiredCameraDistance) {
        return CameraClip.INSTANCE.isEnabled() ? Math.clamp(CameraClip.INSTANCE.getDistance(), 0, 20) : desiredCameraDistance;
    }

    @Inject(method = "getMaxZoom", at = @At("HEAD"), cancellable = true)
    private void onClipToSpace(float desiredCameraDistance, CallbackInfoReturnable<Float> info) {
        if (CameraClip.INSTANCE.isEnabled() && CameraClip.INSTANCE.getClip()) {
            info.setReturnValue(desiredCameraDistance);
        }
    }
}
