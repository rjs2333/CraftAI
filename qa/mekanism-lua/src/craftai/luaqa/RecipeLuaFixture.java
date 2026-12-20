package craftai.luaqa;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.client.agent.ToolDispatcher;
import com.dwinovo.numen.entity.Companions;
import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import mekanism.api.recipes.ChemicalCrystallizerRecipe;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.crafting.Recipe;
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

/** Runs three real MineAI programs without involving any model provider. */
@Mod("craftai_mekanism_lua_witness")
public final class RecipeLuaFixture {
    private static final Gson JSON = new Gson();
    private static final String API = "workshop.mekanism.crystallizing";
    private static final String RECIPE = "mekanism:processing/lategame/antimatter_pellet/from_gas";
    private static final String MISSING = "craftai_qa:deliberately_missing";
    private static final String CHEMICAL = "mekanism:antimatter";
    private static final String ITEM = "mekanism:pellet_antimatter";
    private static final String PACK = "craftai-mekanism-lua-override";
    private static final ResourceLocation ID = ResourceLocation.parse(RECIPE);
    private static final long CHANGED_AMOUNT = 1750;
    private static final int CHANGED_COUNT = 2;
    private static final Pattern RESPONSE = Pattern.compile(
            "CRAFTAI_LUA_RECEIPT[|]([a-z_]+)[|]([a-z0-9_:./-]*)[|]([a-z0-9_:./-]*)[|](-?\\d+)"
            + "[|]([a-z0-9_:./-]*)[|](-?\\d+)[|](-?\\d+)");
    private final String run = System.getProperty("craftai.live.run", "");
    private final String location = System.getProperty("craftai.live.game", "");
    private final String worldName = "craftai-mekanism-lua-" + run;

    private enum Case { BASELINE, CHANGED, MISSING }
    private record Task(Case example, UUID body, long armed, String recipe) {
        String id() { return "recipe-lua-" + example.name().toLowerCase(java.util.Locale.ROOT); }
    }
    private record Receipt(String status, String id, String chemical, long amount,
                           String item, int count, long tick) {}
    private record Direct(String id, String chemical, long amount, String item, int count) {}

    private volatile boolean started;
    private volatile boolean close;
    private boolean stopping;
    private Path game;
    private Path evidence;
    private NumenPlayer body;
    private Recipe<?> previousRecipe;
    private Object previousResources;
    private CompletableFuture<Void> reload;
    private long reloadTick;
    private int complete;
    private volatile Task task;
    private volatile Receipt returned;
    private Task dispatched;
    private ToolDispatcher dispatcher;
    private long deadline;
    private volatile String phase = "startup";

    public RecipeLuaFixture() {
        if (run.matches("[a-f0-9]{16}") && !location.isEmpty()) {
            NeoForge.EVENT_BUS.addListener(this::onClientTick);
            NeoForge.EVENT_BUS.addListener(this::onServerTick);
        }
    }

