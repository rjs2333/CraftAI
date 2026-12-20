package craftai.live.mixin;

import craftai.live.LiveFixture;
import mekanism.api.recipes.cache.OneInputCachedRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = OneInputCachedRecipe.class, remap = false)
public abstract class RecipeCompletion {
    @Inject(method = "finishProcessing(I)V", at = @At(value = "INVOKE", target = "Lmekanism/api/recipes/outputs/IOutputHandler;handleOutput(Ljava/lang/Object;I)V", shift = At.Shift.AFTER))
    private void craftaiCompleted(int operations, CallbackInfo info) {
        var cache = (OneInputCachedRecipe<?, ?, ?>) (Object) this;
        LiveFixture.completed(cache.getRecipe(), operations);
    }
}
