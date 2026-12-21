package longlong.worksite;

import com.dwinovo.numen.agent.script.ScriptCatalog;
import com.dwinovo.numen.agent.script.ScriptEngine;
import com.dwinovo.numen.agent.script.ScriptRun;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.ApiFunction;
import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import com.dwinovo.numen.sdk.ServerCall;
import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import longlong.worksite.OccultismRitualApi.OccultismOutcome;
import longlong.worksite.OccultismRitualApi.OccultismRecipeQuery;
import longlong.worksite.OccultismRitualApi.OccultismRecipeResult;
import longlong.worksite.OccultismRitualApi.OccultismSelector;

public final class OccultismRitualLuaTest {
    private static final String NAME = "workshop.occultism.ritual_recipe";
    private static final String CRAFT = "occultism:craft";
    private static final String SUMMON = "occultism:summon_tamed";
    private static final String WORMHOLE = "occultism:ritual/craft_stable_wormhole";
    private static final String SOUL_GEM = "occultism:ritual/craft_soul_gem";
    private static final String DRAGON = "occultism:ritual/familiar_dragon";
    private static final String CRAFT_FOLIOT = "occultism:craft_foliot";
    private static final String CRAFT_DJINNI = "occultism:craft_djinni";
    private static final String POSSESS_DJINNI = "occultism:possess_djinni";
    private static final OccultismSelector EMPTY = new OccultismSelector("", "");
    private static final OccultismSelector FOLIOT = item("occultism:book_of_binding_bound_foliot");
    private static final OccultismSelector DJINNI = item("occultism:book_of_binding_bound_djinni");
    private static final OccultismSelector FRAME = item("occultism:otherstone_frame");
    private static final OccultismSelector QUARTZ = tag("c:gems/quartz");
    private static final OccultismSelector GOLD = tag("c:ingots/gold");
    private static final OccultismSelector OBSIDIAN = item("minecraft:obsidian");
    private static final OccultismOutcome WORMHOLE_ITEM = new OccultismOutcome("item", "occultism:stable_wormhole", 1);

