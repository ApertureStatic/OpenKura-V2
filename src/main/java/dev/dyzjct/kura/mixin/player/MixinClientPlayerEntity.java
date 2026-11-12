package dev.dyzjct.kura.mixin.player;

import dev.dyzjct.kura.util.interfaces.Wrapper;
import com.mojang.authlib.GameProfile;
import dev.dyzjct.kura.event.eventbus.StageType;
import dev.dyzjct.kura.event.events.player.*;
import dev.dyzjct.kura.manager.EventAccessManager;
import dev.dyzjct.kura.module.modules.client.CombatSystem;
import dev.dyzjct.kura.module.modules.movement.NoSlowDown;
import dev.dyzjct.kura.module.modules.movement.Velocity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.MovementType;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayerEntity.class)
public abstract class MixinClientPlayerEntity extends AbstractClientPlayerEntity {

    @Unique
    private PlayerMotionEvent motionEvent;

    public MixinClientPlayerEntity(ClientWorld world, GameProfile profile) {
        super(world, profile);
    }

    @Redirect(method = "tickMovement", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/ClientPlayerEntity;isUsingItem()Z"), require = 0)
    private boolean tickMovementHook(ClientPlayerEntity player) {
        if (NoSlowDown.INSTANCE.isEnabled()) {
            return false;
        }
        return player.isUsingItem();
    }

    @Inject(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/AbstractClientPlayerEntity;move(Lnet/minecraft/entity/MovementType;Lnet/minecraft/util/math/Vec3d;)V"), cancellable = true)
    public void onMoveHook(MovementType movementType, Vec3d movement, CallbackInfo ci) {
        PlayerMoveEvent event = new PlayerMoveEvent(movementType, movement);
        event.post();
        if (event.getCancelled()) {
            super.move(movementType, event.getVec());
            ci.cancel();
        }
    }

    @Inject(method = {"pushOutOfBlocks"}, at = @At("HEAD"), cancellable = true)
    public void pushOutOfBlocksHook(double x, double z, CallbackInfo ci) {
        if (Velocity.INSTANCE.isEnabled() && Velocity.INSTANCE.getNoPush().getValue()) {
            ci.cancel();
        }
    }

    @Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/network/AbstractClientPlayerEntity;tick()V", shift = At.Shift.BEFORE))
    private void tick$BEFORE(CallbackInfo info) {
        PlayerUpdateEvent event = new PlayerUpdateEvent();
        event.post();
    }

    @Inject(method = "sendMovementPackets", at = @At("HEAD"), cancellable = true)
    private void sendMovementPacketsHook(CallbackInfo ci) {
        ci.cancel();
        if (Wrapper.getPlayer() == null) return;

        try {
            motionEvent = new PlayerMotionEvent(StageType.START, this.getX(), this.getY(), this.getZ(), this.getYaw(), this.getPitch(), this.isOnGround());
            motionEvent.post();
            EventAccessManager.INSTANCE.setData(motionEvent);
            if (motionEvent.getCancelled()) return;

            UpdateWalkingPlayerEvent.Pre.INSTANCE.post();
            this.sendSprintingPacket();

            boolean sneaking = this.isSneaking();
            if (sneaking != this.lastSneaking) {
                ClientCommandC2SPacket.Mode mode = sneaking ? ClientCommandC2SPacket.Mode.PRESS_SHIFT_KEY : ClientCommandC2SPacket.Mode.RELEASE_SHIFT_KEY;
                this.networkHandler.sendPacket(new ClientCommandC2SPacket(this, mode));
                this.lastSneaking = sneaking;
            }

            if (this.isCamera()) {
                double deltaX = motionEvent.getX() - this.lastX;
                double deltaY = motionEvent.getY() - this.lastBaseY;
                double deltaZ = motionEvent.getZ() - this.lastZ;
                float finalYaw = motionEvent.getYaw();
                float finalPitch = motionEvent.getPitch();

                double deltaYaw = finalYaw - this.lastYaw;
                double deltaPitch = finalPitch - this.lastPitch;

                this.ticksSinceLastPositionPacketSent++;
                boolean positionChanged = MathHelper.squaredMagnitude(deltaX, deltaY, deltaZ) > MathHelper.square(2.0E-4)
                        || this.ticksSinceLastPositionPacketSent >= 20
                        || (CombatSystem.INSTANCE.getPacketControl() && CombatSystem.INSTANCE.getPositionControl() && CombatSystem.INSTANCE.getPosition_timer().passed(CombatSystem.INSTANCE.getPositionDelay()));
                boolean rotationChanged = (deltaYaw != 0.0 || deltaPitch != 0.0
                        || (CombatSystem.INSTANCE.getPacketControl() && CombatSystem.INSTANCE.getRotateControl() && CombatSystem.INSTANCE.getRotation_timer().passed(CombatSystem.INSTANCE.getRotationDelay())));
                if (this.hasVehicle()) {
                    Vec3d vec3d = this.getVelocity();
                    this.networkHandler.sendPacket(new PlayerMoveC2SPacket.Full(vec3d.x, -999.0, vec3d.z, finalYaw, finalPitch, motionEvent.isOnGround()));
                    positionChanged = false;
                } else if (positionChanged && rotationChanged) {
                    this.networkHandler.sendPacket(new PlayerMoveC2SPacket.Full(motionEvent.getX(), motionEvent.getY(), motionEvent.getZ(), finalYaw, finalPitch, motionEvent.isOnGround()));
                } else if (positionChanged) {
                    this.networkHandler.sendPacket(new PlayerMoveC2SPacket.PositionAndOnGround(motionEvent.getX(), motionEvent.getY(), motionEvent.getZ(), motionEvent.isOnGround()));
                } else if (rotationChanged) {
                    this.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(finalYaw, finalPitch, motionEvent.isOnGround()));
                } else if (this.lastOnGround != motionEvent.isOnGround() || (CombatSystem.INSTANCE.getPacketControl() && CombatSystem.INSTANCE.getGroundControl() && CombatSystem.INSTANCE.getGround_timer().passed(CombatSystem.INSTANCE.getGroundDelay()))) {
                    this.networkHandler.sendPacket(new PlayerMoveC2SPacket.OnGroundOnly(motionEvent.isOnGround()));
                }
                if (positionChanged) {
                    this.lastX = motionEvent.getX();
                    this.lastBaseY = motionEvent.getY();
                    this.lastZ = motionEvent.getZ();
                    this.ticksSinceLastPositionPacketSent = 0;
                }

                if (rotationChanged) {
                    this.lastYaw = finalYaw;
                    this.lastPitch = finalPitch;
                }

                this.lastOnGround = motionEvent.isOnGround();
                this.autoJumpEnabled = this.client.options.getAutoJump().getValue();
            }

            UpdateWalkingPlayerEvent.Post.INSTANCE.post();
            PlayerMotionEvent oldEvent = new PlayerMotionEvent(StageType.END, motionEvent);
            oldEvent.post();
            EventAccessManager.INSTANCE.setData(oldEvent);

        } catch (Exception e) {
            e.printStackTrace();
        }
    }
    @Shadow private void sendSprintingPacket() {}
    @Shadow public abstract boolean isSneaking();
    @Shadow public boolean lastSneaking;
    @Shadow @Final public ClientPlayNetworkHandler networkHandler;
    @Shadow protected abstract boolean isCamera();
    @Shadow public double lastX;
    @Shadow public double lastBaseY;
    @Shadow public double lastZ;
    @Shadow public int ticksSinceLastPositionPacketSent;
    @Shadow public float lastYaw;
    @Shadow public float lastPitch;
    @Shadow public boolean lastOnGround;
    @Shadow private boolean autoJumpEnabled;
    @Shadow @Final protected MinecraftClient client;
}