package craftai.wave.occultism;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.klikli_dev.occultism.crafting.recipe.RitualRecipe;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.storage.LevelResource;

/** Fixture only: mounts in the shared one-world runner, without loading, reloading or closing a world. */
public final class OccultismRitualCases {
    private static final String API = "workshop.occultism.ritual_recipe";
    private static final String TYPE = "occultism:ritual";
    private static final String WORMHOLE_ID = "occultism:ritual/craft_stable_wormhole";
    private static final String DRAGON_ID = "occultism:ritual/familiar_dragon";
    private static final String MINER_ID = "occultism:ritual/misc_miner_ancient_eldritch";
    private static final String MISSING_ID = "occultism:ritual/__craftai_absent";
    private static final String WORMHOLE_ITEM = "occultism:stable_wormhole";
    private static final String EXAMPLE_EGG = "occultism:spawn_egg/familiar_dragon";
    private static final String DRAGON_ENTITY = "occultism:dragon_familiar";
    private static final String MARKER = "OCCULTISM_OBS|";
    private static final String END = "|END";
    private static final Pattern ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    private static final Pattern NUMBER = Pattern.compile("-?[0-9]{1,16}");
    private static final Selector EMPTY = new Selector("", "");
    private static final Outcome NO_RESULT = new Outcome("", "", -1);

    private OccultismRitualCases() {}

    public enum Case {
        WORMHOLE("occultism_wormhole", WORMHOLE_ID, "effective_definition"),
        DRAGON("occultism_dragon", DRAGON_ID, "effective_definition"),
        UNSUPPORTED("occultism_unsupported", MINER_ID, "unsupported_recipe"),
        MISSING("occultism_missing", MISSING_ID, "missing_recipe"),
        DENIED("occultism_denied", WORMHOLE_ID, "unavailable");

        private final String id, recipe, status;
        Case(String id, String recipe, String status) {
            this.id = id;
            this.recipe = recipe;
            this.status = status;
        }
        public String id() { return id; }
    }

    private record Selector(String kind, String selector) {}
    private record Outcome(String kind, String id, int count) {}
    private record Shape(String status, String id, String ritualType, String pentacle, Selector activation,
                         List<Selector> ingredients, String sacrifice, Selector itemUse, boolean condition,
                         Outcome outcome) {
        private static Shape withheld(String status) {
            return new Shape(status, "", "", "", EMPTY, List.of(), "", EMPTY, false, NO_RESULT);
        }
    }
    private record View(RecipeHolder<?> holder, Shape shape) {}
    private record InventorySnapshot(int selected, List<ItemStack> slots) {}

    public static final class Ticket {
        private final Case scenario;
        private final UUID companion;
        private final String requestId = UUID.randomUUID().toString();
        private final NumenPlayer body;
        private final ServerLevel level;
        private final Object resources;
        private final long armedTick;
        private final View before;
        private final String policy;
        private final InventorySnapshot companionInventory, humanInventory;

        private Ticket(Case scenario, ServerLevel level, NumenPlayer body, View before, String policy) {
            this.scenario = scenario;
            this.companion = body.getUUID();
            this.body = body;
            this.level = level;
            this.resources = level.getServer().getResourceManager();
            this.armedTick = level.getGameTime();
            this.before = before;
            this.policy = policy;
            this.companionInventory = snapshot(body.getInventory());
            this.humanInventory = snapshot(body.resolveOwnerPlayer().getInventory());
        }
        public String caseId() { return scenario.id(); }
        public UUID companion() { return companion; }
    }

    public static final class Receipt {
        private final Ticket ticket;
        private final Shape shape;
        private final long tick;

        private Receipt(Ticket ticket, Shape shape, long tick) {
            this.ticket = ticket;
            this.shape = shape;
            this.tick = tick;
        }
    }

    public record CaseResult(String caseId, String status, int luaCalls, int ingredientRows,
                             String outcomeKind, int declaredCount, boolean inventoryUnchanged) {}

    /** Give privately to the shared post-exit checker; never publish IDs or raw items. */
    public record SaveExpectation(UUID companion, long mainOccupied) {}

    public static Ticket prepare(Case scenario, ServerLevel level, NumenPlayer body) {
        checkBody(level, body);
        var policy = observedPolicy(level, body, scenario != Case.DENIED);
        var before = nativeView(level, scenario);
        return new Ticket(scenario, level, body, before, policy);
    }

    /** Client thread, after the shared bind. No model call. */
    public static LlmToolCall call(Ticket ticket) {
        need(ClientNumenLookup.resolve(ticket.companion()) != null, "occultism_client_not_bound");
        return scriptCall(ticket);
    }

