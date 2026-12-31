package longlong.worksite;

import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import static longlong.worksite.StarMachine.*;

/** Follow a single recipe on a single machine across consecutive native server ticks. */
final class StarProof {
    final BlockEntity tile;
    final BlockPos pos;
    final String actor;
    private final ServerPlayer observer;
    private final StarField window;
    private Sample prev;
    private Plan recipe;
    private int uses;
    private long time = Long.MIN_VALUE;
    private String state = "watching";

    StarProof(BlockEntity tile, String actor) {
        this(tile, actor, null);
    }

    StarProof(BlockEntity tile, String actor, ServerPlayer observer) {
        this(tile, actor, observer, null);
    }

    StarProof(BlockEntity tile, ServerPlayer observer, StarField window) {
        this(tile, "field", observer, window);
    }

    private StarProof(BlockEntity tile, String actor, ServerPlayer observer, StarField window) {
        this.tile = tile;
        this.pos = tile.getBlockPos().immutable();
        this.actor = actor;
        this.observer = observer;
        this.window = window;
    }

    String state() { return state; }
    Sample last() { return prev; }
    Plan plan() { return recipe; }

    String tick(ServerPlayer p) {
        if (state.equals("changed") || state.equals("done")) return state;
        var level = p.serverLevel();
        if (tile.isRemoved() || tile.getLevel() != level || !level.hasChunkAt(pos)
                || level.getBlockEntity(pos) != tile || !level.mayInteract(p, pos)
                || recipe != null && level.getRecipeManager().byKey(recipe.recipe().id()).orElse(null) != recipe.recipe())
            return state = "changed";
        Sample now = window == null ? StarLab.read(p, pos, observer == null ? p : observer) : window.read(p);
        if (now == null || prev != null && (!prev.front().equals(now.front()) || !prev.block().equals(now.block())
                || !prev.version().equals(now.version()))) return state = "changed";
        long tick = level.getGameTime();
        if (prev != null && tick == time) return state;
        if (prev != null && tick != time + 1) return state = "changed";

        if (recipe != null) {
            if (now.plan() != null && (now.plan().recipe() != recipe.recipe()
                    || !now.plan().chemical().equals(recipe.chemical())
                    || !ItemStack.matches(now.plan().output(), recipe.output()) || !ItemStack.matches(now.plan().input(), recipe.input())))
                return state = "changed";
            int afterUses = uses(p, now);
            if (finished(prev, now, recipe, uses, afterUses)) {
                prev = now;
                return state = "done";
            }
            // An external insertion, extraction or recipe replacement breaks the causal chain.
            if (!ItemStack.matches(prev.input(), now.input()) || !ItemStack.matches(prev.output(), now.output())
                    || afterUses != uses) return state = "changed";
        } else if (prev != null && !ItemStack.matches(prev.output(), now.output())) {
            return state = "changed";
        } else if (now.plan() != null) {
            recipe = now.plan();
            uses = uses(p, now);
        }
        time = tick;
        prev = now;
        if (recipe == null) return state = now.input().isEmpty() ? "empty" : "recipe";
        if (!room(now.output(), recipe.output())) return state = "full";
        if (now.energy() < now.perTick() || now.energy() == 0) {
            if (tile instanceof AbstractFurnaceBlockEntity || window != null) return state = "fuel";
            return state = "power";
        }
        return state = "running";
    }

    private int uses(ServerPlayer p, Sample sample) {
        return tile instanceof AbstractFurnaceBlockEntity kiln ? StarCook.uses(p, kiln, recipe) : sample.completions();
    }

    static boolean room(ItemStack slot, ItemStack add) {
        return slot.isEmpty() || ItemStack.isSameItemSameComponents(slot, add)
                && slot.getCount() + add.getCount() <= slot.getMaxStackSize();
    }

    static boolean finished(Sample before, Sample after, Plan recipe, int oldUses, int newUses) {
        if (before == null || before.duration() < 2 || before.progress() != before.duration() - 1
                || after.progress() != 0 || !ItemStack.isSameItemSameComponents(before.input(), recipe.input())
                || !room(before.output(), recipe.output())) return false;
        int rest = before.input().getCount() - recipe.input().getCount();
        if (rest < 0 || after.input().getCount() != rest
                || rest != 0 && !ItemStack.isSameItemSameComponents(before.input(), after.input())
                || !ItemStack.isSameItemSameComponents(after.output(), recipe.output())
                || before.output().getCount() + recipe.output().getCount() != after.output().getCount()) return false;
        if (oldUses >= 0) return newUses == (long)oldUses + 1;
        return newUses < 0 && before.energy() >= before.perTick() && before.perTick() > 0;
    }

    /** A changed recipe under the same ID deserves a new lesson, even when the station did not move. */
    static String signature(ServerPlayer p, Plan recipe, String version) {
        return revision(p, recipe.recipe(), version) + "\n" + recipe.ticks() + ":" + recipe.chemical()
                + recipe.input().save(p.registryAccess())
                + ">" + recipe.output().save(p.registryAccess());
    }

    // Recipe serialization records tag names, not their members. Test the actual stack
    // saved with the batch, independently of which alternatives are in today's bag.
    static boolean stillApplies(ServerPlayer p, RecipeHolder<?> active, StarBook.Lesson row) {
        String revision = revision(p, active, row.version());
        String prefix = revision + "\n" + row.ticks() + ":";
        if (revision.isEmpty() || !row.signature().startsWith(prefix)) return false;
        // Chemical registry IDs cannot contain '{'. Non-infusing plans retain their old format.
        int start = row.signature().indexOf('{', prefix.length());
        if (start < 0) return false;
        String chemical = row.signature().substring(prefix.length(), start);
        var reader = new StringReader(row.signature());
        reader.setCursor(start);
        try {
            // Read one SNBT compound: a component string can itself contain the '>' separator.
            var tag = new TagParser(reader).readStruct();
            if (!reader.canRead() || reader.read() != '>') return false;
            var input = ItemStack.parse(p.registryAccess(), tag).orElse(ItemStack.EMPTY);
            if (input.isEmpty() || !StarEvents.item(input).equals(row.input())
                    || !input.isItemEnabled(p.serverLevel().enabledFeatures())) return false;
            if (active.value() instanceof AbstractCookingRecipe cook)
                return cook.matches(new SingleRecipeInput(input), p.serverLevel());
            return StarMetalRecipes.acceptsInput(active, input, chemical);
        } catch (CommandSyntaxException badStack) {
            return false;
        }
    }

    private static String revision(ServerPlayer p, RecipeHolder<?> recipe, String version) {
        var ops = p.registryAccess().createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE);
        return net.minecraft.world.item.crafting.Recipe.CODEC.encodeStart(ops, recipe.value())
                .result().map(json -> version + ":" + json).orElse("");
    }
}
