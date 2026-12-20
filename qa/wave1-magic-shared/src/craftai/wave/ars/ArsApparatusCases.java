package craftai.wave.ars;

import com.dwinovo.numen.agent.loop.ToolPort;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.hollingsworth.arsnouveau.common.crafting.recipes.EnchantingApparatusRecipe;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.storage.LevelResource;

/** Three Ars cases hosted by the shared one-world runner. Never creates, reloads or closes a world. */
public final class ArsApparatusCases {
    private static final String API = "workshop.ars.apparatus_recipe";
    private static final String TYPE = "ars_nouveau:enchanting_apparatus";
    private static final String RING = "ars_nouveau:ring_of_lesser_discount";
    private static final String SWORD = "ars_nouveau:enchanters_sword";
    private static final String ID = "[a-z0-9_:/.-]{0,100}";
    private static final String NUMBER = "-?[0-9]{1,16}";
    private static final Pattern RECEIPT = Pattern.compile("ARS_OBS[|]([a-z_]{1,32})[|](" + ID + ")[|](" + NUMBER
            + ")[|](" + NUMBER + ")[|]([a-z_]{0,8})[|](" + ID + ")[|](" + NUMBER
            + ")[|]([a-z0-9_:/.,=-]{0,2000})[|](" + ID + ")[|](" + NUMBER + ")(?![0-9a-z_:/.,=|-])");

    private ArsApparatusCases() {}

    public enum Case {
        STOCK("ars_stock", RING, "effective_exact"),
        COPY_COMPONENTS("ars_copy_components", SWORD, "unsupported_recipe"),
        DENIED("ars_denied", RING, "unavailable");

        private final String id, recipe, status;
        Case(String id, String recipe, String status) {
            this.id = id;
            this.recipe = recipe;
            this.status = status;
        }
        public String id() { return id; }
    }

    private record Selector(String kind, String id, int count) {}
    private record Output(String item, int count) {}
    private record Native(String recipe, Selector reagent, List<Selector> pedestals,
                          Output result, int source, boolean copiesComponents) {}
    private record View(RecipeHolder<?> holder, Native recipe) {}

    public static final class Ticket {
        private final Case scenario;
        private final ServerLevel level;
        private final NumenPlayer body;
        private final UUID companion;
        private final Object resources;
        private final long armedTick;
        private final View before;
        private final String policy;
        private final List<ItemStack> inventory;
        private final AtomicBoolean issued = new AtomicBoolean();
        private final AtomicBoolean sinkAttached = new AtomicBoolean();
        private final AtomicBoolean verified = new AtomicBoolean();

        private Ticket(Case scenario, ServerLevel level, NumenPlayer body, View before, String policy) {
            this.scenario = scenario;
            this.level = level;
            this.body = body;
            this.companion = body.getUUID();
            this.resources = level.getServer().getResourceManager();
            this.armedTick = level.getGameTime();
            this.before = before;
            this.policy = policy;
            this.inventory = body.getInventory().items.stream().map(ItemStack::copy).toList();
        }
        public String caseId() { return scenario.id(); }
        public UUID companion() { return companion; }
    }

    /** Opaque on purpose: only the real Lua sink constructs this result. */
    public static final class Receipt {
        private final String status, recipe;
        private final int source;
        private final long tick;
        private final Selector reagent;
        private final List<Selector> pedestals;
        private final Output output;
        private final Ticket owner;

        private Receipt(Ticket owner, String status, String recipe, int source, long tick,
                        Selector reagent, List<Selector> pedestals, Output output) {
            this.owner = owner;
            this.status = status;
            this.recipe = recipe;
            this.source = source;
            this.tick = tick;
            this.reagent = reagent;
            this.pedestals = pedestals;
            this.output = output;
        }
    }

    public record CaseResult(String caseId, String status, int luaCalls, int pedestalRows,
                             int declaredSource, int declaredOutputCount, boolean inventoryUnchanged) {}

    /** Use privately for the single shared post-exit playerdata checker; never publish the UUID. */
    public record SaveExpectation(UUID companion, long mainOccupied) {}

