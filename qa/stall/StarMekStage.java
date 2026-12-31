package ourscraft.trial;

import java.lang.reflect.Method;
import java.util.List;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;
import static ourscraft.trial.Trial.*;

/** Only raw ingredients and power are supplied. Every intermediate is extracted from a running machine. */
final class StarMekStage implements Stage {
    private static final String INFUSER = "mekanism:metallurgic_infuser";
    private static final String CHAMBER = "mekanism:enrichment_chamber";
    private static final String ENRICHED = "mekanism:enriched_iron";
    private static final String STEEL = "mekanism:dust_steel";
    private static final String ROOT = "longlong.worksite.";
    private int phase, since, ironSlot, coalSlot;
    private Machine first, second, chamber;
    private String ironRecipe, dustRecipe, version;
    private ItemStack firstIron, secondIron, firstDust, steel;
    private FurnaceBlockEntity kiln;
    private boolean running;

    @Override public boolean tick(ServerPlayer p, BlockPos base, Villager customer, int tick) throws Exception {
        check(tick < 2500 && tick - since < 450, "starsmek timeout phase=" + phase + " state=" + status(p));
        var level = p.serverLevel();
        var a = base.offset(-4, 0, 5);
        var b = base.offset(3, 0, 5);
        var c = base.offset(5, 0, -4);
        var oven = base.offset(-3, 0, -4);
        switch (phase) {
            case 0 -> {
                check(!p.isCreative() && !p.hasPermissions(2) && !p.isSpectator(), "survival input fixture");
                var mod = ModList.get().getModContainerById("mekanism").orElseThrow();
                version = IModInfo.class.getMethod("getVersion").invoke(mod.getModInfo()).toString();
                check(version.equals("10.7.14") || version.equals("10.7.19"), "Mekanism FML version");
                stand(p, a.south(3));
            }
            case 1 -> {
                place(p, a, INFUSER);
                stand(p, b.west(3));
            }
            case 2 -> {
                place(p, b, INFUSER);
                stand(p, c.south(3));
            }
            case 3 -> {
                place(p, c, CHAMBER);
                stand(p, base);
                check(level.isEmptyBlock(oven) && level.setBlockAndUpdate(oven, Blocks.FURNACE.defaultBlockState()),
                        "empty furnace site");
                kiln = (FurnaceBlockEntity) level.getBlockEntity(oven);
            }
            case 4 -> {
                first = new Machine(p, a, INFUSER, "south", version);
                second = new Machine(p, b, INFUSER, "west", version);
                chamber = new Machine(p, c, CHAMBER, "south", version);
                ironSlot = supply(p, Items.IRON_INGOT, 2);
                coalSlot = supply(p, Items.COAL, 5);
                check(first.offers(p, Items.IRON_INGOT, ENRICHED), "inventory iron plus convertible coal suggests enriched iron");
                var guide = StarLabStage.guide(p, a, ENRICHED);
                var formula = guide.getAsJsonArray("recipes").get(0).getAsJsonObject();
                check(guide.get("block").getAsString().equals(INFUSER) && guide.get("version").getAsString().equals(version)
                        && formula.get("input").getAsString().equals("minecraft:iron_ingot")
                        && formula.get("requirement").getAsString().contains("mekanism:carbon")
                        && guide.getAsJsonArray("observed").size() == 0, "guide must distinguish suggestion from evidence");
                check(value(sample(p, a), "plan") == null && first.input().isEmpty() && first.output().isEmpty(),
                        "an available recipe is not an active machine");
                first.feed("chemical.ChemicalInventorySlot", take(p, coalSlot, Items.COAL, 2));
                second.feed("chemical.ChemicalInventorySlot", take(p, coalSlot, Items.COAL, 2));
            }
            case 5 -> {
                if (first.carbon() != 20 || second.carbon() != 20) return false;
                check(first.offers(p, item(ENRICHED), STEEL), "stored carbon exposes a second live recipe");
                first.feed("InputInventorySlot", take(p, ironSlot, Items.IRON_INGOT, 1));
                second.feed("InputInventorySlot", take(p, ironSlot, Items.IRON_INGOT, 1));
                ironRecipe = first.plan(p, Items.IRON_INGOT, ENRICHED, 1);
                check(ironRecipe.equals(second.plan(p, Items.IRON_INGOT, ENRICHED, 1)), "same recipe on rotated infuser");
                watch(p, a);
                first.pulse(25); // A finite external input; no charge setters or forced progress.
            }
            case 6 -> {
                String state = status(p);
                if (state.equals("running") && first.progress() > 0) running = true;
                check(!state.equals("done") && !state.equals("changed"), "outage must not credit a batch");
                if (!state.equals("power") || tick - since < 36) return false;
                check(running && first.energy() == 0 && first.input().getCount() == 1 && first.output().isEmpty(),
                        "real progress followed by an unpowered, unfinished batch");
                log("starsmek power: 25 powered ticks then " + first.progress() + " stalled, ingot intact, no output");
                check(StarLabStage.guide(p, a, ENRICHED).getAsJsonArray("observed").size() == 0,
                        "no guide credit during outage");
                first.charge();
                running = false;
            }
            case 7 -> {
                if (!finished(p)) return false;
                check(!mastered(p, ironRecipe), "one machine is not mastery");
                firstIron = first.collect(p, ENRICHED, 1);
                check(first.carbon() == 10, "one real batch used ten carbon");
                watch(p, b);
            }
            case 8 -> {
                if (!status(p).equals("power")) return false;
                // Transfer the *same* result from A to B's output using the native producer slot.
                // B is unpowered and still has its iron. This must invalidate the pending witness.
                second.insert("OutputInventorySlot", firstIron, "INTERNAL");
                firstIron = ItemStack.EMPTY;
            }
            case 9 -> {
                check(!status(p).equals("done") && !mastered(p, ironRecipe), "external result earned credit");
                if (!status(p).equals("changed")) return false;
                check(second.input().getCount() == 1 && second.progress() == 0 && second.carbon() == 20,
                        "foreign output did not consume anything");
                check(StarLabStage.guide(p, b, ENRICHED).getAsJsonArray("observed").get(0).getAsJsonObject()
                        .get("batches").getAsInt() == 1, "foreign output must not increase guide credit");
                firstIron = second.takeOutput(ENRICHED, 1);
                log("starsmek foreign output: genuine result moved from A to idle B, changed, no mastery");
                watch(p, b);
                second.charge();
            }
            case 10 -> {
                if (!finished(p)) return false;
                check(mastered(p, ironRecipe) && second.carbon() == 10, "south/west independent iron batches");
                check(StarLabStage.guide(p, a, ENRICHED).getAsJsonArray("observed").get(0).getAsJsonObject()
                        .get("rotated").getAsBoolean(), "guide must recognize independent rotated repeat");
                check(StarLabStage.guide(p, a, STEEL).getAsJsonArray("observed").size() == 0,
                        "enriched iron is not steel dust");
                secondIron = second.collect(p, ENRICHED, 1);
                first.feed("InputInventorySlot", firstIron);
                firstIron = ItemStack.EMPTY;
                dustRecipe = first.plan(p, item(ENRICHED), STEEL, 1);
                check(!dustRecipe.equals(ironRecipe), "steel dust has its own recipe");
                watch(p, a);
                first.charge();
            }
            case 11 -> {
                if (!finished(p)) return false;
                check(first.carbon() == 0 && !mastered(p, dustRecipe), "second process needs its own transfer");
                firstDust = first.collect(p, STEEL, 1);
                second.feed("InputInventorySlot", secondIron);
                secondIron = ItemStack.EMPTY;
                check(second.plan(p, item(ENRICHED), STEEL, 1).equals(dustRecipe), "same dust recipe after rotation");
                watch(p, b);
                second.charge();
            }
            case 12 -> {
                if (!finished(p)) return false;
                check(second.carbon() == 0 && mastered(p, dustRecipe), "second steel process mastered independently");
                var dust = second.collect(p, STEEL, 1);
                var raw = new SingleRecipeInput(dust.copy());
                var recipe = level.getRecipeManager().getRecipeFor(RecipeType.SMELTING, raw, level).orElseThrow();
                steel = recipe.value().assemble(raw, level.registryAccess());
                check(steel.getCount() == 1 && steel.is(TagKey.create(Registries.ITEM, ResourceLocation.parse("c:ingots/steel"))),
                        "current furnace recipe must produce one steel ingot");
                check(HopperBlockEntity.addItem(null, kiln, firstDust, Direction.UP).isEmpty()
                        && HopperBlockEntity.addItem(null, kiln, dust, Direction.UP).isEmpty()
                        && HopperBlockEntity.addItem(null, kiln, take(p, coalSlot, Items.COAL, 1), Direction.NORTH).isEmpty(),
                        "both real steel dust and one coal accepted");
                firstDust = ItemStack.EMPTY;
                check(kiln.getItem(0).getCount() == 2 && kiln.getItem(2).isEmpty(), "new furnace baseline");
                log("starsmek mastered " + ironRecipe + " and " + dustRecipe + "; smelting via " + recipe.id());
                watch(p, oven);
            }
            case 13, 14 -> {
                if (!finished(p)) return false;
                int made = phase - 12;
                check(kiln.getItem(0).getCount() == 2 - made && kiln.getItem(2).getCount() == made
                        && ItemStack.isSameItemSameComponents(kiln.getItem(2), steel), "new steel output and consumed dust");
                if (made == 1) watch(p, oven);
                else {
                    log("starsmek kiln: two native completions -> 2 " + BuiltInRegistries.ITEM.getKey(steel.getItem()));
                    chamber.feed("InputInventorySlot", new ItemStack(Items.IRON_ORE));
                    var plan = value(sample(p, c), "plan");
                    var dust = (ItemStack) value(plan, "output");
                    check(dust.is(TagKey.create(Registries.ITEM, ResourceLocation.parse("c:dusts/iron"))), "iron dust tag");
                    String id = BuiltInRegistries.ITEM.getKey(dust.getItem()).toString();
                    chamber.plan(p, Items.IRON_ORE, id, 2);
                    watch(p, c);
                    chamber.charge();
                }
            }
            case 15 -> {
                if (!finished(p)) return false;
                check(chamber.input().isEmpty() && chamber.output().getCount() == 2
                        && chamber.output().is(TagKey.create(Registries.ITEM, ResourceLocation.parse("c:dusts/iron"))),
                        "real chamber results");
                var chemicals = (Registry<?>) Class.forName("mekanism.api.MekanismAPI").getField("CHEMICAL_REGISTRY").get(null);
                checkCarbonTag(p, a, chemicals);
                log("PASS starsmek: " + version + ", two rotated infusers, actual carbon, outage/recovery,"
                        + " foreign output rejected, two steel ingots and a live enrichment batch");
                return true;
            }
            default -> throw new AssertionError("invalid starsmek step");
        }
        phase++;
        since = tick;
        return false;
    }

