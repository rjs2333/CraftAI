package longlong.worksite;

import java.lang.ref.WeakReference;
import longlong.worksite.FactoryChallengeRound.Furnace;
import longlong.worksite.FactoryChallengeStation.Gauge;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import static longlong.worksite.FactoryChallengeStation.plain;
import static longlong.worksite.SkillNotebook.*;
import static longlong.worksite.SkillNotebookData.*;

/** One explicit sided delivery, then a separate aimed read. Never ticks machines or holds chunks open. */
record SkillCardExam(int page, WeakReference<ServerPlayer> actor, Face face, WeakReference<FurnaceBlockEntity> kiln,
                     RecipeHolder<SmeltingRecipe> recipe, int uses, long start) {
    private static final int LIMIT_TICKS = 1200;
    enum Outcome { WAIT, DONE, INVALID }

    boolean active(ServerPlayer player) {
        long age = player.serverLevel().getGameTime() - start;
        return player == actor.get() && age >= 0 && age <= LIMIT_TICKS && kiln.get() != null;
    }

    static RecipeHolder<SmeltingRecipe> recipe(ServerPlayer owner) {
        var level = owner.serverLevel();
        var input = new SingleRecipeInput(new ItemStack(Items.COBBLESTONE));
        var recipe = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, input, level).orElse(null);
        return recipe != null && recipe.value().getClass() == SmeltingRecipe.class
                && recipe.id().toString().equals("minecraft:stone") && recipe.value().getCookingTime() == 200
                && plain(recipe.value().assemble(input, level.registryAccess()), Items.STONE) == 1 ? recipe : null;
    }

    // The caller has just checked this exact hit with SkillNotebookTarget on the same server thread.
    private static FurnaceBlockEntity kiln(ServerPlayer owner, Face face) {
        var pos = BlockPos.of(face.site().pos());
        var chunk = owner.serverLevel().getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        return chunk != null && chunk.getBlockEntities().get(pos) instanceof FurnaceBlockEntity furnace ? furnace : null;
    }

    static boolean cold(Furnace f) {
        return f.cobble() == 1 && f.stone() == 0 && !f.glass() && !f.lit() && f.emptyFuel() && f.progress() == 0
                && f.used() >= 0 && f.used() < Integer.MAX_VALUE;
    }

    /** Use the vanilla sided path, not setItem. Only debit the owner's plain coal after actual acceptance. */
    static boolean insert(FurnaceBlockEntity tile, Direction side, ItemStack hand) {
        if (!side.getAxis().isHorizontal() || plain(hand, Items.COAL) < 1 || !tile.getItem(1).isEmpty()
                || !tile.canPlaceItemThroughFace(1, hand, side)) return false;
        var remainder = HopperBlockEntity.addItem(null, tile, hand.copyWithCount(1), side);
        if (!remainder.isEmpty()) return false;
        hand.shrink(1);
        return true;
    }

    static Outcome outcome(int before, long elapsed, Furnace f) {
        if (elapsed < 0 || elapsed > LIMIT_TICKS || f.glass() || f.progress() < 0 || f.progress() >= 200)
            return Outcome.INVALID;
        if (f.cobble() == 0 && f.stone() == 1 && f.progress() == 0 && f.lit() && f.emptyFuel()
                && elapsed >= 200 && f.used() == before + 1) return Outcome.DONE;
        if (f.cobble() == 1 && f.stone() == 0 && f.used() == before
                && (f.lit() && f.emptyFuel() || !f.lit() && f.coal() && f.progress() == 0)) return Outcome.WAIT;
        return Outcome.INVALID;
    }

    static int run(CommandSourceStack source, SkillNotebookData book, Page page, Action action) {
        var owner = source.getPlayer();
        int number = page.number();
        if (!book.pending(owner)) book.exam = null;
        if (action == Action.CANCEL) {
            if (book.exam == null || book.exam.page != number) return fail(source, "skillcard.no_trial", number);
            book.exam = null;
            return say(source, "skillcard.cancelled", number);
        }
        if (page.card() == null || !page.card().smelting()) return fail(source, "skillcard.only_fuel");
        if (!WorkshopConfig.enabled(Feature.RECIPES) || !WorkshopConfig.enabled(Feature.INVENTORY)
                || !WorkshopConfig.enabled(Feature.COOPERATION)) return fail(source, "skillcard.disabled");
        if (action == Action.FINISH) {
            if (book.exam == null || book.exam.page != number) return fail(source, "skillcard.no_trial", number);
        } else if (book.exam != null) return fail(source, "skillcard.busy", book.exam.page);

        var demo = page.demo().face();
        var now = SkillNotebookTarget.aimed(owner, page.task(), demo.block(), null);
        if (now == null) return fail(source, "skill.unknown", demo.block());
        var face = now.face();
        if (!demo.side().equals(face.side())) return fail(source, "skillcard.sight", side(demo), number);
        if (now.access() != Access.READY || !page.evidence().sameEnvironment(page, face)) {
            book.review(page, now);
            return fail(source, "skillcard.mismatch", number);
        }
        if (!page.exceptions().isEmpty()) return fail(source, "skillcard.exceptions", number);
        var furnace = kiln(owner, face);
        if (furnace == null) return fail(source, "skill.unknown", demo.block());
        var current = recipe(owner);
        if (current == null) {
            book.invalidate(page);
            return fail(source, "skillcard.recipe");
        }
        try {
            var live = new Gauge(furnace, current.id()).read();
            if (action == Action.FINISH) return book.exam.finish(source, book, page, face, furnace, current, live);
            if (action == Action.DEMO) {
                if (!face.equals(demo)) return fail(source, "skillcard.demo_site", number);
                if (page.evidence().demonstrated()) return fail(source, "skillcard.already", number);
            } else {
                if (!page.evidence().demonstrated()) return fail(source, "skillcard.need_demo", number);
                if (face.site().equals(demo.site()) || page.evidence().supports().stream()
                        .anyMatch(old -> old.site().equals(face.site()))) return fail(source, "skillcard.repeat", number);
                if (page.verified() || page.evidence().supports().size() == 2 && face.front().equals(demo.front()))
                    return fail(source, "skillcard.enough", number);
            }
            if (!cold(live)) return fail(source, "skillcard.cold");
            if (!owner.mayBuild() || owner.isUsingItem() || owner.containerMenu != owner.inventoryMenu
                    || !insert(furnace, Direction.byName(face.direction()), owner.getMainHandItem()))
                return fail(source, "skillcard.hand");
            owner.getInventory().setChanged();
            if (plain(furnace.getItem(1), Items.COAL) != 1) return fail(source, "skillcard.unconfirmed");
            book.select(page);
            book.exam = new SkillCardExam(number, new WeakReference<>(owner), face, new WeakReference<>(furnace),
                    current, live.used(), owner.serverLevel().getGameTime());
            book.preview = null;
            return say(source, "skillcard.started", side(face), direction(face.direction()), number);
        } catch (ReflectiveOperationException | SecurityException unavailable) {
            return fail(source, "skillcard.unreadable");
        }
    }

    private int finish(CommandSourceStack source, SkillNotebookData book, Page lesson, Face seen,
                       FurnaceBlockEntity furnace, RecipeHolder<SmeltingRecipe> current, Furnace live) {
        if (!face.site().equals(seen.site())) return fail(source, "skillcard.return", page);
        if (!face.equals(seen) || kiln.get() != furnace || recipe != current) {
            book.invalidate(lesson);
            return fail(source, "skillcard.changed", page);
        }
        long elapsed = source.getPlayer().serverLevel().getGameTime() - start;
        var outcome = outcome(uses, elapsed, live);
        if (outcome == Outcome.WAIT) return fail(source, "skillcard.wait", page);
        book.exam = null;
        if (outcome != Outcome.DONE) return fail(source, "skillcard.invalid", page);
        var updated = book.completed(lesson, seen);
        if (!lesson.evidence().demonstrated() && updated.evidence().demonstrated())
            StarEvents.emit(source.getPlayer(), "skill", "demo", 1);
        else if (!lesson.verified() && updated.verified())
            StarEvents.emit(source.getPlayer(), "skill", "exam", 1);
        say(source, face.equals(lesson.demo().face()) ? "skillcard.shown" : "skillcard.smelted",
                page, side(face), direction(face.direction()));
        return SkillCardCommands.progress(source, book, updated);
    }
}
