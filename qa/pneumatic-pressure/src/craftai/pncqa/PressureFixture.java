package craftai.pncqa;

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
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.concurrent.CompletableFuture;
import me.desht.pneumaticcraft.api.crafting.recipe.PressureChamberRecipe;
import net.minecraft.SharedConstants;
import net.minecraft.server.packs.PackType;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
/** One disposable world with an actual reload and six real MineAI Lua observations. */
@Mod("craftai_pneumatic_pressure_witness")
public final class PressureFixture {
    private static final Gson JSON = new Gson();
    private static final String API = "workshop.pneumatic.pressure_recipe";
    private static final String RECIPE = "pneumaticcraft:pressure_chamber/compressed_iron_ingot";
    private static final String TYPE = "pneumaticcraft:pressure_chamber";
    private static final String INPUT = "c:ingots/iron";
    private static final String OUTPUT = "pneumaticcraft:ingot_iron_compressed";
    private static final String MISSING = "craftai_qa:deliberately_missing";
    private static final String DYNAMIC = "pneumaticcraft:pressure_chamber/pressure_chamber_enchanting";
    private static final String OTHER_TYPE = "minecraft:crafting_table";
    private static final String PACK = "craftai-pneumatic-pressure-override";
    private static final String MODE = "pneumatic_pressure_read";
    private static final String PROFILE = "PressureLuaQA";
    private static final double NEW_BAR = 3.25;
    private static final int NEW_INPUT = 2, NEW_OUTPUT = 3;
    private static final long LOOKUP_WINDOW = java.util.concurrent.TimeUnit.SECONDS.toNanos(20);
    private static final Pattern RESULT = Pattern.compile(
            "PNC_OBS[|]([a-z_]+)[|]([a-z0-9_:/.-]*)[|](-?\\d+(?:\\.\\d+)?)[|]([a-z_]*)[|]([a-z0-9_:/.-]*)"
                    + "[|](-?\\d+)[|]([a-z0-9_:/.-]*)[|](-?\\d+)[|](-?\\d+)");
    private static final ResourceLocation NATIVE_ID = ResourceLocation.parse(RECIPE);
    private final String run = System.getProperty("craftai.live.run", "");
    private final String location = System.getProperty("craftai.live.game", "");
    private final String worldName = "craftai-pneumatic-pressure-" + run;

    private enum Case { BASELINE, CHANGED, MISSING, WRONG_TYPE, DYNAMIC, DENIED }
    private record Binding(UUID id, long sinceNanos) {}
    private record Task(Case example, UUID body, long armed, String query) {
        String id() { return "pnc-" + example.name().toLowerCase(java.util.Locale.ROOT); }
    }
    private record Receipt(String status, String recipe, double pressure, String kind, String input, int consume,
                           String output, int produce, long tick) {}
    private record Direct(String recipe, double pressure, String kind, String input, int consume, String output, int produce) {}
    private volatile Binding binding, ready;
    private volatile boolean entered, close;
    private boolean stopping, firstClientTick, firstServerTick;
    private Path game, evidence, policy;
    private NumenPlayer body;
    private List<ItemStack> before;
    private Recipe<?> previousRecipe;
    private Object previousResources;
    private CompletableFuture<Void> reload;
    private long reloadTick;
    private int completed;
    private volatile Task task;
    private volatile Receipt returned;
    private Task firstSeen, dispatched;
    private long firstSeenAt, deadline;
    private ToolDispatcher dispatcher;
    private volatile String phase = "startup";

    public PressureFixture() {
        marker("fixture_entry");
        if (!run.matches("[a-f0-9]{16}") || location.isEmpty() || !MODE.equals(System.getProperty("craftai.live.mode"))
                || !Boolean.getBoolean("craftai.live.pneumatic.trace") || !PROFILE.matches("[A-Za-z0-9_]{1,16}")) {
            marker("entry_rejected");
            throw new IllegalStateException("fixture_launch_flags_missing");
        }
        marker("entry_accepted");
        NeoForge.EVENT_BUS.addListener(this::onClientTick);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
    }

