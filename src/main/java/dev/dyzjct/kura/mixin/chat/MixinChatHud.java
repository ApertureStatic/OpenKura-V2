package dev.dyzjct.kura.mixin.chat;

import dev.dyzjct.kura.mixins.IChatHud;
import dev.dyzjct.kura.mixins.IChatHudLine;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(ChatComponent.class)
public abstract class MixinChatHud implements IChatHud {
    @Shadow @Final private List<GuiMessage> allMessages;
    @Shadow @Final private List<GuiMessage.Line> trimmedMessages;
    @Shadow public abstract void addClientSystemMessage(Component message);
    @Unique private int kura$nextId;

    @Override
    public void kuraAddMessage(Component message, int id) {
        if (id != 0) {
            allMessages.removeIf(line -> ((IChatHudLine) (Object) line).getId() == id);
            trimmedMessages.removeIf(line -> ((IChatHudLine) (Object) line.parent()).getId() == id);
        }
        int previousId = kura$nextId;
        kura$nextId = id;
        try {
            addClientSystemMessage(message);
        } finally {
            kura$nextId = previousId;
        }
    }

    @Inject(method = "addMessageToQueue", at = @At("HEAD"))
    private void kura$tagMessage(GuiMessage message, CallbackInfo ci) {
        ((IChatHudLine) (Object) message).setId(kura$nextId);
    }
}
