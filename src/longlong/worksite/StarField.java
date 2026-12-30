package longlong.worksite;

import com.dwinovo.numen.core.act.MenuOrigin;
import com.dwinovo.numen.entity.NumenPlayer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.RecipeCraftingHolder;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.items.SlotItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import net.neoforged.neoforge.items.wrapper.PlayerMainInvWrapper;
import net.neoforged.neoforgespi.language.IModInfo;
import static longlong.worksite.StarMachine.*;
import static longlong.worksite.StarStudio.*;

/**
 * Learn from the window the companion actually opened. No block IDs, fixed slots or mod classes.
 * Slot compatibility is a clue; only the machine's own recipe counter can certify a cook.
 */
final class StarField {
    private final NumenPlayer actor;
    private final AbstractContainerMenu menu;
    private final BlockEntity tile;
    private final String block;
    private final String version;
    private final List<Slot> ports;
    private Slot source;
    private Plan plan;

    private StarField(NumenPlayer actor, BlockEntity tile) {
        this.actor = actor;
        this.menu = actor.containerMenu;
        this.tile = tile;
        block = BuiltInRegistries.BLOCK.getKey(tile.getBlockState().getBlock()).toString();
        version = version(block);
        ports = menu.slots.stream().filter(s -> port(s, actor)).toList();
    }

    /** An inventory exposed by a Forge slot wrapper is still the companion's pack. */
    static boolean port(Slot slot, NumenPlayer actor) {
        if (!slot.isActive() || slot.container == actor.getInventory()) return false;
        if (slot instanceof SlotItemHandler h) {
            var items = h.getItemHandler();
            if (items instanceof InvWrapper inv && inv.getInv() == actor.getInventory()
                    || items instanceof PlayerMainInvWrapper bag && bag.getInventoryPlayer() == actor.getInventory())
                return false;
        }
        return true;
    }

    private static StarField current(ServerPlayer p, NumenPlayer actor) {
        if (!StarLab.enabled(p) || actor.containerMenu == actor.inventoryMenu || !MenuOrigin.known(actor)) return null;
        var pos = MenuOrigin.block(actor);
        if (!StarLab.reachable(p, pos) || actor.serverLevel() != p.serverLevel()
                || !actor.mayInteract(actor.serverLevel(), pos) || !actor.containerMenu.stillValid(actor)) return null;
        var tile = p.serverLevel().getBlockEntity(pos);
        return tile == null ? null : new StarField(actor, tile);
    }

    static String version(String id) {
        var key = ResourceLocation.tryParse(id);
        if (key == null) return "";
        var mod = ModList.get().getModContainerById(key.getNamespace()).orElse(null);
        if (mod == null) return "";
        try {
            var version = IModInfo.class.getMethod("getVersion").invoke(mod.getModInfo());
            return "menu:" + key.getNamespace() + "@" + version;
        } catch (ReflectiveOperationException failure) {
            Checkup.propagate(failure);
            return "";
        }
    }

    static StudioBench bench(ServerPlayer p, NumenPlayer actor) {
        var live = current(p, actor);
        if (live == null) return StudioBench.empty();
        var samples = new LinkedHashMap<String, ItemStack>();
        for (var s : actor.getInventory().items) if (!s.isEmpty()) samples.putIfAbsent(StarEvents.item(s), s);
        var formulas = new LinkedHashMap<String, StudioFormula>();
        var ports = new ArrayList<StudioPort>();
        var tag = live.counter(p);
        boolean counter = tag != null;
        for (var slot : live.ports) {
            var present = slot.getItem();
            var accepted = new LinkedHashSet<String>();
            for (var sample : samples.entrySet()) {
                if (!slot.mayPlace(sample.getValue())) continue;
                accepted.add(sample.getKey());
                if (counter) recipes(p, sample.getValue(), formulas);
            }
            if (counter && !present.isEmpty()) recipes(p, present, formulas);
            ports.add(new StudioPort(slot.index, StarEvents.item(present), present.getCount(), List.copyOf(accepted)));
        }
        var type = BuiltInRegistries.MENU.getKey(live.menu.getType());
        var pos = live.tile.getBlockPos();
        return new StudioBench(live.block, live.version, type == null ? "" : type.toString(),
                counter, List.copyOf(ports), List.copyOf(formulas.values()),
                List.of(pos.getX(), pos.getY(), pos.getZ()), live.front(),
                counter ? tag.getInt("CookTime") : -1, counter ? tag.getInt("CookTimeTotal") : -1,
                counter && tag.contains("BurnTime", Tag.TAG_ANY_NUMERIC) ? tag.getInt("BurnTime") : -1);
    }

