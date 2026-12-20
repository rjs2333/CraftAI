package craftai.live;

import com.dwinovo.numen.entity.Companions;
import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.Gson;
import craftai.live.mixin.ElectricSlots;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.UUID;
import longlong.learning.MachineTrialEvidence;
import static longlong.learning.MachineTrialEvidence.*;
import longlong.worksite.Policy;
import mekanism.api.Action;
import mekanism.api.AutomationType;
import mekanism.api.recipes.ItemStackToItemStackRecipe;
import mekanism.api.recipes.MekanismRecipe;
import mekanism.common.recipe.MekanismRecipeType;
import mekanism.common.registries.MekanismBlocks;
import mekanism.common.tile.machine.TileEntityEnrichmentChamber;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod("craftai_learning_live")
public final class LiveFixture {
    private static final ResourceLocation IRON_RECIPE =
            ResourceLocation.parse("mekanism:processing/iron/dust/from_ore");
    private static final String PRODUCT = "mekanism:dust_iron";
    private static final ThreadLocal<ArrayDeque<Object>> MONITORS = new ThreadLocal<>();
    private static volatile LiveFixture armed;
    private static final Gson JSON = new Gson();

    private final String run = System.getProperty("craftai.live.run", "");
    private final String location = System.getProperty("craftai.live.game", "");
    private final String worldName = "craftai-learning-" + run;
    private volatile boolean close;
    private volatile boolean requested;
    private boolean stopping;
    private Path evidence;
    private Path game;
    private ServerLevel level;
    private TileEntityEnrichmentChamber machine;
    private ElectricSlots slots;
    private NumenPlayer body;
    private Scope scope;
    private Recipe recipe;
    private Before before;
    private Insert insert;
    private After after;
    private ItemStackToItemStackRecipe effective;
    private Object resourceManager;
    private final UUID worldInstance = UUID.randomUUID();

    public LiveFixture() {
        if (!run.matches("[a-f0-9]{16}") || location.isEmpty()) return;
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        NeoForge.EVENT_BUS.addListener(this::serverTick);
    }