    private <T> void checkCarbonTag(ServerPlayer p, BlockPos pos, Registry<T> chemicals) throws Exception {
        var tags = new java.util.HashMap<TagKey<T>, List<Holder<T>>>();
        chemicals.getTags().forEach(pair -> tags.put(pair.getFirst(), pair.getSecond().stream().toList()));
        var key = TagKey.create(chemicals.key(), ResourceLocation.parse("mekanism:carbon"));
        var original = tags.get(key);
        var carbon = chemicals.getHolder(ResourceLocation.parse("mekanism:carbon")).orElseThrow();
        var redstone = chemicals.getHolder(ResourceLocation.parse("mekanism:redstone")).orElseThrow();
        check(original != null && original.contains(carbon), "carbon tag missing");
        try {
            for (boolean keep : List.of(true, false)) {
                tags.put(key, keep ? List.of(redstone, carbon) : List.of(redstone));
                chemicals.bindTags(tags);
                check(carbon.is(key) == keep && redstone.is(key), "chemical tag did not change");
                var page = StarLabStage.guide(p, pos, ENRICHED);
                check(mastered(p, ironRecipe) == keep
                        && page.getAsJsonArray("observed").size() == (keep ? 1 : 0)
                        && page.getAsJsonArray("stale").size() == (keep ? 0 : 1), "wrong infusion reuse, carbon=" + keep);
                log("PASS starsmek same chemical tag, redstone accepted, carbon still allowed=" + keep);
            }
        } finally {
            tags.put(key, original);
            chemicals.bindTags(tags);
        }
        check(mastered(p, ironRecipe), "carbon tag restoration");
    }