    private static void marker(String stage) {
        System.out.println("CRAFTAI_PNC_BRIDGE_V1 " + stage);
        System.out.flush();
    }

    private static void caseMarker(Case example, String stage) {
        marker(example.name().toLowerCase(java.util.Locale.ROOT) + "_" + stage);
    }
    private void onClientTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!firstClientTick) {
            firstClientTick = true;
            marker("first_client_tick");
        }
        if (close) {
            if (!stopping) {
                stopping = true;
                marker("shutdown_requested");
                mc.stop();
            }
            return;
        }
        try {
            if (!entered && mc.screen instanceof TitleScreen) {
                marker("title_reached");
                game = Path.of(location);
                need(game.isAbsolute() && game.equals(game.toRealPath())
                        && game.equals(mc.gameDirectory.toPath().toRealPath()), "wrong_game_directory");
                need("21.1.267".equals(FMLLoader.versionInfo().neoForgeVersion()), "wrong_loader");
                for (String mod : List.of("pneumaticcraft")) {
                    need(ModList.get().isLoaded(mod), "one_exact_mod_absent");
                }
                Path saves = game.resolve("saves");
                need(!Files.isSymbolicLink(saves), "symlinked_save_directory");
                if (Files.exists(saves)) try (var files = Files.list(saves)) {
                    need(files.findAny().isEmpty(), "existing_save");
                }
                evidence = Files.createFile(game.resolve("craftai-pneumatic-pressure.jsonl"));
                var settings = new LevelSettings(worldName, GameType.CREATIVE, false, Difficulty.PEACEFUL,
                        false, new GameRules(), WorldDataConfiguration.DEFAULT);
                log("launch", Map.of("run", run, "world", worldName, "version", "21.1.267",
                        "profiles", "pneumaticcraft_8_2_24_flat_creative", "models", 0));
                entered = true;
                marker("world_requested");
                mc.createWorldOpenFlows().createFreshLevel(worldName, settings, new WorldOptions(291217L, false, false),
                        access -> access.registryOrThrow(Registries.WORLD_PRESET)
                                .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            }
            var waiting = binding;
            if (waiting != null && ready != waiting) {
                need(System.nanoTime() - waiting.sinceNanos < LOOKUP_WINDOW, "companion_client_bind_timeout");
                if (ClientNumenLookup.resolve(waiting.id) != null) {
                    marker("companion_client_bound");
                    ready = waiting;
                }
            }
            var pending = task;
            if (pending != null && pending != dispatched) {
                if (firstSeen != pending) {
                    firstSeen = pending;
                    firstSeenAt = System.nanoTime();
                    caseMarker(pending.example, "client_task_seen");
                }
                need(System.nanoTime() - firstSeenAt < LOOKUP_WINDOW, "client_task_bind_lost");
                if (ClientNumenLookup.resolve(pending.body) != null) {
                    phase = pending.id();
                    dispatched = pending;
                    if (dispatcher == null) dispatcher = new ToolDispatcher(pending.body,
                            () -> ClientNumenLookup.resolve(pending.body), (name, ignored) -> fail("unexpected_program_cut"));
                    deadline = System.currentTimeMillis() + 20_000;
                    dispatch(pending);
                }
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
                local r = workshop.pneumatic.pressure_recipe("%s")
                local i = r.inputs[1] or {kind='',selector='',count=-1}
                local o = r.outputs[1] or {item='',count=-1}
                if r.status == 'effective_exact' then assert(#r.inputs == 1 and #r.outputs == 1)
                else assert(#r.inputs == 0 and #r.outputs == 0) end
                assert(r.actual_pressure == nil and r.produced == nil)
                return "PNC_OBS|" .. r.status .. "|" .. r.id .. "|" .. r.required_bar .. "|" .. i.kind .. "|" ..
                    i.selector .. "|" .. i.count .. "|" .. o.item .. "|" .. o.count .. "|" .. r.tick
                """.formatted(p.query);
        String tool = new ScriptTool().name();
        var call = new LlmToolCall(p.id(), tool, ScriptTool.args(lua).toString());
        dispatcher.run(List.of(call), new ToolPort.Sink() {
            private int starts, endings, finishes, calls;
            private Receipt receipt;
            private void exact(LlmToolCall actual) { need(call.equals(actual), "wrong_native_call"); }
            @Override public void started(LlmToolCall actual) {
                exact(actual);
                caseMarker(p.example, "lua_dispatched");
                need(++starts == 1 && "lua".equals(tool), "wrong_native_tool");
            }
            @Override public void ended(LlmToolCall actual, ScriptCall.Ending end, List<ScriptCall.Called> trace) {
                exact(actual);
                need(++endings == 1 && end != null && trace.size() == 1
                        && API.equals(trace.getFirst().function()), "wrong_lua_program_trace");
            }
            @Override public void finished(LlmToolCall actual, String output) {
                exact(actual);
                need(++finishes == 1 && output != null, "missing_program_receipt");
                var m = RESULT.matcher(output);
                need(m.find(), "native_lua_receipt_missing");
                receipt = new Receipt(m.group(1), m.group(2), Double.parseDouble(m.group(3)), m.group(4), m.group(5),
                        Integer.parseInt(m.group(6)), m.group(7), Integer.parseInt(m.group(8)), Long.parseLong(m.group(9)));
                need(!m.find(), "ambiguous_native_lua_receipt");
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
                caseMarker(p.example, "lua_settled");
                returned = receipt;
            }
        });
    }

    private void onServerTick(ServerTickEvent.Post event) {
        if (!entered || close || !(event.getServer() instanceof IntegratedServer server)) return;
        if (!firstServerTick) {
            firstServerTick = true;
            marker("first_integrated_tick");
        }
        try {
            Path path = server.getWorldPath(LevelResource.ROOT).normalize();
            need(path.equals(game.resolve("saves").resolve(worldName)) && !server.isPublished()
                    && !server.getWorldData().isAllowCommands(), "wrong_isolated_world");
            var owners = server.getPlayerList().getPlayers().stream().filter(p -> !(p instanceof NumenPlayer)).toList();
            if (owners.isEmpty()) return;
            need(owners.size() == 1 && owners.getFirst().gameMode.getGameModeForPlayer() == GameType.CREATIVE,
                    "wrong_fixture_owner");
            var owner = owners.getFirst();
            var level = server.overworld();
            if (owner.serverLevel() != level || !level.hasChunkAt(owner.blockPosition())) return;
            long tick = level.getGameTime();
            if (body == null) {
                phase = "bind";
                body = Companions.summon(server, owner.getUUID(), PROFILE, level,
                        Vec3.atBottomCenterOf(owner.blockPosition()));
                need(body != null, "wrong_test_companion");
                policy = path.resolve("serverconfig/worksite-observer.json");
                Files.createDirectories(policy.getParent());
                writePolicy(owner.getUUID(), true, true);
                before = body.getInventory().items.stream().map(ItemStack::copy).toList();
                marker("companion_ready");
                binding = new Binding(body.getUUID(), System.nanoTime());
                return;
            }
            need(body.isAlive() && body.serverLevel() == level, "fixture_body_changed");
            if (ready != binding) {
                need(System.nanoTime() - binding.sinceNanos < LOOKUP_WINDOW, "companion_client_bind_timeout");
                return;
            }
            if (task != null) {
                var pending = task;
                need(tick - pending.armed < 600, "real_program_tick_bound");
                var got = returned;
                if (got == null) return;
                need(sameInventory(), "read_changed_fixture_inventory");
                verify(server, pending, got, tick);
                completed++;
                returned = null;
                task = null;
                if (pending.example == Case.BASELINE) {
                    phase = "reload";
                    previousResources = server.getResourceManager();
                    previousRecipe = server.getRecipeManager().byKey(NATIVE_ID).orElseThrow().value();
                    reloadTick = tick;
                    marker("reload_requested");
                    log("reload_begin", Map.of("tick", tick, "recipe", RECIPE));
                    reload = overwrite(server);
                } else if (pending.example == Case.DENIED) {
                    need(completed == Case.values().length, "wrong_case_count");
                    phase = "save";
                    marker("save_started");
                    server.saveEverything(true, true, true);
                    log("saved", Map.of("world", worldName, "cases", completed, "models", 0, "body", body.getUUID().toString(),
                            "main_filled", before.stream().filter(i -> !i.isEmpty()).count(), "inventory_unchanged", true));
                    marker("save_recorded");
                    close = true;
                }
                return;
            }
            if (completed == 1) {
                need(reload != null && tick - reloadTick < 500, "reload_tick_limit");
                if (!reload.isDone()) return;
                reload.join();
                need(previousResources != server.getResourceManager()
                        && previousRecipe != server.getRecipeManager().byKey(NATIVE_ID).orElseThrow().value()
                        && server.getPackRepository().getSelectedIds().contains("file/" + PACK), "reload_not_effective");
                log("reload_ready", Map.of("tick", tick, "recipe", RECIPE, "resources_changed", true,
                        "recipe_changed", true, "pack_selected", true));
                marker("reload_effective");
            }
            var next = Case.values()[completed];
            if (next == Case.DENIED) writePolicy(owner.getUUID(), false, false);
            var query = switch (next) { case MISSING -> MISSING; case WRONG_TYPE -> OTHER_TYPE; case DYNAMIC -> DYNAMIC; default -> RECIPE; };
            var armed = new Task(next, body.getUUID(), tick, query);
            log("armed", Map.of("case", next.name(), "id", armed.id(), "tick", tick, "recipe", query,
                    "permit", next != Case.DENIED));
            task = armed;
            caseMarker(next, "armed");
        } catch (Throwable error) { fail(error.getMessage()); }
    }

    private void writePolicy(UUID owner, boolean enabled, boolean fresh) throws Exception {
        Files.writeString(policy, JSON.toJson(Map.of("isolated_fixture", true, "enabled", enabled,
                "owner", owner.toString(), "dimension", "minecraft:overworld",
                "companions", List.of(body.getUUID().toString()), "sites", List.of(), "radius", 6)),
                fresh ? StandardOpenOption.CREATE_NEW : StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE);
    }

    private boolean sameInventory() {
        var slots = body.getInventory().items;
        if (slots.size() != before.size()) return false;
        for (int i = 0; i < slots.size(); i++) if (!ItemStack.matches(before.get(i), slots.get(i))) return false;
        return true;
    }

    private void verify(IntegratedServer server, Task p, Receipt got, long tick) throws Exception {
        if (p.example == Case.MISSING || p.example == Case.WRONG_TYPE || p.example == Case.DYNAMIC) {
            var holder = server.getRecipeManager().byKey(ResourceLocation.parse(p.query));
            if (p.example == Case.MISSING) {
                need(holder.isEmpty(), "missing_control_present");
                log("direct", Map.of("case", p.example.name(), "id", p.id(), "exists", false, "pressure_type", false));
            } else if (p.example == Case.WRONG_TYPE) {
                need(holder.isPresent() && !(holder.get().value() instanceof PressureChamberRecipe), "wrong_type_control_missing");
                log("direct", Map.of("case", p.example.name(), "id", p.id(), "exists", true, "pressure_type", false));
            } else {
                var value = holder.orElseThrow().value();
                var fixed = server.getRecipeManager().byKey(NATIVE_ID).orElseThrow().value();
                need(value instanceof PressureChamberRecipe && value.getType() == fixed.getType()
                        && value.getClass() != fixed.getClass(), "dynamic_pressure_control_missing");
                log("direct", Map.of("case", p.example.name(), "id", p.id(), "exists", true, "pressure_type", true,
                        "different_concrete_recipe", true));
            }
            String status = switch (p.example) {
                case MISSING -> "missing_recipe";
                case WRONG_TYPE -> "wrong_recipe_type";
                default -> "unsupported_recipe";
            };
            need(got.equals(unavailable(status)), "bad_negative_lua_receipt");
        } else {
            var actual = direct(server);
            var expected = p.example == Case.BASELINE ? new Direct(RECIPE, 2.0, "tag", INPUT, 1, OUTPUT, 1)
                    : new Direct(RECIPE, NEW_BAR, "tag", INPUT, NEW_INPUT, OUTPUT, NEW_OUTPUT);
            need(actual.equals(expected), "native_definition_disagrees");
            log("direct", Map.of("case", p.example.name(), "id", p.id(), "native", actual));
            if (p.example == Case.DENIED) {
                need(!com.google.gson.JsonParser.parseString(Files.readString(policy)).getAsJsonObject()
                        .get("enabled").getAsBoolean() && got.equals(unavailable("unavailable")), "denial_disclosed_recipe");
            } else {
                need(p.armed <= got.tick && got.tick <= tick && got.equals(new Receipt("effective_exact", actual.recipe,
                        actual.pressure, actual.kind, actual.input, actual.consume, actual.output, actual.produce, got.tick)),
                        "lua_disagrees_with_native");
            }
        }
        log("checked", Map.of("case", p.example.name(), "id", p.id(), "tick", tick, "inventory_unchanged", true));
        caseMarker(p.example, "verified");
    }

    private static Receipt unavailable(String status) {
        return new Receipt(status, "", -1, "", "", -1, "", -1, -1);
    }

    private Direct direct(IntegratedServer server) throws Exception {
        var holder = server.getRecipeManager().byKey(NATIVE_ID).orElseThrow();
        need(holder.value() instanceof PressureChamberRecipe, "native_pressure_recipe_absent");
        var r = (PressureChamberRecipe) holder.value();
        need(r.getInputs().size() == 1 && r.getOutputs().size() == 1
                && TYPE.equals(BuiltInRegistries.RECIPE_TYPE.getKey(r.getType()).toString()), "native_pressure_recipe_shape");
        var input = r.getInputs().getFirst();
        // Inspect the native patched Ingredient values independently of CraftAI's codec/selector.
        var values = (Object[]) Ingredient.class.getMethod("getValues").invoke(input.ingredient());
        need(values.length == 1 && values[0].getClass().getName().equals(
                "net.minecraft.world.item.crafting.Ingredient$TagValue"), "native_selector_not_single_tag");
        var tag = values[0].getClass().getMethod("tag").invoke(values[0]);
        need(tag instanceof TagKey<?>, "native_selector_tag_missing");
        var output = r.getOutputs().getFirst();
        return new Direct(holder.id().toString(), r.getPressure(), "tag", ((TagKey<?>) tag).location().toString(),
                input.count(), BuiltInRegistries.ITEM.getKey(output.getItem()).toString(), output.getCount());
    }

    private CompletableFuture<Void> overwrite(IntegratedServer server) throws Exception {
        var path = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK);
        Files.createDirectory(path);
        int format = SharedConstants.getCurrentVersion().getPackVersion(PackType.SERVER_DATA);
        Files.writeString(path.resolve("pack.mcmeta"), JSON.toJson(Map.of("pack",
                Map.of("pack_format", format, "description", "CraftAI pressure Lua test"))), StandardOpenOption.CREATE_NEW);
        var resource = path.resolve("data/pneumaticcraft/recipe/pressure_chamber/compressed_iron_ingot.json");
        Files.createDirectories(resource.getParent());
        Files.writeString(resource, JSON.toJson(Map.of("type", TYPE, "pressure", NEW_BAR, "inputs",
                List.of(Map.of("tag", INPUT, "count", NEW_INPUT)), "results",
                List.of(Map.of("id", OUTPUT, "count", NEW_OUTPUT)))), StandardOpenOption.CREATE_NEW);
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
        } catch (Exception error) { throw new IllegalStateException("evidence_write_failed", error); }
    }

    private static void need(boolean yes, String reason) {
        if (!yes) throw new IllegalStateException(reason);
    }

    private synchronized void fail(String reason) {
        if (close) return;
        marker("fixture_rejected");
        if (evidence != null) {
            String safe = reason != null && reason.matches("[a-z_]{1,85}") ? reason : "unclassified_game_error";
            try { log("failed", Map.of("phase", phase, "reason", safe)); }
            catch (RuntimeException ignored) {}
        }
        close = true;
    }
}