    private String front() {
        var state = tile.getBlockState();
        return state.getOptionalValue(BlockStateProperties.HORIZONTAL_FACING)
                .or(() -> state.getOptionalValue(BlockStateProperties.FACING)).map(d -> d.getName()).orElse("none");
    }

    private static void recipes(ServerPlayer p, ItemStack sample, LinkedHashMap<String, StudioFormula> recipes) {
        var level = p.serverLevel();
        var ingredient = new SingleRecipeInput(sample.copyWithCount(1));
        for (var type : List.of(RecipeType.SMELTING, RecipeType.SMOKING, RecipeType.BLASTING)) {
            var match = level.getRecipeManager().getRecipeFor(type, ingredient, level).orElse(null);
            if (match == null || recipes.containsKey(match.id().toString())) continue;
            var output = match.value().assemble(ingredient, p.registryAccess());
            if (!output.isEmpty() && output.isItemEnabled(level.enabledFeatures()))
                recipes.put(match.id().toString(), new StudioFormula(match.id().toString(), StarEvents.item(sample), 1,
                        StarEvents.item(output), output.getCount(), match.value().getCookingTime()));
        }
    }

    private CompoundTag counter(ServerPlayer player) {
        if (!(tile instanceof RecipeCraftingHolder)) return null;
        var t = tile.saveWithoutMetadata(player.registryAccess());
        return t.contains("RecipesUsed", Tag.TAG_COMPOUND) && t.contains("CookTime", Tag.TAG_ANY_NUMERIC)
                && t.contains("CookTimeTotal", Tag.TAG_ANY_NUMERIC) ? t : null;
    }

    static String measure(ServerPlayer p, NumenPlayer actor, String recipe, String link) {
        var live = current(p, actor);
        if (live == null) return "open_window";
        var active = StarLab.session(p);
        if (active.busy()) return "busy";
        var key = ResourceLocation.tryParse(recipe);
        var holder = key == null ? null : p.serverLevel().getRecipeManager().byKey(key).orElse(null);
        if (holder == null || !(holder.value() instanceof AbstractCookingRecipe cook)) return "recipe";
        var now = live.counter(p);
        if (now == null || live.version.isEmpty()) return "no_counter";
        for (var slot : live.ports) {
            var stack = slot.getItem();
            if (stack.isEmpty() || !slot.mayPlace(stack)) continue;
            var input = new SingleRecipeInput(stack.copyWithCount(1));
            if (!cook.matches(input, p.serverLevel())) continue;
            if (live.source != null) return "several_inputs";
            var out = cook.assemble(input, p.registryAccess());
            if (out.isEmpty() || !out.isItemEnabled(p.level().enabledFeatures())) return "recipe";
            live.source = slot;
            live.plan = new Plan(holder, input.item(), out.copy(), now.getInt("CookTimeTotal"));
        }
        if (live.source == null) return "insert_input";
        var proof = new StarProof(live.tile, actor, live);
        if (proof.tick(p).equals("changed")) return "changed";
        active.link = link;
        active.proof = proof;
        return active.state = "watching";
    }

    Sample read(ServerPlayer p) {
        if (actor.containerMenu != menu || !menu.stillValid(actor) || !MenuOrigin.known(actor)
                || !tile.getBlockPos().equals(MenuOrigin.block(actor)) || !source.isActive()
                || actor.serverLevel() != p.serverLevel() || !actor.mayInteract(actor.serverLevel(), tile.getBlockPos()))
            return null;
        var tag = counter(p);
        if (tag == null) return null;
        ItemStack output = ItemStack.EMPTY;
        for (var slot : ports) {
            if (slot == source || !slot.isActive() || !ItemStack.isSameItemSameComponents(slot.getItem(), plan.output()))
                continue;
            if (!output.isEmpty()) return null;
            output = slot.getItem().copy();
        }
        var input = source.getItem().copy();
        return new Sample(block, front(), version, input, output, tag.getInt("CookTime"), tag.getInt("CookTimeTotal"),
                tag.getInt("BurnTime"), 1, "", plan, tag.getCompound("RecipesUsed").getInt(plan.id()));
    }
}