    private boolean finished(ServerPlayer p) throws Exception {
        String state = status(p);
        if (state.equals("running")) running = true;
        check(!state.equals("changed") && !state.equals("full"), "unexpected batch state " + state + " phase=" + phase);
        if (!state.equals("done")) return false;
        check(running, "must observe running before done at phase " + phase);
        running = false;
        return true;
    }

    private static Method method(Class<?> type, String name, Class<?>... args) throws Exception {
        var m = type.getDeclaredMethod(name, args);
        m.setAccessible(true);
        return m;
    }

    private static Object value(Object record, String name) throws Exception {
        check(record != null, "missing reading for " + name);
        return method(record.getClass(), name).invoke(record);
    }

    private static Object sample(ServerPlayer p, BlockPos pos) throws Exception {
        var sample = method(Class.forName(ROOT + "StarMetal"), "read", ServerPlayer.class, BlockPos.class).invoke(null, p, pos);
        check(sample != null, "no live metal sample at " + pos);
        return sample;
    }

    private static void watch(ServerPlayer p, BlockPos pos) throws Exception {
        var result = method(Class.forName(ROOT + "StarLab"), "watch", ServerPlayer.class, BlockPos.class).invoke(null, p, pos);
        check("watching".equals(result), "watch refused at " + pos + ": " + result);
    }

