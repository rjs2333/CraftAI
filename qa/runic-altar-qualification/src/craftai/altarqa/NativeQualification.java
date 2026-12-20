package craftai.altarqa;

import aztech.modern_industrialization.machines.multiblocks.HatchBlockEntity;
import aztech.modern_industrialization.machines.multiblocks.MultiblockMachineBlockEntity;
import com.google.gson.Gson;
import com.stal111.forbidden_arcanus.common.block.ArcaneCrystalObeliskBlock;
import com.stal111.forbidden_arcanus.common.block.entity.EssenceUtremJarBlockEntity;
import com.stal111.forbidden_arcanus.common.block.properties.ObeliskPart;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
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
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Independent first gate: real placement and pure native observation, no MineAI or Lua loaded. */
@Mod("craftai_runic_native_qualification")
public final class NativeQualification {
    private static final Gson JSON = new Gson();
    private static final ResourceLocation ALTAR = ResourceLocation.parse("modern_industrialization:star_altar");
    private static final ResourceLocation ESSENCE = ResourceLocation.parse("forbidden_arcanus:essence_utrem_jar");
    private static final ResourceLocation EMPTY = ResourceLocation.parse("forbidden_arcanus:utrem_jar");
    private static final ResourceLocation OBELISK = ResourceLocation.parse("forbidden_arcanus:arcane_crystal_obelisk");
    private static final ResourceLocation BOTTLE = ResourceLocation.parse("forbidden_arcanus:aureal_bottle");
    private static final int NATIVE_BOTTLE_AMOUNT = 35; // Forbidden Arcanus 2.6.2 default bottle component.
    private static final int WINDOW = 160;
    private static final int START_WITHIN = 100;
    private final String run = System.getProperty("craftai.live.run", "");
    private final String location = System.getProperty("craftai.live.game", "");
    private final String worldName = "craftai-mi-native-qualification-" + run;
    private volatile boolean entered;
    private volatile boolean close;
    private boolean stopping;
    private Path game;
    private Path evidence;
    private BlockPos controlPos;
    private BlockPos altarPos;
    private List<BlockPos> jarPositions;
    private List<BlockPos> obeliskFeet;
    private List<BlockPos> members;
    private MultiblockMachineBlockEntity altar;
    private List<Jar> exact;
    private long previousTick;
    private long setupTick;
    private int consecutive;
    private boolean controlConverted;
    private boolean built;
    private volatile String phase = "startup";

    /** Values are allowlisted here; no NBT, coordinates, input-game inventory or identities are logged. */
    private record Jar(String id, int amount) {
        boolean filled() { return id.equals("essence") && amount == NATIVE_BOTTLE_AMOUNT; }
    }

    public NativeQualification() {
        if (run.matches("[a-f0-9]{16}") && !location.isEmpty()) {
            NeoForge.EVENT_BUS.addListener(this::clientTick);
            NeoForge.EVENT_BUS.addListener(this::serverTick);
        }
    }

