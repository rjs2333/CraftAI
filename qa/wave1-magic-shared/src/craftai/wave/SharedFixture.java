package craftai.wave;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.client.agent.ToolDispatcher;
import com.dwinovo.numen.entity.Companions;
import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.Gson;
import craftai.wave.ars.ArsApparatusCases;
import craftai.wave.occultism.OccultismRitualCases;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.Registries;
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

/** One fresh integrated world, one body, one keyless dispatcher and one explicit save sequence. */
@Mod("craftai_wave_shared_witness")
public final class SharedFixture {
    private static final Gson JSON = new Gson();
    private static final long LIMIT = 20_000_000_000L;
    private static final String NAME = "CraftWaveQA";
    private static final String MODE = "ars_occultism_readonly";
    private final String run = System.getProperty("craftai.live.run", "");
    private final String worldName = "craftai-wave-shared-" + run;
    private final String location = System.getProperty("craftai.live.game", "");

    @FunctionalInterface private interface Verify { Object run(ServerLevel level, NumenPlayer body); }
    @FunctionalInterface private interface Prepare { Program run(ServerLevel level, NumenPlayer body); }
    private record Program(Supplier<LlmToolCall> call, Function<Consumer<Verify>, ToolPort.Sink> sink) {}
    private record Case(String id, boolean denied, Prepare prepare) {}
    private record Binding(UUID body, long time) {}
    private record Pending(Case next, Program program, long tick, long deadline) {}
    private record Completed(Pending pending, Verify verify) {}

    private static Case ars(ArsApparatusCases.Case target) {
        return new Case(target.id(), target == ArsApparatusCases.Case.DENIED, (level, body) -> {
            var ticket = ArsApparatusCases.prepare(target, level, body);
            return new Program(() -> ArsApparatusCases.call(ticket), receiver -> ArsApparatusCases.sink(ticket,
                    receipt -> receiver.accept((verifyLevel, verifyBody) ->
                            ArsApparatusCases.verify(ticket, verifyLevel, verifyBody, receipt))));
        });
    }

    private static Case occultism(OccultismRitualCases.Case target) {
        return new Case(target.id(), target == OccultismRitualCases.Case.DENIED, (level, body) -> {
            var ticket = OccultismRitualCases.prepare(target, level, body);
            return new Program(() -> OccultismRitualCases.call(ticket), receiver -> OccultismRitualCases.sink(ticket,
                    receipt -> receiver.accept((verifyLevel, verifyBody) ->
                            OccultismRitualCases.verify(ticket, verifyLevel, verifyBody, receipt))));
        });
    }

    private static Case probe(ReadonlyProbe.Plan plan) {
        return new Case(plan.id(), false, (level, body) -> {
            var ticket = ReadonlyProbe.prepare(plan, level, body);
            return new Program(() -> ReadonlyProbe.call(ticket), receiver -> ReadonlyProbe.sink(ticket,
                    receipt -> receiver.accept((verifyLevel, verifyBody) ->
                            ReadonlyProbe.verify(ticket, verifyLevel, verifyBody, receipt))));
        });
    }

    // Registration order is a QA fixture; permission is revoked once for the entire final group.
    private static final List<Case> CASES = List.of(
            ars(ArsApparatusCases.Case.STOCK), occultism(OccultismRitualCases.Case.WORMHOLE),
            probe(ReadonlyProbe.Plan.IF_ABSENT),
            ars(ArsApparatusCases.Case.COPY_COMPONENTS), occultism(OccultismRitualCases.Case.DRAGON),
            probe(ReadonlyProbe.Plan.BEES_ABSENT),
            occultism(OccultismRitualCases.Case.UNSUPPORTED), occultism(OccultismRitualCases.Case.MISSING),
            probe(ReadonlyProbe.Plan.BAG_LOOKUP),
            ars(ArsApparatusCases.Case.DENIED), occultism(OccultismRitualCases.Case.DENIED));

    private volatile Binding binding, clientAck;
    private volatile Pending task;
    private volatile Completed receipt;
    private volatile boolean entered, closed;
    private volatile boolean failed;
    private volatile String phase = "startup";
    private long worldDeadline;
    private boolean stopping, revoked, saved;
    private int done;
    private Pending dispatched;
    private ToolDispatcher dispatcher;
    private Path game, log, policy;
    private NumenPlayer body;
    private UUID ownerId;
    private ServerLevel exactLevel;
    private List<ItemStack> inventory;
    private List<Map<String, Object>> mainSlots;