    private static String status(ServerPlayer p) throws Exception {
        return (String) method(Class.forName(ROOT + "StarLab"), "status", ServerPlayer.class).invoke(null, p);
    }

    private static boolean mastered(ServerPlayer p, String recipe) throws Exception {
        return (boolean) method(Class.forName(ROOT + "StarLab"), "mastered", ServerPlayer.class, String.class, String.class)
                .invoke(null, p, INFUSER, recipe);
    }

    private static Item item(String id) {
        var key = ResourceLocation.parse(id);
        check(BuiltInRegistries.ITEM.containsKey(key), "missing material " + id);
        return BuiltInRegistries.ITEM.get(key);
    }

    private static int supply(ServerPlayer p, Item item, int count) {
        int index = p.getInventory().getFreeSlot();
        check(index >= 0 && index < 36, "free input slot");
        p.getInventory().setItem(index, new ItemStack(item, count));
        return index;
    }

    private static ItemStack take(ServerPlayer p, int index, Item item, int count) {
        var stack = p.getInventory().removeItem(index, count);
        check(stack.is(item) && stack.getCount() == count, "debit fixture input " + item);
        return stack;
    }

    private static void stand(ServerPlayer p, BlockPos feet) {
        p.teleportTo(feet.getX() + .5, feet.getY(), feet.getZ() + .5);
    }