    /** Server thread, only after the shared harness binds that exact body on the client. */
    public static Ticket prepare(Case scenario, ServerLevel level, NumenPlayer body) {
        checkBody(level, body);
        var policy = observedPolicy(level, body, scenario != Case.DENIED);
        var before = nativeView(level, scenario);
        checkOriginal(scenario, before.recipe);
        return new Ticket(scenario, level, body, before, policy);
    }

    /** Client thread; pass this to the existing ToolDispatcher, not to a model. */
    public static LlmToolCall call(Ticket ticket) {
        need(ClientNumenLookup.resolve(ticket.companion()) != null, "ars_client_binding_missing");
        need(ticket.issued.compareAndSet(false, true), "ars_duplicate_lua_call");
        return scriptCall(ticket);
    }

    private static LlmToolCall scriptCall(Ticket ticket) {
        String lua = """
                local r = workshop.ars.apparatus_recipe("%s")
                assert(#r.pedestals <= 16 and r.available_source == nil and r.produced == nil)
                local rows = {}
                for i, p in ipairs(r.pedestals) do rows[i] = p.kind .. "=" .. p.id .. "=" .. p.count end
                return "ARS_OBS|" .. r.status .. "|" .. r.id .. "|" .. r.source_cost .. "|" .. r.tick ..
                    "|" .. r.reagent.kind .. "|" .. r.reagent.id .. "|" .. r.reagent.count ..
                    "|" .. table.concat(rows, ",") .. "|" .. r.result.item .. "|" .. r.result.count
                """.formatted(ticket.scenario.recipe);
        return new LlmToolCall(ticket.caseId(), new ScriptTool().name(), ScriptTool.args(lua).toString());
    }

    /** Give this real sink to the dispatcher. Only a settled, exact one-function call yields a receipt. */
    public static ToolPort.Sink sink(Ticket ticket, Consumer<Receipt> onReceipt) {
        need(ticket.sinkAttached.compareAndSet(false, true), "ars_duplicate_lua_sink");
        var expected = scriptCall(ticket);
        return new ToolPort.Sink() {
            private int starts, calls, endings, finishes, settlements;
            private Receipt receipt;
            private void exact(LlmToolCall actual) { need(expected.equals(actual), "ars_wrong_call"); }
            @Override public void started(LlmToolCall actual) {
                exact(actual);
                need(ticket.issued.get() && ++starts == 1 && "lua".equals(actual.name()), "ars_wrong_lua_start");
            }
            @Override public void called(LlmToolCall actual, ScriptCall.Called detail) {
                exact(actual);
                need(++calls == 1 && API.equals(detail.function()), "ars_wrong_lua_function");
            }
            @Override public void ended(LlmToolCall actual, ScriptCall.Ending end, List<ScriptCall.Called> trace) {
                exact(actual);
                need(++endings == 1 && end != null && trace.size() == 1
                        && API.equals(trace.getFirst().function()), "ars_wrong_lua_trace");
            }
            @Override public void finished(LlmToolCall actual, String raw) {
                exact(actual);
                need(++finishes == 1, "ars_duplicate_lua_finish");
                receipt = parse(ticket, raw);
            }
            @Override public void settled() {
                need(++settlements == 1 && starts == 1 && calls == 1 && endings == 1 && finishes == 1 && receipt != null,
                        "ars_lua_not_settled");
                onReceipt.accept(receipt);
            }
        };
    }

    private static Receipt parse(Ticket ticket, String raw) {
        need(raw != null && raw.length() <= 8192, "ars_invalid_lua_receipt");
        var m = RECEIPT.matcher(raw);
        need(m.find(), "ars_invalid_lua_receipt");
        try {
            var pedestals = new ArrayList<Selector>();
            if (!m.group(8).isEmpty()) for (var row : m.group(8).split(",", -1)) {
                var x = row.split("=", -1);
                need(x.length == 3 && x[1].matches(ID), "ars_invalid_lua_pedestals");
                pedestals.add(new Selector(x[0], x[1], Integer.parseInt(x[2])));
            }
            need(pedestals.size() <= 16, "ars_invalid_lua_pedestals");
            var r = new Receipt(ticket, m.group(1), m.group(2), Integer.parseInt(m.group(3)), Long.parseLong(m.group(4)),
                    new Selector(m.group(5), m.group(6), Integer.parseInt(m.group(7))), List.copyOf(pedestals),
                    new Output(m.group(9), Integer.parseInt(m.group(10))));
            need(!m.find(), "ars_duplicate_lua_receipt");
            return r;
        } catch (NumberFormatException error) {
            throw new IllegalStateException("ars_invalid_lua_receipt");
        }
    }

