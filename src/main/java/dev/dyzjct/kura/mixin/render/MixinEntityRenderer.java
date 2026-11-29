package dev.dyzjct.kura.mixin.render;

import dev.dyzjct.kura.event.events.render.RenderEntityEvent;
import dev.dyzjct.kura.module.modules.render.NameTags;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
public class MixinEntityRenderer {
    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void kura$beforeExtraction(Entity entity, EntityRenderState state, float partialTick, CallbackInfo info) {
        new RenderEntityEvent.Pre(entity, state, partialTick).post();
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void kura$afterExtraction(Entity entity, EntityRenderState state, float partialTick, CallbackInfo info) {
        if (entity instanceof Player && NameTags.INSTANCE.isEnabled()) {
            state.nameTag = null;
            state.nameTagAttachment = null;
        }
        new RenderEntityEvent.Post(entity, state, partialTick).post();
    }
}
