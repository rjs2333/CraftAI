package craftai.wave.bees;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import cy.jdkdigital.productivebees.common.recipe.AdvancedBeehiveRecipe;
import cy.jdkdigital.productivebees.init.ModDataComponents;
import cy.jdkdigital.productivebees.init.ModRecipeTypes;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.storage.LevelResource;

/** Real Lua witness cases for the shared one-world harness. No hive, bee, yield or RNG operations. */
public final class ProductiveBeesHiveCases {
    public static final String API = "workshop.bees.hive_recipe";
    private static final String WITHERED = "productivebees:withered";
    private static final String RECIPE = "productivebees:bee_produce/withered_bee";
    private static final String COMB = "productivebees:configurable_honeycomb";
    private static final String POLLEN = "c:pollens";
    private static final String ID = "[a-z0-9_.-]+:[a-z0-9_./-]+";
    private static final String STATUS = "(effective_declared|missing_recipe|unavailable|invalid_bee|unsupported_recipe"
            + "|scope_limit|mod_unavailable|version_unsupported|adapter_unavailable)";
    private static final Pattern WIRE = Pattern.compile("PB_OBS[|]" + STATUS
            + "[|]([a-z0-9_:/.-]{0,100})[|]([a-z0-9_:/.-]{0,100})[|](-?[0-9]{1,16})"
            + "[|]([0-9]{1,2})[|]([a-zA-Z0-9_:/.,=+-]{0,3600})[|]PB_END");

    private ProductiveBeesHiveCases() {}

    public enum Case {
        WITHERED_DECLARED("pb_withered_declared", WITHERED, "effective_declared"),
        MISSING_BEE("pb_missing_bee", "craftai_fixture:no_such_bee", "missing_recipe"),
        DENIED("pb_scope_denied", WITHERED, "unavailable");

        private final String id, bee, status;
        Case(String id, String bee, String status) {
            this.id = id;
            this.bee = bee;
            this.status = status;
        }
        public String id() { return id; }
        public boolean requiresAuthorization() { return this != DENIED; }
    }

    private record Row(String kind, String selector, String beeType, int min, int max, double chance) {}
    private record NativeView(RecipeHolder<?> original, List<Row> declarations, boolean matchesQuery) {}

    public static final class Ticket {
        private final Case scenario;
        private final ServerLevel level;
        private final NumenPlayer body;
        private final UUID companion;
        private final Object recipes, resources;
        private final long armedTick;
        private final NativeView before;
        private final byte[] policy;
        private final List<ItemStack> inventory;
        private final int selected;
        private final long mainOccupied;
        private final AtomicBoolean issued = new AtomicBoolean();
        private final AtomicBoolean attached = new AtomicBoolean();
        private final AtomicBoolean verified = new AtomicBoolean();

        private Ticket(Case scenario, ServerLevel level, NumenPlayer body, NativeView before, byte[] policy) {
            this.scenario = scenario;
            this.level = level;
            this.body = body;
            this.companion = body.getUUID();
            this.recipes = level.getRecipeManager();
            this.resources = level.getServer().getResourceManager();
            this.armedTick = level.getGameTime();
            this.before = before;
            this.policy = policy;
            var inv = body.getInventory();
            var copy = new ArrayList<ItemStack>(inv.getContainerSize());
            for (int i = 0; i < inv.getContainerSize(); i++) copy.add(inv.getItem(i).copy());
            this.inventory = List.copyOf(copy);
            this.selected = inv.selected;
            this.mainOccupied = inv.items.stream().filter(s -> !s.isEmpty()).count();
        }
        public Case scenario() { return scenario; }
        public String caseId() { return scenario.id(); }
        public UUID companion() { return companion; }
        public long armedAt() { return armedTick; }
    }

    /** Only the settled real ToolDispatcher sink releases a receipt that verify can accept. */
    public static final class Receipt {
        private final Ticket owner;
        private final String status, recipe, bee;
        private final long tick;
        private final List<Row> declarations;

        private Receipt(Ticket owner, String status, String recipe, String bee, long tick, List<Row> declarations) {
            this.owner = owner;
            this.status = status;
            this.recipe = recipe;
            this.bee = bee;
            this.tick = tick;
            this.declarations = declarations;
        }
    }

    public record CaseResult(String caseId, String status, int luaCalls, int declarationRows,
                             int combMin, int combMax, int declaredCombChancePermille,
                             int declaredPollenChancePermille, boolean inventoryUnchanged) {}
    public record SaveExpectation(UUID companion, long mainOccupied) {}