    private void onClientTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (close) {
            if (!stopping) {
                stopping = true;
                mc.stop();
            }
            return;
        }
        try {
            if (!started && mc.screen instanceof TitleScreen) {
                game = Path.of(location);
                need(game.isAbsolute() && game.equals(game.toRealPath())
                        && game.equals(mc.gameDirectory.toPath().toRealPath()), "wrong_game_directory");
                need("21.1.267".equals(FMLLoader.versionInfo().neoForgeVersion()), "wrong_loader");
                Path saves = game.resolve("saves");
                need(!Files.isSymbolicLink(saves), "symlinked_save_directory");
                if (Files.exists(saves)) try (var files = Files.list(saves)) {
                    need(files.findAny().isEmpty(), "existing_save");
                }
                evidence = Files.createFile(game.resolve("craftai-mekanism-lua.jsonl"));
                var settings = new LevelSettings(worldName, GameType.SURVIVAL, false, Difficulty.PEACEFUL,
                        false, new GameRules(), WorldDataConfiguration.DEFAULT);
                log("launch", Map.of("run", run, "world", worldName, "version", "21.1.267",
                        "models", 0, "entry", "MineAI ToolDispatcher"));
                started = true;
                mc.createWorldOpenFlows().createFreshLevel(worldName, settings, new WorldOptions(291217L, false, false),
                        WorldPresets::createNormalWorldDimensions, mc.screen);
            }
            var pending = task;
            if (pending != null && pending != dispatched && ClientNumenLookup.resolve(pending.body) != null) {
                phase = pending.id();
                dispatched = pending;
                if (dispatcher == null) dispatcher = new ToolDispatcher(pending.body,
                        () -> ClientNumenLookup.resolve(pending.body), (name, ignored) -> fail("unexpected_program_cut"));
                deadline = System.currentTimeMillis() + 20_000;
                dispatch(pending);
            }
            if (dispatcher != null && task == dispatched && returned == null) {
                need(System.currentTimeMillis() < deadline, "real_program_deadline");
                dispatcher.tick();
            }
        } catch (Throwable error) {
            fail(error.getMessage());
        }
    }

    private void dispatch(Task p) {
        String lua = """
                local r = workshop.mekanism.crystallizing("%s")
                return "CRAFTAI_LUA_RECEIPT|" .. r.status .. "|" .. r.id .. "|" .. r.chemical .. "|" ..
                       r.amount .. "|" .. r.item .. "|" .. r.count .. "|" .. r.tick
                """.formatted(p.recipe);
        String tool = new ScriptTool().name();
        var call = new LlmToolCall(p.id(), tool, ScriptTool.args(lua).toString());
        dispatcher.run(List.of(call), new ToolPort.Sink() {
            private int starts, endings, finishes, calls;
            private Receipt receipt;

            private void exact(LlmToolCall actual) {
                need(call.equals(actual), "wrong_native_call");
            }
            @Override public void started(LlmToolCall actual) {
                exact(actual);
                need(++starts == 1, "duplicate_native_start");
                log("dispatch", Map.of("case", p.example.name(), "id", p.id(), "program_tool", tool));
            }
            @Override public void ended(LlmToolCall actual, ScriptCall.Ending end, List<ScriptCall.Called> trace) {
                exact(actual);
                need(++endings == 1 && end != null && trace.size() == 1
                        && API.equals(trace.getFirst().function()), "wrong_lua_program_trace");
            }
            @Override public void finished(LlmToolCall actual, String output) {
                exact(actual);
                need(++finishes == 1 && output != null, "missing_program_receipt");
                var matches = RESPONSE.matcher(output);
                need(matches.find(), "native_lua_receipt_missing");
                receipt = new Receipt(matches.group(1), matches.group(2), matches.group(3),
                        Long.parseLong(matches.group(4)), matches.group(5), Integer.parseInt(matches.group(6)),
                        Long.parseLong(matches.group(7)));
                need(!matches.find(), "ambiguous_native_lua_receipt");
            }
            @Override public void called(LlmToolCall actual, ScriptCall.Called detail) {
                exact(actual);
                need(++calls == 1 && API.equals(detail.function()), "wrong_lua_api");
            }
            @Override public void settled() {
                need(starts == 1 && endings == 1 && finishes == 1 && calls == 1
                        && receipt != null && returned == null && task == p, "unsettled_lua_receipt");
                log("tool", Map.of("case", p.example.name(), "id", p.id(), "api", API, "calls", calls,
                        "receipt", receipt, "actual_program", true));
                returned = receipt;
            }
        });
    }

    private void onServerTick(ServerTickEvent.Post event) {
        if (!started || close || !(event.getServer() instanceof IntegratedServer server)) return;
        try {
            Path path = server.getWorldPath(LevelResource.ROOT).normalize();
            need(path.equals(game.resolve("saves").resolve(worldName)) && !server.isPublished()
                    && !server.getWorldData().isAllowCommands(), "wrong_isolated_world");
            var owners = server.getPlayerList().getPlayers().stream()
                    .filter(p -> !(p instanceof NumenPlayer)).toList();
            if (owners.isEmpty()) return;
            need(owners.size() == 1 && owners.getFirst().gameMode.getGameModeForPlayer() == GameType.SURVIVAL,
                    "wrong_fixture_owner");
            var owner = owners.getFirst();
            var level = server.overworld();
            if (owner.serverLevel() != level || !level.hasChunkAt(owner.blockPosition())) return;
            long tick = level.getGameTime();
            if (body == null) {
                phase = "summon";
                body = Companions.summon(server, owner.getUUID(), "RecipeLuaQA", level,
                        Vec3.atBottomCenterOf(owner.blockPosition().offset(1, 0, 0)));
                need(body != null && body.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "wrong_test_companion");
                var policy = path.resolve("serverconfig/worksite-observer.json");
                Files.createDirectories(policy.getParent());
                Files.writeString(policy, JSON.toJson(Map.of("isolated_fixture", true, "enabled", true,
                        "owner", owner.getUUID().toString(), "dimension", "minecraft:overworld",
                        "companions", List.of(body.getUUID().toString()), "sites", List.of(), "radius", 6)),
                        StandardOpenOption.CREATE_NEW);
                previousResources = server.getResourceManager();
                previousRecipe = server.getRecipeManager().byKey(ID).orElseThrow().value();
                arm(Case.BASELINE, tick, RECIPE);
                return;
            }
            need(body.isAlive() && body.serverLevel() == level && body.getInventory().isEmpty(), "fixture_body_changed");
            if (task != null) {
                var pending = task;
                need(tick - pending.armed < 600, "real_program_tick_bound");
                if (returned == null) return;
                verify(server, pending, returned, tick);
                complete++;
                returned = null;
                task = null;
                if (pending.example == Case.BASELINE) {
                    phase = "reload";
                    reloadTick = tick;
                    log("reload_begin", Map.of("tick", tick, "same_recipe", RECIPE));
                    reload = overwrite(server);
                } else if (pending.example == Case.CHANGED) {
                    arm(Case.MISSING, tick, MISSING);
                } else {
                    need(complete == 3, "wrong_case_count");
                    phase = "save";
                    server.saveEverything(true, true, true);
                    log("saved", Map.of("world", worldName, "cases", complete, "models", 0, "inventory_unchanged", true));
                    close = true;
                }
            } else if (reload != null && complete == 1) {
                need(tick - reloadTick < 500, "datapack_reload_tick_bound");
                if (!reload.isDone()) return;
                reload.join();
                need(previousResources != server.getResourceManager()
                        && previousRecipe != server.getRecipeManager().byKey(ID).orElseThrow().value()
                        && server.getPackRepository().getSelectedIds().contains("file/" + PACK), "reload_not_effective");
                log("reload_ready", Map.of("tick", tick, "same_recipe", RECIPE, "resources_changed", true,
                        "recipe_identity_changed", true, "pack_selected", true));
                arm(Case.CHANGED, tick, RECIPE);
            }
        } catch (Throwable error) {
            fail(error.getMessage());
        }
    }

    private void arm(Case example, long tick, String recipe) {
        var armed = new Task(example, body.getUUID(), tick, recipe);
        log("armed", Map.of("case", example.name(), "id", armed.id(), "recipe", recipe, "tick", tick));
        task = armed;
    }

    private void verify(IntegratedServer server, Task p, Receipt got, long tick) {
        if (p.example == Case.MISSING) {
            need(server.getRecipeManager().byKey(ResourceLocation.parse(MISSING)).isEmpty() && got.equals(
                    new Receipt("missing_recipe", "", "", -1, "", -1, -1)), "negative_receipt_mismatch");
            log("checked", Map.of("case", p.example.name(), "id", p.id(), "tick", tick, "direct_absent", true));
            return;
        }
        var r = server.getRecipeManager().byKey(ID).orElseThrow();
        need(r.value() instanceof ChemicalCrystallizerRecipe, "direct_wrong_type");
        var typed = (ChemicalCrystallizerRecipe) r.value();
        var inputs = typed.getInput().getRepresentations();
        var output = typed.getOutputDefinition();
        need(inputs.size() == 1 && output.size() == 1, "direct_non_exact");
        var read = new Direct(r.id().toString(), inputs.getFirst().getTypeRegistryName().toString(),
                inputs.getFirst().getAmount(), BuiltInRegistries.ITEM.getKey(output.getFirst().getItem()).toString(),
                output.getFirst().getCount());
        long wantAmount = p.example == Case.BASELINE ? 1000 : CHANGED_AMOUNT;
        int wantCount = p.example == Case.BASELINE ? 1 : CHANGED_COUNT;
        log("direct", Map.of("case", p.example.name(), "id", p.id(), "server", read,
                "wanted_amount", wantAmount, "wanted_count", wantCount));
        need(read.equals(new Direct(RECIPE, CHEMICAL, wantAmount, ITEM, wantCount)), "direct_actual_quantity_mismatch");
        need(got.equals(new Receipt("effective_exact", read.id, read.chemical, read.amount, read.item, read.count, got.tick))
                && p.armed <= got.tick && got.tick <= tick, "positive_lua_receipt_mismatch");
        log("checked", Map.of("case", p.example.name(), "id", p.id(), "tick", tick, "direct_absent", false));
    }

    private CompletableFuture<Void> overwrite(IntegratedServer server) throws Exception {
        var pack = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK);
        Files.createDirectory(pack);
        int format = SharedConstants.getCurrentVersion().getPackVersion(PackType.SERVER_DATA);
        Files.writeString(pack.resolve("pack.mcmeta"),
                JSON.toJson(Map.of("pack", Map.of("pack_format", format, "description", "CraftAI Lua recipe test"))),
                StandardOpenOption.CREATE_NEW);
        var file = pack.resolve("data/mekanism/recipe/processing/lategame/antimatter_pellet/from_gas.json");
        Files.createDirectories(file.getParent());
        Files.writeString(file, JSON.toJson(Map.of("type", "mekanism:crystallizing",
                "input", Map.of("chemical", CHEMICAL, "amount", CHANGED_AMOUNT),
                "output", Map.of("id", ITEM, "count", CHANGED_COUNT))), StandardOpenOption.CREATE_NEW);
        var repo = server.getPackRepository();
        var packs = new ArrayList<>(repo.getSelectedIds());
        repo.reload();
        String added = "file/" + PACK;
        need(repo.getAvailableIds().contains(added) && !packs.contains(added), "test_datapack_missing_or_already_loaded");
        packs.add(added);
        return server.reloadResources(packs);
    }

    private synchronized void log(String stage, Object payload) {
        try {
            Files.writeString(evidence, JSON.toJson(Map.of("stage", stage, "data", payload)) + "\n",
                    StandardOpenOption.APPEND);
        } catch (Exception error) {
            throw new IllegalStateException("evidence_write_failed", error);
        }
    }

    private static void need(boolean yes, String reason) {
        if (!yes) throw new IllegalStateException(reason);
    }

    private synchronized void fail(String reason) {
        if (close) return;
        if (evidence != null) {
            String safe = reason != null && reason.matches("[a-z_]{1,85}") ? reason : "unclassified_game_error";
            try { log("failed", Map.of("phase", phase, "reason", safe)); }
            catch (RuntimeException ignored) {}
        }
        close = true;
    }
}
