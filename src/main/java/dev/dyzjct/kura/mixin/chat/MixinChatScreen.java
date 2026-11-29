package dev.dyzjct.kura.mixin.chat;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.dyzjct.kura.Kura;
import dev.dyzjct.kura.command.CommandManager;
import dev.dyzjct.kura.event.events.chat.MessageSentEvent;
import dev.dyzjct.kura.gui.chat.GuiChat;
import dev.dyzjct.kura.module.hud.CommandHUD;
import dev.dyzjct.kura.module.modules.misc.ChatSuffix;
import dev.dyzjct.kura.util.chat.ChatUtil;
import kotlin.Unit;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ChatScreen.class)
public abstract class MixinChatScreen extends Screen {
    @Shadow private String historyBuffer;
    @Shadow private int historyPos;
    @Shadow protected EditBox input;
    @Shadow public abstract String normalizeChatMessage(String message);

    protected MixinChatScreen(Component title) {
        super(title);
    }

    @Inject(method = "init", at = @At("RETURN"))
    private void kura$onChatInit(CallbackInfo info) {
        CommandHUD.INSTANCE.onChatInit((ChatScreen) (Object) this, input, font, width, height, widget -> {
            addWidget(widget);
            return Unit.INSTANCE;
        });
    }

    @ModifyArg(method = "extractRenderState", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V"), index = 2)
    private int kura$adjustChatBackground(int right) {
        return CommandHUD.INSTANCE.isBesideActive() ? Math.max(22, CommandHUD.INSTANCE.getChatBarRightEdge()) : right;
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void kura$extractCommandBar(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta, CallbackInfo info) {
        CommandHUD.INSTANCE.renderCommandBar(context, mouseX, mouseY, delta);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void kura$chatClick(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> info) {
        if (CommandHUD.INSTANCE.handleMouseClicked((ChatScreen) (Object) this, input, event.x(), event.y(), event.button())) {
            info.setReturnValue(true);
        }
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void kura$beforeChatKey(KeyEvent event, CallbackInfoReturnable<Boolean> info) {
        if (CommandHUD.INSTANCE.handleKeyPressed(event.key(), event.keycode(), event.modifiers())) info.setReturnValue(true);
    }

    @Inject(method = "keyPressed", at = @At("RETURN"), cancellable = true)
    private void kura$afterChatKey(KeyEvent event, CallbackInfoReturnable<Boolean> info) {
        if (minecraft.gui.screen() != (Object) this || (Object) this instanceof GuiChat) return;
        if (input.isFocused() && input.getValue().startsWith(Kura.Companion.getCommandPrefix().getValue())) {
            minecraft.gui.setScreen(new GuiChat(input.getValue(), historyBuffer, historyPos));
            info.setReturnValue(true);
        }
    }

    @Inject(method = "removed", at = @At("HEAD"))
    private void kura$chatRemoved(CallbackInfo info) {
        CommandHUD.INSTANCE.onChatRemoved();
    }

    @WrapMethod(method = "handleChatInput")
    private void kura$handleChatInput(String message, boolean addToHistory, Operation<Void> original) {
        String normalized = normalizeChatMessage(message);
        if (normalized.isEmpty()) return;
        String prefix = Kura.Companion.getCommandPrefix().getValue();
        if (!prefix.isEmpty() && normalized.startsWith(prefix)) {
            if (addToHistory) minecraft.gui.hud.getChat().addRecentChat(normalized);
            if (normalized.equals(prefix)) {
                ChatUtil.INSTANCE.sendWarnMessage("Please enter a command.");
            } else {
                String error = CommandManager.INSTANCE.invoke(normalized);
                if (error != null) ChatUtil.INSTANCE.sendErrorMessage(error);
            }
            return;
        }
        MessageSentEvent event = new MessageSentEvent(normalized);
        if (ChatSuffix.INSTANCE.getDebug().getValue()) ChatUtil.INSTANCE.sendMessage("MessageSentEvent Posted!!");
        event.post();
        if (!event.getCancelled()) original.call(event.getMessage(), addToHistory);
    }
}
