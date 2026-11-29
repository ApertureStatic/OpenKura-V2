package dev.dyzjct.kura.mixin.world;

import dev.dyzjct.kura.event.events.WorldEvent;
import dev.dyzjct.kura.event.events.block.BlockBreakEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class MixinClientWorld {
    @Shadow
    public abstract @Nullable Entity getEntity(int id);

    @Inject(method = "addEntity", at = @At("RETURN"))
    public void addEntityHook(Entity entity, CallbackInfo ci) {
        WorldEvent.Entity.Add event = new WorldEvent.Entity.Add(entity);
        event.post();
    }

    @Inject(method = "removeEntity", at = @At(value = "HEAD"))
    public void onRemoveEntity(int entityId, Entity.RemovalReason removalReason, CallbackInfo ci) {
        Entity entity = this.getEntity(entityId);
        if (entity != null) {
            WorldEvent.Entity.Remove event = new WorldEvent.Entity.Remove(entity);
            event.post();
        }
    }

    @Inject(method = "setBlocksDirty", at = @At("RETURN"))
    private void kura$renderUpdate(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
        if (oldState != newState) new WorldEvent.RenderUpdate(pos.immutable()).post();
    }

    @Inject(method = "sendBlockUpdated", at = @At("RETURN"))
    private void kura$blockUpdate(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
        new WorldEvent.ClientBlockUpdate(pos.immutable(), oldState, newState).post();
    }

    @Inject(method = "destroyBlockProgress", at = @At("RETURN"))
    private void kura$breakProgress(int breakerId, BlockPos pos, int progress, CallbackInfo ci) {
        new BlockBreakEvent(breakerId, pos.immutable(), progress).post();
    }
}
