package ourscraft.trial;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;

import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** Only the stack predicate is shared with the client. Give the server player raw ingredients, never products. */
final class JournalBookRecipes {
    static final String MOD = "longlong_worksite_observer";
    static final ResourceLocation GUIDE = id("world_guide");
    private static final ResourceLocation BOOK_ITEM = ResourceLocation.fromNamespaceAndPath("patchouli", "guide_book");
    private static final ResourceLocation BOOK_TYPE = ResourceLocation.fromNamespaceAndPath("patchouli", "book");

    private JournalBookRecipes() {}

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD, path);
    }

    static void checkEmptyStart(ServerPlayer player, boolean patchouli) {
        var inventory = player.getInventory();
        check(inventory.countItem(item(id("journal"))) == 0 && inventory.countItem(item(id("fish_marker"))) == 0,
                "the inventory button must not depend on either journal tool");
        if (patchouli) check(inventory.countItem(item(BOOK_ITEM)) == 0, "begin without a physical guide");
        var manager = player.serverLevel().getRecipeManager();
        check(manager.byKey(GUIDE).isPresent() == patchouli, "world_guide recipe disagrees with the scenario");
    }

    static void craftAll(ServerPlayer player, boolean patchouli) {
        craft(player, id("journal"), Items.BOOK, Items.FEATHER);
        craft(player, id("fish_marker"), Items.STICK, Items.FEATHER, Items.KELP);
        craft(player, id("fish_marker"), Items.SEAGRASS, Items.STICK, Items.FEATHER);
        if (patchouli) {
            craft(player, GUIDE, Items.BOOK, Items.TORCH, Items.RED_DYE);
        } else {
            check(player.serverLevel().getRecipeManager().byKey(GUIDE).isEmpty(),
                    "world_guide unexpectedly registered without Patchouli");
            log("recipe " + GUIDE + " absent without Patchouli");
        }
    }

    static boolean isGuide(ItemStack stack) {
        if (stack.getCount() != 1 || !stack.is(item(BOOK_ITEM))) return false;
        var type = BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(BOOK_TYPE)
                .orElseThrow(() -> new AssertionError("missing " + BOOK_TYPE));
        return GUIDE.equals(stack.get(type));
    }

    static void equipGuide(ServerPlayer player) {
        var bag = player.getInventory();
        var menu = player.inventoryMenu;
        check(bag.countItem(item(BOOK_ITEM)) == 1, "expected exactly one crafted guide");
        if (!isGuide(player.getMainHandItem())) {
            var source = menu.slots.stream().filter(slot -> slot.container == bag && isGuide(slot.getItem()))
                    .findFirst().orElseThrow(() -> new AssertionError("crafted guide missing from inventory"));
            menu.clicked(source.index, bag.selected, ClickType.SWAP, player);
            menu.broadcastChanges();
        }
        check(isGuide(player.getMainHandItem()) && bag.countItem(item(BOOK_ITEM)) == 1,
                "could not equip the crafted guide in the selected slot");
    }

    private static Item item(ResourceLocation id) {
        return BuiltInRegistries.ITEM.getOptional(id).orElseThrow(() -> new AssertionError("missing item " + id));
    }

    private static void craft(ServerPlayer player, ResourceLocation recipe, Item... ingredients) {
        var level = player.serverLevel();
        var manager = level.getRecipeManager();
        var menu = player.inventoryMenu;
        var grid = menu.getCraftSlots();
        var bag = player.getInventory();
        int output = menu.getResultSlotIndex();
        check(player.containerMenu == menu && grid.isEmpty() && menu.getCarried().isEmpty()
                && menu.getSlot(output).getItem().isEmpty(), recipe + ": need an idle survival inventory");

        // Check the winning recipe for these inputs, not just a registered ID or display icon.
        List<ItemStack> stacks = new ArrayList<>();
        for (Item ingredient : ingredients) stacks.add(new ItemStack(ingredient));
        var input = CraftingInput.of(2, ingredients.length == 2 ? 1 : 2, padded(stacks));
        var match = manager.getRecipeFor(RecipeType.CRAFTING, input, level)
                .orElseThrow(() -> new AssertionError("no live recipe for " + recipe + ": " + stacks));
        check(recipe.equals(match.id()), recipe + " shadowed by " + match.id());
        ItemStack result = match.value().assemble(input, level.registryAccess());
        Item product = item(recipe.equals(GUIDE) ? BOOK_ITEM : recipe);
        check(result.is(product) && result.getCount() == 1, recipe + ": wrong assembled output " + result);
        if (recipe.equals(GUIDE)) {
            check(isGuide(result), "guide recipe returned the wrong patchouli:book component");
        } else {
            check(ItemStack.matches(result, product.getDefaultInstance()), recipe + ": unexpected item components");
        }

        // Follow the same InventoryMenu path as the vanilla 2x2 result slot. The second
        // marker uses a different ingredient and order, and must add a second real item.
        int before = bag.countItem(product);
        for (int i = 0; i < ingredients.length; i++) {
            var raw = new ItemStack(ingredients[i]);
            int count = bag.countItem(ingredients[i]);
            check(bag.add(raw.copy()), recipe + ": cannot provide " + raw);
            int slot = bag.findSlotMatchingItem(raw);
            check(slot >= 0, recipe + ": cannot move " + raw + " to the grid");
            grid.setItem(i, bag.removeItem(slot, 1));
            check(bag.countItem(ingredients[i]) == count, recipe + ": unexpected ingredient balance");
        }
        check(ItemStack.matches(menu.getSlot(output).getItem(), result), recipe + ": menu and manager disagree");
        menu.clicked(output, 0, ClickType.QUICK_MOVE, player);
        menu.broadcastChanges();
        check(grid.isEmpty() && menu.getCarried().isEmpty() && menu.getSlot(output).getItem().isEmpty(),
                recipe + ": inputs or result left behind");
        check(bag.countItem(product) == before + 1 && bag.findSlotMatchingItem(result) >= 0,
                recipe + ": expected one matching product in the player's inventory");
        log("crafted " + recipe + " from " + stacks + " via InventoryMenu; total=" + (before + 1)
                + (recipe.equals(GUIDE) ? " patchouli:book=" + GUIDE : ""));
    }

    private static List<ItemStack> padded(List<ItemStack> stacks) {
        if (stacks.size() != 3) return stacks;
        return List.of(stacks.get(0), stacks.get(1), stacks.get(2), ItemStack.EMPTY);
    }
}
