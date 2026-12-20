package craftai.wave.industrial;

import com.buuz135.industrial.recipe.LaserDrillFluidRecipe;
import com.dwinovo.numen.agent.script.ScriptCall;
import com.dwinovo.numen.agent.tool.ScriptTool;
import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.agent.provider.LlmToolCall;
import com.dwinovo.numen.agent.loop.ToolPort;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.neoforge.fluids.crafting.SingleFluidIngredient;

/** Read-only real-game cases for the shared one-client, one-world CraftAI wave harness. */
public final class IndustrialFluidLaserCases {
    public static final String API = "workshop.industrial.fluid_laser_recipe";
    private static final String NATIVE_TYPE = "industrialforegoing:laser_drill_fluid";
    private static final String STOCK = NATIVE_TYPE + "/ether";
    private static final String LAVA = NATIVE_TYPE + "/lava";
    private static final String SHINY = "allthemods:industrialforegoing/laser_drill_fluid/ether_gas";
    private static final String MISSING = NATIVE_TYPE + "/missing_qa";
    private static final String WRONG = "minecraft:crafting_table";
    private static final String GAS = "industrialforegoing:ether_gas";
    private static final String PURPLE = "industrialforegoing:purple_laser_lens";
    private static final String ORANGE = "industrialforegoing:orange_laser_lens";
    private static final Pattern WIRE = Pattern.compile("IF_OBS\\|"
            + "(effective_exact|invalid_id|missing_recipe|wrong_recipe_type|unsupported_recipe|unavailable|mod_unavailable|version_unsupported|adapter_unavailable)"
            + "(?:\\|[a-z0-9_:/.,-]{0,100}){16}\\|IF_END");

    private IndustrialFluidLaserCases() {}

    public enum Case {
        STOCK_ETHER(STOCK, "effective_exact"),
        NATIVE_LAVA(LAVA, "effective_exact"),
        ATM_SHINY(SHINY, "effective_exact"),
        INVALID("bad id", "invalid_id"),
        MISSING_ID(MISSING, "missing_recipe"),
        NON_LASER(WRONG, "wrong_recipe_type"),
        DENIED(STOCK, "unavailable");

        private final String query;
        private final String status;
        Case(String query, String status) { this.query = query; this.status = status; }
        public boolean requiresAuthorization() { return this != DENIED; }
        public boolean optional() { return this == ATM_SHINY; }
        public String id() { return "if_" + name().toLowerCase(java.util.Locale.ROOT); }
    }

    public record Condition(int low, int high, int weight, List<String> biomeAllow, List<String> biomeDeny,
                            List<String> dimensionAllow, List<String> dimensionDeny) {}

    private record Observation(String status, String id, String fluid, int mb, String lensKind, String lens,
                               String entityKind, String entity, List<Condition> conditions, long tick) {}
    /** Only a fully settled dispatcher sink creates the usable receipt. */
    public static final class Receipt {
        private final Ticket owner;
        private final Observation observation;
        private Receipt(Ticket owner, Observation observation) { this.owner = owner; this.observation = observation; }
    }

    public record CaseResult(String caseId, String status, int luaCalls, int declaredMb,
                             int conditionRows, boolean inventoryUnchanged) {}
    public record SaveExpectation(UUID companion, long mainOccupied) {}

    public static final class Ticket {
        private final Case example;
        private final NumenPlayer body;
        private final ServerLevel level;
        private final Object resources;
        private final long tick;
        private final RecipeHolder<?> holder;
        private final Observation expected;
        private final List<ItemStack> main;
        private final int selected;
        private final byte[] policy;

        private Ticket(Case example, NumenPlayer body, ServerLevel level, RecipeHolder<?> holder, Observation expected) {
            this.example = example;
            this.body = body;
            this.level = level;
            this.resources = level.getServer().getResourceManager();
            this.tick = level.getGameTime();
            this.holder = holder;
            this.expected = expected;
            this.main = body.getInventory().items.stream().map(ItemStack::copy).toList();
            this.selected = body.getInventory().selected;
            this.policy = observedPolicy(level, body, example.requiresAuthorization());
        }

        public Case scenario() { return example; }
        public String caseId() { return example.id(); }
        public UUID companion() { return body.getUUID(); }
        public long armedAt() { return tick; }
    }

    /** Call only from the current logical server tick, after the common harness stages permission. */
    public static Ticket prepare(Case example, ServerLevel level, NumenPlayer body) {
        checkBody(level, body);
        var holder = readHolder(level, example);
        return new Ticket(example, body, level, holder, independent(example, holder));
    }

