package longlong.worksite;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.BlockEntity;
import static longlong.worksite.StarAltarMachine.Observation;

/** A live witness to the end of an energy cycle, separate from carrying or personally crafting a star. */
final class StarAltarWatch {
    private final BlockEntity controller;
    private final RecipeHolder<?> recipe;
    private Observation last;
    private long step;
    private long time;

    private StarAltarWatch(BlockEntity controller, RecipeHolder<?> recipe, Observation first, long time) {
        this.controller = controller;
        this.recipe = recipe;
        this.last = first;
        this.time = time;
    }

    Observation latest() { return last; }

    static StarAltarWatch begin(ServerPlayer p, BlockPos at) {
        if (!at.equals(OrdinaryDeliveryApi.aimed(p))) return null;
        var first = StarAltarMachine.aimed(p);
        if (!first.inProgress()) return null;
        var level = p.serverLevel();
        var machine = level.getBlockEntity(at);
        var recipe = level.getRecipeManager().byKey(ResourceLocation.parse(first.route())).orElse(null);
        return machine == null || recipe == null ? null : new StarAltarWatch(machine, recipe, first, level.getGameTime());
    }

    String tick(ServerPlayer p) {
        var level = p.serverLevel();
        long now = level.getGameTime();
        if (time == now) return "watching";
        var pos = controller.getBlockPos();
        if (now != time + 1 || controller.isRemoved() || controller.getLevel() != level || !level.hasChunkAt(pos)
                || level.getBlockEntity(pos) != controller || !pos.equals(OrdinaryDeliveryApi.aimed(p))
                || level.getRecipeManager().byKey(recipe.id()).orElse(null) != recipe) return "changed";
        var next = StarAltarMachine.aimed(p);
        if (!next.known()) return "changed";
        if (!next.inProgress()) return completed(last, next, step) ? "done" : "changed";
        if (!last.route().equals(next.route()) || next.recipeEnergy() != last.recipeEnergy()
                || last.outputStars() != next.outputStars() || last.usedEnergy() > next.usedEnergy()) return "changed";
        long gain = next.usedEnergy() - last.usedEnergy();
        if (gain > 0) step = gain;
        last = next;
        time = now;
        return gain == 0 ? "power" : "running";
    }

    static boolean completed(Observation before, Observation after, long step) {
        return before.inProgress() && step > 0 && before.recipeEnergy() - before.usedEnergy() <= step
                && after.known() && !after.inProgress() && after.outputStars() == before.outputStars() + 1;
    }
}
