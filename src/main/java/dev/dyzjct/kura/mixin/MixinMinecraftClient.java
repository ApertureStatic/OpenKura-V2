package dev.dyzjct.kura.mixin;

import dev.dyzjct.kura.Kura;
import dev.dyzjct.kura.event.events.RunGameLoopEvent;
import dev.dyzjct.kura.event.events.TickEvent;
import dev.dyzjct.kura.gui.clickgui.ClickGuiScreen;
import dev.dyzjct.kura.gui.clickgui.HudEditorScreen;
import dev.dyzjct.kura.manager.FileManager;
import dev.dyzjct.kura.module.ModuleManager;
import dev.dyzjct.kura.system.render.newfont.FontRenderers;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.main.GameConfig;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.util.profiling.Profiler;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MixinMinecraftClient {
    @Shadow
    @Nullable
    private IntegratedServer singleplayerServer;

    @Shadow
    @Nullable
    public abstract ClientPacketListener getConnection();

    @Shadow
    @Nullable
    public abstract ServerData getCurrentServer();

    @Inject(method = "<init>", at = @At("RETURN"))
    public void onPostInit(GameConfig args, CallbackInfo ci) {
        if (!Kura.Companion.getHasInit()) {
            try {
                FontRenderers.INSTANCE.setDefault(FontRenderers.INSTANCE.createDefault(16f, "comfortaa"));
                FontRenderers.INSTANCE.setCn(FontRenderers.INSTANCE.createDefault(16f, "chinese"));
                FontRenderers.INSTANCE.setLexend(FontRenderers.INSTANCE.createDefault(16f, "lexenddeca-regular"));
                FontRenderers.INSTANCE.setJbMono(FontRenderers.INSTANCE.createDefault(72f, "JetBrainsMono-Bold"));
                FontRenderers.INSTANCE.setNever(FontRenderers.INSTANCE.createDefault(72f, "DancingScript-Medium"));
                FontRenderers.INSTANCE.setBig_default(FontRenderers.INSTANCE.createDefault(72f, "comfortaa"));
                FontRenderers.INSTANCE.setEpsilon(FontRenderers.INSTANCE.createDefault(72f, "OsakaChips"));
                FontRenderers.INSTANCE.setIcons(FontRenderers.INSTANCE.createIcons(20));
                FontRenderers.INSTANCE.setMid_icons(FontRenderers.INSTANCE.createIcons(46f));
                FontRenderers.INSTANCE.setBig_icons(FontRenderers.INSTANCE.createIcons(72f));
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
        Kura.Companion.onManagersInit();
        Kura.Companion.onPostInit();
    }

    @Inject(method = "createTitle", at = @At("HEAD"), cancellable = true, require = 0)
    public void setCustomTitle(CallbackInfoReturnable<String> cir) {
        StringBuilder stringBuilder = new StringBuilder(Kura.Companion.getDISPLAY_NAME() + " ");
        if (Minecraft.checkModStatus().shouldReportAsModified()) {
            stringBuilder.append("*");
        }
        stringBuilder.append(" ");
        stringBuilder.append(SharedConstants.getCurrentVersion().name());
        ClientPacketListener connection = this.getConnection();
        if (connection != null && connection.getConnection().isConnected()) {
            stringBuilder.append(" - ");
            ServerData serverInfo = this.getCurrentServer();
            if (this.singleplayerServer != null && !this.singleplayerServer.isPublished()) {
                stringBuilder.append(I18n.get("title.singleplayer"));
            } else if (serverInfo != null && serverInfo.isRealm()) {
                stringBuilder.append(I18n.get("title.multiplayer.realms"));
            } else if (this.singleplayerServer != null || (serverInfo != null && serverInfo.isLan())) {
                stringBuilder.append(I18n.get("title.multiplayer.lan"));
            } else {
                stringBuilder.append(I18n.get("title.multiplayer.other"));
            }
        }
        cir.setReturnValue(stringBuilder.toString());
    }

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;ZZ)V", at = @At("HEAD"))
    private void kura$releaseBindsOnDisconnect(CallbackInfo ci) {
        if (Kura.Companion.getHasInit()) ModuleManager.INSTANCE.releaseAllBinds();
    }

    @Inject(method = "tick", at = @At("HEAD"))
    public void onTickHead(CallbackInfo ci) {
        TickEvent.Pre.INSTANCE.post();
    }

    @Inject(method = "resizeGui", at = @At("TAIL"))
    private void centerKuraScreens(CallbackInfo ci) {
        if (!Kura.Companion.getHasInit()) return;
        ClickGuiScreen.INSTANCE.resetUiComponentPositions();
        HudEditorScreen.INSTANCE.resetUiComponentPositions();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    public void onTickReturn(CallbackInfo ci) {
        TickEvent.Post.INSTANCE.post();
    }

    @Inject(method = "run", at = @At("RETURN"))
    public void shutdown(CallbackInfo info) {
        Kura.Companion.getLogger().warn("Saving Kura configuration please wait...");
        FileManager.saveAll();
        Kura.Companion.getLogger().warn("Configuration saved!");
    }

    @Inject(method = "runTick", at = @At("HEAD"))
    public void onRunTickHead(boolean renderLevel, CallbackInfo ci) {
        Profiler.get().push("kuraRunGameLoop");
        RunGameLoopEvent.Start.INSTANCE.post();
        RunGameLoopEvent.Tick.INSTANCE.post();
        Profiler.get().pop();
    }

    @Inject(method = "runTick", at = @At("RETURN"))
    public void onRunTickReturn(boolean renderLevel, CallbackInfo ci) {
        Profiler.get().push("kuraRunGameLoop");
        RunGameLoopEvent.Render.INSTANCE.post();
        RunGameLoopEvent.End.INSTANCE.post();
        Profiler.get().pop();
    }
}