    /** Server thread after settlement; compare to an independent post-call read of the same live recipe. */
    public static CaseResult verify(Ticket ticket, ServerLevel level, NumenPlayer body, Receipt receipt) {
        checkBody(level, body);
        long now = level.getGameTime();
        need(ticket.level == level && ticket.body == body && receipt.owner == ticket
                && now > ticket.armedTick && now - ticket.armedTick < 600
                && ticket.resources == level.getServer().getResourceManager(), "ars_ticket_identity_or_clock");
        need(ticket.policy.equals(observedPolicy(level, body, ticket.scenario != Case.DENIED)), "ars_policy_changed");
        var items = body.getInventory().items;
        need(ticket.inventory.size() == items.size(), "ars_inventory_changed");
        for (int i = 0; i < items.size(); ++i) {
            need(ItemStack.matches(ticket.inventory.get(i), items.get(i)), "ars_inventory_changed");
        }
        var live = nativeView(level, ticket.scenario);
        need(live.holder == ticket.before.holder && live.recipe.equals(ticket.before.recipe), "ars_native_recipe_changed");
        var n = live.recipe;
        need(ticket.verified.compareAndSet(false, true), "ars_duplicate_verification");
        need(receipt.status.equals(ticket.scenario.status), "ars_unexpected_lua_status");
        if (ticket.scenario != Case.STOCK) {
            need(receipt.recipe.isEmpty() && receipt.source == -1 && receipt.tick == -1
                    && receipt.reagent.equals(new Selector("", "", -1)) && receipt.pedestals.isEmpty()
                    && receipt.output.equals(new Output("", -1)), "ars_denial_leaked_evidence");
            return new CaseResult(ticket.caseId(), ticket.scenario.status, 1, 0, -1, -1, true);
        }
        need(receipt.tick >= ticket.armedTick && receipt.tick <= now, "ars_stale_lua_observation");
        need(receipt.recipe.equals(n.recipe) && receipt.source == n.source && receipt.reagent.equals(n.reagent)
                && receipt.pedestals.equals(n.pedestals) && receipt.output.equals(n.result), "ars_lua_disagrees_with_native");
        return new CaseResult(ticket.caseId(), ticket.scenario.status, 1, n.pedestals.size(), n.source, n.result.count, true);
    }

    public static SaveExpectation saveExpectation(Ticket ticket) {
        return new SaveExpectation(ticket.companion(), ticket.inventory.stream().filter(s -> !s.isEmpty()).count());
    }

    private static void checkBody(ServerLevel level, NumenPlayer body) {
        need(level.getServer() instanceof IntegratedServer server && !server.isPublished() && server.isSameThread()
                && body != null && body.isAlive() && body.serverLevel() == level && level.dimension().equals(ServerLevel.OVERWORLD)
                && body.resolveOwnerPlayer() != null && body.resolveOwnerPlayer().serverLevel() == level, "ars_wrong_isolated_world");
    }