    public SharedFixture() {
        need(run.matches("[a-f0-9]{16}") && !location.isEmpty()
                && MODE.equals(System.getProperty("craftai.live.mode"))
                && Boolean.getBoolean("craftai.live.wave.trace")
                && NAME.matches("[A-Za-z0-9_]{1,16}"), "fixture_entry_rejected");
        System.out.println("CRAFTAI_WAVE_ENTRY_ACCEPTED");
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        NeoForge.EVENT_BUS.addListener(this::serverTick);
    }

    private static void need(boolean okay, String code) {
        if (!okay) throw new IllegalStateException(code);
    }

    private void clientTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (closed) {
            if (!stopping) {
                stopping = true;
                System.out.println("CRAFTAI_WAVE_SHUTDOWN_REQUESTED");
                mc.stop();
            }
            return;
        }
        try {
            if (!entered && mc.screen instanceof TitleScreen) {
                phase = "world";
                game = Path.of(location);
                need(game.isAbsolute() && game.equals(game.toRealPath())
                        && game.equals(mc.gameDirectory.toPath().toRealPath()), "game_not_isolated");
                need("21.1.267".equals(FMLLoader.versionInfo().neoForgeVersion()), "unexpected_loader");
                for (var mod : List.of("ars_nouveau", "occultism", "curios", "geckolib", "modonomicon", "smartbrainlib")) {
                    need(ModList.get().isLoaded(mod), "expected_mod_missing");
                }
                var saves = game.resolve("saves");
                need(!Files.isSymbolicLink(saves), "saves_symlink");
                if (Files.exists(saves)) try (var entries = Files.list(saves)) {
                    need(entries.findAny().isEmpty(), "existing_save");
                }
                log = Files.createFile(game.resolve("craftai-wave-private.jsonl"));
                record("launch", Map.of("run", run, "world", worldName, "zero_model", true,
                        "loader", "21.1.267", "suite", MODE));
                var settings = new LevelSettings(worldName, GameType.CREATIVE, false, Difficulty.PEACEFUL,
                        false, new GameRules(), WorldDataConfiguration.DEFAULT);
                worldDeadline = System.nanoTime() + 120_000_000_000L;
                entered = true;
                mc.createWorldOpenFlows().createFreshLevel(worldName, settings, new WorldOptions(291217L, false, false),
                        access -> access.registryOrThrow(Registries.WORLD_PRESET)
                                .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
            }
            if (entered && binding == null) need(System.nanoTime() < worldDeadline, "world_timeout");
            var bind = binding;
            if (bind != null && clientAck != bind) {
                need(System.nanoTime() - bind.time < LIMIT, "client_bind_timeout");
                if (ClientNumenLookup.resolve(bind.body) != null) clientAck = bind;
            }
            var next = task;
            if (closed || next == null || receipt != null) return;
            need(System.nanoTime() < next.deadline && clientAck == bind && bind != null,
                    "dispatcher_timeout_or_binding_lost");
            need(ClientNumenLookup.resolve(bind.body) != null, "client_body_not_visible");
            if (dispatched != next) {
                dispatched = next;
                if (dispatcher == null) {
                    dispatcher = new ToolDispatcher(bind.body, () -> ClientNumenLookup.resolve(bind.body),
                            (name, ignored) -> fail("unexpected_program_cut"));
                }
                var program = next.program;
                dispatcher.run(List.of(program.call.get()), program.sink.apply(verify -> {
                    need(task == next && receipt == null && verify != null, "receipt_race_or_duplicate");
                    receipt = new Completed(next, verify);
                }));
            }
            if (receipt == null && !closed) dispatcher.tick();
        } catch (Throwable ex) {
            fail("client");
        }
    }

