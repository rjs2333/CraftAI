package craftai.powahqa;

import owmii.powah.Powah;
import owmii.powah.block.energizing.EnergizingOrbTile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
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
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** CI-only witness: a native Powah cycle with independent read-only MineAI Lua observations. */
@Mod("craftai_powah_orb_witness")
public final class OrbFixture {
    private static final Gson JSON = new Gson();
    private static final String API = "workshop.powah.orb";
    private static final ResourceLocation ORB = ResourceLocation.parse("powah:energizing_orb");
    private static final ResourceLocation RECIPE = ResourceLocation.parse("powah:energizing/nitro_crystal");
    private static final String PRODUCT = "powah:crystal_nitro";
    private static final long BASE = 20_000_000L, SCALED = 10_000_000L, PART = 2_500_000L;
    private static final Pattern RESULT = Pattern.compile("ORB_OBS[|]([a-z_]+)[|]([a-z_]+)[|]"
            + "([a-z0-9_:/.-]*)[|](-?\\d+)[|](-?\\d+)[|](-?\\d+)[|]([a-z0-9_:/.-]*)[|](-?\\d+)"
            + "[|]([a-z0-9_:/.,=-]*)[|](-?\\d+)");
    private final String run = System.getProperty("craftai.live.run", "");
    private final String location = System.getProperty("craftai.live.game", "");
    private final String worldName = "craftai-powah-orb-" + run;
    private enum Case { EMPTY, MATCHED, PARTIAL, OUTPUT, DENIED }
    private record Task(Case example, UUID body, long armed) {
        String id() { return "orb-" + example.name().toLowerCase(java.util.Locale.ROOT); }
    }
    private record Receipt(String status, String state, String recipe, long stored, long required,
                           long remaining, String product, int count, String slots, long tick) {}
    private record Native(String recipe, boolean flag, long stored, long capacity, long scaled,
                          String expected, int count, String slots) {}

    private volatile boolean entered, close;
    private boolean stopping, firstClientTick, firstServerTick;
    private Path game, evidence, lease;
    private NumenPlayer body;
    private EnergizingOrbTile orb;
    private BlockPos at;
    private Native before;
    private String policy;
    private int completed;
    private Double initialRatio;
    private volatile Task task;
    private volatile Receipt returned;
    private Task dispatched;
    private ToolDispatcher dispatcher;
    private long deadline;
    private volatile String phase = "startup";

    public OrbFixture() {
        marker("fixture_entry");
        if (!run.matches("[a-f0-9]{16}") || location.isEmpty()
                || !"powah_orb_read".equals(System.getProperty("craftai.live.mode"))) {
            marker("entry_rejected");
            throw new IllegalStateException("fixture_launch_flags_missing");
        }
        marker("entry_accepted");
        NeoForge.EVENT_BUS.addListener(this::onClientTick);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
    }