    private static String observedPolicy(ServerLevel level, NumenPlayer body, boolean enabled) {
        var path = level.getServer().getWorldPath(LevelResource.ROOT).resolve("serverconfig/worksite-observer.json");
        need(!Files.isSymbolicLink(path.getParent()) && Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS), "ars_policy_unreadable");
        try (var stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            var raw = stream.readNBytes(8193);
            need(raw.length > 0 && raw.length <= 8192, "ars_policy_unreadable");
            var text = new String(raw, StandardCharsets.UTF_8);
            if (!(JsonParser.parseString(text) instanceof JsonObject policy)) throw new IllegalStateException("ars_policy_mismatch");
            var companions = policy.get("companions");
            need(new JsonPrimitive(true).equals(policy.get("isolated_fixture"))
                    && new JsonPrimitive(enabled).equals(policy.get("enabled"))
                    && new JsonPrimitive(body.resolveOwnerPlayer().getUUID().toString()).equals(policy.get("owner"))
                    && new JsonPrimitive("minecraft:overworld").equals(policy.get("dimension"))
                    && companions != null && companions.isJsonArray()
                    && companions.getAsJsonArray().contains(new JsonPrimitive(body.getUUID().toString())), "ars_policy_mismatch");
            return text;
        } catch (IOException | com.google.gson.JsonParseException error) {
            throw new IllegalStateException("ars_policy_unreadable");
        }
    }

    private static View nativeView(ServerLevel level, Case scenario) {
        var holder = level.getRecipeManager().byKey(ResourceLocation.parse(scenario.recipe)).orElse(null);
        need(holder != null && holder.id().toString().equals(scenario.recipe)
                && holder.value().getClass() == EnchantingApparatusRecipe.class, "ars_native_recipe_missing");
        var r = (EnchantingApparatusRecipe) holder.value();
        var type = BuiltInRegistries.RECIPE_TYPE.getKey(r.getType());
        need(type != null && TYPE.equals(type.toString()) && r.pedestalItems().size() <= 16, "ars_wrong_native_type");
        var pedestal = new ArrayList<Selector>();
        for (var row : r.pedestalItems()) pedestal.add(nativeSelector(level, row));
        var output = r.result(); // Independent public accessor; never mutate the native stack.
        need(!output.isEmpty() && output.getComponentsPatch().isEmpty(), "ars_native_output_changed");
        return new View(holder, new Native(holder.id().toString(), nativeSelector(level, r.reagent()), List.copyOf(pedestal),
                new Output(BuiltInRegistries.ITEM.getKey(output.getItem()).toString(), output.getCount()),
                r.sourceCost(), r.keepNbtOfReagent()));
    }

    /** Official vanilla/NeoForge ingredient codec, independent of CraftAI's direct ItemValue/TagValue decoder. */
    private static Selector nativeSelector(ServerLevel level, Ingredient input) {
        var codec = Ingredient.CODEC_NONEMPTY.encodeStart(level.registryAccess().createSerializationContext(JsonOps.INSTANCE), input)
                .result().orElse(null);
        if (codec instanceof JsonObject obj && obj.size() == 1) {
            var entry = obj.entrySet().iterator().next();
            if (("item".equals(entry.getKey()) || "tag".equals(entry.getKey()))
                    && entry.getValue() instanceof JsonPrimitive p && p.isString()
                    && !p.getAsString().isEmpty() && p.getAsString().matches(ID)) {
                return new Selector(entry.getKey(), p.getAsString(), 1);
            }
        }
        throw new IllegalStateException("ars_native_selector_changed");
    }

    private static void checkOriginal(Case scenario, Native n) {
        if (scenario == Case.COPY_COMPONENTS) {
            need(n.copiesComponents && n.reagent.equals(new Selector("item", "minecraft:diamond_sword", 1))
                    && n.result.equals(new Output(SWORD, 1)) && n.source == 0, "ars_original_sword_not_live");
            return;
        }
        var diamond = new Selector("tag", "c:gems/diamond", 1);
        var pearl = new Selector("tag", "c:ender_pearls", 1);
        var source = new Selector("tag", "c:gems/source", 1);
        need(!n.copiesComponents && n.reagent.equals(new Selector("item", "ars_nouveau:ring_of_potential", 1))
                && n.pedestals.equals(List.of(diamond, diamond, diamond, diamond, pearl, pearl, source, source))
                && n.result.equals(new Output(RING, 1)) && n.source == 0, "ars_original_ring_not_live");
    }

    private static void need(boolean ok, String failure) {
        if (!ok) throw new IllegalStateException(failure);
    }
}
