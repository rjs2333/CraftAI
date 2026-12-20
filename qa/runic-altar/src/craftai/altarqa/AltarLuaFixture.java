package craftai.altarqa;

import aztech.modern_industrialization.machines.multiblocks.HatchBlockEntity;
import aztech.modern_industrialization.machines.multiblocks.MultiblockMachineBlockEntity;
import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.client.agent.ToolDispatcher;
import com.dwinovo.numen.entity.Companions;
import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.Gson;
import com.stal111.forbidden_arcanus.common.block.ArcaneCrystalObeliskBlock;
import com.stal111.forbidden_arcanus.common.block.entity.EssenceUtremJarBlockEntity;
import com.stal111.forbidden_arcanus.common.block.properties.ObeliskPart;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** CI-only, fresh-world witness. Every tested result comes back through client Lua. */
@Mod("craftai_runic_altar_witness")
public final class AltarLuaFixture {
    private static final Gson JSON = new Gson();
    private static final String API = "workshop.runic.altar";
    private static final String ALTAR = "modern_industrialization:star_altar";
    private static final ResourceLocation ID = ResourceLocation.parse(ALTAR);
    private static final ResourceLocation OBELISK = ResourceLocation.parse("forbidden_arcanus:arcane_crystal_obelisk");
    private static final ResourceLocation ESSENCE = ResourceLocation.parse("forbidden_arcanus:essence_utrem_jar");
    private static final ResourceLocation EMPTY = ResourceLocation.parse("forbidden_arcanus:utrem_jar");
    private static final ResourceLocation BOTTLE = ResourceLocation.parse("forbidden_arcanus:aureal_bottle");
    private static final ResourceLocation BREAK_MEMBER = ResourceLocation.parse("forbidden_arcanus:polished_darkstone");
    private static final int NATIVE_BOTTLE_AMOUNT = 35;
    private static final int STABLE_TICKS = 160;
    private static final Pattern RESULT = Pattern.compile(
            "ALTAR_OBS[|]([a-z_]+)[|]([a-z_:]*)[|]([a-z_]+)[|]([a-z_]+)[|](-?\\d+)"
            + "[|](-?\\d+)[|](-?\\d+)[|](-?\\d+)[|](-?\\d+)");
    private final String run = System.getProperty("craftai.live.run", "");
    private final String location = System.getProperty("craftai.live.game", "");
    private final String worldName = "craftai-runic-altar-" + run;

    private enum Case { FORMED, BROKEN, WRONG_ID }
    private record Task(Case example, UUID body, BlockPos at, long armed) {
        String id() { return "altar-lua-" + example.name().toLowerCase(java.util.Locale.ROOT); }
    }
    private record Receipt(String status, String block, String shape, String ports,
                           int cells, int energy, int input, int output, long tick) {}

    private record Jar(String id, int amount) {
        boolean filled() { return id.equals("essence") && amount == NATIVE_BOTTLE_AMOUNT; }
    }

    private volatile boolean entered;
    private volatile boolean close;
    private boolean stopping;
    private Path game;
    private Path evidence;
    private NumenPlayer body;
    private BlockPos controllerPos;
    private BlockPos memberToBreak;
    private MultiblockMachineBlockEntity controller;
    private List<BlockPos> members;
    private List<BlockPos> obeliskFeet;
    private List<BlockPos> jarPositions;
    private long lastServerTick;
    private int stableTicks;
    private int completed;
    private long waitSince;
    private int placed;
    private boolean built;
    private volatile Task task;
    private volatile Receipt returned;
    private Task dispatched;
    private ToolDispatcher dispatcher;
    private long deadline;
    private volatile String phase = "startup";