    /** Call on the bound client's dispatch thread; one immutable ticket gives one real Lua invocation. */
    public static LlmToolCall call(Ticket ticket) {
        need(ClientNumenLookup.resolve(ticket.companion()) != null, "if_client_binding_missing");
        return scriptCall(ticket);
    }

    private static LlmToolCall scriptCall(Ticket ticket) {
        String tool = new ScriptTool().name();
        need("lua".equals(tool), "if_wrong_tool");
        return new LlmToolCall(ticket.caseId(), tool, ScriptTool.args(luaSource(ticket.example)).toString());
    }

    static String luaSource(Case example) {
        return """
                local r=workshop.industrial.fluid_laser_recipe('%s')
                assert(r.produced==nil and r.probability==nil and r.machine_ready==nil)
                local q=r.conditions[1] or {depth_min=-1,depth_max=-1,weight=-1,biome_tags_allow={},
                    biome_tags_deny={},dimension_types_allow={},dimension_types_deny={}}
                assert(#r.conditions==1 or #r.conditions==0)
                return 'IF_OBS|' .. r.status .. '|' .. r.id .. '|' .. r.fluid .. '|' .. r.amount_mb .. '|' ..
                    r.lens_kind .. '|' .. r.lens .. '|' .. r.entity_kind .. '|' .. r.entity .. '|' ..
                    #r.conditions .. '|' .. q.depth_min .. '|' .. q.depth_max .. '|' .. q.weight .. '|' ..
                    table.concat(q.biome_tags_allow,',') .. '|' .. table.concat(q.biome_tags_deny,',') .. '|' ..
                    table.concat(q.dimension_types_allow,',') .. '|' .. table.concat(q.dimension_types_deny,',') .. '|' ..
                    r.tick .. '|IF_END'
                """.formatted(example.query);
    }

    /** No raw tool results returned. The dispatcher must report every native callback exactly once. */
    public static ToolPort.Sink sink(Ticket ticket, Consumer<Receipt> onReceipt) {
        var expectedCall = scriptCall(ticket);
        return new ToolPort.Sink() {
            private int started, called, ended, finished, settled;
            private Observation observation;
            private void exact(LlmToolCall observed) { need(expectedCall.equals(observed), "if_wrong_call"); }
            @Override public void started(LlmToolCall observed) { exact(observed); need(++started == 1, "if_extra_start"); }
            @Override public void called(LlmToolCall observed, ScriptCall.Called detail) {
                exact(observed);
                need(++called == 1 && API.equals(detail.function()), "if_wrong_callback");
            }
            @Override public void ended(LlmToolCall observed, ScriptCall.Ending end, List<ScriptCall.Called> trace) {
                exact(observed);
                need(++ended == 1 && end != null && trace.size() == 1 && API.equals(trace.getFirst().function()), "if_wrong_trace");
            }
            @Override public void finished(LlmToolCall observed, String output) {
                exact(observed);
                need(++finished == 1 && output != null && output.length() <= 4096, "if_missing_receipt");
                observation = parse(output);
            }
            @Override public void settled() {
                need(++settled == 1 && started == 1 && called == 1 && ended == 1 && finished == 1
                        && observation != null, "if_unsettled");
                onReceipt.accept(new Receipt(ticket, observation));
            }
        };
    }

    /** Call back on the logical server; independent native comparison does not invoke CraftAI or recipe serialization. */
    public static CaseResult verify(Ticket ticket, ServerLevel level, NumenPlayer body, Receipt receipt) {
        checkBody(level, body);
        long now = level.getGameTime();
        need(receipt != null && receipt.owner == ticket && ticket.body == body && ticket.level == level
                && ticket.resources == level.getServer().getResourceManager() && now > ticket.tick
                && now - ticket.tick < 600, "if_ticket_identity_or_clock");
        var actual = receipt.observation;
        var holder = readHolder(level, ticket.example);
        need((holder == null && ticket.holder == null) || (holder != null && ticket.holder != null
                && holder.value() == ticket.holder.value() && holder.id().equals(ticket.holder.id())), "if_recipe_changed");
        var stillExpected = independent(ticket.example, holder);
        need(ticket.expected.equals(stillExpected), "if_recipe_changed");
        need(actual != null && ticket.example.status.equals(actual.status), "if_status_mismatch");
        long tick = actual.tick;
        if (ticket.example.status.equals("effective_exact")) {
            need(ticket.tick <= tick && tick <= now, "if_stale_receipt");
        } else need(tick == -1, "if_denial_leaked");
        need(stillExpected.equals(new Observation(actual.status, actual.id, actual.fluid, actual.mb, actual.lensKind,
                actual.lens, actual.entityKind, actual.entity, actual.conditions, -1)),
                ticket.example.status.equals("effective_exact") ? "if_receipt_mismatch" : "if_denial_leaked");

        var main = body.getInventory().items;
        need(ticket.main.size() == main.size() && ticket.selected == body.getInventory().selected, "if_inventory_changed");
        for (int i=0; i<main.size(); i++) need(ItemStack.matches(ticket.main.get(i), main.get(i)), "if_inventory_changed");
        need(Arrays.equals(ticket.policy, observedPolicy(level, body, ticket.example.requiresAuthorization())),
                "if_permission_changed");
        return new CaseResult(ticket.caseId(), actual.status, 1, actual.mb, actual.conditions.size(), true);
    }

