package craftai.bagtest;

import com.dwinovo.numen.agent.inbox.EventQueue;
import com.dwinovo.numen.agent.llm.ConvoState;
import com.dwinovo.numen.agent.loop.AgentLoop;
import com.dwinovo.numen.agent.loop.HostPort;
import com.dwinovo.numen.agent.loop.LoopEvent;
import com.dwinovo.numen.agent.loop.MemoryPort;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.client.agent.ToolDispatcher;
import com.dwinovo.numen.entity.Companions;
import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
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
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

@Mod("craftai_bag_gap_witness")
public final class BagGapFixture {
    private static final String EXACT_API = "workshop.bag.gap";
    private static final Gson JSON = new Gson();
    private final String run = System.getProperty("craftai.live.run", "");
    private final String location = System.getProperty("craftai.live.game", "");
    private final String worldName = "craftai-bag-gap-" + run;
    private volatile boolean started;
    private volatile boolean close;
    private boolean stopping;
    private Path game;
    private Path receipts;
    private BoundCall bound;
    private NumenPlayer body;
    private volatile UUID ready;
    private volatile BlindModel.Observed returned;
    private long expected;
    private long armedAt;
    private AgentLoop loop;
    private BlindModel standin;
    private ToolDispatcher dispatcher;
    private int apiCalls;
    private int toolsStarted;
    private int toolsFinished;
    private long clientStarts;
    private boolean finalUsed;

    public BagGapFixture() {
        if (run.matches("[a-f0-9]{16}") && !location.isEmpty()) {
            NeoForge.EVENT_BUS.addListener(this::client);
            NeoForge.EVENT_BUS.addListener(this::server);
        }
    }