    public static void main(String[] args) throws ReflectiveOperationException {
        // Independent adapter lane. Production Observer registration is covered by RegistryTest.
        ApiRegistry.register("workshop", "occultism", "Read current Occultism ritual declarations.", OccultismRitualApi.class);
        var fn = ApiRegistry.function(NAME);
        assert fn.positionals().size() == 1;
        assert ApiTester.lint().isEmpty() : ApiTester.lint();
        reject(fn, List.of(true));
        reject(fn, List.of(WORMHOLE, false));
        reject(fn, List.of());

        assert parsed("{\"item\":\"occultism:otherstone_frame\"}").equals(FRAME);
        assert parsed("{\"tag\":\"c:gems/quartz\"}").equals(QUARTZ);
        for (var value : List.of("null", "[]", "true", "{}", "{\"item\":7}", "{\"item\":\"bad final\"}",
                "{\"tag\":\"c:gems/quartz\",\"item\":\"minecraft:quartz\"}",
                "{\"item\":\"minecraft:iron_ingot\",\"components\":{}}",
                "{\"type\":\"neoforge:custom\"}", "[{\"tag\":\"c:gems/quartz\"}]")) {
            assert parsed(value) == null : value;
        }

        var rows = new ArrayList<>(List.of(FRAME, tag("c:ender_pearls"), QUARTZ, QUARTZ, GOLD, GOLD));
        var original = craft(WORMHOLE, CRAFT_FOLIOT, FOLIOT, rows, WORMHOLE_ITEM, 42);
        rows.clear();
        run(fn, WORMHOLE, original, """
                assert(r.ritual_type == 'occultism:craft' and r.pentacle == 'occultism:craft_foliot')
                assert(r.activation.kind == 'item' and r.activation.selector == 'occultism:book_of_binding_bound_foliot')
                assert(#r.ingredients == 6 and r.ingredients[1].selector == 'occultism:otherstone_frame')
                assert(r.ingredients[3].kind == 'tag' and r.ingredients[3].selector == 'c:gems/quartz')
                assert(r.ingredients[4].selector == r.ingredients[3].selector)
                assert(r.ingredients[6].selector == r.ingredients[5].selector)
                assert(r.outcome.kind == 'item' and r.outcome.id == 'occultism:stable_wormhole' and r.outcome.count == 1)
                assert(r.sacrifice_tag == '' and r.item_use.kind == '' and not r.extra_condition and r.tick == 42)
                """);

        var soulSoil = tag("minecraft:soul_fire_base_blocks");
        var gem = craft(SOUL_GEM, CRAFT_DJINNI, DJINNI,
                List.of(tag("c:gems/diamond"), tag("c:ingots/copper"), tag("c:ingots/silver"), GOLD,
                        item("occultism:fragile_soul_gem"), soulSoil, soulSoil, soulSoil),
                new OccultismOutcome("item", "occultism:soul_gem", 1), 45);
        run(fn, SOUL_GEM, gem, """
                assert(r.pentacle == 'occultism:craft_djinni' and #r.ingredients == 8)
                assert(r.ingredients[6].selector == 'minecraft:soul_fire_base_blocks')
                assert(r.ingredients[8].selector == r.ingredients[6].selector)
                assert(r.outcome.kind == 'item' and r.outcome.id == 'occultism:soul_gem' and r.outcome.count == 1)
                """);

        var dragon = OccultismRitualApi.definition(DRAGON, SUMMON, POSSESS_DJINNI, DJINNI,
                List.of(item("minecraft:lava_bucket"), item("minecraft:flint_and_steel"), tag("minecraft:coals"),
                        item("minecraft:quartz_block"), tag("c:storage_blocks/gold"), tag("c:gunpowders"), OBSIDIAN, OBSIDIAN),
                "c:horses", EMPTY, false, new OccultismOutcome("entity", "occultism:dragon_familiar", 1), 50);
        run(fn, DRAGON, dragon, """
                assert(r.ritual_type == 'occultism:summon_tamed' and r.pentacle == 'occultism:possess_djinni')
                assert(r.activation.selector == 'occultism:book_of_binding_bound_djinni' and #r.ingredients == 8)
                assert(r.ingredients[7].selector == 'minecraft:obsidian' and r.ingredients[8].selector == 'minecraft:obsidian')
                assert(r.sacrifice_tag == 'c:horses' and r.item_use.kind == '' and not r.extra_condition)
                assert(r.outcome.kind == 'entity' and r.outcome.id == 'occultism:dragon_familiar' and r.outcome.count == 1)
                assert(r.display_egg == nil and r.output_stack == nil)
                """);

        // Independent second observation of the same ID; this does not simulate a real resource reload.
        var change = OccultismRitualApi.definition(WORMHOLE, CRAFT, CRAFT_FOLIOT, FOLIOT, List.of(FRAME),
                "", GOLD, true, new OccultismOutcome("item", "occultism:stable_wormhole", 2), 75);
        run(fn, WORMHOLE, change, """
                assert(#r.ingredients == 1 and r.outcome.count == 2 and r.tick == 75)
                assert(r.item_use.kind == 'tag' and r.item_use.selector == 'c:ingots/gold' and r.extra_condition)
                """);

        var malformed = List.of(
                craft("malformed", CRAFT_FOLIOT, FOLIOT, List.of(FRAME), WORMHOLE_ITEM, 42),
                craft(WORMHOLE, "", FOLIOT, List.of(FRAME), WORMHOLE_ITEM, 42),
                craft(WORMHOLE, CRAFT_FOLIOT, EMPTY, List.of(FRAME), WORMHOLE_ITEM, 42),
                craft(WORMHOLE, CRAFT_FOLIOT, FOLIOT, List.of(), WORMHOLE_ITEM, 42),
                craft(WORMHOLE, CRAFT_FOLIOT, FOLIOT, Collections.nCopies(33, FRAME), WORMHOLE_ITEM, 42),
                craft(WORMHOLE, CRAFT_FOLIOT, FOLIOT, List.of(new OccultismSelector("custom", FRAME.selector())), WORMHOLE_ITEM, 42),
                craft(WORMHOLE, CRAFT_FOLIOT, FOLIOT, List.of(FRAME), WORMHOLE_ITEM, -1),
                craft(WORMHOLE, CRAFT_FOLIOT, FOLIOT, List.of(FRAME), WORMHOLE_ITEM, 9_007_199_254_740_992L),
                craft(WORMHOLE, CRAFT_FOLIOT, FOLIOT, List.of(FRAME), new OccultismOutcome("item", "occultism:stable_wormhole", 0), 42),
                OccultismRitualApi.definition(DRAGON, SUMMON, POSSESS_DJINNI, DJINNI, List.of(OBSIDIAN),
                        "c:horses", EMPTY, false, new OccultismOutcome("item", "occultism:spawn_egg/familiar_dragon", 1), 43),
                OccultismRitualApi.definition(DRAGON, SUMMON, POSSESS_DJINNI, DJINNI, List.of(OBSIDIAN),
                        "c:horses", EMPTY, false, new OccultismOutcome("entity", "occultism:dragon_familiar", 2), 43));
        for (var reply : malformed) {
            assert reply.status().equals("unsupported_recipe") : reply;
            withheld(fn, reply);
        }
        for (var why : List.of("invalid_id", "mod_unavailable", "version_unsupported", "missing_recipe",
                "wrong_recipe_type", "adapter_unavailable")) {
            withheld(fn, OccultismRitualApi.unavailable(why));
        }

        // Genuine SDK ServerCall with no player: reaches the production method, which must not access a world.
        var ctor = ServerCall.class.getDeclaredConstructor(NumenPlayer.class, ApiFunction.class, Record.class, String.class);
        ctor.setAccessible(true);
        var query = new OccultismRecipeQuery(WORMHOLE);
        var call = ctor.newInstance(null, fn, query, "inactive-body");
        var denied = OccultismRitualApi.ritual_recipe(call, query);
        assert denied.status().equals("unavailable");
        withheld(fn, denied);
        System.out.println("PASS Occultism Lua contract: 3 declarations, no-body denial, shape/side-effect boundary, same-ID fixture update; real world pending");
    }