    private static void place(ServerPlayer p, BlockPos pos, String id) {
        var level = p.serverLevel();
        var key = ResourceLocation.parse(id);
        check(level.isEmptyBlock(pos) && BuiltInRegistries.BLOCK.containsKey(key), "empty machine site " + id);
        var block = BuiltInRegistries.BLOCK.get(key);
        p.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atBottomCenterOf(pos));
        var picked = p.pick(5, 1, false);
        check(picked instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(pos.below()) && hit.getDirection() == Direction.UP, "aim at platform");
        var held = p.getMainHandItem();
        try {
            p.setItemInHand(InteractionHand.MAIN_HAND, block.asItem().getDefaultInstance());
            var use = p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, (BlockHitResult) picked);
            check(use.consumesAction() && level.getBlockState(pos).is(block) && p.getMainHandItem().isEmpty(),
                    "native player placement and block debit " + id);
        } finally {
            p.setItemInHand(InteractionHand.MAIN_HAND, held);
        }
    }

    private static final class Machine {
        private final BlockEntity tile;
        private final List<?> slots;
        private final Class<?> slot = Class.forName("mekanism.api.inventory.IInventorySlot");
        private final Class<?> action = Class.forName("mekanism.api.Action");
        private final Class<?> automation = Class.forName("mekanism.api.AutomationType");
        private final Object execute = action.getField("EXECUTE").get(null);
        private final Object buffer;
        private final Class<?> energy = Class.forName("mekanism.api.energy.IEnergyContainer");

        Machine(ServerPlayer p, BlockPos pos, String block, String front, String version) throws Exception {
            tile = p.serverLevel().getBlockEntity(pos);
            check(tile != null && p.getUUID().equals(Class.forName("mekanism.common.lib.security.ISecurityTile")
                    .getMethod("getOwnerUUID").invoke(tile)), "machine placement owner");
            slots = (List<?>) tile.getClass().getMethod("getInventorySlots", Direction.class).invoke(tile, (Object) null);
            buffer = tile.getClass().getMethod("getEnergyContainer").invoke(tile);
            var reading = sample(p, pos);
            check(block.equals(value(reading, "block")) && front.equals(value(reading, "front"))
                    && version.equals(value(reading, "version")) && (int) value(reading, "completions") == -1,
                    "registry, rotated direction, actual FML version and no invented count");
            check(input().isEmpty() && output().isEmpty() && progress() == 0 && energy() == 0, "empty new machine");
        }

        Object find(String role) {
            return slots.stream().filter(s -> s.getClass().getName().equals("mekanism.common.inventory.slot." + role))
                    .findFirst().orElseThrow(() -> new AssertionError("missing native slot " + role));
        }

        ItemStack stack(String role) throws Exception {
            return (ItemStack) slot.getMethod("getStack").invoke(find(role));
        }

        ItemStack input() throws Exception { return stack("InputInventorySlot"); }
        ItemStack output() throws Exception { return stack("OutputInventorySlot"); }
        long energy() throws Exception { return (long) energy.getMethod("getEnergy").invoke(buffer); }
        int progress() throws Exception { return (int) tile.getClass().getMethod("getOperatingTicks").invoke(tile); }

        long carbon() throws Exception {
            var tank = tile.getClass().getField("infusionTank").get(tile);
            var contents = Class.forName("mekanism.api.chemical.IChemicalTank").getMethod("getStack").invoke(tank);
            long stored = (long) contents.getClass().getMethod("getAmount").invoke(contents);
            if (stored > 0) check(contents.getClass().getMethod("getTypeRegistryName").invoke(contents).toString()
                    .equals("mekanism:carbon"), "coal converted to carbon");
            return stored;
        }

        void feed(String role, ItemStack stack) throws Exception { insert(role, stack, "MANUAL"); }

        void insert(String role, ItemStack stack, String mode) throws Exception {
            check(!stack.isEmpty() && stack(role).isEmpty(), "fresh source and empty destination " + role);
            var remainder = (ItemStack) slot.getMethod("insertItem", ItemStack.class, action, automation)
                    .invoke(find(role), stack, execute, automation.getField(mode).get(null));
            check(remainder.isEmpty() && ItemStack.matches(stack(role), stack), "native slot accepted " + role);
        }

        void pulse(int ticks) throws Exception {
            long perTick = (long) buffer.getClass().getMethod("getEnergyPerTick").invoke(buffer);
            long offered = Math.multiplyExact(perTick, ticks);
            check(offered > 0 && energy() == 0, "finite external charge");
            long left = (long) energy.getMethod("insert", long.class, action, automation)
                    .invoke(buffer, offered, execute, automation.getField("EXTERNAL").get(null));
            check(left == 0 && energy() == offered, "native energy capability accepted only the test pulse");
        }

        void charge() throws Exception {
            var redstone = new ItemStack(Items.REDSTONE);
            var converter = Class.forName("mekanism.common.inventory.slot.EnergyInventorySlot");
            long each = (long) converter.getMethod("getPotentialConversion", net.minecraft.world.level.Level.class,
                    ItemStack.class).invoke(null, tile.getLevel(), redstone);
            int ticks = (int) tile.getClass().getMethod("getTicksRequired").invoke(tile);
            long perTick = (long) buffer.getClass().getMethod("getEnergyPerTick").invoke(buffer);
            long missing = Math.multiplyExact(perTick, ticks - progress()) - energy();
            check(each > 0, "effective redstone conversion");
            if (missing > 0) feed("EnergyInventorySlot", redstone.copyWithCount(Math.toIntExact(Math.ceilDiv(missing, each))));
        }

        String plan(ServerPlayer p, Item raw, String product, int count) throws Exception {
            var reading = sample(p, tile.getBlockPos());
            var plan = value(reading, "plan");
            var holder = (RecipeHolder<?>) value(plan, "recipe");
            var input = (ItemStack) value(plan, "input");
            var output = (ItemStack) value(plan, "output");
            check(holder.value() == tile.getClass().getMethod("getRecipe", int.class).invoke(tile, 0)
                    && p.serverLevel().getRecipeManager().byKey(holder.id()).orElse(null) == holder,
                    "actual machine selection is the current world holder");
            check(input.is(raw) && input.getCount() == 1 && output.is(item(product)) && output.getCount() == count
                    && (int) value(plan, "ticks") == (int) tile.getClass().getMethod("getTicksRequired").invoke(tile)
                    && value(reading, "duration").equals(value(plan, "ticks"))
                    && (long) value(reading, "energy") == energy()
                    && value(reading, "perTick").equals(buffer.getClass().getMethod("getEnergyPerTick").invoke(buffer)),
                    "live batch quantities and native meters");
            if (product.equals(ENRICHED) || product.equals(STEEL))
                check(value(reading, "supply").toString().contains("mekanism:carbon"), "native carbon visible");
            check(offers(p, raw, product), "live plan offered");
            input.shrink(1);
            ((ItemStack) value(reading, "input")).shrink(1);
            check(input().getCount() == 1, "returned stacks are copies");
            log("starsmek live " + holder.id() + " -> " + product + " x" + count + " " + value(reading, "supply"));
            return holder.id().toString();
        }

        boolean offers(ServerPlayer p, Item raw, String product) throws Exception {
            var options = (List<?>) method(Class.forName(ROOT + "StarMetal"), "recipes", ServerPlayer.class, BlockPos.class)
                    .invoke(null, p, tile.getBlockPos());
            for (var option : options) {
                if (((ItemStack) value(option, "input")).is(raw) && ((ItemStack) value(option, "output")).is(item(product)))
                    return true;
            }
            return false;
        }

        ItemStack takeOutput(String id, int count) throws Exception {
            var result = (ItemStack) slot.getMethod("extractItem", int.class, action, automation)
                    .invoke(find("OutputInventorySlot"), count, execute, automation.getField("MANUAL").get(null));
            check(result.is(item(id)) && result.getCount() == count && output().isEmpty(), "collect actual " + id);
            return result;
        }

        ItemStack collect(ServerPlayer p, String id, int count) throws Exception {
            var reading = sample(p, tile.getBlockPos());
            check(input().isEmpty() && progress() == 0 && value(reading, "plan") == null
                    && ItemStack.matches(output(), (ItemStack) value(reading, "output")), "matching completed sample");
            return takeOutput(id, count);
        }
    }
}
