package dev.dyzjct.kura.mixin.network;

import dev.dyzjct.kura.module.modules.player.AutoSupply;
import dev.dyzjct.kura.module.modules.combat.AntiRegear;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class MixinClientPlayNetworkHandler {
    @Inject(method = "handleContainerContent", at = @At("RETURN"))
    private void onInventoryApplied(ClientboundContainerSetContentPacket packet, CallbackInfo ci) {
        AntiRegear.INSTANCE.onContainerSync(packet);
        AutoSupply.INSTANCE.onContainerSync(packet);
    }

    @Inject(method = "handleOpenScreen", at = @At("RETURN"))
    private void onOpenScreenApplied(ClientboundOpenScreenPacket packet, CallbackInfo ci) {
        AntiRegear.INSTANCE.onContainerSync(packet);
    }

    @Inject(method = "handleBlockUpdate", at = @At("RETURN"))
    private void onBlockUpdateApplied(ClientboundBlockUpdatePacket packet, CallbackInfo ci) {
        AntiRegear.INSTANCE.onBlockUpdate(packet);
    }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("RETURN"))
    private void onChunkDeltaUpdateApplied(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) {
        AntiRegear.INSTANCE.onChunkDeltaUpdate(packet);
    }

    @Inject(method = "handleForgetLevelChunk", at = @At("RETURN"))
    private void onUnloadChunkApplied(ClientboundForgetLevelChunkPacket packet, CallbackInfo ci) {
        AntiRegear.INSTANCE.onUnloadChunk(packet);
    }

    @Inject(method = "handleLevelChunkWithLight", at = @At("RETURN"))
    private void onChunkDataApplied(ClientboundLevelChunkWithLightPacket packet, CallbackInfo ci) {
        AntiRegear.INSTANCE.onChunkData(packet);
    }
}
