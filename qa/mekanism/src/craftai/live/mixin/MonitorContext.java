package craftai.live.mixin;

import craftai.live.LiveFixture;
import mekanism.common.recipe.lookup.IRecipeLookupHandler;
import mekanism.common.recipe.lookup.monitor.RecipeCacheLookupMonitor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = RecipeCacheLookupMonitor.class, remap = false)
public abstract class MonitorContext {
    @Shadow @Final private IRecipeLookupHandler<?> handler;

    @Inject(method = "updateAndProcess()Z", at = @At("HEAD"))
    private void craftaiEnter(CallbackInfoReturnable<Boolean> result) {
        LiveFixture.enterMonitor(handler);
    }

    @Inject(method = "updateAndProcess()Z", at = @At("RETURN"))
    private void craftaiExit(CallbackInfoReturnable<Boolean> result) {
        LiveFixture.exitMonitor(handler);
    }
}
