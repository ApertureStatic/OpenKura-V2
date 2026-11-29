package dev.dyzjct.kura.mixin.block;

import dev.dyzjct.kura.module.modules.misc.FastWeb;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.WebBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WebBlock.class)
public class MixinBlockWeb {

    @Inject(method = "entityInside", at = @At("HEAD"), cancellable = true)
    public void onEntityCollidedWithBlock(BlockState state, Level world, BlockPos pos, Entity entity,
                                          InsideBlockEffectApplier effects, boolean precise, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (entity != mc.player || !FastWeb.INSTANCE.isEnabled()
                || (FastWeb.INSTANCE.getOnlySneak() && !mc.options.keyShift.isDown())) return;

        if (FastWeb.INSTANCE.getMode().getValue() == FastWeb.Mode.Ignore) {
            entity.resetFallDistance();
            ci.cancel();
        } else if (FastWeb.INSTANCE.getMode().getValue() == FastWeb.Mode.Custom) {
            entity.makeStuckInBlock(state, new Vec3(
                    FastWeb.INSTANCE.getXZSlow() / 100.0,
                    FastWeb.INSTANCE.getYSlow() / 100.0,
                    FastWeb.INSTANCE.getXZSlow() / 100.0
            ));
            ci.cancel();
        }
    }
}