    private static LlmToolCall scriptCall(Ticket ticket) {
        String lua = """
                local r = workshop.occultism.ritual_recipe("%s")
                assert(r.readiness == "not_checked" and r.ready == nil and r.produced == nil and r.inventory == nil)
                assert(#r.ingredients <= 32 and type(r.extra_condition) == "boolean")
                local rows = {}
                for i, v in ipairs(r.ingredients) do rows[i] = v.kind .. "=" .. v.selector end
                return "OCCULTISM_OBS|" .. r.status .. "|" .. r.id .. "|" .. r.ritual_type .. "|" .. r.pentacle ..
                  "|" .. r.activation.kind .. "|" .. r.activation.selector .. "|" .. table.concat(rows, ",") ..
                  "|" .. r.sacrifice_tag .. "|" .. r.item_use.kind .. "|" .. r.item_use.selector ..
                  "|" .. tostring(r.extra_condition) .. "|" .. r.outcome.kind .. "|" .. r.outcome.id ..
                  "|" .. r.outcome.count .. "|" .. r.tick .. "|END"
                """.formatted(ticket.scenario.recipe);
        return new LlmToolCall(ticket.requestId, new ScriptTool().name(), ScriptTool.args(lua).toString());
    }

    public static ToolPort.Sink sink(Ticket ticket, Consumer<Receipt> onReceipt) {
        return checkedSink(scriptCall(ticket), value -> parse(ticket, value), onReceipt);
    }

    /** Native 0.1.4 SerialCalls publishes ended/finished before its called events. */
    static <T> ToolPort.Sink checkedSink(LlmToolCall expected, java.util.function.Function<String, T> parse,
                                        Consumer<T> onReceipt) {
        return new ToolPort.Sink() {
            private int step;
            private ScriptCall.Called announced;
            private T receipt;
            private void progress(LlmToolCall actual, int at) {
                need(expected.equals(actual) && step == at, "occultism_wrong_callback");
                step++;
            }
            @Override public void started(LlmToolCall actual) {
                progress(actual, 0);
                need("lua".equals(actual.name()), "occultism_wrong_native_tool");
            }
            @Override public void ended(LlmToolCall actual, ScriptCall.Ending end, List<ScriptCall.Called> trace) {
                progress(actual, 1);
                need(end != null && end.status() == ScriptCall.Status.OK && trace != null && trace.size() == 1
                        && trace.getFirst() != null && API.equals(trace.getFirst().function()), "occultism_wrong_lua_trace");
                announced = trace.getFirst();
            }
            @Override public void finished(LlmToolCall actual, String raw) {
                progress(actual, 2);
                receipt = parse.apply(raw);
            }
            @Override public void called(LlmToolCall actual, ScriptCall.Called detail) {
                progress(actual, 3);
                need(detail != null && detail.equals(announced), "occultism_wrong_lua_call");
            }
            @Override public void settled() {
                need(step == 4 && receipt != null, "occultism_lua_not_settled");
                step++;
                onReceipt.accept(receipt);
            }
        };
    }

    static Receipt parse(Ticket ticket, String raw) {
        need(raw != null && raw.length() <= 8192, "occultism_invalid_lua_receipt");
        int start = raw.indexOf(MARKER);
        need(start >= 0 && raw.indexOf(MARKER, start + MARKER.length()) == -1, "occultism_invalid_lua_receipt");
        start += MARKER.length();
        int end = raw.indexOf(END, start);
        need(end >= start, "occultism_invalid_lua_receipt");
        var fields = raw.substring(start, end).split("\\|", -1);
        need(fields.length == 15 && List.of("effective_definition", "unsupported_recipe", "missing_recipe", "unavailable")
                .contains(fields[0]), "occultism_invalid_lua_receipt");
        try {
            var rows = new ArrayList<Selector>();
            if (!fields[6].isEmpty()) for (var pair : fields[6].split(",", -1)) {
                var parts = pair.split("=", -1);
                need(parts.length == 2 && rows.size() < 32, "occultism_invalid_lua_rows");
                rows.add(selector(parts[0], parts[1], false));
            }
            for (int i : new int[]{1, 2, 3, 7, 12}) need(fields[i].isEmpty() || id(fields[i]), "occultism_invalid_lua_id");
            need("true".equals(fields[10]) || "false".equals(fields[10]), "occultism_invalid_lua_condition");
            need(List.of("", "item", "entity").contains(fields[11])
                    && NUMBER.matcher(fields[13]).matches() && NUMBER.matcher(fields[14]).matches(), "occultism_invalid_lua_outcome");
            var shape = new Shape(fields[0], fields[1], fields[2], fields[3], selector(fields[4], fields[5], true),
                    List.copyOf(rows), fields[7], selector(fields[8], fields[9], true),
                    Boolean.parseBoolean(fields[10]), new Outcome(fields[11], fields[12], Integer.parseInt(fields[13])));
            return new Receipt(ticket, shape, Long.parseLong(fields[14]));
        } catch (NumberFormatException e) {
            throw new IllegalStateException("occultism_invalid_lua_receipt");
        }
    }

