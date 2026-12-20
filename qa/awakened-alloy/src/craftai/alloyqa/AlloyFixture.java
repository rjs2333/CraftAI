package craftai.alloyqa;

import aztech.modern_industrialization.machines.recipe.MachineRecipe;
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
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.enchantment.Enchantments;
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

/** Disposable singleplayer witness: the positive stack is native RecipeManager output, not CraftAI data. */
@Mod("craftai_awakened_alloy_witness")
public final class AlloyFixture {
    private static final Gson JSON = new Gson();
    private static final String API = "workshop.atm.awakened_alloy";
    private static final ResourceLocation TYPE = ResourceLocation.parse("modern_industrialization:star_altar");
    private static final ResourceLocation MI_GUIDE = ResourceLocation.parse("modern_industrialization:guidebook");
    private static final ResourceLocation ALLOY = ResourceLocation.parse("allthemodium:unobtainium_vibranium_alloy_block");
    private static final Pattern RESULT = Pattern.compile(
            "ALLOY_OBS[|]([a-z_]+)[|](-?\\d+)[|](-?\\d+)[|](-?\\d+)[|](-?\\d+)[|](-?\\d+)[|](-?\\d+)");
    private final String run = System.getProperty("craftai.live.run", "");
    private final String location = System.getProperty("craftai.live.game", "");
    private final String worldName = "craftai-awakened-alloy-" + run;
    private enum Case { MIXED, EMPTY, DENIED }
    private record Binding(UUID id, long sinceNanos) {}
    private static final long LOOKUP_WINDOW = java.util.concurrent.TimeUnit.SECONDS.toNanos(20);
    private volatile Binding binding;
    private volatile Binding ready;
    private Task firstSeen;
    private long firstSeenAt;
    private record Task(Case example, UUID body, long armed) {
        String id() { return "alloy-" + example.name().toLowerCase(java.util.Locale.ROOT); }
    }
    private record Receipt(String status, long ordinary, long awakened, long other, int target, long gap, long tick) {}

    private volatile boolean entered;
    private volatile boolean close;
    private boolean stopping, firstClientTick, firstServerTick;
    private static final String MODE = "awakened_alloy_read";
    private final String mode = System.getProperty("craftai.live.mode", "");
    private Path game;
    private Path evidence;
    private NumenPlayer body;
    private ItemStack product;
    private ItemStack ordinary;
    private List<ItemStack> before;
    private String policy;
    private Path lease;
    private int completed;
    private volatile Task task;
    private volatile Receipt returned;
    private Task dispatched;
    private ToolDispatcher dispatcher;
    private long deadline;
    private volatile String phase = "startup";

    public AlloyFixture() {
        marker("fixture_entry");
        if (!run.matches("[a-f0-9]{16}") || location.isEmpty() || !MODE.equals(mode)
                || !Boolean.getBoolean("craftai.live.alloy.trace")) {
            marker("entry_rejected");
            throw new IllegalStateException("fixture_launch_flags_missing");
        }
        marker("entry_accepted");
        NeoForge.EVENT_BUS.addListener(this::onClientTick);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
    }