    private static void withheld(ApiFunction fn, OccultismRecipeResult reply) {
        run(fn, WORMHOLE, reply, """
                assert(r.id == '' and r.ritual_type == '' and r.pentacle == '' and r.tick == -1)
                assert(r.activation.kind == '' and r.sacrifice_tag == '' and not r.extra_condition)
                assert(r.outcome.kind == '' and r.outcome.id == '' and r.outcome.count == -1)
                assert(#r.ingredients == 0 and r.item_use.selector == '')
                """);
    }

    private static void reject(ApiFunction fn, List<Object> args) {
        try {
            fn.decode(fn.named(args, Map.of()));
            throw new AssertionError("bad Lua argument accepted: " + args);
        } catch (ApiFunction.BadArgument expected) {
            // Bad arguments are rejected by the real SDK.
        }
    }

    private static void run(ApiFunction fn, String id, OccultismRecipeResult reply, String claims) {
        String lua = """
                local r = workshop.occultism.ritual_recipe('%s')
                assert(r.status == '%s' and r.id == '%s' and r.readiness == 'not_checked')
                assert(r.produced == nil and r.ready == nil and r.inventory == nil)
                %s
                return r.status
                """.formatted(id, reply.status(), reply.id(), claims);
        ScriptRun script = ScriptEngine.IN_USE.start("occultism-ritual-offline", lua,
                ApiRegistry.catalog(ScriptCatalog.ModuleSource.NONE), line -> {});
        try {
            var start = script.start();
            assert start instanceof ScriptRun.Call : start;
            var call = (ScriptRun.Call) start;
            assert call.function().equals(NAME);
            assert fn.decode(fn.named(call.args(), call.options())).equals(new OccultismRecipeQuery(id));
            var end = script.resume(ScriptRun.Result.ok(fn.returns().encode(reply)));
            assert end instanceof ScriptRun.Done done && done.ok() && reply.status().equals(done.value()) : end;
        } finally {
            script.close();
        }
    }

    private static OccultismRecipeResult craft(String id, String pentacle, OccultismSelector activation,
                                              List<OccultismSelector> rows, OccultismOutcome result, long tick) {
        return OccultismRitualApi.definition(id, CRAFT, pentacle, activation, rows, "", EMPTY, false, result, tick);
    }

    private static OccultismSelector item(String selector) { return new OccultismSelector("item", selector); }
    private static OccultismSelector tag(String selector) { return new OccultismSelector("tag", selector); }

    private static OccultismSelector parsed(String json) {
        return OccultismRitualApi.selector(JsonParser.parseString(json));
    }
}