    void client(ClientTickEvent.Post event) {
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
                if (Files.exists(saves)) {
                    try (var existing = Files.list(saves)) {
                        need(existing.findAny().isEmpty(), "existing_save");
                    }
                }
                receipts = Files.createFile(game.resolve("craftai-bag-gap.jsonl"));
                bound = BoundCall.read();
                log("launch", Map.of("run", run, "world", worldName, "version", "21.1.267"));
                var settings = new LevelSettings(worldName, GameType.SURVIVAL, false, Difficulty.PEACEFUL,
                        false, new GameRules(), WorldDataConfiguration.DEFAULT);
                started = true;
                mc.createWorldOpenFlows().createFreshLevel(worldName, settings, new WorldOptions(291217L, false, false),
                        WorldPresets::createNormalWorldDimensions, mc.screen);
            }
            if (ready != null && loop == null && ClientNumenLookup.resolve(ready) != null) {
                startBlindLoop(ready);
            }
            if (loop != null && returned == null) {
                need(System.currentTimeMillis() - clientStarts < 25_000, "loop_time_bound");
                dispatcher.tick();
                loop.tick();
                if (bound != null && standin.result() != null) {
                    need(standin.calls() == 2 && toolsStarted == 1 && toolsFinished == 1
                            && apiCalls == 1 && !finalUsed, "cross_job_capture_incomplete_or_answered");
                    log("captured_for_other_runner", Map.of("id", bound.id(), "tool_sha256", bound.digest(),
                            "workflow_run", bound.workflowRun(), "receipt", standin.result(),
                            "exact_api_calls", apiCalls, "real_model_calls", 0, "local_followup_answer", false));
                    returned = standin.result();
                }
            }
        } catch (Throwable error) {
            fail("client", error);
        }
    }

    private String callId() { return bound == null ? BlindModel.CALL_ID : bound.id(); }

    private void startBlindLoop(UUID id) throws Exception {
        var transcript = new ConvoState();
        standin = new BlindModel(transcript, callId(), bound != null);
        dispatcher = new ToolDispatcher(id, () -> ClientNumenLookup.resolve(id),
                (name, ignored) -> fail("unexpected_cut", new IllegalStateException("cut")));
        loop = new AgentLoop("bag-gap-real-dispatch", standin, dispatcher, transcript,
                new EventQueue(EventQueue.Journal.NONE), new MemoryPort() {
                    @Override public boolean compactionDue() { return false; }
                    @Override public Compaction compaction(boolean force) { return null; }
                    @Override public void clear() { throw new IllegalStateException("unexpected_memory_clear"); }
                }, new HostPort() {
                    @Override public long now() { return System.currentTimeMillis(); }
                    @Override public int initiativeLevel() { return EventQueue.DEFAULT_LEVEL; }
                    @Override public boolean externallyDriven() { return false; }
                    @Override public String injectionPreamble() { return ""; }
                    @Override public boolean bodyTaskRunning() { return false; }
                    @Override public String activity() { return ""; }
                });
        loop.subscribe(this::loopEvent);
        clientStarts = System.currentTimeMillis();
        log("blind_prompt", Map.of("target", BlindModel.TARGET, "started_without_tool_reply", true));
        if (bound != null) log("bound_first_job", Map.of("id", bound.id(), "tool_sha256", bound.digest(),
                "workflow_run", bound.workflowRun(), "exact_read_only_tool", EXACT_API));
        loop.push(List.of(new EventQueue.Entry("query", BlindModel.PROMPT, clientStarts, true)));
    }

    private void loopEvent(LoopEvent event) {
        try {
            if (event instanceof LoopEvent.ToolStarted tool) {
                toolsStarted++;
                need(toolsStarted == 1 && tool.call().id().equals(callId()), "unexpected_tool_start");
                log("tool_started", Map.of("id", callId(), "actual_client_dispatch", true));
            } else if (event instanceof LoopEvent.ApiCalled api) {
                apiCalls++;
                need(apiCalls == 1 && api.program().id().equals(callId())
                        && EXACT_API.equals(api.called().function()), "wrong_real_api_call");
                log("tool_api", Map.of("id", callId(), "api", EXACT_API, "from_native_program", true));
            } else if (event instanceof LoopEvent.ToolFinished tool) {
                toolsFinished++;
                need(toolsFinished == 1 && tool.call().id().equals(callId()), "unexpected_tool_finish");
                log("tool_finished", Map.of("id", callId(), "actual_client_receipt", true));
            } else if (event instanceof LoopEvent.AssistantMessage answer && !answer.turn().hasToolCalls()) {
                need(bound == null, "cross_job_middle_must_not_answer");
                var observed = standin.result();
                need(observed != null && standin.calls() == 2 && toolsStarted == 1 && toolsFinished == 1
                        && answer.turn().content().equals("Need " + observed.shortfall() + " more iron ingots."),
                        "substitute_second_turn_did_not_use_tool_result");
                log("substitute_used", Map.of("requests", standin.calls(), "programs", toolsStarted,
                        "exact_api_calls", apiCalls, "receipt", observed, "id", callId(),
                        "real_model_calls", 0, "model_answer", answer.turn().content()));
                finalUsed = true;
            } else if (event instanceof LoopEvent.RunEnded) {
                need(finalUsed && apiCalls == 1, "native_loop_ended_without_exact_gamechain");
                returned = standin.result();
            } else if (event instanceof LoopEvent.TurnFailed failed) {
                throw new IllegalStateException("native_turn_failed");
            }
        } catch (Throwable error) {
            fail("loop", error);
        }
    }

    void server(ServerTickEvent.Post ev) {
        if (!started || close || !(ev.getServer() instanceof IntegratedServer server)) return;
        try {
            var path = server.getWorldPath(LevelResource.ROOT).normalize();
            need(path.equals(game.resolve("saves").resolve(worldName)) && !server.isPublished()
                    && !server.getWorldData().isAllowCommands(), "wrong_isolated_world");
            var players = server.getPlayerList().getPlayers().stream()
                    .filter(p -> !(p instanceof NumenPlayer)).toList();
            if (players.isEmpty()) return;
            need(players.size() == 1 && players.getFirst().gameMode.getGameModeForPlayer() == GameType.SURVIVAL,
                    "wrong_lab_player");
            var owner = players.getFirst();
            if (body == null) {
                var level = server.overworld();
                if (owner.serverLevel() != level || !level.hasChunkAt(owner.blockPosition())) return;
                body = Companions.summon(server, owner.getUUID(), "BlindBagQA", level,
                        Vec3.atBottomCenterOf(owner.blockPosition().offset(1, 0, 0)));
                need(body != null && body.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                        && mainIron() == 0, "new_body_not_empty");
                // Amount is selected on the authoritative server; no template or model receives it before the tool.
                expected = 7 + new SecureRandom().nextInt(18);
                body.getInventory().setItem(0, new ItemStack(Items.IRON_INGOT, (int) expected));
                body.getInventory().offhand.set(0, new ItemStack(Items.IRON_INGOT, 5));
                owner.getInventory().setItem(0, new ItemStack(Items.IRON_INGOT, 64));
                var policy = path.resolve("serverconfig/worksite-observer.json");
                Files.createDirectories(policy.getParent());
                Files.writeString(policy, JSON.toJson(Map.of("isolated_fixture", true, "enabled", true,
                        "owner", owner.getUUID().toString(), "dimension", "minecraft:overworld",
                        "companions", List.of(body.getUUID().toString()), "sites", List.of(),
                        "radius", 6, "bag_ledger_enabled", true)), StandardOpenOption.CREATE_NEW);
                armedAt = level.getGameTime();
                log("private_stage", Map.of("mineai_body", body.getUUID(), "bag_main", expected,
                        "excluded_offhand", 5, "excluded_owner", 64, "staged_tick", armedAt));
                ready = body.getUUID();
            } else {
                need(body.isAlive() && body.serverLevel() == server.overworld(), "original_body_changed");
                need(body.serverLevel().getGameTime() - armedAt < 600, "server_tick_budget");
                if (returned == null) return;
                need(mainIron() == expected && returned.quantity() == expected
                        && returned.target() == BlindModel.TARGET
                        && returned.shortfall() == BlindModel.TARGET - expected
                        && returned.tick() >= armedAt && returned.tick() <= body.serverLevel().getGameTime()
                        && body.getInventory().offhand.getFirst().getCount() == 5
                        && owner.getInventory().getItem(0).getCount() == 64, "receipt_answer_or_stock_mismatch");
                server.saveEverything(true, true, true);
                log("saved", Map.of("world", worldName, "body", body.getUUID(), "count", mainIron(),
                        "offhand", 5, "owner_distractor", 64, "real_model_calls", 0));
                close = true;
            }
        } catch (Throwable error) {
            fail("server", error);
        }
    }

    private long mainIron() {
        return body.getInventory().items.stream().filter(item -> item.is(Items.IRON_INGOT))
                .mapToLong(ItemStack::getCount).sum();
    }

    private static void need(boolean ok, String why) {
        if (!ok) throw new IllegalStateException(why);
    }

    private synchronized void log(String type, Object data) throws Exception {
        Files.writeString(receipts, JSON.toJson(Map.of("type", type, "receipt", data)) + "\n",
                StandardOpenOption.APPEND, LinkOption.NOFOLLOW_LINKS);
    }

    private synchronized void fail(String phase, Throwable error) {
        if (close) return;
        try {
            if (receipts != null) log("unknown", Map.of("phase", phase, "kind", error.getClass().getSimpleName(),
                    "code", String.valueOf(error.getMessage())));
        } catch (Exception ignored) { }
        close = true;
    }
}