    /** Server thread. The outer harness owns world lifetime, policy and the same-body client bind. */
    public static Ticket prepare(Case scenario, ServerLevel level, NumenPlayer body) {
        checkBody(level, body);
        var policy = policyBytes(level, body, scenario.requiresAuthorization());
        return new Ticket(scenario, level, body, independentNative(level, scenario), policy);
    }

    /** Client thread. Hand this to the existing MineAI ToolDispatcher once; no model. */
    public static LlmToolCall call(Ticket ticket) {
        need(ClientNumenLookup.resolve(ticket.companion()) != null, "pb_client_binding_missing");
        need(ticket.issued.compareAndSet(false, true), "pb_duplicate_call");
        return expectedCall(ticket);
    }

    private static LlmToolCall expectedCall(Ticket ticket) {
        String lua = """
                local r = workshop.bees.hive_recipe("%s")
                assert(#r.declarations <= 16 and r.stock == nil and r.produced == nil and r.actual_yield == nil)
                local rows = {}
                for i, d in ipairs(r.declarations) do
                  rows[i] = d.kind .. "=" .. d.selector .. "=" .. d.bee_type .. "=" ..
                    d.min_count .. "=" .. d.max_count .. "=" .. d.declared_chance
                end
                return "PB_OBS|" .. r.status .. "|" .. r.recipe_id .. "|" .. r.bee .. "|" ..
                    r.tick .. "|" .. #r.declarations .. "|" .. table.concat(rows, ",") .. "|PB_END"
                """.formatted(ticket.scenario.bee);
        return new LlmToolCall(ticket.caseId(), new ScriptTool().name(), ScriptTool.args(lua).toString());
    }

    /** Exactly one call, one matching trace, one finished/settled reply. Raw tool output stays private. */
    public static ToolPort.Sink sink(Ticket ticket, Consumer<Receipt> onReceipt) {
        need(ticket.attached.compareAndSet(false, true), "pb_duplicate_sink");
        var expected = expectedCall(ticket);
        return new ToolPort.Sink() {
            private int starts, calls, endings, finishes, settlements;
            private Receipt receipt;
            private void exact(LlmToolCall actual) { need(expected.equals(actual), "pb_wrong_call"); }

            @Override public void started(LlmToolCall actual) {
                exact(actual);
                need(ticket.issued.get() && ++starts == 1 && "lua".equals(actual.name()), "pb_wrong_start");
            }

            @Override public void called(LlmToolCall actual, ScriptCall.Called detail) {
                exact(actual);
                need(starts == 1 && ++calls == 1 && detail != null && API.equals(detail.function()), "pb_wrong_function");
            }

            @Override public void ended(LlmToolCall actual, ScriptCall.Ending end, List<ScriptCall.Called> trace) {
                exact(actual);
                need(++endings == 1 && end != null && end.status() == ScriptCall.Status.OK && trace != null
                        && trace.size() == 1 && API.equals(trace.getFirst().function()), "pb_wrong_trace");
            }

            @Override public void finished(LlmToolCall actual, String raw) {
                exact(actual);
                need(++finishes == 1, "pb_duplicate_finish");
                receipt = parse(ticket, raw);
            }

            @Override public void settled() {
                need(++settlements == 1 && starts == 1 && calls == 1 && endings == 1 && finishes == 1
                        && receipt != null, "pb_unsettled_lua");
                onReceipt.accept(receipt);
            }
        };
    }

    private static Receipt parse(Ticket ticket, String raw) {
        need(raw != null && raw.length() <= 8192, "pb_bad_wire");
        var m = WIRE.matcher(raw);
        need(m.find() && raw.indexOf("PB_OBS|") == m.start() && raw.indexOf("PB_OBS|", m.end()) < 0,
                "pb_bad_wire");
        try {
            int count = Integer.parseInt(m.group(5));
            var rows = new ArrayList<Row>();
            if (!m.group(6).isEmpty()) for (String row : m.group(6).split(",", -1)) {
                var x = row.split("=", -1);
                need(x.length == 6 && ("item".equals(x[0]) || "tag".equals(x[0])) && validId(x[1])
                        && (x[2].isEmpty() || validId(x[2]))
                        && x[3].matches("[0-9]{1,7}") && x[4].matches("[0-9]{1,7}")
                        && x[5].matches("[0-9]+(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]{1,3})?"), "pb_bad_row");
                int min = Integer.parseInt(x[3]), max = Integer.parseInt(x[4]);
                double chance = Double.parseDouble(x[5]);
                need(min <= max && max <= 1_000_000 && Double.isFinite(chance) && chance >= 0 && chance <= 1,
                        "pb_bad_row");
                rows.add(new Row(x[0], x[1], x[2], min, max, chance));
            }
            need(count <= 16 && rows.size() == count, "pb_bad_row_count");
            return new Receipt(ticket, m.group(1), m.group(2), m.group(3), Long.parseLong(m.group(4)), List.copyOf(rows));
        } catch (NumberFormatException failure) {
            throw new IllegalStateException("pb_bad_wire");
        }
    }

