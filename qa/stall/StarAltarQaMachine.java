package ourscraft.trial;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ItemLike;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.items.IItemHandler;
import ourscraft.trial.StarAltarQaMaterials.Route;
import static ourscraft.trial.StarAltarQaMaterials.*;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** Isolated test rig. MI builds its own template, links the hatches and ticks the recipe. */
final class StarAltarQaMachine {
    private static final String MI = "aztech.modern_industrialization.";
    private final ServerPlayer player;
    private final ServerLevel level;
    private final BlockPos pos;
    private final BlockEntity controller;
    private final IItemHandler input, output;
    private final Object energy, act;
    private final Method insertEu;
    private final Set<BlockPos> hatches;
    private boolean observationsOk = true;
    @FunctionalInterface interface FixtureCheck {
        void inspect(String stage, List<ItemStack> stacks) throws ReflectiveOperationException;
    }
    private final FixtureCheck fixtureCheck;

    StarAltarQaMachine(ServerPlayer player, BlockPos origin) throws ReflectiveOperationException {
        this(player, origin, null);
    }

    StarAltarQaMachine(ServerPlayer player, BlockPos origin, FixtureCheck fixtureCheck) throws ReflectiveOperationException {
        this.fixtureCheck = fixtureCheck;
        this.player = player;
        level = player.serverLevel();
        pos = origin.above(18);
        var feet = pos.north(3);
        check(level.isEmptyBlock(pos) && level.isEmptyBlock(pos.below()) && level.isEmptyBlock(feet.below()),
                "occupied altar test site");
        level.setBlockAndUpdate(feet.below(), Blocks.SMOOTH_STONE.defaultBlockState());
        level.setBlockAndUpdate(pos.below(), Blocks.SMOOTH_STONE.defaultBlockState());
        player.teleportTo(feet.getX() + .5, feet.getY(), feet.getZ() + .5);
        var altar = block(ALTAR);
        use(altar.asItem().getDefaultInstance(), Vec3.atBottomCenterOf(pos), pos.below(), Direction.UP);
        controller = level.getBlockEntity(pos);
        check(controller != null && level.getBlockState(pos).is(altar), "controller placement failed");
        log("starsaltar controller " + controller.getClass().getName() + " pos=" + pos.toShortString()
                + " level=" + level.dimension().location() + " ownerMatches=" + player.getUUID().equals(call(controller, "getOwnerUuid")));
        check(player.getUUID().equals(call(controller, "getOwnerUuid")), "native controller placer mismatch");
        check(!formed(), "new controller should be unformed");
        compareAim("unformed", false, "", 0, 0, 0);

        // This separate matcher is construction tooling only. Never call rematch or use it as formation evidence.
        var builder = call(controller, "createShapeMatcher");
        var cells = ((Set<?>) call(builder, "getPositions")).stream().map(BlockPos.class::cast)
                .sorted(Comparator.comparingLong(BlockPos::asLong)).toList();
        check(!cells.isEmpty() && cells.size() <= 2048, "unexpected template size " + cells.size());
        var hatch = Class.forName(MI + "machines.multiblocks.HatchType");
        var flags = Class.forName(MI + "machines.multiblocks.HatchFlags");
        var allows = flags.getMethod("allows", hatch);
        var at = builder.getClass().getMethod("getHatchFlags", BlockPos.class);
        var ports = new ArrayList<BlockPos>();
        var in = hatch.getField("ITEM_INPUT").get(null);
        var out = hatch.getField("ITEM_OUTPUT").get(null);
        var power = hatch.getField("ENERGY_INPUT").get(null);
        for (var cell : cells) {
            check(cell.distSqr(pos) < 32 * 32 && !level.isOutsideBuildHeight(cell) && level.isEmptyBlock(cell),
                    "template outside empty fixture at " + cell.toShortString());
            var mask = at.invoke(builder, cell);
            if (mask != null && (boolean) allows.invoke(mask, in) && (boolean) allows.invoke(mask, out)
                    && (boolean) allows.invoke(mask, power)) ports.add(cell);
        }
        log("starsaltar template members=" + cells.size() + " three-role cells=" + ports.size());
        check(ports.size() >= 3, "three usable item/energy hatch positions required");
        hatches = Set.copyOf(ports.subList(0, 3));
        int built = (int) builder.getClass().getMethod("buildMultiblock", Level.class).invoke(builder, level);
        var feed = placeHatch(ports.get(0), "item_input", in);
        var drain = placeHatch(ports.get(1), "item_output", out);
        var source = placeHatch(ports.get(2), "energy_input", power);
        if (fixtureCheck != null) fixtureCheck.inspect("built-template", cells.stream()
                .map(cell -> level.getBlockState(cell).getBlock().asItem()).distinct()
                .map(item -> item.getDefaultInstance()).filter(stack -> !stack.isEmpty()).toList());
        input = handler(feed);
        output = handler(drain);
        energy = call(source, "getEnergyComponent");
        var simulation = Class.forName(MI + "util.Simulation");
        act = simulation.getField("ACT").get(null);
        insertEu = energy.getClass().getMethod("insertEu", long.class, simulation);
        log("starsaltar MI buildMultiblock placed=" + built + " runic slots=" + input.getSlots() + "/"
                + output.getSlots() + " capacity=" + call(energy, "getCapacity") + " EU");
    }

