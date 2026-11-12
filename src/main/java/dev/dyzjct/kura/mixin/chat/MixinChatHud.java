package dev.dyzjct.kura.mixin.chat;

import dev.dyzjct.kura.mixins.IChatHud;
import dev.dyzjct.kura.mixins.IChatHudLine;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.hud.ChatHud;
import net.minecraft.client.gui.hud.ChatHudLine;
import net.minecraft.client.gui.hud.MessageIndicator;
import net.minecraft.client.util.ChatMessages;
import net.minecraft.network.message.MessageSignatureData;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.math.MathHelper;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(ChatHud.class)
public abstract class MixinChatHud implements IChatHud {
    @Shadow
    @Final
    private MinecraftClient client;
    @Shadow
    @Final
    private List<ChatHudLine.Visible> visibleMessages;
    @Shadow
    @Final
    private List<ChatHudLine> messages;
    @Shadow
    private int scrolledLines;
    @Shadow
    private boolean hasUnreadNewMessages;
    @Unique
    private int nextId;

    @Shadow
    public abstract void addMessage(Text message);

    @Shadow
    public int getWidth() {
        return 0;
    }

    @Shadow
    public int getHeight() {
        return 0;
    }

    @Shadow
    public double getChatScale() {
        return 0.0;
    }

    @Shadow
    private boolean isChatFocused() {
        return false;
    }

    @Shadow
    public void scroll(int scroll) {
    }

    @Override
    public void kuraAddMessage(Text message, int id) {
        nextId = id;
        addMessage(message);
        nextId = 0;
    }

    @Inject(at = @At("HEAD"), method = "addMessage(Lnet/minecraft/text/Text;Lnet/minecraft/network/message/MessageSignatureData;Lnet/minecraft/client/gui/hud/MessageIndicator;)V")
    private void onAddMessage(Text message, @Nullable MessageSignatureData signature, @Nullable MessageIndicator indicator, CallbackInfo info) {
        try {
            visibleMessages.removeIf(msg -> ((IChatHudLine) (Object) msg).getId() == nextId && nextId != 0);
            for (int i = messages.size() - 1; i > -1; i--) {
                if (((IChatHudLine) (Object) messages.get(i)).getId() == nextId && nextId != 0) {
                    messages.remove(i);
                }
            }
        } catch (Exception ignored) {
        }
    }

    @Inject(method = "addVisibleMessage", at = @At(value = "INVOKE", target = "Ljava/util/List;add(ILjava/lang/Object;)V", shift = At.Shift.AFTER))
    private void onAddVisibleMessage(ChatHudLine message, CallbackInfo info) {
        if (!visibleMessages.isEmpty()) {
            ((IChatHudLine) (Object) visibleMessages.get(0)).setId(nextId);
        }
    }

    @Inject(method = "addMessage(Lnet/minecraft/client/gui/hud/ChatHudLine;)V", at = @At(value = "INVOKE", target = "Ljava/util/List;add(ILjava/lang/Object;)V", shift = At.Shift.AFTER))
    private void onAddMessageAfterNewChatHudLine(ChatHudLine message, CallbackInfo info) {
        if (!messages.isEmpty()) {
            ((IChatHudLine) (Object) messages.get(0)).setId(nextId);
        }
    }
}
