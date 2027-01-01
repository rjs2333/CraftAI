package longlong.worksite;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import static longlong.worksite.StarMetal.*;

/** A recipe suggestion can use a representative of an ingredient. A running plan cannot. */
final class StarMetalRecipes {
    private StarMetalRecipes() {}
    // Within each source group prefer stored chemical, then a convertible item, then a missing reagent.
    private static final int FROM_BAG = 3, FROM_CHEMICAL_ONLY = 6;
    private static final Comparator<Choice> ORDER = Comparator.comparingInt(Choice::rank).thenComparing(c -> c.plan().id());

    record Choice(StarMachine.Plan plan, boolean selected, int rank, String requirement) {}
    private record Reagent(Object stack, String source) {}

    static Choice current(ServerPlayer owner, Station machine, Player actor) throws ReflectiveOperationException {
        var selected = machine.input().isEmpty() ? null : selected(machine);
        if (selected == null && machine.chemical() == null) return null;
        var recipes = recipes(owner, machine.device());
        if (selected != null) {
            for (var holder : recipes) {
                if (holder.value() == selected) return choice(owner, machine, holder, true, List.of(), List.of());
            }
            return null; // A stale machine cache is not the world's current recipe.
        }
        // An idle infuser can still explain a feed pair from the actor's bag. A suggestion never
        // becomes a running plan, and a chemical alone does not pick one arbitrary item to teach.
        var held = inventory(actor);
        var reagents = reagents(owner, machine, held);
        Choice best = null;
        for (var holder : recipes) {
            var option = choice(owner, machine, holder, false, held, reagents);
            if (option == null || option.rank() >= FROM_CHEMICAL_ONLY) continue;
            if (best == null || ORDER.compare(option, best) < 0) best = option;
        }
        return best;
    }

    static List<Choice> options(ServerPlayer owner, Station machine, Player actor) throws ReflectiveOperationException {
        var selected = machine.input().isEmpty() ? null : selected(machine);
        var held = inventory(actor);
        var reagents = reagents(owner, machine, held);
        var options = new ArrayList<Choice>();
        for (var holder : recipes(owner, machine.device())) {
            var option = choice(owner, machine, holder, holder.value() == selected, held, reagents);
            if (option != null) options.add(option);
        }
        options.sort(ORDER);
        return options;
    }

    private static List<ItemStack> inventory(Player actor) {
        var held = new ArrayList<ItemStack>();
        var hand = actor.getMainHandItem();
        if (!hand.isEmpty()) held.add(hand.copy());
        for (var stack : actor.getInventory().items) {
            if (!stack.isEmpty() && stack != hand) held.add(stack.copy());
        }
        return held;
    }

    private static Object selected(Station machine) throws ReflectiveOperationException {
        return machine.tile().getClass().getMethod("getRecipe", int.class).invoke(machine.tile(), 0);
    }

    @SuppressWarnings("unchecked")
    private static List<? extends RecipeHolder<?>> recipes(ServerPlayer owner, Device device) {
        var key = ResourceLocation.parse(device.type);
        var type = (RecipeType<Recipe<RecipeInput>>) BuiltInRegistries.RECIPE_TYPE.get(key);
        return type == null ? List.of() : owner.serverLevel().getRecipeManager().getAllRecipesFor(type);
    }

    private static List<Reagent> reagents(ServerPlayer owner, Station machine, List<ItemStack> held)
            throws ReflectiveOperationException {
        if (machine.chemical() == null) return List.of();
        var convert = api("common.inventory.slot.chemical.ChemicalInventorySlot")
                .getMethod("getPotentialConversion", Level.class, ItemStack.class);
        var sources = new ArrayList<ItemStack>();
        if (!machine.extra().isEmpty()) sources.add(machine.extra());
        sources.addAll(held);
        var options = new ArrayList<Reagent>();
        for (var stack : sources) {
            if (stack.isEmpty()) continue;
            var result = convert.invoke(null, owner.serverLevel(), stack.copy());
            if (amount(result) > 0) options.add(new Reagent(result, item(stack)));
        }
        return options;
    }

    static boolean acceptsInput(RecipeHolder<?> holder, ItemStack stack, String chemical) {
        var recipe = holder.value();
        for (var device : Device.values()) {
            if (!device.recipe.equals(recipe.getClass().getName())) continue;
            try {
                boolean infusing = device == Device.INFUSER;
                var ingredient = itemInput(recipe, infusing);
                if (!(boolean) ingredient.getClass().getMethod("test", ItemStack.class).invoke(ingredient, stack)) return false;
                if (!infusing) return chemical.isEmpty();

                // Earlier infuser lessons did not identify the chemical. Do not guess from today's tag.
                if (chemical.isEmpty()) return false;
                var key = ResourceLocation.tryParse(chemical);
                if (key == null) return false;
                var registry = (Registry<?>) api("api.MekanismAPI").getField("CHEMICAL_REGISTRY").get(null);
                var saved = registry.getHolder(key).orElse(null);
                var gas = recipe.getClass().getMethod("getChemicalInput").invoke(recipe);
                return saved != null && (boolean) gas.getClass().getMethod("testType", Holder.class).invoke(gas, saved);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
                Checkup.propagate(failure);
                return false;
            }
        }
        return false;
    }

    private static Object itemInput(Recipe<?> recipe, boolean infusing) throws ReflectiveOperationException {
        return recipe.getClass().getMethod(infusing ? "getItemInput" : "getInput").invoke(recipe);
    }

