package dev.dyzjct.kura.mixin.network;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelFutureListener;
import dev.dyzjct.kura.event.events.PacketEvents;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

@Mixin(Connection.class)
public class MixinClientConnection {
    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V", at = @At("HEAD"), cancellable = true)
    public void onSendPacketPre(Packet<?> packet, @Nullable ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (packet != null) {
            PacketEvents.Send event = new PacketEvents.Send(packet);
            event.post();

            if (event.getCancelled()) {
                ci.cancel();
            }
        }
    }


    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V", at = @At("RETURN"))
    public void onSendPacketPost(Packet<?> packet, @Nullable ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (packet != null) {
            PacketEvents.PostSend event = new PacketEvents.PostSend(packet);
            event.post();
        }
    }

    @WrapOperation(method = "channelRead0(Lio/netty/channel/ChannelHandlerContext;Lnet/minecraft/network/protocol/Packet;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/network/Connection;genericsFtw(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;)V"))
    private void kura$dispatch(Packet<?> packet, PacketListener listener, Operation<Void> original) {
        Packet<?> received = kura$filterIncoming(packet);
        if (received == null) return;

        try {
            original.call(received, listener);
        } finally {
            new PacketEvents.PostReceive(received).post();
        }
    }

    @Unique
    private static @Nullable Packet<?> kura$filterIncoming(Packet<?> packet) {
        PacketEvents.Receive event = new PacketEvents.Receive(packet);
        event.post();
        if (event.getCancelled()) return null;

        Packet<?> replacement = event.getReplacement();
        Packet<?> received = replacement == null ? packet : replacement;
        if (!(received instanceof ClientboundBundlePacket bundle)) return received;

        List<Packet<? super ClientGamePacketListener>> accepted = new ArrayList<>();
        boolean changed = false;
        for (Packet<? super ClientGamePacketListener> child : bundle.subPackets()) {
            Packet<?> filtered = kura$filterIncoming(child);
            changed |= filtered != child;
            if (filtered != null) {
                // A Receive replacement must accept the original packet's listener.
                @SuppressWarnings("unchecked")
                Packet<? super ClientGamePacketListener> acceptedChild = (Packet<? super ClientGamePacketListener>) filtered;
                accepted.add(acceptedChild);
            }
        }
        if (accepted.isEmpty()) return null;
        return changed ? new ClientboundBundlePacket(accepted) : bundle;
    }
}
