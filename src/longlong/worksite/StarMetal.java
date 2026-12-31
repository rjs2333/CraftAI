package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;

/** Owner-selected, loaded single machines only. No slot, energy or side mutations. */
final class StarMetal {
    private StarMetal() {}

    enum Device {
        INFUSER("metallurgic_infuser", "MetallurgicInfuser", "metallurgic_infusing", "MetallurgicInfuser"),
        CHAMBER("enrichment_chamber", "EnrichmentChamber", "enriching", "Enriching"),
        CRUSHER("crusher", "Crusher", "crushing", "Crushing");

        final String block, tile, type, recipe;

        Device(String block, String tile, String type, String recipe) {
            this.block = "mekanism:" + block;
            this.tile = "mekanism.common.tile.machine.TileEntity" + tile;
            this.type = "mekanism:" + type;
            this.recipe = "mekanism.api.recipes.basic.Basic" + recipe + "Recipe";
        }

        static Device of(String block, String tile) {
            for (var device : values()) if (block.equals(device.block) && tile.equals(device.tile)) return device;
            return null;
        }
    }

    record Station(Device device, BlockEntity tile, String front, String version, ItemStack input, ItemStack output,
                   ItemStack extra, Object chemical, ProductionDiagnosisApi.Meters meters) {}

    static StarMachine.Sample read(ServerPlayer owner, BlockPos pos) {
        return read(owner, pos, owner);
    }

    static StarMachine.Sample read(ServerPlayer owner, BlockPos pos, Player actor) {
        try {
            var machine = station(owner, pos, actor);
            if (machine == null) return null;
            var m = machine.meters();
            var choice = StarMetalRecipes.current(owner, machine, actor);
            var supply = StarMetalRecipes.supply(owner, machine, choice);
            return new StarMachine.Sample(machine.device().block, machine.front(), machine.version(),
                    machine.input(), machine.output(), m.progress(), m.required(), m.stored(), m.perTick(),
                    supply, choice != null && choice.selected() ? choice.plan() : null, -1);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Checkup.propagate(failure);
            return null;
        }
    }

    /** Candidates include recipes missing an ingredient; only the live Sample may report a selected plan. */
    static List<StarMachine.Plan> recipes(ServerPlayer owner, BlockPos pos) {
        return recipes(owner, pos, owner);
    }

    static List<StarMachine.Plan> recipes(ServerPlayer owner, BlockPos pos, Player actor) {
        return choices(owner, pos, actor).stream().map(StarMetalRecipes.Choice::plan).toList();
    }

    static List<StarMetalRecipes.Choice> choices(ServerPlayer owner, BlockPos pos, Player actor) {
        try {
            var machine = station(owner, pos, actor);
            return machine == null ? List.of() : StarMetalRecipes.options(owner, machine, actor);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            Checkup.propagate(failure);
            return List.of();
        }
    }

    private static Station station(ServerPlayer owner, BlockPos pos, Player actor) throws ReflectiveOperationException {
        if (owner == null || pos == null || !Checkup.allowed(owner) || owner.distanceToSqr(pos.getCenter()) > 14 * 14)
            return null;
        var level = owner.serverLevel();
        if (actor != owner && (!(actor instanceof NumenPlayer body) || body.serverLevel() != level
                || body.resolveOwnerPlayer() != owner || !body.isAlive() || body.isSpectator()
                || !WorkshopConfig.enabled(WorkshopFeatures.Feature.COOPERATION))) return null;
        if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)) return null;
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        var tile = chunk == null ? null : chunk.getBlockEntities().get(pos);
        if (tile == null || tile.isRemoved() || tile.getLevel() != level || !pos.equals(tile.getBlockPos())
                || tile.getBlockState() != chunk.getBlockState(pos) || !owner.mayInteract(level, pos)
                || actor != owner && !actor.mayInteract(level, pos)) return null;
        String block = BuiltInRegistries.BLOCK.getKey(tile.getBlockState().getBlock()).toString();
        var device = Device.of(block, tile.getClass().getName());
        if (device == null) return null;

        // The same FML allowlist and native UUID access as a direct checkup, not a companion grant.
        var access = MekanismMachineSidesApi.readVisible(level, pos, block, owner.getUUID(), actor.getUUID());
        if (access.tick() != level.getGameTime() || !block.equals(access.block())
                || !("observed".equals(access.status()) || "partial".equals(access.status()))) return null;
        var mod = ModList.get().getModContainerById("mekanism").orElseThrow();
        String version = IModInfo.class.getMethod("getVersion").invoke(mod.getModInfo()).toString();
        var meters = ProductionDiagnosisApi.meters(tile);
        if (meters.required() <= 0 || meters.progress() < 0 || meters.progress() >= meters.required()
                || meters.stored() < 0 || meters.perTick() < 0) return null;

        // Infusers have a fourth (chemical conversion) slot. Never infer a role from the menu index.
        var slots = (List<?>) tile.getClass().getMethod("getInventorySlots", Direction.class).invoke(tile, (Object) null);
        boolean infuser = device == Device.INFUSER;
        if (slots.size() != (infuser ? 4 : 3)) return null;
        var input = slot(slots, "InputInventorySlot");
        var output = slot(slots, "OutputInventorySlot");
        var extra = infuser ? slot(slots, "chemical.ChemicalInventorySlot") : ItemStack.EMPTY;
        if (input == null || output == null || extra == null) return null;
        Object chemical = null;
        if (infuser) {
            var tank = tile.getClass().getField("infusionTank").get(tile);
            var stack = api("api.chemical.IChemicalTank").getMethod("getStack").invoke(tank);
            chemical = stack.getClass().getMethod("copy").invoke(stack);
        }
        return new Station(device, tile, access.facing(), version, input, output, extra, chemical, meters);
    }

    static ItemStack slot(List<?> slots, String role) throws ReflectiveOperationException {
        var kind = api("common.inventory.slot." + role);
        Object match = null;
        for (Object slot : slots) {
            if (!kind.isInstance(slot)) continue;
            if (match != null) return null;
            match = slot;
        }
        if (match == null) return null;
        return ((ItemStack) api("api.inventory.IInventorySlot").getMethod("getStack").invoke(match)).copy();
    }

    static Class<?> api(String path) throws ClassNotFoundException {
        return Class.forName("mekanism." + path, false, StarMetal.class.getClassLoader());
    }
}
