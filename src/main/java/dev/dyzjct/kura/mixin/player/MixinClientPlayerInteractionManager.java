package dev.dyzjct.kura.mixin.player;

import dev.dyzjct.kura.event.events.block.BlockEvent;
import dev.dyzjct.kura.mixins.IClientPlayerInteractionManager;
import dev.dyzjct.kura.module.modules.misc.BetterEat;
import dev.dyzjct.kura.module.modules.movement.Strafe;
import dev.dyzjct.kura.module.modules.player.Reach;
import dev.dyzjct.kura.module.modules.combat.AntiRegear;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.PotionItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(MultiPlayerGameMode.class)
public abstract class MixinClientPlayerInteractionManager implements IClientPlayerInteractionManager {
    @Shadow
    protected abstract void ensureHasSentCarriedItem();

    @Inject(method = "startDestroyBlock", at = @At("HEAD"), cancellable = true)
    private void onPlayerClickBlock(final BlockPos pos, final Direction face, final CallbackInfoReturnable<Boolean> info) {
        BlockEvent event = new BlockEvent(pos, face);
        event.post();
        if (event.getCancelled()) {
            info.setReturnValue(false);
            info.cancel();
        }
    }

    @Inject(method = "releaseUsingItem", at = @At("HEAD"), cancellable = true)
    public void onStoppedUsingItem(Player playerIn, CallbackInfo ci) {
        if (playerIn.getUseItem().has(net.minecraft.core.component.DataComponents.FOOD) || playerIn.getUseItem().getItem() instanceof PotionItem) {
            if (playerIn.isUsingItem() && BetterEat.INSTANCE.getPacketEat() && BetterEat.INSTANCE.isEnabled()) {
                this.ensureHasSentCarriedItem();
                playerIn.stopUsingItem();
                ci.cancel();
            }
        }
    }

    @Inject(method = "useItemOn", at = @At("HEAD"))
    private void protectShulkerPlacement(LocalPlayer player, InteractionHand hand, BlockHitResult hit,
                                        CallbackInfoReturnable<InteractionResult> ci) {
        Strafe.INSTANCE.onInteract(player);
        AntiRegear.INSTANCE.protectPlacement(hand, hit);
    }

    @Inject(method = "useItem", at = @At("HEAD"))
    private void onUseItem(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> ci) {
        if (player instanceof LocalPlayer localPlayer) {
            Strafe.INSTANCE.onInteract(localPlayer);
        }
    }

    @Inject(method = "interact", at = @At("HEAD"))
    private void onInteractEntity(Player player, Entity target, EntityHitResult hitResult, InteractionHand hand, CallbackInfoReturnable<InteractionResult> ci) {
        if (player instanceof LocalPlayer localPlayer) {
            Strafe.INSTANCE.onInteract(localPlayer);
        }
    }

    @Override
    public void syncSelected() {
        ensureHasSentCarriedItem();
    }
}