    private static Choice choice(ServerPlayer owner, Station machine, RecipeHolder<?> holder, boolean selected,
                                 List<ItemStack> held, List<Reagent> reagents) throws ReflectiveOperationException {
        var recipe = holder.value();
        var type = recipe.getClass();
        if (!type.getName().equals(machine.device().recipe)) return null;
        boolean infusing = machine.chemical() != null;
        var ingredient = itemInput(recipe, infusing);
        var accepts = ingredient.getClass().getMethod("testType", ItemStack.class);
        var raw = machine.input();
        int rank = 0;
        if (raw.isEmpty() || !(boolean) accepts.invoke(ingredient, raw)) {
            if (selected) return null;
            raw = ItemStack.EMPTY;
            for (var stack : held) {
                if ((boolean) accepts.invoke(ingredient, stack)) { raw = stack; break; }
            }
            rank = raw.isEmpty() ? FROM_CHEMICAL_ONLY : FROM_BAG;
            if (raw.isEmpty() && !infusing) return null;
        }

        Object gas = null;
        String requirement = "";
        if (infusing) {
            var chemical = type.getMethod("getChemicalInput").invoke(recipe);
            var stackType = api("api.chemical.ChemicalStack");
            var matches = chemical.getClass().getMethod("testType", stackType);
            String source = "";
            long stored = 0;
            if (amount(machine.chemical()) > 0 && (boolean) matches.invoke(chemical, machine.chemical())) {
                gas = machine.chemical();
                stored = amount(gas);
            } else if (!selected) {
                for (var reagent : reagents) {
                    if (!(boolean) matches.invoke(chemical, reagent.stack())) continue;
                    gas = reagent.stack();
                    source = reagent.source();
                    rank += 1;
                    break;
                }
                if (gas == null && !raw.isEmpty()) {
                    gas = example(chemical);
                    rank += 2;
                }
            }
            if (gas == null) return null;
            long need = (long) chemical.getClass().getMethod("getNeededAmount", stackType).invoke(chemical, gas);
            if (need <= 0 || selected && stored < need) return null;
            gas = stackType.getMethod("copyWithAmount", long.class).invoke(gas, need);
            boolean continuous = (boolean) type.getMethod("perTickUsage").invoke(recipe);
            boolean zh = chinese(owner);
            requirement = (continuous ? (zh ? "持续用料：" : "Continuous use: ") : (zh ? "每批需要：" : "Per batch: "))
                    + chemicalId(gas) + " ×" + need;
            if (stored < need) requirement += (zh ? "，还差 " : ", short by ") + (need - stored);
            if (!source.isEmpty()) requirement += (zh ? "，辅料槽可用 " : "; feed the extra slot with ") + source;
            if (raw.isEmpty() && example(ingredient) instanceof ItemStack sample) raw = sample;
        }
        if (raw.isEmpty()) return null;
        long quantity = (long) ingredient.getClass().getMethod("getNeededAmount", ItemStack.class).invoke(ingredient, raw);
        if (quantity <= 0 || quantity > Integer.MAX_VALUE || selected && quantity > raw.getCount()) return null;
        var consumed = raw.copyWithCount((int) quantity);
        ItemStack result;
        if (infusing) {
            var stackType = api("api.chemical.ChemicalStack");
            if (!(boolean) type.getMethod("test", ItemStack.class, stackType).invoke(recipe, consumed, gas)) return null;
            result = (ItemStack) type.getMethod("getOutput", ItemStack.class, stackType).invoke(recipe, consumed, gas);
        } else {
            if (!(boolean) type.getMethod("test", ItemStack.class).invoke(recipe, consumed)) return null;
            result = (ItemStack) type.getMethod("getOutput", ItemStack.class).invoke(recipe, consumed);
        }
        if (result.isEmpty() || !result.isItemEnabled(owner.serverLevel().enabledFeatures())
                || owner.serverLevel().getRecipeManager().byKey(holder.id()).orElse(null) != holder) return null;
        var plan = new StarMachine.Plan(holder, consumed, result.copy(), machine.meters().required(),
                infusing ? chemicalId(gas) : "");
        return new Choice(plan, selected, selected ? -1 : rank, requirement);
    }

    private static Object example(Object ingredient) throws ReflectiveOperationException {
        var options = (List<?>) ingredient.getClass().getMethod("getRepresentations").invoke(ingredient);
        return options.isEmpty() ? null : options.getFirst();
    }

    private static long amount(Object gas) throws ReflectiveOperationException {
        return (long) gas.getClass().getMethod("getAmount").invoke(gas);
    }

    private static String chemicalId(Object gas) throws ReflectiveOperationException {
        return gas.getClass().getMethod("getTypeRegistryName").invoke(gas).toString();
    }

    private static String item(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static boolean chinese(ServerPlayer owner) {
        return owner.clientInformation().language().startsWith("zh");
    }

    static String supply(ServerPlayer owner, Station machine, Choice choice) throws ReflectiveOperationException {
        var gas = machine.chemical();
        if (gas == null) return "";
        long stored = amount(gas);
        boolean zh = chinese(owner);
        String description = stored == 0 ? (zh ? "灌注槽为空" : "Infusion tank empty")
                : (zh ? "灌注槽：" : "Infusion tank: ") + chemicalId(gas) + " ×" + stored;
        if (!machine.extra().isEmpty())
            description += (zh ? "；辅料槽：" : "; extra slot: ") + item(machine.extra()) + " ×" + machine.extra().getCount();
        return choice == null ? description : description + (zh ? "；做 " : "; for ")
                + item(choice.plan().output()) + (zh ? " " : ": ") + choice.requirement();
    }
}