    private static Block block(String name) {
        var key = ResourceLocation.parse(name);
        check(BuiltInRegistries.BLOCK.containsKey(key), "unregistered block: " + name);
        return BuiltInRegistries.BLOCK.get(key);
    }

    private void use(ItemStack stack, Vec3 aim, BlockPos target, Direction face) throws ReflectiveOperationException {
        player.lookAt(EntityAnchorArgument.Anchor.EYES, aim);
        var picked = player.pick(5, 1, false);
        check(picked instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && target.equals(hit.getBlockPos()) && face == hit.getDirection(), "missed " + target + " face=" + face);
        var held = player.getMainHandItem();
        try {
            if (fixtureCheck != null) fixtureCheck.inspect("before-equip", List.of(stack));
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            if (fixtureCheck != null) fixtureCheck.inspect("temporary-hand", List.of(player.getMainHandItem()));
            var result = player.gameMode.useItemOn(player, level, stack, InteractionHand.MAIN_HAND, (BlockHitResult) picked);
            if (fixtureCheck != null) fixtureCheck.inspect("after-use", List.of(player.getMainHandItem()));
            check(result.consumesAction(), "controller interaction " + result);
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, held);
        }
    }

    private BlockEntity placeHatch(BlockPos cell, String role, Object expected) throws ReflectiveOperationException {
        var block = block("modern_industrialization:runic_" + role + "_hatch");
        check(level.setBlockAndUpdate(cell, block.defaultBlockState()), "hatch placement " + role);
        block.setPlacedBy(level, cell, level.getBlockState(cell), player, block.asItem().getDefaultInstance());
        var tile = level.getBlockEntity(cell);
        check(tile != null && expected.equals(call(tile, "getHatchType")), "wrong hatch type for " + role);
        log("starsaltar runic " + role + " at " + cell.toShortString());
        return tile;
    }

    private static IItemHandler handler(BlockEntity hatch) throws ReflectiveOperationException {
        var inventory = call(hatch, "getInventory");
        var storage = inventory.getClass().getField("itemStorage").get(inventory);
        return (IItemHandler) storage.getClass().getField("itemHandler").get(storage);
    }

    boolean formed() throws ReflectiveOperationException {
        check(player.serverLevel() == level && level.getBlockEntity(pos) == controller && !controller.isRemoved(),
                "altar replaced or unloaded");
        return (boolean) call(controller, "isShapeValid");
    }

    String shapeDiagnostic() throws ReflectiveOperationException {
        var template = call(controller, "createShapeMatcher");
        var member = Class.forName(MI + "machines.multiblocks.SimpleMember");
        var get = template.getClass().getMethod("getSimpleMember", BlockPos.class);
        var matches = member.getMethod("matchesState", BlockState.class);
        var preview = member.getMethod("getPreviewState");
        var examples = new ArrayList<String>();
        int mismatches = 0;
        for (Object at : (Set<?>) call(template, "getPositions")) {
            var cell = (BlockPos) at;
            if (hatches.contains(cell)) continue;
            var expected = get.invoke(template, cell);
            var actual = level.getBlockState(cell);
            if ((boolean) matches.invoke(expected, actual)) continue;
            mismatches++;
            if (examples.size() < 5) examples.add(cell.toShortString() + " expected="
                    + preview.invoke(expected) + " got=" + actual);
        }
        return "non-hatch mismatches=" + mismatches + " " + examples;
    }

    void verifyLinksAndUpgrade(int required) throws ReflectiveOperationException {
        var inventory = call(controller, "getMultiblockInventoryComponent");
        int inputs = ((List<?>) call(inventory, "getItemInputs")).size();
        int outputs = ((List<?>) call(inventory, "getItemOutputs")).size();
        boolean linked = ((List<?>) call(controller, "getEnergyComponents")).contains(energy);
        long max = (long) call(controller, "getMaxRecipeEu");
        log("starsaltar controller formed: linked slots=" + inputs + "/" + outputs
                + " energyLinked=" + linked + " maxEU/t=" + max + " required=" + required);
        check(inputs == input.getSlots() && outputs == output.getSlots() && linked, "incomplete hatch links");
        if (max < required) {
            var upgrade = Class.forName(MI + "machines.components.UpgradeComponent").getMethod("getExtraEu", ItemLike.class);
            var id = ResourceLocation.parse("modern_industrialization:highly_advanced_upgrade");
            var item = BuiltInRegistries.ITEM.get(id);
            long extra = (long) upgrade.invoke(null, item);
            check(extra > 0, "missing upgrade data map entry: " + id);
            int count = Math.toIntExact(Math.ceilDiv(required - max, extra));
            var stack = new ItemStack(item, count);
            check(count <= stack.getMaxStackSize(), "more than one upgrade stack required");
            use(stack, Vec3.atCenterOf(pos), pos, Direction.NORTH);
            max = (long) call(controller, "getMaxRecipeEu");
            log("starsaltar installed " + count + "x" + id + " extra=" + extra + " maxEU/t=" + max);
        }
        check(max >= required && (boolean) call(controller, "isEnabled"), "controller power limit or redstone disabled");
        compareAim("formed-empty", true, "", 0, 0, 0);
        log("starsaltar CONTROLLER PASS: native shape, linked item and power hatches, sufficient EU/t");
    }

    BlockPos aim() {
        player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(pos));
        return pos;
    }

    /** A failed product reading must not cancel the independent physical experiment. */
    void compareAim(String label, boolean known, String route, long spent, long total, int stars) {
        try {
            aim();
            var aimed = Class.forName("longlong.worksite.StarAltarMachine").getMethod("aimed", ServerPlayer.class);
            var reading = aimed.invoke(null, player);
            boolean same = (boolean) call(reading, "known") == known
                    && (boolean) call(reading, "inProgress") == (spent > 0)
                    && route.equals(call(reading, "route"))
                    && (long) call(reading, "usedEnergy") == (known ? spent : -1)
                    && (long) call(reading, "recipeEnergy") == (known ? total : -1)
                    && (long) call(reading, "outputStars") == (known ? stars : -1);
            observationsOk &= same;
            log("starsaltar AIMED " + label + " " + (same ? "ok " : "MISMATCH ") + reading);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            observationsOk = false;
            log("starsaltar AIMED " + label + " unavailable: " + failure);
        }
    }

    boolean observationsOk() { return observationsOk; }

    /** Only after real input consumption has already established the controller owner's statistics. */
    long producedStars() throws ReflectiveOperationException {
        var behavior = call(call(controller, "getCrafterComponent"), "getBehavior");
        var stats = (CompoundTag) call(call(behavior, "getStatsOrDummy"), "toTag");
        check(stats.contains("producedItems"), "missing native MI production counters");
        return stats.getCompound("producedItems").getCompound(STAR).getLong("at");
    }

    void checkProgress(Route route, long spent, String label) throws ReflectiveOperationException {
        var crafter = call(controller, "getCrafterComponent");
        float fraction = (float) call(crafter, "getProgress");
        // Read the component's public snapshot into a fresh tag. Nothing is applied to the controller.
        var snapshot = new CompoundTag();
        crafter.getClass().getMethod("writeNbt", CompoundTag.class, HolderLookup.Provider.class)
                .invoke(crafter, snapshot, level.registryAccess());
        String active = snapshot.getString("activeRecipe");
        log("starsaltar native " + label + " id=" + active + " used=" + snapshot.getLong("usedEnergy")
                + "/" + snapshot.getLong("recipeEnergy") + " measuredEU=" + spent);
        check(active.equals(route.id()) && snapshot.getLong("usedEnergy") == spent
                && snapshot.getLong("recipeEnergy") == route.total(), "MI recipe or EU mismatch: " + label);
        check((boolean) call(crafter, "hasActiveRecipe") && fraction == (float) spent / route.total(),
                "MI progress disagrees with energy delivered at " + label + ": " + fraction);
        compareAim(label, true, route.id(), spent, route.total(), 0);
    }

    void load(Route route, StarAltarQaJournal journal) throws ReflectiveOperationException {
        check(formed() && inputCount() == 0 && outputCount(route) == 0 && stored() == 0, "not a clean batch boundary");
        var stacks = samples(route);
        check(stacks.size() <= input.getSlots(), "not enough input slots for " + route.id());
        bag(player, stacks);
        verify(player, "at-controller", route, "");
        journal.hidden("materials-ready:" + route.id());
        transfer(route, stacks);
    }

    /** Move the already checked bag into MI. Never replenish the bag between journal acts. */
    void transfer(Route route, List<ItemStack> stacks) throws ReflectiveOperationException {
        check(formed() && inputCount() == 0 && outputCount(route) == 0 && stored() == 0, "not a clean transfer");
        check(stacks.size() <= input.getSlots(), "not enough input slots for " + route.id());
        for (int slot = 0; slot < stacks.size(); slot++) {
            var stack = stacks.get(slot);
            check(input.insertItem(slot, stack.copy(), true).isEmpty(), "input refused " + item(stack));
            var taken = player.getInventory().removeItem(slot, stack.getCount());
            check(ItemStack.matches(taken, stack) && input.insertItem(slot, taken, false).isEmpty()
                    && ItemStack.matches(input.getStackInSlot(slot), stack), "hatch transfer " + item(stack));
        }
        check(player.getInventory().items.stream().allMatch(ItemStack::isEmpty), "untransferred ingredients");
        log("starsaltar loaded from bag " + route.id() + " units=" + inputCount() + " output=0 EU=0");
    }

    long stored() throws ReflectiveOperationException { return (long) call(energy, "getEu"); }

    long charge(long offer) throws ReflectiveOperationException {
        long before = stored();
        long accepted = (long) insertEu.invoke(energy, offer, act);
        check(accepted >= 0 && accepted <= offer && stored() == before + accepted, "EU transfer mismatch");
        return accepted;
    }

    int inputCount() {
        int count = 0;
        for (int i = 0; i < input.getSlots(); i++) count += input.getStackInSlot(i).getCount();
        return count;
    }

    int outputCount(Route route) {
        int count = 0;
        for (int i = 0; i < output.getSlots(); i++) {
            var stack = output.getStackInSlot(i);
            if (stack.isEmpty()) continue;
            check(ItemStack.isSameItemSameComponents(stack, route.output()), "unexpected machine output " + item(stack));
            count += stack.getCount();
        }
        return count;
    }

    ItemStack take(Route route) {
        for (int i = 0; i < output.getSlots(); i++) {
            if (output.getStackInSlot(i).isEmpty()) continue;
            var taken = output.extractItem(i, route.output().getCount(), false);
            check(ItemStack.matches(taken, route.output()) && outputCount(route) == 0, "actual hatch extraction mismatch");
            return taken;
        }
        throw new AssertionError("no real output to collect");
    }

    String status() throws ReflectiveOperationException {
        var crafter = call(controller, "getCrafterComponent");
        return "formed=" + formed() + " active=" + call(crafter, "hasActiveRecipe")
                + " progress=" + call(crafter, "getProgress") + " input=" + inputCount() + " EU=" + stored();
    }
}