    public static SaveExpectation saveExpectation(Ticket ticket) {
        return new SaveExpectation(ticket.companion(), ticket.main.stream().filter(s -> !s.isEmpty()).count());
    }

    private static void checkBody(ServerLevel level, NumenPlayer body) {
        need(level.getServer() instanceof IntegratedServer server && !server.isPublished() && server.isSameThread()
                && !server.getWorldData().isAllowCommands() && body != null && body.isAlive()
                && body.serverLevel() == level && level.dimension().equals(ServerLevel.OVERWORLD)
                && body.resolveOwnerPlayer() != null && body.resolveOwnerPlayer().serverLevel() == level, "if_wrong_world_body");
    }

    private static RecipeHolder<?> readHolder(ServerLevel level, Case example) {
        return example == Case.INVALID ? null
                : level.getRecipeManager().byKey(ResourceLocation.parse(example.query)).orElse(null);
    }

    private static Observation independent(Case example, RecipeHolder<?> holder) {
        if (example == Case.INVALID || example == Case.MISSING_ID) {
            need(holder == null, "if_unexpected_native_holder");
            return blank(example.status);
        }
        need(holder != null && holder.id().toString().equals(example.query), "if_native_holder_missing");
        var type = BuiltInRegistries.RECIPE_TYPE.getKey(holder.value().getType());
        need(type != null, "if_native_type_mismatch");
        if (example == Case.NON_LASER) {
            need("minecraft:crafting".equals(type.toString()), "if_native_type_mismatch");
            return blank(example.status);
        }
        need(NATIVE_TYPE.equals(type.toString()) && holder.value().getClass() == LaserDrillFluidRecipe.class,
                "if_native_type_mismatch");
        var nativeRecipe = (LaserDrillFluidRecipe) holder.value();
        var rawOut = nativeRecipe.output;
        need(rawOut != null && rawOut.ingredient() instanceof SingleFluidIngredient, "if_native_output_mismatch");
        var fluids = rawOut.getFluids();
        need(fluids.length == 1 && fluids[0].getAmount() == rawOut.amount(), "if_native_output_mismatch");
        String fluid = BuiltInRegistries.FLUID.getKey(fluids[0].getFluid()).toString();

        var stockLens = example == Case.NATIVE_LAVA ? ORANGE : PURPLE;
        var item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(stockLens));
        var stacks = nativeRecipe.catalyst.getItems();
        need(stacks.length == 1 && stacks[0].is(item) && nativeRecipe.catalyst.test(new ItemStack(item)),
                "if_native_catalyst_mismatch");
        String lens = BuiltInRegistries.ITEM.getKey(stacks[0].getItem()).toString();
        String entity = "";
        if (nativeRecipe.entityData.isPresent()) {
            var data = nativeRecipe.entityData.orElseThrow();
            need(data.getData().isEmpty() && data.getEntity().isType() && !data.getEntity().isTag(),
                    "if_native_entity_mismatch");
            entity = BuiltInRegistries.ENTITY_TYPE.getKey(data.getEntity().getType()).toString();
        }
        var rules = new ArrayList<Condition>();
        for (var rule : nativeRecipe.rarity) {
            rules.add(new Condition(rule.depth_min(), rule.depth_max(), rule.weight(),
                    rule.biomeRarity().whitelist().stream().map(TagKey::location).map(Object::toString).toList(),
                    rule.biomeRarity().blacklist().stream().map(TagKey::location).map(Object::toString).toList(),
                    rule.dimensionRarity().whitelist().stream().map(ResourceKey::location).map(Object::toString).toList(),
                    rule.dimensionRarity().blacklist().stream().map(ResourceKey::location).map(Object::toString).toList()));
        }
        int nativeAmount = example == Case.NATIVE_LAVA ? 100 : example == Case.ATM_SHINY ? 40 : 10;
        var nativeEntity = example == Case.NATIVE_LAVA ? "" : example == Case.ATM_SHINY ? "shiny:shiny_wither" : "minecraft:wither";
        String nativeFluid = example == Case.NATIVE_LAVA ? "minecraft:lava" : GAS;
        var originalRule = example == Case.NATIVE_LAVA
                ? new Condition(5, 20, 8, List.of(), List.of(), List.of("minecraft:the_nether"), List.of())
                : new Condition(-64, 256, example == Case.ATM_SHINY ? 3 : 8, List.of(), List.of(), List.of(), List.of());
        need(fluid.equals(nativeFluid) && rawOut.amount() == nativeAmount && lens.equals(stockLens)
                && entity.equals(nativeEntity) && rules.equals(List.of(originalRule)), "if_native_stock_mismatch");
        if (example == Case.DENIED) return blank(example.status);
        return new Observation(example.status, holder.id().toString(), fluid, rawOut.amount(), "item", lens,
                entity.isEmpty() ? "none" : "type", entity, List.copyOf(rules), -1);
    }

    private static byte[] observedPolicy(ServerLevel level, NumenPlayer body, boolean enabled) {
        Path root = level.getServer().getWorldPath(LevelResource.ROOT);
        var f = root.resolve("serverconfig/worksite-observer.json");
        need(!Files.isSymbolicLink(f.getParent()) && Files.isRegularFile(f, LinkOption.NOFOLLOW_LINKS), "if_bad_fixture_policy");
        try (var stream = Files.newInputStream(f, LinkOption.NOFOLLOW_LINKS)) {
            var data = stream.readNBytes(8193);
            need(data.length > 0 && data.length <= 8192, "if_bad_fixture_policy");
            if (!(JsonParser.parseString(new String(data, StandardCharsets.UTF_8)) instanceof JsonObject p)) {
                throw new IllegalStateException("if_bad_fixture_policy");
            }
            var companions = p.get("companions");
            need(new JsonPrimitive(true).equals(p.get("isolated_fixture")) && new JsonPrimitive(enabled).equals(p.get("enabled"))
                    && new JsonPrimitive(body.resolveOwnerPlayer().getUUID().toString()).equals(p.get("owner"))
                    && new JsonPrimitive("minecraft:overworld").equals(p.get("dimension")) && companions != null
                    && companions.isJsonArray() && companions.getAsJsonArray().contains(new JsonPrimitive(body.getUUID().toString())),
                    "if_bad_fixture_policy");
            return data;
        } catch (IOException | com.google.gson.JsonParseException failure) {
            throw new IllegalStateException("if_bad_fixture_policy");
        }
    }

    private static Observation blank(String status) {
        return new Observation(status, "", "", -1, "", "", "", "", List.of(), -1);
    }

    static Observation parse(String output) {
        // Include begin/end sentinel in the match; never use the raw tool output as a failure reason.
        need(output != null && output.length() <= 4096, "if_missing_receipt");
        var match = WIRE.matcher(output);
        need(match.find(), "if_missing_receipt");
        String[] f = match.group().split("\\|", -1);
        need(!match.find() && f.length == 19, "if_ambiguous_receipt");
        try {
            int rows = Integer.parseInt(f[9]);
            need(rows == 0 || rows == 1, "if_wire_shape");
            var low = Integer.parseInt(f[10]); var high = Integer.parseInt(f[11]); var weight = Integer.parseInt(f[12]);
            need(rows != 0 || (low == -1 && high == -1 && weight == -1 && f[13].isEmpty() && f[14].isEmpty()
                    && f[15].isEmpty() && f[16].isEmpty()), "if_wire_shape");
            var conditions = rows == 0 ? List.<Condition>of()
                    : List.of(new Condition(low, high, weight, split(f[13]), split(f[14]), split(f[15]), split(f[16])));
            return new Observation(f[1], f[2], f[3], Integer.parseInt(f[4]), f[5], f[6], f[7], f[8], conditions, Long.parseLong(f[17]));
        } catch (NumberFormatException malformed) {
            throw new IllegalStateException("if_wire_shape");
        }
    }

    private static List<String> split(String s) { return s.isEmpty() ? List.of() : List.of(s.split(",", -1)); }

    private static void need(boolean ok, String reason) { if (!ok) throw new IllegalStateException(reason); }
}