    private void clientTick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (close) {
            if (!stopping) {
                stopping = true;
                mc.stop();
            }
            return;
        }
        if (entered || !(mc.screen instanceof TitleScreen)) return;
        try {
            game = Path.of(location);
            need(game.isAbsolute() && game.equals(game.toRealPath())
                    && game.equals(mc.gameDirectory.toPath().toRealPath()), "wrong_game_directory");
            need("21.1.267".equals(FMLLoader.versionInfo().neoForgeVersion()), "wrong_loader");
            for (String mod : List.of("modern_industrialization", "forbidden_arcanus", "kubejs")) {
                need(ModList.get().isLoaded(mod), "exact_mod_missing");
            }
            for (String mod : List.of("numen", "numen_api", "longlong_worksite_observer")) {
                need(!ModList.get().isLoaded(mod), "unexpected_agent_or_addon");
            }
            Path saves = game.resolve("saves");
            need(!Files.isSymbolicLink(saves), "symlinked_save_directory");
            if (Files.exists(saves)) try (var files = Files.list(saves)) {
                need(files.findAny().isEmpty(), "existing_save");
            }
            evidence = Files.createFile(game.resolve("craftai-mi-native-qualification.jsonl"));
            var settings = new LevelSettings(worldName, GameType.SURVIVAL, false, Difficulty.PEACEFUL,
                    false, new GameRules(), WorldDataConfiguration.DEFAULT);
            log("launch", Map.of("run", run, "world", worldName, "version", "21.1.267",
                    "scope", "original_atm_8_7_altar_slice", "lua", false, "models", false));
            entered = true;
            mc.createWorldOpenFlows().createFreshLevel(worldName, settings, new WorldOptions(291217L, false, false),
                    WorldPresets::createNormalWorldDimensions, mc.screen);
        } catch (Throwable error) { fail(error.getMessage()); }
    }

    private void serverTick(ServerTickEvent.Post event) {
        if (!entered || close || !(event.getServer() instanceof IntegratedServer server)) return;
        try {
            Path path = server.getWorldPath(LevelResource.ROOT).normalize();
            need(path.equals(game.resolve("saves").resolve(worldName)) && !server.isPublished()
                    && !server.getWorldData().isAllowCommands(), "wrong_isolated_world");
            var online = server.getPlayerList().getPlayers();
            if (online.isEmpty()) return;
            need(online.size() == 1 && online.getFirst().gameMode.getGameModeForPlayer() == GameType.SURVIVAL,
                    "wrong_fixture_owner");
            var owner = online.getFirst();
            var level = server.overworld();
            need(owner.serverLevel() == level, "owner_wrong_dimension");
            long tick = level.getGameTime();
            if (!built) {
                if (stage(level, owner)) {
                    built = true;
                    setupTick = previousTick = tick;
                    log("seeded", Map.of("tick", tick, "filled", exact, "control", read(level, controlPos),
                            "obelisk_triplets", obeliskTriplets(level), "native_fill_calls", 4,
                            "actual_installed_ports", installed(level)));
                }
                return;
            }
            phase = "qualification";
            need(tick == previousTick + 1, "server_tick_gap");
            previousTick = tick;
            var known = level.hasChunkAt(altarPos) && members.stream().allMatch(level::hasChunkAt);
            var same = known && level.getBlockEntity(altarPos) == altar;
            var nativeFormed = same && altar.isShapeValid();
            var positive = jarPositions.stream().map(pos -> read(level, pos)).toList();
            var negative = read(level, controlPos);
            log("tick", Map.of("tick", tick, "formed", nativeFormed, "chunks_known", known, "same_controller", same,
                    "filled", positive, "control", negative));
            need(known && same && positive.equals(exact), "native_filled_member_changed_or_unavailable");
            if (negative.equals(new Jar("plain", 0))) controlConverted = true;
            else need(!controlConverted && tick - setupTick <= 20 && negative.equals(new Jar("essence", 0)),
                    "empty_jar_native_control_did_not_convert");
            if (nativeFormed) consecutive++;
            else need(consecutive == 0 && tick - setupTick <= START_WITHIN, "native_shape_not_stable");
            if (consecutive < WINDOW) return;
            need(controlConverted && obeliskTriplets(level) == 8 && installed(level) == 0, "qualification_end_guards");
            phase = "save";
            server.saveEverything(true, true, true);
            log("saved", Map.of("world", worldName, "end_tick", tick, "consecutive_formed", consecutive,
                    "control_converted", true, "obelisk_triplets", 8, "actual_installed_ports", 0));
            close = true;
        } catch (Throwable error) { fail(error.getMessage()); }
    }

    private boolean stage(ServerLevel level, ServerPlayer owner) {
        phase = "stage";
        var target = owner.blockPosition().above(18);
        if (target.getY() + 10 >= level.getMaxBuildHeight()) return false;
        for (int x = -24; x <= 24; x += 6) for (int z = -24; z <= 24; z += 6) {
            if (!level.hasChunkAt(target.offset(x, 0, z))) return false;
        }
        need(BuiltInRegistries.BLOCK.containsKey(ALTAR) && level.getBlockState(target).isAir()
                && level.setBlockAndUpdate(target, BuiltInRegistries.BLOCK.get(ALTAR).defaultBlockState()),
                "original_altar_placement_refused");
        need(level.getBlockEntity(target) instanceof MultiblockMachineBlockEntity, "wrong_controller_entity");
        altarPos = target;
        altar = (MultiblockMachineBlockEntity) level.getBlockEntity(target);
        // This real MI build helper makes the fixed official template only. It does not set the shape flag.
        var work = altar.createShapeMatcher();
        var positions = work.getPositions();
        need(positions.size() >= 500 && positions.size() <= 1_800 && positions.stream()
                .allMatch(p -> level.hasChunkAt(p) && level.getBlockState(p).isAir()), "original_shape_or_air_mismatch");
        var obelisk = (ArcaneCrystalObeliskBlock) BuiltInRegistries.BLOCK.get(OBELISK);
        var essence = BuiltInRegistries.BLOCK.get(ESSENCE);
        var plain = BuiltInRegistries.BLOCK.get(EMPTY);
        need(essence != Blocks.AIR && plain != Blocks.AIR, "jar_registration_missing");
        obeliskFeet = positions.stream().filter(p -> work.getSimpleMember(p) != null
                && work.getSimpleMember(p).getPreviewState().is(obelisk)).sorted().toList();
        jarPositions = positions.stream().filter(p -> work.getSimpleMember(p) != null
                && work.getSimpleMember(p).getPreviewState().is(essence)).sorted().toList();
        need(obeliskFeet.size() == 8 && jarPositions.size() == 4, "wrong_official_template_members");
        need(obeliskFeet.stream().allMatch(p -> !positions.contains(p.above()) && !positions.contains(p.above(2))),
                "original_obelisk_columns_blocked");
        members = List.copyOf(positions);
        int placed = work.buildMultiblock(level);
        need(placed >= 500 && placed <= members.size() && installed(level) == 0, "fixture_native_build_mismatch");
        for (var p : obeliskFeet) {
            var lower = obelisk.defaultBlockState();
            need(level.getBlockState(p.above()).isAir() && level.getBlockState(p.above(2)).isAir()
                    && lower.canSurvive(level, p), "native_obelisk_placement_preconditions_missing");
            if (level.getBlockState(p).isAir()) {
                need(level.setBlockAndUpdate(p, lower), "obelisk_base_placement_refused");
            }
            need(part(level, p, ObeliskPart.LOWER), "wrong_obelisk_base_state");
            obelisk.setPlacedBy(level, p, level.getBlockState(p), owner, new ItemStack(obelisk));
        }
        need(obeliskTriplets(level) == 8, "native_obelisk_placement_incomplete");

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
            controlPos = target.offset(18, 0, 18);
            need(!members.contains(controlPos) && level.hasChunkAt(controlPos)
                    && level.getBlockState(controlPos).isAir(), "independent_empty_control_not_clear");
            // A real item placement, deliberately without essence components, is the negative only.
            placeJar(level, owner, controlPos, new ItemStack(essence));
            need(read(level, controlPos).equals(new Jar("essence", 0)), "empty_essence_control_not_proved");
        } finally {
            owner.setItemInHand(InteractionHand.MAIN_HAND, original);
        }
        exact = jarPositions.stream().map(p -> read(level, p)).toList();
        need(exact.size() == 4 && exact.stream().allMatch(Jar::filled), "four_native_filled_jars_absent");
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

    private long installed(ServerLevel level) {
        if (members.stream().anyMatch(p -> !level.hasChunkAt(p))) return -1;
        return members.stream().filter(p -> level.getBlockEntity(p) instanceof HatchBlockEntity).count();
    }

    private long obeliskTriplets(ServerLevel level) {
        return obeliskFeet.stream().filter(p -> level.hasChunkAt(p) && part(level, p, ObeliskPart.LOWER)
                && part(level, p.above(), ObeliskPart.MIDDLE) && part(level, p.above(2), ObeliskPart.UPPER)).count();
    }

    private static boolean part(ServerLevel level, BlockPos p, ObeliskPart value) {
        var state = level.getBlockState(p);
        return state.getBlock() instanceof ArcaneCrystalObeliskBlock
                && state.getValue(ArcaneCrystalObeliskBlock.PART) == value;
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

    private synchronized void log(String stage, Object data) {
        try {
            Files.writeString(evidence, JSON.toJson(Map.of("stage", stage, "data", data)) + "\n",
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