    private void clientTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (close && !stopping) {
            stopping = true;
            mc.stop();
        } else if (!requested && mc.screen instanceof TitleScreen) {
            requested = true;
            try {
                game = Path.of(location);
                demand(game.isAbsolute() && game.equals(game.toRealPath())
                        && game.equals(mc.gameDirectory.toPath().toRealPath()), "wrong game path");
                demand("21.1.267".equals(FMLLoader.versionInfo().neoForgeVersion()), "wrong NeoForge version");
                Path saves = game.resolve("saves");
                demand(!Files.isSymbolicLink(saves), "symlinked saves");
                if (Files.exists(saves)) {
                    try (var existing = Files.list(saves)) {
                        demand(existing.findAny().isEmpty(), "existing save; refuse test");
                    }
                }
                evidence = Files.createFile(game.resolve("craftai-live.jsonl"));
                var settings = new LevelSettings(worldName, GameType.SURVIVAL, false, Difficulty.PEACEFUL,
                        false, new GameRules(), WorldDataConfiguration.DEFAULT);
                log("launch", Map.of("version", "21.1.267", "id", run, "world", worldName));
                mc.createWorldOpenFlows().createFreshLevel(worldName, settings, new WorldOptions(291217L, false, false),
                        WorldPresets::createNormalWorldDimensions, mc.screen);
            } catch (Exception failure) {
                fail(failure);
            }
        }
    }

    private void serverTick(ServerTickEvent.Post event) {
        if (!requested || close || evidence == null || !(event.getServer() instanceof IntegratedServer server)) return;
        try {
            Path expected = game.resolve("saves").resolve(worldName);
            demand(server.getWorldPath(LevelResource.ROOT).normalize().equals(expected)
                    && !server.isPublished() && !server.getWorldData().isAllowCommands(),
                    "not the exact unpublished survival world");
            var real = server.getPlayerList().getPlayers().stream()
                    .filter(player -> !(player instanceof NumenPlayer)).toList();
            if (real.isEmpty()) return;
            demand(real.size() == 1 && real.getFirst().gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                    && real.getFirst().containerMenu == real.getFirst().inventoryMenu,
                    "unexpected player settings");
            if (scope == null) {
                level = server.overworld();
                var human = real.getFirst();
                if (human.serverLevel() != level) return;
                var at = human.blockPosition().offset(2, 4, 0);
                if (!clearAround(at)) return;
                stage(server, human.getUUID(), human.blockPosition().offset(1, 0, 0), at);
                return;
            }
            guard();
            long tick = level.getGameTime();
            demand(tick - recipe.stamp().tick() <= 800, "no native completion in bounded trial");
            if (before == null) {
                before = new Before(stamp(), slot(slots.craftaiInput().getStack()),
                        slot(slots.craftaiOutput().getStack()), power(), Access.EXCLUSIVE);
                log("before", before);
            } else if (insert == null) {
                var inv = body.getInventory();
                var raw = inv.getItem(0);
                demand(raw.is(Items.IRON_ORE) && raw.getCount() == 1, "wrong staged input");
                var left = slots.craftaiInput().insertItem(raw.copy(), Action.EXECUTE, AutomationType.MANUAL);
                demand(left.isEmpty(), "native insertion refused");
                inv.removeItem(0, 1);
                demand(count("minecraft:iron_ore") == 0 && count(PRODUCT) == 0, "wrong input movement");
                insert = new Insert(stamp(), slot(slots.craftaiInput().getStack()), Access.EXCLUSIVE, true);
                log("insert", insert);
            } else if (after != null && tick > after.stamp().tick()) {
                var out = slots.craftaiOutput().extractItem(recipe.definition().produce(),
                        Action.EXECUTE, AutomationType.MANUAL);
                Slot taken = slot(out);
                demand(body.getInventory().add(out), "native recipient rejected delivery");
                var delivery = new Delivery(stamp(), slot(slots.craftaiOutput().getStack()), taken,
                        Access.EXCLUSIVE, true, count(PRODUCT));
                var result = MachineTrialEvidence.verify(new Trial(recipe, before, insert, after, delivery), null);
                log("delivery", delivery);
                log("decision", result);
                demand(result.state() == State.RECONCILED && count(PRODUCT) == 2, "gate rejected normal fixture");
                server.saveEverything(true, true, true);
                log("saved", Map.of("body", body.getUUID(), "world", worldName, "product", PRODUCT,
                        "count", count(PRODUCT), "native_fixture_actions", true, "model_called", false));
                armed = null;
                close = true;
            }
        } catch (Exception failure) {
            fail(failure);
        }
    }

    private void stage(IntegratedServer s, UUID owner, BlockPos bodyAt, BlockPos at) throws Exception {
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, s);
        var block = MekanismBlocks.ENRICHMENT_CHAMBER.get();
        demand(level.setBlockAndUpdate(at, block.defaultBlockState()), "machine placement failed");
        demand(level.getBlockEntity(at) instanceof TileEntityEnrichmentChamber, "wrong native machine");
        machine = (TileEntityEnrichmentChamber) level.getBlockEntity(at);
        slots = (ElectricSlots) machine;
        machine.getEnergyContainer().setEnergy(machine.getEnergyContainer().getMaxEnergy());
        body = Companions.summon(s, owner, "CraftAI_LiveQA", level, Vec3.atBottomCenterOf(bodyAt));
        demand(body != null && count(PRODUCT) == 0 && count("minecraft:iron_ore") == 0,
                "recipient has unstaged inventory");
        body.getInventory().setItem(0, new ItemStack(Items.IRON_ORE));
        var selected = s.getRecipeManager().getRecipesFor(MekanismRecipeType.ENRICHING.getRecipeType(),
                new SingleRecipeInput(new ItemStack(Items.IRON_ORE)), level);
        demand(selected.size() == 1 && selected.getFirst().id().equals(IRON_RECIPE), "recipe absent or ambiguous");
        effective = selected.getFirst().value();
        var output = effective.getOutput(new ItemStack(Items.IRON_ORE));
        long consumed = effective.getInput().getNeededAmount(new ItemStack(Items.IRON_ORE));
        demand(PRODUCT.equals(id(output)) && output.getCount() == 2 && consumed == 1,
                "current production definition differs from pinned normal case");
        resourceManager = s.getResourceManager();
        scope = new Scope(run, worldInstance.toString(), level.dimension().location().toString(),
                UUID.randomUUID().toString(), new Policy.Cell(at.getX(), at.getY(), at.getZ()),
                BuiltInRegistries.BLOCK.getKey(block).toString(), UUID.randomUUID().toString(),
                body.getUUID().toString());
        recipe = new Recipe(stamp(), RecipeSource.EFFECTIVE_EXACT,
                new Definition(IRON_RECIPE.toString(), "mekanism:enriching", "minecraft:iron_ore",
                        (int) consumed, PRODUCT, output.getCount()));
        log("recipe", recipe);
        armed = this;
    }

    private void guard() {
        demand(level.getBlockEntity(machine.getBlockPos()) == machine && !machine.isRemoved()
                && body.isAlive() && body.serverLevel() == level
                && body.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                && level.getServer().getResourceManager() == resourceManager
                && level.getRecipeManager().byKey(IRON_RECIPE).orElseThrow().value() == effective,
                "device, companion or recipe generation changed");
        for (Direction d : Direction.values()) {
            demand(level.getBlockState(machine.getBlockPos().relative(d)).isAir(), "exclusive I/O no longer proved");
        }
    }

    private boolean clearAround(BlockPos at) {
        if (!level.hasChunkAt(at) || !level.getBlockState(at).isAir()) return false;
        for (Direction d : Direction.values()) {
            var near = at.relative(d);
            if (!level.hasChunkAt(near) || !level.getBlockState(near).isAir()) return false;
        }
        return true;
    }

    private long count(String wanted) {
        return body.getInventory().countItem(BuiltInRegistries.ITEM.get(ResourceLocation.parse(wanted)));
    }

    private Power power() { return machine.getEnergyContainer().getEnergy() > 0 ? Power.ON : Power.OFF; }
    private Stamp stamp() { return new Stamp(scope, 0L, level.getGameTime()); }
    private static String id(ItemStack s) { return BuiltInRegistries.ITEM.getKey(s.getItem()).toString(); }
    private static Slot slot(ItemStack s) { return s.isEmpty() ? new Slot(null, 0) : new Slot(id(s), s.getCount()); }

    private static void demand(boolean condition, String error) {
        if (!condition) throw new IllegalStateException(error);
    }

    private void log(String type, Object receipt) throws Exception {
        Files.writeString(evidence,
                JSON.toJson(Map.of("type", type, "receipt", receipt)) + "\n", StandardOpenOption.APPEND,
                LinkOption.NOFOLLOW_LINKS);
    }

    private void fail(Exception problem) {
        armed = null;
        try {
            if (evidence != null) log("unknown", Map.of("reason", problem.getClass().getSimpleName() + ": " + problem.getMessage()));
        } catch (Exception ignored) {
            // No evidence file means no test result. Do not create one in an unverified location.
        }
        close = true;
    }

    public static void enterMonitor(Object handler) {
        var nested = MONITORS.get();
        if (nested == null) {
            if (armed == null) return;
            nested = new ArrayDeque<>();
            MONITORS.set(nested);
        }
        nested.addLast(handler);
    }

    public static void exitMonitor(Object handler) {
        var nested = MONITORS.get();
        if (nested == null) return;
        if (nested.pollLast() != handler) {
            MONITORS.remove();
            var found = armed;
            if (found != null) found.fail(new IllegalStateException("nested monitor identity differs"));
        } else if (nested.isEmpty()) {
            MONITORS.remove();
        }
    }

    /** Called only after Mekanism's real output handler returns, never from inventory inference. */
    public static void completed(MekanismRecipe<?> actual, int operations) {
        var found = armed;
        var nested = MONITORS.get();
        if (found == null || found.close || nested == null || nested.peekLast() != found.machine) return;
        try {
            found.guard();
            demand(actual == found.effective && operations == 1 && found.insert != null
                    && found.after == null && found.level.getGameTime() > found.insert.stamp().tick(),
                    "native completion outside expected one-cycle trial");
            found.after = new After(found.stamp(), slot(found.slots.craftaiInput().getStack()),
                    slot(found.slots.craftaiOutput().getStack()), found.power(), Access.EXCLUSIVE,
                    Cycle.NATIVE_COMPLETION, IRON_RECIPE.toString(), found.count(PRODUCT));
            found.log("after", found.after);
        } catch (Exception problem) {
            found.fail(problem);
        }
    }
}
