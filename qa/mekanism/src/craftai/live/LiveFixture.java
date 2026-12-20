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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import longlong.learning.MachineTrialEvidence;
import longlong.learning.SameMachineRecall;
import static longlong.learning.MachineTrialEvidence.*;
import longlong.worksite.Policy;
import mekanism.api.Action;
import mekanism.api.AutomationType;
import mekanism.api.recipes.ItemStackToItemStackRecipe;
import mekanism.api.recipes.MekanismRecipe;
import mekanism.common.recipe.MekanismRecipeType;
import mekanism.common.registries.MekanismBlocks;
import mekanism.common.tile.machine.TileEntityEnrichmentChamber;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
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
    private final String mode = System.getProperty("craftai.live.mode", "normal");
    private final boolean suite = mode.equals("suite");
    private final boolean swap = mode.equals("recipe_swap");
    private final boolean qualification = swap || mode.equals("recipe_base");
    private final SameMachineRecall recall = new SameMachineRecall(2_400L);
    private Case example = Case.BASELINE;
    private Result finalized;
    private Definition learned;
    private CompletableFuture<Void> reload;
    private long reloadAt;
    private long epoch;
    private ServerPlayer fixtureActor;

    private enum Case {
        BASELINE(State.RECONCILED, RecipeComparison.NO_PRIOR, 2),
        CHANGED_YIELD(State.RECONCILED, RecipeComparison.CHANGED, 3),
        UNPOWERED(State.UNPOWERED, RecipeComparison.SAME, 0),
        FOREIGN_TRANSFER(State.EXTERNAL_TRANSFER, RecipeComparison.SAME, 3);
        final State state;
        final RecipeComparison comparison;
        final int savedProduct;

        Case(State state, RecipeComparison comparison, int savedProduct) {
            this.state = state;
            this.comparison = comparison;
            this.savedProduct = savedProduct;
        }
    }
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
    private Item recipeInput = Items.IRON_ORE;
    private int recipeSlot;
    private final UUID worldInstance = UUID.randomUUID();

    public LiveFixture() {
        if (!run.matches("[a-f0-9]{16}") || location.isEmpty() || (!suite && !qualification && !mode.equals("normal"))) return;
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
                stage(server, human, human.blockPosition().offset(1, 0, 0), at);
                return;
            }
            if (finalized != null) {
                advance(server);
                return;
            }
            if (qualification && recipe == null) {
                demand(swap && reload != null && level.getGameTime() - reloadAt < 400, "route reload did not complete");
                if (!reload.isDone()) return;
                reload.join();
                demand(server.getResourceManager() != resourceManager
                        && server.getRecipeManager().byKey(IRON_RECIPE).orElseThrow().value() != effective,
                        "route reload did not replace effective object");
                epoch++;
                setupQualification(server);
                armed = this;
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
                var raw = inv.getItem(recipeSlot);
                demand(raw.is(recipeInput) && raw.getCount() == 1, "wrong staged input");
                var inputId = id(raw);
                var left = slots.craftaiInput().insertItem(raw.copy(), Action.EXECUTE, AutomationType.MANUAL);
                demand(left.isEmpty(), "native insertion refused");
                inv.removeItem(recipeSlot, 1);
                demand(count(inputId) == 0 && count(PRODUCT) == 0, "wrong input movement");
                insert = new Insert(stamp(), slot(slots.craftaiInput().getStack()), Access.EXCLUSIVE, true);
                log("insert", insert);
            } else if (after != null && tick > after.stamp().tick()) {
                finish(server);
            } else if (suite && after == null && example == Case.UNPOWERED) {
                demand(power() == Power.OFF && slots.craftaiInput().getStack().getCount() == 1
                        && slots.craftaiOutput().getStack().isEmpty() && count(PRODUCT) == 0,
                        "power-off trial moved work");
                if (tick - insert.stamp().tick() > machine.getTicksRequired() + 40L) {
                    after = observedAfter(Access.EXCLUSIVE, Cycle.NOT_OBSERVED, null);
                    log("after", after);
                }
            } else if (suite && after == null && example == Case.FOREIGN_TRANSFER) {
                var bypassed = fixtureActor.getInventory().removeItem(0, 3);
                var raw = slots.craftaiInput().extractItem(1, Action.EXECUTE, AutomationType.MANUAL);
                demand(raw.is(Items.IRON_ORE) && raw.getCount() == 1 && fixtureActor.getInventory().add(raw)
                        && PRODUCT.equals(id(bypassed)) && bypassed.getCount() == 3
                        && slots.craftaiOutput().getStack().isEmpty(), "required separate actor transfer not proved");
                // Deliberately stage an external transfer through the test adapter, never call native completion.
                slots.craftaiOutput().setStack(bypassed);
                log("external_move", Map.of("tick", tick, "consumed_by_external_actor", 1, "stored_product", 3));
                after = observedAfter(Access.EXTERNAL_TRANSFER, Cycle.NOT_OBSERVED, null);
                log("after", after);
            }
        } catch (Exception failure) {
            fail(failure);
        }
    }

    private void stage(IntegratedServer s, ServerPlayer human, BlockPos bodyAt, BlockPos at) throws Exception {
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, s);
        var block = MekanismBlocks.ENRICHMENT_CHAMBER.get();
        demand(level.setBlockAndUpdate(at, block.defaultBlockState()), "machine placement failed");
        demand(level.getBlockEntity(at) instanceof TileEntityEnrichmentChamber, "wrong native machine");
        machine = (TileEntityEnrichmentChamber) level.getBlockEntity(at);
        slots = (ElectricSlots) machine;
        machine.getEnergyContainer().setEnergy(machine.getEnergyContainer().getMaxEnergy());
        fixtureActor = human;
        body = Companions.summon(s, human.getUUID(), "CraftAI_LiveQA", level, Vec3.atBottomCenterOf(bodyAt));
        demand(body != null && count(PRODUCT) == 0 && count("minecraft:iron_ore") == 0,
                "recipient has unstaged inventory");
        scope = new Scope(run, worldInstance.toString(), level.dimension().location().toString(),
                UUID.randomUUID().toString(), new Policy.Cell(at.getX(), at.getY(), at.getZ()),
                BuiltInRegistries.BLOCK.getKey(block).toString(), UUID.randomUUID().toString(),
                body.getUUID().toString());
        if (swap) {
            resourceManager = s.getResourceManager();
            effective = (ItemStackToItemStackRecipe) s.getRecipeManager().byKey(IRON_RECIPE).orElseThrow().value();
            reloadAt = level.getGameTime();
            reload = overwrite(s, true);
            return;
        }
        if (qualification) setupQualification(s);
        else setupRecipe(s);
        armed = this;
    }

    /** No model is involved in this qualification. Read both inputs against the current target before execution. */
    private void setupQualification(IntegratedServer s) throws Exception {
        demand(body.getInventory().getItem(0).isEmpty() && body.getInventory().getItem(1).isEmpty()
                && count("minecraft:iron_ore") == 0 && count("minecraft:iron_nugget") == 0 && count(PRODUCT) == 0,
                "route stocks were not pristine");
        machine.getEnergyContainer().setEnergy(machine.getEnergyContainer().getMaxEnergy());
        body.getInventory().setItem(0, new ItemStack(Items.IRON_ORE));
        body.getInventory().setItem(1, new ItemStack(Items.IRON_NUGGET));
        var rows = new ArrayList<Map<String, Object>>();
        Item discovered = null;
        for (var probe : List.of(Items.IRON_NUGGET, Items.IRON_ORE)) {
            var sample = new ItemStack(probe);
            String inputId = id(sample);
            var matched = s.getRecipeManager().getRecipesFor(MekanismRecipeType.ENRICHING.getRecipeType(),
                    new SingleRecipeInput(sample), level).stream()
                    .filter(holder -> PRODUCT.equals(id(holder.value().getOutput(sample)))).toList();
            if (matched.isEmpty()) {
                rows.add(Map.of("status", "no_match", "input_id", inputId));
                continue;
            }
            demand(discovered == null && matched.size() == 1 && matched.getFirst().id().equals(IRON_RECIPE),
                    "route probe missing a unique target definition");
            var selected = matched.getFirst().value();
            var output = selected.getOutput(sample);
            long consumed = selected.getInput().getNeededAmount(sample);
            demand(consumed == 1 && output.getCount() == 2, "route probe differs beyond input");
            discovered = probe;
            effective = selected;
            rows.add(Map.of("status", "effective_exact", "input_id", inputId, "recipe_id", IRON_RECIPE.toString(),
                    "consume", consumed, "output", PRODUCT, "yield", output.getCount()));
        }
        demand(discovered == (swap ? Items.IRON_NUGGET : Items.IRON_ORE), "route probe did not flip ore to nugget");
        demand(power() == Power.ON && slots.craftaiInput().getStack().isEmpty()
                && slots.craftaiOutput().getStack().isEmpty() && count("minecraft:iron_ore") == 1
                && count("minecraft:iron_nugget") == 1, "route station is not identical and ready");
        recipeInput = discovered;
        recipeSlot = swap ? 1 : 0;
        resourceManager = s.getResourceManager();
        log("route_read", Map.of("stamp", stamp(), "rows", rows, "powered", true, "output_clear", true,
                "stocks", Map.of("minecraft:iron_ore", 1, "minecraft:iron_nugget", 1)));
        recipe = new Recipe(stamp(), RecipeSource.EFFECTIVE_EXACT,
                new Definition(IRON_RECIPE.toString(), "mekanism:enriching", id(new ItemStack(discovered)), 1, PRODUCT, 2));
        log("recipe", recipe);
    }

    private void setupRecipe(IntegratedServer s) throws Exception {
        demand(body.getInventory().getItem(0).isEmpty() && count(PRODUCT) == 0 && count("minecraft:iron_ore") == 0,
                "stale material or product before new case");
        body.getInventory().setItem(0, new ItemStack(Items.IRON_ORE));
        var selected = s.getRecipeManager().getRecipesFor(MekanismRecipeType.ENRICHING.getRecipeType(),
                new SingleRecipeInput(new ItemStack(Items.IRON_ORE)), level);
        demand(selected.size() == 1 && selected.getFirst().id().equals(IRON_RECIPE), "recipe absent or ambiguous");
        effective = selected.getFirst().value();
        var output = effective.getOutput(new ItemStack(Items.IRON_ORE));
        long consumed = effective.getInput().getNeededAmount(new ItemStack(Items.IRON_ORE));
        int expectedYield = example == Case.BASELINE ? 2 : 3;
        demand(PRODUCT.equals(id(output)) && output.getCount() == expectedYield && consumed == 1,
                "current production definition differs from the pinned case");
        resourceManager = s.getResourceManager();
        recipe = new Recipe(stamp(), RecipeSource.EFFECTIVE_EXACT,
                new Definition(IRON_RECIPE.toString(), "mekanism:enriching", "minecraft:iron_ore",
                        (int) consumed, PRODUCT, output.getCount()));
        if (suite) log("case", Map.of("name", example.name(), "epoch", epoch));
        log("recipe", recipe);
    }

    private After observedAfter(Access access, Cycle cycle, String id) {
        return new After(stamp(), slot(slots.craftaiInput().getStack()),
                slot(slots.craftaiOutput().getStack()), power(), access, cycle, id, count(PRODUCT));
    }

    private void finish(IntegratedServer server) throws Exception {
        boolean deliver = example != Case.UNPOWERED;
        Slot taken = new Slot(null, 0);
        if (deliver) {
            var out = slots.craftaiOutput().extractItem(recipe.definition().produce(),
                    Action.EXECUTE, AutomationType.MANUAL);
            taken = slot(out);
            demand(body.getInventory().add(out), "native recipient rejected delivery");
        }
        var delivery = new Delivery(stamp(), slot(slots.craftaiOutput().getStack()), taken,
                example == Case.FOREIGN_TRANSFER ? Access.EXTERNAL_TRANSFER : Access.EXCLUSIVE,
                deliver, count(PRODUCT));
        var trial = new Trial(recipe, before, insert, after, delivery);
        var result = MachineTrialEvidence.verify(trial, learned);
        log("delivery", delivery);
        log("decision", result);
        if (result.state() != example.state || result.recipe() != example.comparison
                || count(PRODUCT) != example.savedProduct) {
            log("gate_diagnostic", Map.of("state", result.state(), "comparison", result.recipe(),
                    "power", after.power(), "recipient_count", count(PRODUCT),
                    "machine_product_count", after.output().count()));
            throw new IllegalStateException("gate result differs from the expected case");
        }
        if (suite && result.state() == State.RECONCILED) {
            demand(recall.learn(trial, stamp(), level.getGameTime()), "verified observation did not train clue");
            learned = recipe.definition();
        }
        server.saveEverything(true, true, true);
        if (suite) snapshot(server);
        log("saved", Map.of("body", body.getUUID(), "world", worldName, "product", PRODUCT,
                "count", count(PRODUCT), "native_fixture_actions", true, "model_called", false));
        if (suite && example != Case.FOREIGN_TRANSFER) finalized = result;
        else {
            armed = null;
            close = true;
        }
    }

    private void snapshot(IntegratedServer server) throws Exception {
        Path current = server.getWorldPath(LevelResource.ROOT).normalize();
        demand(current.equals(game.resolve("saves").resolve(worldName)), "wrong source for native save snapshot");
        Path receipt = game.resolve("craftai-case-snapshots").resolve(example.name()).resolve(worldName);
        Files.createDirectories(receipt.resolve("playerdata"));
        String player = body.getUUID() + ".dat";
        Files.copy(current.resolve("level.dat"), receipt.resolve("level.dat"), LinkOption.NOFOLLOW_LINKS);
        Files.copy(current.resolve("playerdata").resolve(player), receipt.resolve("playerdata").resolve(player),
                LinkOption.NOFOLLOW_LINKS);
    }

    private SameMachineRecall.Decision recallNow() {
        var query = new SameMachineRecall.Query(IRON_RECIPE.toString(), "mekanism:enriching", "minecraft:iron_ore");
        return recall.check(query, new SameMachineRecall.CurrentDevice(stamp(), power()), level.getGameTime());
    }

    private void advance(IntegratedServer server) throws Exception {
        if (example == Case.BASELINE && reload == null) {
            guard();
            demand(recallNow().next() == SameMachineRecall.Next.REUSE_RECIPE, "baseline was not recalled");
            log("recall_before_reload", Map.of("next", recallNow().next(), "epoch", epoch));
            var old = takeRecipientProduct(2);
            demand(old.getCount() == 2, "could not remove completed baseline product");
            reloadAt = level.getGameTime();
            reload = overwrite(server, false);
            return;
        }
        if (example == Case.BASELINE) {
            demand(level.getGameTime() - reloadAt < 400, "fixture recipe reload exceeded its wait bound");
            if (!reload.isDone()) return;
            reload.join();
            demand(server.getResourceManager() != resourceManager
                    && server.getRecipeManager().byKey(IRON_RECIPE).orElseThrow().value() != effective,
                    "datapack reload had no distinct effective generation");
            epoch++;
            demand(recallNow().next() == SameMachineRecall.Next.CHECK_RECIPE, "pre-reload clue was reused");
            log("recall_after_reload", Map.of("next", recallNow().next(), "epoch", epoch));
            // Same machine and same starting supply as baseline: only the effective yield changes.
            machine.getEnergyContainer().setEnergy(machine.getEnergyContainer().getMaxEnergy());
            example = Case.CHANGED_YIELD;
        } else if (example == Case.CHANGED_YIELD) {
            guard();
            var decision = recallNow();
            demand(decision.next() == SameMachineRecall.Next.REUSE_RECIPE
                    && decision.definition().orElseThrow().produce() == 3,
                    "reconciled new yield did not replace old clue");
            log("recall_changed_yield", Map.of("next", decision.next(), "produce", 3));
            demand(fixtureActor.getInventory().getItem(0).isEmpty(), "fixture actor already guarded");
            fixtureActor.getInventory().setItem(0, takeRecipientProduct(3));
            machine.getEnergyContainer().setEnergy(0);
            example = Case.UNPOWERED;
        } else if (example == Case.UNPOWERED) {
            guard();
            demand(recallNow().next() == SameMachineRecall.Next.WAIT_FOR_POWER, "power cut invalidated recipe");
            log("recall_power_off", Map.of("next", recallNow().next(), "epoch", epoch));
            demand(slots.craftaiInput().extractItem(1, Action.EXECUTE, AutomationType.MANUAL).is(Items.IRON_ORE),
                    "could not clear the known unprocessed input");
            machine.getEnergyContainer().setEnergy(machine.getEnergyContainer().getMaxEnergy());
            example = Case.FOREIGN_TRANSFER;
        } else {
            throw new IllegalStateException("test advanced beyond declared case list");
        }
        scope = new Scope(scope.launch(), scope.world(), scope.dimension(), UUID.randomUUID().toString(),
                scope.at(), scope.block(), scope.instance(), scope.recipient());
        before = null;
        insert = null;
        after = null;
        finalized = null;
        setupRecipe(server);
    }

    private ItemStack takeRecipientProduct(int exact) {
        var inv = body.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            var entry = inv.getItem(i);
            if (PRODUCT.equals(id(entry)) && entry.getCount() == exact) {
                return inv.removeItem(i, exact);
            }
        }
        throw new IllegalStateException("no single known trial product stack");
    }

    private CompletableFuture<Void> overwrite(IntegratedServer server, boolean inputSwap) throws Exception {
        var pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve("craftai-learning-override");
        Files.createDirectory(pack);
        int format = SharedConstants.getCurrentVersion().getPackVersion(PackType.SERVER_DATA);
        Files.writeString(pack.resolve("pack.mcmeta"),
                JSON.toJson(Map.of("pack", Map.of("pack_format", format, "description", "CraftAI test override"))),
                StandardOpenOption.CREATE_NEW);
        Path entry = pack.resolve("data/mekanism/recipe/processing/iron/dust/from_ore.json");
        Files.createDirectories(entry.getParent());
        Files.writeString(entry, JSON.toJson(Map.of("type", "mekanism:enriching",
                "input", inputSwap ? Map.of("count", 1, "item", "minecraft:iron_nugget") : Map.of("count", 1, "tag", "c:ores/iron"),
                "output", Map.of("count", inputSwap ? 2 : 3, "id", PRODUCT))), StandardOpenOption.CREATE_NEW);
        var repository = server.getPackRepository();
        var requestedPacks = new ArrayList<>(repository.getSelectedIds());
        repository.reload();
        String added = "file/craftai-learning-override";
        demand(repository.getAvailableIds().contains(added) && !requestedPacks.contains(added),
                "exact change datapack not available");
        requestedPacks.add(added);
        return server.reloadResources(requestedPacks);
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
    private Stamp stamp() { return new Stamp(scope, epoch, level.getGameTime()); }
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
            if (evidence != null) {
                String phase = recipe == null ? "startup" : finalized != null ? "transition"
                        : before == null ? "baseline-read" : insert == null ? "insertion"
                        : after == null ? "await-completion" : "delivery-or-save";
                log("unknown", Map.of("case", example.name(), "phase", phase,
                        "error_type", problem.getClass().getSimpleName(),
                        "reason", String.valueOf(problem.getMessage())));
            }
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
            demand(found.example == Case.BASELINE || found.example == Case.CHANGED_YIELD,
                    "negative fixture unexpectedly executed a native completion");
            found.after = found.observedAfter(Access.EXCLUSIVE, Cycle.NATIVE_COMPLETION, IRON_RECIPE.toString());
            found.log("after", found.after);
        } catch (Exception problem) {
            found.fail(problem);
        }
    }
}