    /** Server thread. A receipt can only be consumed once and only by its original world/body/ticket. */
    public static CaseResult verify(Ticket ticket, ServerLevel level, NumenPlayer body, Receipt receipt) {
        checkBody(level, body);
        long now = level.getGameTime();
        need(receipt != null && receipt.owner == ticket && level == ticket.level && body == ticket.body
                && ticket.recipes == level.getRecipeManager() && ticket.resources == level.getServer().getResourceManager()
                && now > ticket.armedTick && now - ticket.armedTick < 600, "pb_ticket_identity_or_clock");
        need(Arrays.equals(ticket.policy, policyBytes(level, body, ticket.scenario.requiresAuthorization())),
                "pb_policy_changed");
        var inv = body.getInventory();
        need(ticket.inventory.size() == inv.getContainerSize() && inv.selected == ticket.selected, "pb_inventory_changed");
        for (int i = 0; i < inv.getContainerSize(); i++) {
            need(ItemStack.matches(ticket.inventory.get(i), inv.getItem(i)), "pb_inventory_changed");
        }
        var actual = independentNative(level, ticket.scenario);
        need(actual.original == ticket.before.original && actual.matchesQuery == ticket.before.matchesQuery
                && actual.declarations.equals(ticket.before.declarations), "pb_native_recipe_changed");
        need(ticket.verified.compareAndSet(false, true), "pb_duplicate_verify");
        need(receipt.status.equals(ticket.scenario.status), "pb_status_mismatch");
        if (ticket.scenario != Case.WITHERED_DECLARED) {
            need(receipt.recipe.isEmpty() && receipt.bee.isEmpty() && receipt.tick == -1
                    && receipt.declarations.isEmpty(), "pb_denial_leaked");
            return new CaseResult(ticket.caseId(), receipt.status, 1, 0, -1, -1, -1, -1, true);
        }
        need(receipt.tick >= ticket.armedTick && receipt.tick <= now, "pb_tick_mismatch");
        need(receipt.recipe.equals(actual.original.id().toString()) && receipt.bee.equals(WITHERED)
                && receipt.declarations.size() == actual.declarations.size(), "pb_recipe_mismatch");
        for (int i = 0; i < actual.declarations.size(); i++) {
            need(sameDeclaration(actual.declarations.get(i), receipt.declarations.get(i)), "pb_declaration_mismatch");
        }
        var comb = actual.declarations.getFirst();
        return new CaseResult(ticket.caseId(), receipt.status, 1, actual.declarations.size(), comb.min, comb.max,
                (int) Math.round(1000 * comb.chance), (int) Math.round(1000 * actual.declarations.get(1).chance), true);
    }

    public static SaveExpectation saveExpectation(Ticket ticket) {
        return new SaveExpectation(ticket.companion, ticket.mainOccupied);
    }