    /** Logic-server thread. Ticket, policy, inventories and resource epoch must still match. */
    public static CaseResult verify(Ticket ticket, ServerLevel level, NumenPlayer body, Receipt receipt) {
        checkBody(level, body);
        long now = level.getGameTime();
        need(ticket.level == level && ticket.body == body && receipt != null && receipt.ticket == ticket
                && now > ticket.armedTick && now - ticket.armedTick < 600
                && ticket.resources == level.getServer().getResourceManager(), "occultism_ticket_identity_or_clock");
        need(ticket.policy.equals(observedPolicy(level, body, ticket.scenario != Case.DENIED)), "occultism_policy_changed");
        need(same(ticket.companionInventory, body.getInventory())
                && same(ticket.humanInventory, body.resolveOwnerPlayer().getInventory()), "occultism_inventory_changed");
        var live = nativeView(level, ticket.scenario);
        need(live.holder == ticket.before.holder && live.shape.equals(ticket.before.shape), "occultism_native_recipe_changed");
        var expected = live.shape;
        need(receipt.shape.equals(expected), "occultism_lua_disagrees_with_native");
        if ("effective_definition".equals(expected.status)) {
            need(receipt.tick >= ticket.armedTick && receipt.tick <= now, "occultism_stale_lua_observation");
        } else {
            need(receipt.tick == -1, "occultism_denial_leaked_evidence");
        }
        return new CaseResult(ticket.caseId(), expected.status, 1, expected.ingredients.size(), expected.outcome.kind,
                expected.outcome.count, true);
    }

    public static SaveExpectation saveExpectation(Ticket ticket) {
        return new SaveExpectation(ticket.companion, ticket.companionInventory.slots.stream().limit(36)
                .filter(s -> !s.isEmpty()).count());
    }