    private void serverTick(ServerTickEvent.Post event) {
        if (!entered || closed || !(event.getServer() instanceof IntegratedServer server)) return;
        try {
            var path = server.getWorldPath(LevelResource.ROOT).normalize();
            need(path.equals(game.resolve("saves").resolve(worldName)) && !server.isPublished()
                    && !server.getWorldData().isAllowCommands(), "not_single_fresh_world");
            var owners = server.getPlayerList().getPlayers().stream().filter(p -> !(p instanceof NumenPlayer)).toList();
            if (owners.isEmpty() && ownerId == null) return;
            need(owners.size() == 1 && owners.getFirst().gameMode.getGameModeForPlayer() == GameType.CREATIVE,
                    "not_sole_fixture_owner");
            var owner = owners.getFirst();
            var level = server.overworld();
            if (body == null && (owner.serverLevel() != level || !level.hasChunkAt(owner.blockPosition()))) return;
            var tick = level.getGameTime();
            if (body == null) {
                phase = "bind";
                ownerId = owner.getUUID();
                exactLevel = level;
                body = Companions.summon(server, ownerId, NAME, level, Vec3.atBottomCenterOf(owner.blockPosition()));
                need(body != null, "body_summon_failed");
                policy = path.resolve("serverconfig/worksite-observer.json");
                Files.createDirectories(policy.getParent());
                writePolicy(true);
                inventory = body.getInventory().items.stream().map(ItemStack::copy).toList();
                var savedSlots = new ArrayList<Map<String, Object>>();
                for (int i = 0; i < inventory.size(); i++) {
                    var item = inventory.get(i);
                    if (!item.isEmpty()) savedSlots.add(Map.of("slot", i, "count", item.getCount(),
                            "item", item.getItemHolder().unwrapKey().orElseThrow().location().toString()));
                }
                mainSlots = List.copyOf(savedSlots);
                binding = new Binding(body.getUUID(), System.nanoTime());
                record("summoned", Map.of("body", binding.body.toString(), "owner", ownerId.toString()));
                return;
            }
            need(owner.getUUID().equals(ownerId) && owner.serverLevel() == level && level == exactLevel
                    && body.isAlive() && body.serverLevel() == level && body.getUUID().equals(binding.body),
                    "world_or_body_rebound");
            if (clientAck != binding) {
                need(System.nanoTime() - binding.time < LIMIT, "server_bind_timeout");
                return;
            }
            if (task != null) {
                var pending = task;
                need(tick - pending.tick < 600 && System.nanoTime() < pending.deadline, "case_timeout");
                var got = receipt;
                if (got == null) return;
                need(got.pending == pending && sameInventory(), "mutated_inventory_or_stale_receipt");
                Object outcome = got.verify.run(level, body);
                need(sameInventory(), "mutated_inventory");
                record("verified", Map.of("case", pending.next.id, "denied", pending.next.denied,
                        "armed_tick", pending.tick, "verified_tick", tick, "result", outcome));
                task = null; // drop in-flight before clearing returned; client cannot redispatch an old task
                receipt = null;
                done++;
                return;
            }
            if (done == CASES.size()) {
                phase = "save";
                need(!saved && revoked && sameInventory(), "save_precondition");
                saved = true;
                server.saveEverything(true, true, true);
                record("saved", Map.of("cases", done, "all_same_world", true, "body", binding.body.toString(),
                        "owner", ownerId.toString(), "slots", mainSlots, "zero_model", true));
                System.out.println("CRAFTAI_WAVE_SAVE_RECORDED");
                closed = true;
                return;
            }
            var next = CASES.get(done);
            phase = next.id;
            if (next.denied && !revoked) {
                writePolicy(false);
                revoked = true;
                record("revoked", Map.of("tick", tick));
            }
            need(next.denied == revoked && sameInventory(), "case_policy_gate");
            var p = next.prepare.run(level, body);
            task = new Pending(next, p, tick, System.nanoTime() + LIMIT);
        } catch (Throwable ex) {
            fail("server");
        }
    }

    private boolean sameInventory() {
        var current = body.getInventory().items;
        if (current.size() != inventory.size()) return false;
        for (int i = 0; i < inventory.size(); i++) if (!ItemStack.matches(inventory.get(i), current.get(i))) return false;
        return true;
    }

    private void writePolicy(boolean enabled) throws Exception {
        var data = JSON.toJson(Map.of("isolated_fixture", true, "enabled", enabled, "owner", ownerId.toString(),
                "dimension", "minecraft:overworld", "companions", List.of(body.getUUID().toString()),
                "sites", List.of(), "radius", 6, "bag_ledger_enabled", true));
        if (enabled) Files.writeString(policy, data, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        else {
            var next = policy.resolveSibling("worksite-observer-qa-next.json");
            Files.writeString(next, data, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
            Files.move(next, policy, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private synchronized void record(String event, Map<String, Object> body) throws Exception {
        Files.writeString(log, JSON.toJson(Map.of("event", event, "data", body))+"\n",
                StandardCharsets.UTF_8, StandardOpenOption.APPEND);
    }

    private synchronized void fail(String surface) {
        if (closed || failed) return;
        failed = true;
        closed = true;
        System.out.println("CRAFTAI_WAVE_FAILED " + surface + " " + phase);
        if (log != null) {
            try { record("failed", Map.of("surface", surface, "phase", phase)); }
            catch (Exception ignored) { /* Do not publish filesystem details. */ }
        }
    }
}