    private static NativeView independentNative(ServerLevel level, Case scenario) {
        var type = ModRecipeTypes.ADVANCED_BEEHIVE_TYPE.get();
        var manager = level.getRecipeManager();
        var holder = manager.byKey(ResourceLocation.parse(RECIPE)).orElse(null);
        need(holder != null && holder.value().getClass() == AdvancedBeehiveRecipe.class
                && holder.value().getType() == type, "pb_native_withered_missing");
        var recipe = (AdvancedBeehiveRecipe) holder.value();
        var bee = recipe.ingredient.get();
        need(bee != null && bee.isConfigurable() && WITHERED.equals(bee.getBeeType().toString()), "pb_native_bee_changed");
        // Compare against native ingredient getters, not the production matcher or its JSON encoder.
        var candidates = manager.getAllRecipesFor(type);
        need(candidates.size() <= 4096, "pb_native_scope");
        RecipeHolder<AdvancedBeehiveRecipe> selected = null;
        for (var candidate : candidates) {
            need(candidate.value().getClass() == AdvancedBeehiveRecipe.class, "pb_native_recipe_type");
            var declared = candidate.value().ingredient.get();
            if (declared != null && scenario.bee.equals(declared.getBeeType().toString())) selected = candidate;
        }
        if (scenario == Case.MISSING_BEE) need(selected == null, "pb_missing_bee_has_native_recipe");
        else need(selected != null && selected.id().equals(holder.id()) && selected.value() == recipe,
                "pb_native_withered_not_selected");

        var outputs = recipe.itemOutput;
        need(outputs.size() == 2, "pb_native_rows_changed");
        var comb = outputs.getFirst();
        var pollen = outputs.get(1);
        // Only the known component selector is materialized; a tag is compared without expanding members.
        var combStacks = comb.ingredient().getItems();
        need(combStacks.length == 1 && !combStacks[0].isEmpty(), "pb_native_comb_changed");
        var stack = combStacks[0];
        var combType = stack.get(ModDataComponents.BEE_TYPE.get());
        need(combType != null, "pb_native_comb_component_missing");
        var a = new Row("item", BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), combType.toString(),
                comb.min(), comb.max(), comb.chance());
        var expectedTag = Ingredient.of(TagKey.create(Registries.ITEM, ResourceLocation.parse(POLLEN)));
        need(expectedTag.equals(pollen.ingredient()), "pb_native_pollen_tag_changed");
        var b = new Row("tag", POLLEN, "", pollen.min(), pollen.max(), pollen.chance());
        need(sameDeclaration(a, new Row("item", COMB, WITHERED, 1, 1, 1.0))
                && sameDeclaration(b, new Row("tag", POLLEN, "", 1, 1, 0.05)), "pb_native_withered_declarations_changed");
        return new NativeView(holder, List.of(a, b), selected != null);
    }

    private static boolean sameDeclaration(Row a, Row b) {
        return a.kind.equals(b.kind) && a.selector.equals(b.selector) && a.beeType.equals(b.beeType)
                && a.min == b.min && a.max == b.max && Math.abs(a.chance - b.chance) < 1e-6;
    }

    private static void checkBody(ServerLevel level, NumenPlayer body) {
        need(level.getServer() instanceof IntegratedServer server && !server.isPublished() && server.isSameThread()
                && level.dimension().equals(ServerLevel.OVERWORLD) && body != null && body.isAlive()
                && body.serverLevel() == level && body.resolveOwnerPlayer() != null
                && body.resolveOwnerPlayer().serverLevel() == level, "pb_wrong_world_body");
    }

    private static byte[] policyBytes(ServerLevel level, NumenPlayer body, boolean enabled) {
        var root = level.getServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        var file = root.resolve("serverconfig/worksite-observer.json");
        need(!Files.isSymbolicLink(root) && !Files.isSymbolicLink(file.getParent())
                && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS), "pb_bad_policy");
        try (var in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] data = in.readNBytes(8193);
            need(data.length >= 2 && data.length <= 8192, "pb_bad_policy");
            if (!(JsonParser.parseString(new String(data, StandardCharsets.UTF_8)) instanceof JsonObject policy)) {
                throw new IllegalStateException("pb_bad_policy");
            }
            var companions = policy.get("companions");
            need(new JsonPrimitive(true).equals(policy.get("isolated_fixture"))
                    && new JsonPrimitive(enabled).equals(policy.get("enabled"))
                    && new JsonPrimitive(body.resolveOwnerPlayer().getUUID().toString()).equals(policy.get("owner"))
                    && new JsonPrimitive("minecraft:overworld").equals(policy.get("dimension"))
                    && companions != null && companions.isJsonArray()
                    && companions.getAsJsonArray().contains(new JsonPrimitive(body.getUUID().toString())), "pb_bad_policy");
            return data;
        } catch (IOException | com.google.gson.JsonParseException e) {
            throw new IllegalStateException("pb_bad_policy");
        }
    }

    private static boolean validId(String id) {
        return id.length() <= 100 && id.matches(ID);
    }

    private static void need(boolean ok, String failure) {
        if (!ok) throw new IllegalStateException(failure);
    }
}