    public AltarLuaFixture() {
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
            if (!entered && mc.screen instanceof TitleScreen) {
                game = Path.of(location);
                need(game.isAbsolute() && game.equals(game.toRealPath())
                        && game.equals(mc.gameDirectory.toPath().toRealPath()), "wrong_game_directory");
                need("21.1.267".equals(FMLLoader.versionInfo().neoForgeVersion()), "wrong_loader");
                for (String mod : List.of("modern_industrialization", "forbidden_arcanus", "kubejs")) {
                    need(ModList.get().isLoaded(mod), "one_exact_mod_absent");
                }
                Path saves = game.resolve("saves");
                need(!Files.isSymbolicLink(saves), "symlinked_save_directory");
                if (Files.exists(saves)) try (var files = Files.list(saves)) {
                    need(files.findAny().isEmpty(), "existing_save");
                }
                evidence = Files.createFile(game.resolve("craftai-runic-altar.jsonl"));
                var settings = new LevelSettings(worldName, GameType.SURVIVAL, false, Difficulty.PEACEFUL,
                        false, new GameRules(), WorldDataConfiguration.DEFAULT);
                log("launch", Map.of("run", run, "world", worldName, "version", "21.1.267",
                        "profiles", "original_atm_8_7_altar_slice", "models", 0,
                        "fixture", "native_filled_jars_v1"));
                entered = true;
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
                local a = workshop.runic.altar(%d, %d, %d)
                local counts = {energy_input = -1, item_input = -1, item_output = -1}
                for _, row in ipairs(a.allowed) do
                  assert(counts[row.role] == -1)
                  counts[row.role] = row.cells
                end
                return "ALTAR_OBS|" .. a.status .. "|" .. a.block .. "|" .. a.shape .. "|" ..
                       a.ports .. "|" .. a.eligible_cells .. "|" .. counts.energy_input .. "|" ..
                       counts.item_input .. "|" .. counts.item_output .. "|" .. a.tick
                """.formatted(p.at.getX(), p.at.getY(), p.at.getZ());
        String tool = new ScriptTool().name();
        var call = new LlmToolCall(p.id(), tool, ScriptTool.args(lua).toString());
        dispatcher.run(List.of(call), new ToolPort.Sink() {
            private int starts, endings, finishes, calls;
            private Receipt receipt;

            private void exact(LlmToolCall actual) { need(call.equals(actual), "wrong_native_call"); }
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
                var m = RESULT.matcher(output);
                need(m.find(), "native_lua_receipt_missing");
                receipt = new Receipt(m.group(1), m.group(2), m.group(3), m.group(4),
                        Integer.parseInt(m.group(5)), Integer.parseInt(m.group(6)), Integer.parseInt(m.group(7)),
                        Integer.parseInt(m.group(8)), Long.parseLong(m.group(9)));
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
                returned = receipt;
            }
        });
    }

    private void onServerTick(ServerTickEvent.Post event) {
        if (!entered || close || !(event.getServer() instanceof IntegratedServer server)) return;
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
            if (!built) {
                if (stage(level, owner, path)) {
                    built = true;
                    waitSince = lastServerTick = tick;
                }
                return;
            }
            need(tick == lastServerTick + 1, "server_tick_gap");
            lastServerTick = tick;
            need(body.isAlive() && body.serverLevel() == level, "fixture_body_changed");
            // Independent native guards are evaluated on every server tick, not just Lua receipt arrival.
            need(level.hasChunkAt(controllerPos) && installed(level) == 0, "native_chunks_or_ports_changed");
            need(completeObelisks(level) == 8, "native_obelisk_columns_changed");
            for (var p : jarPositions) need(read(level, p).filled(), "native_filled_jar_changed");
            if (completed > 0) need(level.getBlockState(memberToBreak).isAir(), "broken_member_returned");
            if (completed < 2) need(level.getBlockEntity(controllerPos) == controller, "not_original_controller");
            else need(level.getBlockState(controllerPos).is(Blocks.STONE)
                    && level.getBlockEntity(controllerPos) == null, "wrong_identity_changed");
            if (task == null) {
                if (completed == 0) {
                    if (controller.isShapeValid()) stableTicks++;
                    else need(stableTicks == 0 && tick - waitSince <= 100, "native_formed_preflight_unstable");
                    if (stableTicks < STABLE_TICKS) return;
                } else if (completed == 1) {
                    need(tick - waitSince < 300, "native_broken_transition_timeout");
                    if (controller.isShapeValid()) return;
                }
                arm(Case.values()[completed], tick);
                return;
            }
            var pending = task;
            need(tick - pending.armed < 600, "real_program_tick_bound");
            // Fail on a transient change even if it would recover by the time the Lua receipt arrives.
            if (returned == null && completed < 2) {
                need(controller.isShapeValid() == (completed == 0), "native_formation_changed_while_waiting");
            }
            if (returned == null) return;
            verify(level, pending, returned, tick);
            completed++;
            returned = null;
            task = null;
            waitSince = tick;
            if (pending.example == Case.FORMED) {
                phase = "break";
                need(BREAK_MEMBER.equals(BuiltInRegistries.BLOCK.getKey(level.getBlockState(memberToBreak).getBlock()))
                        && level.setBlockAndUpdate(memberToBreak, Blocks.AIR.defaultBlockState())
                        && level.getBlockState(memberToBreak).isAir(), "single_member_break_refused");
                log("member_broken", Map.of("changed_members", 1, "tick", tick, "same_controller", true,
                        "member", BREAK_MEMBER.toString(), "port_eligible", false, "column_or_jar", false));
            } else if (pending.example == Case.BROKEN) {
                phase = "replace";
                need(level.setBlockAndUpdate(controllerPos, Blocks.STONE.defaultBlockState())
                        && level.getBlockState(controllerPos).is(Blocks.STONE)
                        && level.getBlockEntity(controllerPos) == null, "controller_replacement_refused");
                log("controller_replaced", Map.of("same_position", true, "new_id", "minecraft:stone", "tick", tick));
            } else {
                need(completed == 3, "wrong_case_count");
                phase = "save";
                server.saveEverything(true, true, true);
                log("saved", Map.of("world", worldName, "cases", completed, "models", 0));
                close = true;
            }
        } catch (Throwable error) {
            fail(error.getMessage());
        }
    }

    private boolean stage(ServerLevel level, ServerPlayer owner, Path path) throws Exception {
        phase = "build";
        if (controllerPos == null) {
            var origin = owner.blockPosition().above(18);
            if (origin.getY() + 9 >= level.getMaxBuildHeight()) return false;
            for (int x = -18; x <= 18; x += 6) for (int z = -18; z <= 18; z += 6) {
                if (!level.hasChunkAt(origin.offset(x, 0, z))) return false;
            }
            need(BuiltInRegistries.BLOCK.containsKey(ID), "original_altar_registration_missing");
            var altar = BuiltInRegistries.BLOCK.get(ID);
            need(level.getBlockState(origin).isAir() && level.setBlockAndUpdate(origin, altar.defaultBlockState()),
                    "controller_fixture_placement_refused");
            need(level.getBlockEntity(origin) instanceof MultiblockMachineBlockEntity, "wrong_controller_entity");
            controllerPos = origin;
            controller = (MultiblockMachineBlockEntity) level.getBlockEntity(origin);
        }
        // This shadow is the built-in MI construction aid only, not the product's observation source.
        var work = controller.createShapeMatcher();
        var positions = work.getPositions();
        need(positions.size() >= 500 && positions.size() <= 1_800
                && positions.stream().allMatch(p -> level.hasChunkAt(p)
                        && level.getBlockState(p).isAir()), "original_shape_or_empty_fixture_mismatch");
        var front = List.of(Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST).stream()
                .map(d -> controllerPos.relative(d, 3))
                .filter(pos -> cleanView(positions, controllerPos, pos))
                .findFirst().orElseThrow(() -> new IllegalStateException("no_clean_fixture_face"));
        var floor = front.below();
        need(!positions.contains(floor) && level.getBlockState(floor).isAir()
                && level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState()), "fixture_view_floor_refused");
        var target = BuiltInRegistries.BLOCK.get(OBELISK);
        need(target instanceof ArcaneCrystalObeliskBlock, "original_obelisk_registration_missing");
        var obelisk = (ArcaneCrystalObeliskBlock) target;
        obeliskFeet = positions.stream().filter(p -> work.getSimpleMember(p) != null
                && work.getSimpleMember(p).getPreviewState().is(obelisk)).sorted().toList();
        need(obeliskFeet.size() == 8 && obeliskFeet.stream().allMatch(p -> !positions.contains(p.above())
                && !positions.contains(p.above(2))), "original_obelisk_columns_disagree");
        var essence = BuiltInRegistries.BLOCK.get(ESSENCE);
        var plain = BuiltInRegistries.BLOCK.get(EMPTY);
        need(essence != Blocks.AIR && plain != Blocks.AIR, "jar_registration_missing");
        jarPositions = positions.stream().filter(p -> work.getSimpleMember(p) != null
                && work.getSimpleMember(p).getPreviewState().is(essence)).sorted().toList();
        need(jarPositions.size() == 4, "wrong_official_template_jar_count");
        memberToBreak = positions.stream().filter(p -> work.getSimpleMember(p) != null
                && BREAK_MEMBER.equals(BuiltInRegistries.BLOCK.getKey(work.getSimpleMember(p).getPreviewState().getBlock()))
                && jarPositions.stream().noneMatch(jar -> p.equals(jar) || p.equals(jar.below()))
                && (work.getHatchFlags(p) == null || work.getHatchFlags(p).values().isEmpty())
                && obeliskFeet.stream().noneMatch(foot -> p.equals(foot) || p.equals(foot.below())))
                .sorted().findFirst().orElseThrow(() -> new IllegalStateException("no_nonport_member_for_break"));
        members = List.copyOf(positions);
        placed = work.buildMultiblock(level);
        need(placed >= 500 && placed <= members.size() && installed(level) == 0, "fixture_native_build_or_hatch_mismatch");
        // MI's preview placement sets the foot block but does not run Forbidden Arcanus' normal
        // placement callback. The official shape leaves the native middle and top slots empty.
        // Call that callback only in this disposable world's eight bounded original columns.
        for (var foot : obeliskFeet) {
            var expected = obelisk.defaultBlockState();
            need(level.hasChunkAt(foot) && level.getBlockState(foot.above()).isAir()
                    && level.getBlockState(foot.above(2)).isAir() && expected.canSurvive(level, foot),
                    "native_obelisk_placement_preconditions_missing");
            if (level.getBlockState(foot).isAir()) {
                need(level.setBlockAndUpdate(foot, expected), "obelisk_base_placement_refused");
            }
            var lower = level.getBlockState(foot);
            need(lower.is(obelisk) && lower.getValue(ArcaneCrystalObeliskBlock.PART) == ObeliskPart.LOWER,
                    "wrong_obelisk_base_state");
            obelisk.setPlacedBy(level, foot, lower, owner, new ItemStack(obelisk));
        }
        need(completeObelisks(level) == 8, "native_obelisk_placement_incomplete");
        // Keep the native placement and bottle-fill path from qualification 50612723021.
        // The separate empty-jar control was already proved there; this run tests Lua only.
        var original = owner.getMainHandItem().copy();
        try {
            for (var p : jarPositions) {
                // Remove only the just-built, unfilled preview in each of the four fixture slots.
                need(level.getBlockState(p).is(essence)
                        && read(level, p).equals(new Jar("essence", 0))
                        && level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState()), "unfilled_preview_missing");
                placeJar(level, owner, p, new ItemStack(plain));
                need(read(level, p).equals(new Jar("plain", 0)), "native_plain_jar_placement_mismatch");
                var input = BuiltInRegistries.ITEM.get(BOTTLE);
                need(input != Items.AIR, "aureal_bottle_not_registered");
                var stack = new ItemStack(input);
                owner.setItemInHand(InteractionHand.MAIN_HAND, stack);
                // Real Forbidden Arcanus block interaction consumes a valid bottle and sets the storage itself.
                var outcome = level.getBlockState(p).useItemOn(stack, level, owner, InteractionHand.MAIN_HAND, hit(p));
                need(outcome.consumesAction() && read(level, p).filled()
                        && !owner.getMainHandItem().is(input), "native_aureal_fill_not_proved");
            }
        } finally {
            owner.setItemInHand(InteractionHand.MAIN_HAND, original);
        }
        var pos = Vec3.atBottomCenterOf(front);
        owner.teleportTo(pos.x, pos.y, pos.z);
        body = Companions.summon(level.getServer(), owner.getUUID(), "RunicAltarLuaQA", level, pos);
        need(body != null && body.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "wrong_test_companion");
        var policy = path.resolve("serverconfig/worksite-observer.json");
        Files.createDirectories(policy.getParent());
        var site = Map.of("x", controllerPos.getX(), "y", controllerPos.getY(),
                "z", controllerPos.getZ(), "block", ALTAR, "kind", "station");
        Files.writeString(policy, JSON.toJson(Map.of("isolated_fixture", true, "enabled", true,
                "owner", owner.getUUID().toString(), "dimension", "minecraft:overworld",
                "companions", List.of(body.getUUID().toString()), "sites", List.of(site), "radius", 6)),
                StandardOpenOption.CREATE_NEW);
        log("built", Map.of("members_placed", placed, "native_builder", true, "installed_hatches", installed(level),
                "native_obelisk_triplets", completeObelisks(level), "filled", jars(level), "tick", level.getGameTime()));
        return true;
    }

    private static void placeJar(ServerLevel level, ServerPlayer owner, BlockPos at, ItemStack stack) {
        need(level.getBlockState(at).isAir() && stack.getItem() instanceof BlockItem, "wrong_jar_placement_input");
        owner.setItemInHand(InteractionHand.MAIN_HAND, stack);
        var item = (BlockItem) stack.getItem();
        var result = item.place(new BlockPlaceContext(owner, InteractionHand.MAIN_HAND, stack, hit(at)));
        need(result.consumesAction() && !level.getBlockState(at).isAir(), "native_jar_place_refused");
    }

    private static BlockHitResult hit(BlockPos p) {
        return new BlockHitResult(Vec3.atCenterOf(p), Direction.UP, p, false);
    }

    private static Jar read(ServerLevel level, BlockPos p) {
        if (!level.hasChunkAt(p)) return new Jar("unknown", -1);
        var block = BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock());
        if (EMPTY.equals(block)) return new Jar("plain", 0);
        if (ESSENCE.equals(block) && level.getBlockEntity(p) instanceof EssenceUtremJarBlockEntity jar) {
            int amount = jar.getAmount();
            if (amount >= 0 && amount <= 10_000) return new Jar("essence", amount);
        }
        return new Jar("unknown", -1);
    }

    private List<Jar> jars(ServerLevel level) {
        return jarPositions.stream().map(p -> read(level, p)).toList();
    }

    private long completeObelisks(ServerLevel level) {
        return obeliskFeet.stream().filter(p -> level.hasChunkAt(p)
                && obeliskPart(level, p, ObeliskPart.LOWER)
                && obeliskPart(level, p.above(), ObeliskPart.MIDDLE)
                && obeliskPart(level, p.above(2), ObeliskPart.UPPER)).count();
    }

    private static boolean obeliskPart(ServerLevel level, BlockPos p, ObeliskPart part) {
        var state = level.getBlockState(p);
        return state.getBlock() instanceof ArcaneCrystalObeliskBlock
                && state.getValue(ArcaneCrystalObeliskBlock.PART) == part;
    }

    private static boolean cleanView(java.util.Set<BlockPos> shape, BlockPos controllerPos, BlockPos actor) {
        var dir = Direction.fromDelta(Integer.signum(actor.getX() - controllerPos.getX()), 0,
                Integer.signum(actor.getZ() - controllerPos.getZ()));
        if (dir == null) return false;
        for (int i = 1; i <= 3; i++) {
            var at = controllerPos.relative(dir, i);
            if (shape.contains(at) || shape.contains(at.above())) return false;
        }
        return true;
    }

    private long installed(ServerLevel level) {
        if (members.stream().anyMatch(p -> !level.hasChunkAt(p))) return -1;
        return members.stream().filter(p -> level.getBlockEntity(p) instanceof HatchBlockEntity).count();
    }

    private void arm(Case example, long tick) {
        var armed = new Task(example, body.getUUID(), controllerPos, tick);
        log("armed", Map.of("case", example.name(), "id", armed.id(), "tick", tick,
                "stable_formed_ticks", example == Case.FORMED ? stableTicks : 0));
        task = armed;
    }

    private void verify(ServerLevel level, Task p, Receipt got, long tick) {
        if (p.example == Case.WRONG_ID) {
            var at = level.getBlockState(controllerPos);
            boolean hasEntity = level.getBlockEntity(controllerPos) != null;
            need(at.is(Blocks.STONE) && !hasEntity
                    && got.equals(new Receipt("unavailable", "", "unknown", "unavailable", -1, -1, -1, -1, -1)),
                    "wrong_identity_receipt_mismatch");
            log("direct", Map.of("case", p.example.name(), "id", p.id(), "tick", tick,
                    "loaded", level.hasChunkAt(controllerPos), "same_position", p.at.equals(controllerPos),
                    "block", BuiltInRegistries.BLOCK.getKey(at.getBlock()).toString(), "block_entity", hasEntity));
            log("checked", Map.of("case", p.example.name(), "id", p.id(), "tick", tick, "wrong_identity", true));
            return;
        }
        boolean formed = p.example == Case.FORMED;
        var loaded = level.hasChunkAt(controllerPos);
        var current = loaded ? level.getBlockEntity(controllerPos) : null;
        boolean same = current == controller;
        boolean nativeFormed = current instanceof MultiblockMachineBlockEntity tile && tile.isShapeValid();
        long installed = installed(level);
        if (!loaded || !same || nativeFormed != formed || installed != 0) {
            log("shape_gate", Map.ofEntries(
                    Map.entry("case", p.example.name()),
                    Map.entry("controller_loaded", loaded),
                    Map.entry("same_controller", same),
                    Map.entry("expected_formed", formed),
                    Map.entry("native_formed", nativeFormed),
                    Map.entry("installed_hatches", installed),
                    Map.entry("native_obelisk_triplets", completeObelisks(level)),
                    Map.entry("lua_status", got.status),
                    Map.entry("lua_shape", got.shape),
                    Map.entry("lua_ports", got.ports),
                    Map.entry("lua_cells", got.cells),
                    Map.entry("armed_tick", p.armed),
                    Map.entry("receipt_tick", got.tick),
                    Map.entry("check_tick", tick)));
            need(loaded, "controller_chunk_unloaded");
            need(same, "controller_identity_changed_after_dispatch");
            need(nativeFormed == formed, "native_formation_changed_after_dispatch");
            need(installed != -1, "member_chunk_unloaded_during_port_count");
            need(installed == 0, "actual_hatches_changed_after_dispatch");
        }
        var flags = controller.getActiveShape().hatchFlags;
        int cells = 0;
        var counts = new java.util.TreeMap<String, Integer>();
        for (var f : flags.values()) if (!f.values().isEmpty()) {
            cells++;
            for (var role : f.values()) counts.merge(role.id().toString(), 1, Integer::sum);
        }
        log("direct", Map.ofEntries(Map.entry("case", p.example.name()), Map.entry("id", p.id()),
                Map.entry("tick", tick), Map.entry("formed", nativeFormed), Map.entry("eligible_cells", cells),
                Map.entry("roles", counts), Map.entry("installed_hatches", installed),
                Map.entry("native_obelisk_triplets", completeObelisks(level)), Map.entry("same_controller", same),
                Map.entry("loaded", loaded), Map.entry("filled", jars(level))));
        need(completeObelisks(level) == 8, "native_obelisk_columns_lost_before_receipt");
        need(cells == 11 && counts.equals(Map.of("modern_industrialization:energy_input", 11,
                "modern_industrialization:item_input", 11, "modern_industrialization:item_output", 11)),
                "unexpected_official_template_roles");
        need(got.equals(new Receipt("observed", ALTAR, formed ? "formed_reported" : "unformed_reported",
                "template_only", 11, 11, 11, 11, got.tick)) && p.armed <= got.tick && got.tick <= tick,
                "lua_formation_port_receipt_mismatch");
        log("checked", Map.of("case", p.example.name(), "id", p.id(), "tick", tick, "wrong_identity", false));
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
        if (evidence != null) {
            String safe = reason != null && reason.matches("[a-z_]{1,85}") ? reason : "unclassified_game_error";
            try { log("failed", Map.of("phase", phase, "reason", safe)); }
            catch (RuntimeException ignored) {}
        }
        close = true;
    }
}