    // Only fixed literals or tested enum-derived stages. Never include paths, user data or error text.
    private static void marker(String stage) {
        System.out.println("CRAFTAI_ALLOY_BRIDGE_V1 " + stage);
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
                for (String mod : List.of("modern_industrialization", "allthemodium", "mysticalagriculture", "kubejs")) {
                    need(ModList.get().isLoaded(mod), "one_exact_mod_absent");
                }
                Path saves = game.resolve("saves");
                need(!Files.isSymbolicLink(saves), "symlinked_save_directory");
                if (Files.exists(saves)) try (var files = Files.list(saves)) {
                    need(files.findAny().isEmpty(), "existing_save");
                }
                evidence = Files.createFile(game.resolve("craftai-awakened-alloy.jsonl"));
                var settings = new LevelSettings(worldName, GameType.SURVIVAL, false, Difficulty.PEACEFUL,
                        false, new GameRules(), WorldDataConfiguration.DEFAULT);
                log("launch", Map.of("run", run, "world", worldName, "version", "21.1.267",
                        "profiles", "original_atm_8_7_single_awakening_recipe", "models", 0));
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
                local r = workshop.atm.awakened_alloy()
                return "ALLOY_OBS|" .. r.status .. "|" .. r.ordinary .. "|" .. r.awakened .. "|" ..
                        r.other .. "|" .. r.stock_target .. "|" .. r.stock_shortfall .. "|" .. r.tick
                """;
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
                receipt = new Receipt(m.group(1), Long.parseLong(m.group(2)), Long.parseLong(m.group(3)),
                        Long.parseLong(m.group(4)), Integer.parseInt(m.group(5)), Long.parseLong(m.group(6)),
                        Long.parseLong(m.group(7)));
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
            var world = server.getWorldPath(LevelResource.ROOT).normalize();
            need(world.equals(game.resolve("saves").resolve(worldName)) && !server.isPublished()
                    && !server.getWorldData().isAllowCommands(), "wrong_isolated_world");
            var owners = server.getPlayerList().getPlayers().stream().filter(p -> !(p instanceof NumenPlayer)).toList();
            if (owners.isEmpty()) return;
            need(owners.size() == 1 && owners.getFirst().gameMode.getGameModeForPlayer() == GameType.SURVIVAL,
                    "wrong_fixture_owner");
            var owner = owners.getFirst();
            var level = server.overworld();
            if (owner.serverLevel() != level || !level.hasChunkAt(owner.blockPosition())) return;
            long tick = level.getGameTime();
            if (body == null) {
                marker("owner_visible");
                phase = "recipe";
                marker("recipe_lookup_started");
                product = recipeStack(level);
                marker("native_product_ready");
                ordinary = new ItemStack(product.getItem());
                var front = owner.blockPosition();
                need(level.getBlockState(front).isAir(), "wrong_companion_spawn_site");
                body = Companions.summon(server, owner.getUUID(), FixtureProfile.awakeningName(), level,
                        Vec3.atBottomCenterOf(front));
                need(body != null && body.gameMode.getGameModeForPlayer() == GameType.SURVIVAL, "wrong_test_companion");
                lease = world.resolve("serverconfig/worksite-observer.json");
                Files.createDirectories(lease.getParent());
                need(!Files.exists(lease), "existing_observer_policy");
                marker("companion_ready");
                var initial = body.getInventory();
                if (initial.items.stream().anyMatch(stack -> !stack.isEmpty()
                        && MI_GUIDE.equals(BuiltInRegistries.ITEM.getKey(stack.getItem())))) {
                    marker("initial_mi_guidebook_seen");
                }
                // MI may give its guidebook on normal joined-player initialization. Do not clear, drop,
                // serialize or assume anything about that starter stock before the client binds.
                initial.selected = SpawnSlot.poll(initial.selected, i -> initial.items.get(i).isEmpty());
                binding = new Binding(body.getUUID(), System.nanoTime());
                // The normal native client entity must be tracked before staging test cases.
                return;
            }
            need(body.isAlive() && body.serverLevel() == level, "fixture_body_changed");
            if (ready != binding) {
                need(System.nanoTime() - binding.sinceNanos < LOOKUP_WINDOW, "companion_client_bind_timeout");
                return;
            }
            if (task == null) {
                var example = Case.values()[completed];
                phase = "seed";
                seed(example);
                policy = JSON.toJson(Map.of("isolated_fixture", true, "enabled", true,
                        "bag_ledger_enabled", example != Case.DENIED, "owner", owner.getUUID().toString(),
                        "dimension", "minecraft:overworld", "companions", List.of(body.getUUID().toString()),
                        "sites", List.of(), "radius", 6));
                Files.writeString(lease, policy);
                need(noHistory(world), "unexpected_history_before");
                var armed = new Task(example, body.getUUID(), tick);
                log("armed", Map.of("case", example.name(), "id", armed.id(), "tick", tick,
                        "permission", example != Case.DENIED, "native_slots", nativeCounts(), "body", body.getUUID().toString()));
                task = armed;
                caseMarker(example, "armed");
                return;
            }
            var pending = task;
            need(tick - pending.armed < 600, "real_program_tick_bound");
            var got = returned;
            if (got == null) return;
            var items = body.getInventory().items;
            need(items.size() == before.size(), "native_bag_slot_count_changed");
            need(body.getMainHandItem().isEmpty() && body.getInventory().selected == 8, "observation_changed_held_slot");
            for (int i = 0; i < before.size(); i++) {
                need(ItemStack.matches(items.get(i), before.get(i)), "native_bag_changed_after_read");
            }
            need(policy.equals(Files.readString(lease)) && noHistory(world), "read_changed_policy_or_history");
            if (pending.example == Case.DENIED) {
                need(got.equals(new Receipt("unavailable", -1, -1, -1, 2, -1, -1)), "denial_leaked_stock");
            } else {
                need("observed".equals(got.status), switch (got.status) {
                    case "signature_unavailable" -> "lua_signature_unavailable";
                    case "item_unavailable" -> "lua_item_unavailable";
                    case "unavailable" -> "lua_scope_unavailable";
                    default -> "lua_unknown_status";
                });
                need(pending.armed <= got.tick && got.tick <= tick, "stale_lua_observation");
                var direct = nativeCounts();
                int n = direct.get(1);
                need(got.equals(new Receipt("observed", direct.get(0), n, direct.get(2), 2, Math.max(0, 2 - n),
                        got.tick)), "native_lua_receipt_mismatch");
            }
            log("checked", Map.of("case", pending.example.name(), "id", pending.id(), "tick", tick,
                    "native_slots", nativeCounts(), "bag_unchanged", true, "no_history", true));
            caseMarker(pending.example, "verified");
            completed++;
            returned = null;
            task = null;
            if (completed == 3) {
                phase = "save";
                marker("save_started");
                server.saveEverything(true, true, true);
                log("saved", Map.of("world", worldName, "cases", completed, "models", 0, "body", body.getUUID().toString()));
                marker("save_recorded");
                close = true;
            }
        } catch (Throwable error) { fail(error.getMessage()); }
    }

    private ItemStack recipeStack(ServerLevel level) {
        var candidates = new ArrayList<ItemStack>();
        var base = BuiltInRegistries.ITEM.get(ALLOY);
        need(base != Items.AIR, "alloy_not_registered");
        for (var holder : level.getRecipeManager().getRecipes()) {
            if (!(holder.value() instanceof MachineRecipe recipe)
                    || !TYPE.equals(BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType()))) continue;
            // Only one original awakening statement is staged. Treat any other recipe shape as a failure.
            need(recipe.itemInputs.size() == 4 && recipe.itemOutputs.size() == 1
                    && recipe.eu == 2048 && recipe.duration == 200, "wrong_loaded_awakening_recipe");
            var input = recipe.itemInputs.getFirst();
            need(input.amount() == 1 && input.matches(new ItemStack(base)), "wrong_loaded_base_input");
            var stack = recipe.itemOutputs.getFirst().getStack();
            need(stack.is(base) && stack.getCount() == 1 && stack.has(DataComponents.CUSTOM_NAME)
                    && stack.getEnchantments().getLevel(level.registryAccess().registryOrThrow(Registries.ENCHANTMENT)
                    .getHolderOrThrow(Enchantments.UNBREAKING)) == 1, "wrong_live_recipe_product");
            candidates.add(stack.copy());
        }
        need(candidates.size() == 1, "expected_unique_original_awakening_product");
        log("native_product", Map.of("recipe_type", TYPE.toString(), "registered_id", ALLOY.toString(),
                "actual_recipe_manager", true, "matches", 1, "output_count", 1, "unbreaking", 1, "has_name", true));
        return candidates.getFirst();
    }

    private void seed(Case example) {
        var bag = body.getInventory().items;
        bag.clear();
        // Keep the selected hand empty while native equipment/companion tracking is active.
        body.getInventory().selected = 8;
        if (example != Case.EMPTY) {
            // Known slot allocations. All negatives are copies of the real output, with one independent change.
            var nameOnly = product.copyWithCount(2);
            nameOnly.remove(DataComponents.ENCHANTMENTS);
            var enchantOnly = product.copyWithCount(3);
            enchantOnly.remove(DataComponents.CUSTOM_NAME);
            var extra = product.copyWithCount(4);
            extra.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("fixture-only extra component"))));
            need(List.of(nameOnly, enchantOnly, extra).stream().noneMatch(s ->
                    ItemStack.isSameItemSameComponents(s, ordinary) || ItemStack.isSameItemSameComponents(s, product)),
                    "native_negative_is_not_distinct");
            need(bag.size() == 36, "unexpected_inventory_shape");
            bag.set(0, ordinary.copyWithCount(7));
            bag.set(10, product.copy());
            bag.set(11, nameOnly);
            bag.set(12, enchantOnly);
            bag.set(13, extra);
            bag.set(14, new ItemStack(Items.COBBLESTONE, 32));
        }
        need(nativeCounts().equals(example == Case.EMPTY ? List.of(0, 0, 0) : List.of(7, 1, 9)),
                "wrong_fixture_allocation");
        before = bag.stream().map(ItemStack::copy).toList();
    }

    private List<Integer> nativeCounts() {
        // Independent expected groups are tied to known fixture slots and native source stacks, not product code.
        var inv = body.getInventory().items;
        if (inv.stream().allMatch(ItemStack::isEmpty)) return List.of(0, 0, 0);
        need(ItemStack.isSameItemSameComponents(inv.get(0), ordinary)
                && ItemStack.isSameItemSameComponents(inv.get(10), product)
                && inv.get(11).is(ordinary.getItem()) && inv.get(12).is(ordinary.getItem())
                && inv.get(13).is(ordinary.getItem()) && inv.get(14).is(Items.COBBLESTONE),
                "native_slot_identity_mismatch");
        return List.of(inv.get(0).getCount(), inv.get(10).getCount(),
                inv.get(11).getCount() + inv.get(12).getCount() + inv.get(13).getCount());
    }

    private static boolean noHistory(Path world) throws java.io.IOException {
        try (var names = Files.list(world)) {
            return names.noneMatch(path -> path.getFileName().toString().startsWith("craftai-bag-"));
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
        close = true;
    }
}