    // Only fixed literals and case-derived stages. Never record source data or error text here.
    private static void marker(String stage) {
        System.out.println("CRAFTAI_POWAH_BRIDGE_V1 " + stage);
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
                for (String mod : List.of("powah", "cloth_config", "guideme")) {
                    need(ModList.get().isLoaded(mod), "one_exact_mod_absent");
                }
                Path saves = game.resolve("saves");
                need(!Files.isSymbolicLink(saves), "symlinked_save_directory");
                if (Files.exists(saves)) try (var files = Files.list(saves)) {
                    need(files.findAny().isEmpty(), "existing_save");
                }
                evidence = Files.createFile(game.resolve("craftai-powah-orb.jsonl"));
                var settings = new LevelSettings(worldName, GameType.CREATIVE, false, Difficulty.PEACEFUL,
                        false, new GameRules(), WorldDataConfiguration.DEFAULT);
                log("launch", Map.of("run", run, "world", worldName, "version", "21.1.267",
                        "profiles", "powah_6_2_10_flat_creative", "models", 0));
                entered = true;
                marker("world_requested");
                mc.createWorldOpenFlows().createFreshLevel(worldName, settings, new WorldOptions(291217L, false, false),
                        access -> access.registryOrThrow(Registries.WORLD_PRESET)
                                .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            }
            var pending = task;
            if (pending != null && pending != dispatched && ClientNumenLookup.resolve(pending.body) != null) {
                phase = pending.id();
                dispatched = pending;
                if (dispatcher == null) dispatcher = new ToolDispatcher(pending.body,
                        () -> ClientNumenLookup.resolve(pending.body), (name, ignored) -> fail("unexpected_program_cut"));
                deadline = System.currentTimeMillis() + 20_000;
                caseMarker(pending.example(), "lua_dispatched");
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
                local r = workshop.powah.orb(%d, %d, %d)
                local slots = {}
                for _, s in ipairs(r.slots) do slots[#slots + 1] = s.index .. "=" .. s.item .. "=" .. s.count end
                return "ORB_OBS|" .. r.status .. "|" .. r.state .. "|" .. r.recipe .. "|" .. r.stored_fe .. "|" ..
                   r.required_fe .. "|" .. r.remaining_fe .. "|" .. r.expected_item .. "|" .. r.expected_count .. "|" ..
                   table.concat(slots, ",") .. "|" .. r.tick
                """.formatted(at.getX(), at.getY(), at.getZ());
        String tool = new ScriptTool().name();
        var call = new LlmToolCall(p.id(), tool, ScriptTool.args(lua).toString());
        dispatcher.run(List.of(call), new ToolPort.Sink() {
            private int starts, endings, finishes, calls;
            private Receipt receipt;
            private void exact(LlmToolCall actual) { need(call.equals(actual), "wrong_native_call"); }
            @Override public void started(LlmToolCall actual) {
                exact(actual);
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
                receipt = new Receipt(m.group(1), m.group(2), m.group(3), Long.parseLong(m.group(4)),
                        Long.parseLong(m.group(5)), Long.parseLong(m.group(6)), m.group(7),
                        Integer.parseInt(m.group(8)), m.group(9), Long.parseLong(m.group(10)));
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
                caseMarker(p.example(), "lua_settled");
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
            var world = server.getWorldPath(LevelResource.ROOT).normalize();
            need(world.equals(game.resolve("saves").resolve(worldName)) && !server.isPublished()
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
                phase = "plant";
                var front = owner.blockPosition();
                at = front.relative(Direction.NORTH, 3);
                if (!level.hasChunkAt(at)) return;
                need(level.getBlockState(front).isAir() && level.getBlockState(at).isAir()
                        && BuiltInRegistries.BLOCK.containsKey(ORB), "wrong_stage_site");
                need(level.setBlockAndUpdate(at, BuiltInRegistries.BLOCK.get(ORB).defaultBlockState())
                        && level.getBlockEntity(at) instanceof EnergizingOrbTile, "native_orb_placement_failed");
                orb = (EnergizingOrbTile) level.getBlockEntity(at);
                body = Companions.summon(server, owner.getUUID(), "PowahOrbLuaQA", level,
                        net.minecraft.world.phys.Vec3.atBottomCenterOf(front));
                need(body != null, "missing_test_companion");
                initialRatio = Powah.config().general.energizing_energy_ratio;
                Powah.config().general.energizing_energy_ratio = 0.5; // In-memory, QA process only.
                lease = world.resolve("serverconfig/worksite-observer.json");
                Files.createDirectories(lease.getParent());
                need(!Files.exists(lease), "existing_observer_policy");
                marker("companion_ready");
            }
            need(body.isAlive() && body.serverLevel() == level && level.hasChunkAt(at)
                    && level.getBlockEntity(at) == orb, "fixture_identity_changed");
            if (task == null) {
                var example = Case.values()[completed];
                phase = "stage";
                transition(example, level);
                var site = Map.of("x", at.getX(), "y", at.getY(), "z", at.getZ(), "kind", "station", "block", ORB.toString());
                policy = JSON.toJson(Map.of("isolated_fixture", true, "enabled", true, "owner", owner.getUUID().toString(),
                        "dimension", "minecraft:overworld", "companions", List.of(body.getUUID().toString()),
                        "sites", example == Case.DENIED ? List.of() : List.of(site), "radius", 6));
                Files.writeString(lease, policy);
                before = nativeState();
                var armed = new Task(example, body.getUUID(), tick);
                log("armed", Map.of("case", example.name(), "id", armed.id(), "tick", tick, "native", before,
                        "permit", example != Case.DENIED));
                caseMarker(example, "armed");
                task = armed;
                return;
            }
            var pending = task;
            need(tick - pending.armed < 600, "real_program_tick_bound");
            var got = returned;
            if (got == null) return;
            need(before.equals(nativeState()) && policy.equals(Files.readString(lease)), "read_changed_orb_or_policy");
            verify(pending, got, tick);
            log("checked", Map.of("case", pending.example.name(), "id", pending.id(), "tick", tick,
                    "native", nativeState(), "unchanged", true));
            caseMarker(pending.example(), "verified");
            completed++;
            returned = null;
            task = null;
            if (completed == Case.values().length) {
                phase = "save";
                marker("save_started");
                restore();
                server.saveEverything(true, true, true);
                log("saved", Map.of("world", worldName, "cases", completed, "models", 0,
                        "private_site", List.of(at.getX(), at.getY(), at.getZ())));
                marker("save_recorded");
                close = true;
            }
        } catch (Throwable error) { fail(error.getMessage()); }
    }

    private void transition(Case example, ServerLevel level) {
        switch (example) {
            case EMPTY -> need(nativeState().slots.isEmpty() && orb.getBuffer().getStored() == 0
                    && orb.getBuffer().getCapacity() == 0, "orb_not_empty_before_test");
            case MATCHED -> {
                var blazing = BuiltInRegistries.ITEM.get(ResourceLocation.parse("powah:blazing_crystal_block"));
                need(blazing != Items.AIR, "missing_powah_ingredient");
                var inv = orb.getInventory();
                ItemStack[] material = {new ItemStack(Items.NETHER_STAR), new ItemStack(Items.REDSTONE_BLOCK),
                        new ItemStack(Items.REDSTONE_BLOCK), new ItemStack(blazing)};
                for (int i = 0; i < material.length; i++) {
                    need(inv.insertItem(i + 1, material[i], false).isEmpty(), "native_input_not_inserted");
                }
                var real = orb.currRecipe();
                var registered = level.getRecipeManager().byKey(RECIPE).orElse(null);
                need(orb.containRecipe() && real != null && registered != null && real.id().equals(RECIPE)
                        && real.value() == registered.value(), "not_the_effective_powah_recipe");
                var recipe = real.value();
                need(recipe.getEnergy() == BASE && recipe.getScaledEnergy() == SCALED
                        && recipe.getResultItem().getCount() == 16 && PRODUCT.equals(id(recipe.getResultItem()))
                        && orb.getBuffer().getStored() == 0 && orb.getBuffer().getCapacity() == SCALED,
                        "native_first_scaled_observation_mismatch");
                log("native_recipe", Map.of("registered", true, "id", RECIPE.toString(),
                        "base", BASE, "scaled", SCALED, "expected", PRODUCT, "count", 16));
            }
            case PARTIAL -> need(orb.fillEnergy(PART) == PART && orb.getBuffer().getStored() == PART
                    && orb.getInventory().getStackInSlot(0).isEmpty(), "native_partial_fill_failed");
            case OUTPUT -> {
                need(orb.fillEnergy(SCALED - PART) == SCALED - PART
                        && orb.getBuffer().getStored() == 0 && orb.getBuffer().getCapacity() == 0
                        && nativeState().slots.equals("0=" + PRODUCT + "=16"), "native_cycle_did_not_produce_output");
                log("native_completion", Map.of("output_slot", 0, "product", PRODUCT, "count", 16, "new_output", true));
            }
            case DENIED -> need(nativeState().slots.equals("0=" + PRODUCT + "=16"), "native_output_missing_before_denial");
        }
    }

    private Native nativeState() {
        var active = orb.currRecipe();
        var inv = orb.getInventory();
        need(inv.getSlots() == 7, "wrong_powah_slot_shape");
        var slots = new ArrayList<String>();
        for (int i = 0; i < inv.getSlots(); i++) {
            var stack = inv.getStackInSlot(i);
            if (!stack.isEmpty()) slots.add(i + "=" + id(stack) + "=" + stack.getCount());
        }
        return new Native(active == null ? "" : active.id().toString(), orb.containRecipe(), orb.getBuffer().getStored(),
                orb.getBuffer().getCapacity(), active == null ? -1 : active.value().getScaledEnergy(),
                active == null ? "" : id(active.value().getResultItem()),
                active == null ? -1 : active.value().getResultItem().getCount(), String.join(",", slots));
    }

    private void verify(Task p, Receipt got, long tick) {
        if (p.example == Case.DENIED) {
            need(got.equals(new Receipt("unavailable", "unknown", "", -1, -1, -1, "", -1, "", -1)), "denial_disclosed_native_state");
            return;
        }
        need(p.armed <= got.tick && got.tick <= tick, "stale_lua_observation");
        if (p.example == Case.MATCHED || p.example == Case.PARTIAL) {
            need(got.equals(new Receipt("observed", "matching_recipe", before.recipe, before.stored, before.capacity,
                    before.scaled - before.stored, before.expected, before.count, before.slots, got.tick)),
                    "lua_disagrees_with_native_progress");
        } else {
            String state = before.flag ? "unconfirmed_recipe" : "idle";
            need(got.equals(new Receipt("observed", state, "", -1, -1, -1, "", -1, before.slots, got.tick)),
                    "lua_misreported_empty_or_output");
        }
    }

    private static String id(ItemStack stack) { return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(); }

    private synchronized void restore() {
        if (initialRatio != null) {
            Powah.config().general.energizing_energy_ratio = initialRatio;
            initialRatio = null;
        }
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
        restore();
        close = true;
    }
}