    private static View nativeView(ServerLevel level, Case scenario) {
        var holder = level.getRecipeManager().byKey(ResourceLocation.parse(scenario.recipe)).orElse(null);
        if (scenario == Case.MISSING) {
            need(holder == null, "occultism_missing_id_exists");
            return new View(null, Shape.withheld(scenario.status));
        }
        need(holder != null && holder.id().toString().equals(scenario.recipe)
                && holder.value().getClass() == RitualRecipe.class, "occultism_native_recipe_missing");
        var r = (RitualRecipe) holder.value();
        need(TYPE.equals(String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(r.getType()))), "occultism_native_type_changed");
        if (scenario == Case.UNSUPPORTED) {
            need("occultism:craft_miner_spirit".equals(r.getRitualType().toString()), "occultism_original_miner_not_live");
            return new View(holder, Shape.withheld(scenario.status));
        }
        boolean dragon = scenario == Case.DRAGON;
        var result = r.getResultItem(level.registryAccess());
        need(result != null && !result.isEmpty() && result.getCount() == 1, "occultism_native_output_changed");
        var displayItem = itemId(result);
        var activation = nativeSelector(r.getActivationItem());
        need(r.getIngredients().size() == (dragon ? 8 : 6), "occultism_native_ingredient_count");
        var ingredients = r.getIngredients().stream().map(OccultismRitualCases::nativeSelector).toList();
        var sacrifice = r.requiresSacrifice() ? r.getEntityToSacrifice().location().toString() : "";
        need(!r.requiresItemUse() && r.getCondition() == null, "occultism_native_start_requirements_changed");
        var behavior = r.getRitualType().toString();
        var pentacle = r.getPentacleId().toString();
        if (dragon) {
            // Compare native declared entity and its separate display egg. Neither is a produced stack.
            need("occultism:summon_tamed".equals(behavior) && "occultism:possess_djinni".equals(pentacle)
                    && r.getEntityToSummon() != null && r.getEntityTagToSummon() == null && r.getSummonNumber() == 1
                    && DRAGON_ENTITY.equals(String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(r.getEntityToSummon())))
                    && result.getItem() instanceof SpawnEggItem && EXAMPLE_EGG.equals(displayItem)
                    && !result.getComponentsPatch().isEmpty() && "c:horses".equals(sacrifice)
                    && activation.equals(item("occultism:book_of_binding_bound_djinni"))
                    && ingredients.equals(List.of(item("minecraft:lava_bucket"), item("minecraft:flint_and_steel"),
                        tag("minecraft:coals"), item("minecraft:quartz_block"), tag("c:storage_blocks/gold"),
                        tag("c:gunpowders"), item("minecraft:obsidian"), item("minecraft:obsidian"))),
                    "occultism_original_dragon_not_live");
        } else {
            need("occultism:craft".equals(behavior) && "occultism:craft_foliot".equals(pentacle)
                    && WORMHOLE_ITEM.equals(displayItem) && result.getComponentsPatch().isEmpty() && sacrifice.isEmpty()
                    && activation.equals(item("occultism:book_of_binding_bound_foliot"))
                    && ingredients.equals(List.of(item("occultism:otherstone_frame"), tag("c:ender_pearls"),
                        tag("c:gems/quartz"), tag("c:gems/quartz"), tag("c:ingots/gold"), tag("c:ingots/gold"))),
                    "occultism_original_wormhole_not_live");
        }
        if (scenario == Case.DENIED) return new View(holder, Shape.withheld(scenario.status));
        var outcome = dragon ? new Outcome("entity", DRAGON_ENTITY, 1) : new Outcome("item", displayItem, result.getCount());
        return new View(holder, new Shape(scenario.status, scenario.recipe, behavior, pentacle, activation, ingredients,
                sacrifice, EMPTY, false, outcome));
    }

    // The native accessor path reads ItemValue/TagValue, not the product's NeoForge JSON codec.
    private static Selector nativeSelector(Ingredient input) {
        var values = input.getValues();
        need(!input.isCustom() && values.length == 1, "occultism_native_selector_changed");
        return switch (values[0]) {
            case Ingredient.ItemValue v -> item(itemId(v.item()));
            case Ingredient.TagValue v -> tag(v.tag().location().toString());
            default -> throw new IllegalStateException("occultism_native_selector_changed");
        };
    }

    private static String itemId(ItemStack item) { return BuiltInRegistries.ITEM.getKey(item.getItem()).toString(); }
    private static Selector item(String id) { return selector("item", id, false); }
    private static Selector tag(String id) { return selector("tag", id, false); }

    private static Selector selector(String kind, String value, boolean allowEmpty) {
        if (allowEmpty && kind.isEmpty() && value.isEmpty()) return EMPTY;
        need(("item".equals(kind) || "tag".equals(kind)) && id(value), "occultism_invalid_selector");
        return new Selector(kind, value);
    }

    private static boolean id(String raw) { return raw.length() <= 100 && ID.matcher(raw).matches(); }

    private static void checkBody(ServerLevel level, NumenPlayer body) {
        need(level.getServer() instanceof IntegratedServer server && !server.isPublished() && server.isSameThread()
                && body != null && body.isAlive() && body.serverLevel() == level && level.dimension().equals(ServerLevel.OVERWORLD)
                && body.resolveOwnerPlayer() != null && body.resolveOwnerPlayer().isAlive()
                && body.resolveOwnerPlayer().serverLevel() == level, "occultism_wrong_isolated_world");
    }

    private static InventorySnapshot snapshot(Inventory inv) {
        var rows = new ArrayList<ItemStack>();
        for (int i = 0; i < inv.getContainerSize(); i++) rows.add(inv.getItem(i).copy());
        return new InventorySnapshot(inv.selected, List.copyOf(rows));
    }

    private static boolean same(InventorySnapshot old, Inventory inv) {
        if (old.selected != inv.selected || old.slots.size() != inv.getContainerSize()) return false;
        for (int i = 0; i < inv.getContainerSize(); i++) if (!ItemStack.matches(old.slots.get(i), inv.getItem(i))) return false;
        return true;
    }

    private static String observedPolicy(ServerLevel level, NumenPlayer body, boolean enabled) {
        var path = level.getServer().getWorldPath(LevelResource.ROOT).resolve("serverconfig/worksite-observer.json");
        need(!Files.isSymbolicLink(path.getParent()) && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS),
                "occultism_policy_unreadable");
        try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            var raw = stream.readNBytes(8193);
            need(raw.length > 0 && raw.length <= 8192, "occultism_policy_unreadable");
            var text = new String(raw, StandardCharsets.UTF_8);
            if (!(JsonParser.parseString(text) instanceof JsonObject policy)) throw new IllegalStateException("occultism_policy_mismatch");
            var companions = policy.get("companions");
            need(new JsonPrimitive(true).equals(policy.get("isolated_fixture"))
                    && new JsonPrimitive(enabled).equals(policy.get("enabled"))
                    && new JsonPrimitive(body.resolveOwnerPlayer().getUUID().toString()).equals(policy.get("owner"))
                    && new JsonPrimitive("minecraft:overworld").equals(policy.get("dimension"))
                    && companions != null && companions.isJsonArray()
                    && companions.getAsJsonArray().contains(new JsonPrimitive(body.getUUID().toString())), "occultism_policy_mismatch");
            return text;
        } catch (IOException | com.google.gson.JsonParseException e) {
            throw new IllegalStateException("occultism_policy_unreadable");
        }
    }

    private static void need(boolean ok, String failure) {
        if (!ok) throw new IllegalStateException(failure);
    }
}
