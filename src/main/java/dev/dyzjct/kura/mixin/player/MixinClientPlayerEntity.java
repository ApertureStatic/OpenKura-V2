package dev.dyzjct.kura.mixin.player;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.authlib.GameProfile;
import dev.dyzjct.kura.event.eventbus.StageType;
import dev.dyzjct.kura.event.events.player.*;
import dev.dyzjct.kura.manager.EventAccessManager;
import dev.dyzjct.kura.module.modules.movement.NoSlowDown;
import dev.dyzjct.kura.module.modules.movement.Velocity;
import dev.dyzjct.kura.module.modules.player.NoEntityTrace;
import dev.dyzjct.kura.module.modules.render.NoRender;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LocalPlayer.class)
public abstract class MixinClientPlayerEntity extends AbstractClientPlayer {

    @Unique
    private PlayerMotionEvent motionEvent;

    public MixinClientPlayerEntity(ClientLevel world, GameProfile profile) {
        super(world, profile);
    }

    @Inject(method = "displayItemActivation", at = @At("HEAD"), cancellable = true)
    private void onTotemAnimation(ItemStack stack, CallbackInfo info) {
        if (stack.getItem() == Items.TOTEM_OF_UNDYING && NoRender.INSTANCE.isEnabled() && NoRender.INSTANCE.getTotemPops().getValue()) {
            info.cancel();
        }
    }

    @Inject(method = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;", at = @At("HEAD"), cancellable = true)
    private static void skipEntityPicking(Entity entity, double blockRange, double entityRange, float delta, CallbackInfoReturnable<HitResult> info) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || !NoEntityTrace.INSTANCE.isEnabled()) return;
        ItemStack stack = player.getMainHandItem();
        if (NoEntityTrace.INSTANCE.getPickaxeOnly().getValue() && !stack.is(item -> item.is(ItemTags.PICKAXES))) return;
        if (NoEntityTrace.INSTANCE.getNoSword().getValue() && stack.is(item -> item.is(ItemTags.SWORDS))) return;
        info.setReturnValue(entity.pick(blockRange, delta, false));
    }

    @ModifyExpressionValue(method = "modifyInput", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isUsingItem()Z"))
    private boolean kura$shouldSlowInput(boolean usingItem) {
        return usingItem && !NoSlowDown.INSTANCE.isEnabled();
    }

    @Inject(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/AbstractClientPlayer;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"), cancellable = true)
    public void onMoveHook(MoverType movementType, Vec3 movement, CallbackInfo ci) {
        PlayerMoveEvent event = new PlayerMoveEvent(movementType, movement);
        event.post();
        if (event.getCancelled()) {
            super.move(movementType, event.getVec());
            ci.cancel();
        }
    }

    @Inject(method = "moveTowardsClosestSpace", at = @At("HEAD"), cancellable = true)
    public void pushOutOfBlocksHook(double x, double z, CallbackInfo ci) {
        if (Velocity.INSTANCE.isEnabled() && Velocity.INSTANCE.getNoPush().getValue()) {
            ci.cancel();
        }
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/AbstractClientPlayer;tick()V", shift = At.Shift.BEFORE))
    private void tick$BEFORE(CallbackInfo info) {
        PlayerUpdateEvent event = new PlayerUpdateEvent();
        event.post();
    }

    @WrapMethod(method = "sendPosition")
    private void kura$sendPosition(Operation<Void> original) {
        PlayerMotionEvent event = new PlayerMotionEvent(StageType.START, getX(), getY(), getZ(), getYRot(), getXRot(), onGround());
        event.post();
        EventAccessManager.INSTANCE.setData(event);
        if (event.getCancelled()) return;

        UpdateWalkingPlayerEvent.Pre.INSTANCE.post();
        motionEvent = event;
        try {
            original.call();
        } finally {
            motionEvent = null;
        }
        UpdateWalkingPlayerEvent.Post.INSTANCE.post();
        PlayerMotionEvent end = new PlayerMotionEvent(StageType.END, event);
        end.post();
        EventAccessManager.INSTANCE.setData(end);
}

    @ModifyExpressionValue(method = "sendPosition", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;position()Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 kura$position(Vec3 vanilla) {
        return motionEvent == null ? vanilla : new Vec3(motionEvent.getX(), motionEvent.getY(), motionEvent.getZ());
}

    @ModifyExpressionValue(method = "sendPosition", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getX()D"))
    private double kura$x(double vanilla) {
        return motionEvent == null ? vanilla : motionEvent.getX();
}

    @ModifyExpressionValue(method = "sendPosition", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getY()D"))
    private double kura$y(double vanilla) {
        return motionEvent == null ? vanilla : motionEvent.getY();
}

    @ModifyExpressionValue(method = "sendPosition", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getZ()D"))
    private double kura$z(double vanilla) {
        return motionEvent == null ? vanilla : motionEvent.getZ();
}

    @ModifyExpressionValue(method = "sendPosition", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getYRot()F"))
    private float kura$yaw(float vanilla) {
        return motionEvent == null ? vanilla : motionEvent.getYaw();
}

    @ModifyExpressionValue(method = "sendPosition", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;getXRot()F"))
    private float kura$pitch(float vanilla) {
        return motionEvent == null ? vanilla : motionEvent.getPitch();
}

    @ModifyExpressionValue(method = "sendPosition", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;onGround()Z"))
    private boolean kura$onGround(boolean vanilla) {
        return motionEvent == null ? vanilla : motionEvent.isOnGround();
}
}
