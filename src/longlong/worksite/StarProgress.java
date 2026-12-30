package longlong.worksite;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.neoforged.fml.ModList;

/** A fresh snapshot for one decision. A player's history, today's stock and team unlocks are distinct. */
final class StarProgress {
    static final String LOGS = "5CF320E9C4C1B1E1", TABLE = "282CE3A088AE5CFB",
            RAW = "58B125BD4876054C", OSMIUM = "6F62B5510FA881CD", INFUSER = "162CE44400A63575",
            STEEL = "1B6DDF50D00CBB31", STEAM = "4B90B3B38E08A218", IE = "2262AB9F934165D0",
            STAR = "05850541675B2493", AUTOMATION = "5436157FDFC9633E";
    static final List<String> ATM = List.of(LOGS, TABLE, RAW, OSMIUM, INFUSER, STEEL, STEAM, IE, STAR, AUTOMATION);
    static final String STAR_ITEM = "allthetweaks:atm_star", STEEL_ITEM = "alltheores:steel_ingot",
            INJECTOR = "mekanism:metallurgic_infuser";
    private final Map<String, Boolean> tested = new HashMap<>();
    private final ServerPlayer player;
    private final StarBook.Data data;
    private Set<String> nearby;
    private StarAltar.Manifest altar;
    final GrowthQuests.Snapshot quests;

    StarProgress(ServerPlayer owner, StarBook.Data data) {
        this.player = owner;
        this.data = data;
        var wanted = new LinkedHashSet<>(ATM);
        for (var draft : data.drafts.values())
            if (draft.goal().kind().equals("quest")) wanted.add(draft.goal().target());
        quests = GrowthQuests.read(owner, wanted);
    }

    static int amount(ServerPlayer p, String id) {
        if (!WorkshopConfig.enabled(Feature.INVENTORY)) return 0;
        if (id.equals("#minecraft:logs")) {
            int count = 0;
            for (var stack : p.getInventory().items) if (stack.is(ItemTags.LOGS)) count += stack.getCount();
            return count;
        }
        var item = ResourceLocation.tryParse(id);
        return item == null ? 0 : (int)Math.min(Integer.MAX_VALUE, WorkshopCommands.count(p, item));
    }

    boolean fact(String key) {
        var cached = tested.get(key);
        if (cached != null) return cached;
        boolean result = check(key);
        tested.put(key, result);
        return result;
    }

    private boolean check(String key) {
        if (key.startsWith("mod/")) return ModList.get().isLoaded(key.substring(4));
        if (key.startsWith("has/")) return amount(player, key.substring(4)) > 0;
        if (key.startsWith("station/")) return near(key.substring(8));
        if (key.startsWith("quest/")) return open(key.substring(6));
        if (key.startsWith("adv/")) return done(player, key.substring(4));
        if (key.startsWith("wish/")) return available(key.substring(5));
        if (key.startsWith("skill/")) return StarCrafts.available(player, key.substring(6));
        if (key.startsWith("seen/")) return data.firsts.containsKey(key.substring(5)) || data.retired.contains(key.substring(5));
        return switch (key) {
            case "inventory" -> WorkshopConfig.enabled(Feature.INVENTORY);
            case "cooperation" -> WorkshopConfig.enabled(Feature.COOPERATION);
            case "machines" -> WorkshopConfig.enabled(Feature.MACHINES);
            case "creative" -> player.isCreative();
            case "survival" -> player.gameMode.getGameModeForPlayer() == net.minecraft.world.level.GameType.SURVIVAL;
            case "overworld" -> player.level().dimension() == Level.OVERWORLD;
            case "table" -> done(player, "story/root") || made(Items.CRAFTING_TABLE)
                    || fact("has/minecraft:crafting_table") || near("minecraft:crafting_table");
            case "wood" -> amount(player, "#minecraft:logs") > 0
                    || player.getInventory().items.stream().anyMatch(s -> fact("inventory") && s.is(ItemTags.PLANKS));
            case "iron" -> done(player, "story/smelt_iron") || fact("has/minecraft:iron_ingot") || made(Items.IRON_INGOT);
            case "diamonds" -> done(player, "story/mine_diamond") || fact("has/minecraft:diamond");
            case "portal" -> done(player, "story/form_obsidian") || amount(player, "minecraft:obsidian") >= 10
                    || near("minecraft:nether_portal");
            case "nether" -> player.level().dimension() == Level.NETHER || done(player, "story/enter_the_nether")
                    || data.firsts.containsKey("nether");
            case "end" -> player.level().dimension() == Level.END || done(player, "story/enter_the_end")
                    || data.firsts.containsKey("end");
            case "dragon" -> done(player, "end/kill_dragon") || data.firsts.containsKey("dragon");
            case "villager" -> !player.serverLevel().getEntitiesOfClass(Villager.class,
                    player.getBoundingBox().inflate(32), v -> v.isAlive() && !v.isBaby()
                            && v.getVillagerData().getProfession() != VillagerProfession.NONE
                            && v.getVillagerData().getProfession() != VillagerProfession.NITWIT).isEmpty();
            case "sale" -> fact("inventory") && ShopBook.existing(player) != null && ShopBook.existing(player).hasSale();
            case "active_shop" -> fact("inventory") && ShopBook.active(player) != null;
            case "regular" -> fact("active_shop") && ShopBook.active(player).totals(null).sales() > 0;
            case "base" -> BaseOperations.allowed(player) && BaseBook.find(player) != null && BaseBook.find(player).open;
            case "lamp" -> fact("base") && BaseBook.find(player).lamps() == 3;
            case "memory" -> Journey.hasMemory(player);
            case "note_space", "unsealed", "keepsake" -> StarVoyages.ready(player, key);
            case "letter" -> fact("memory") && JourneyBook.get(player, false).pages().stream().anyMatch(p -> p.letter() != null);
            case "route" -> JourneyBook.get(player, false) != null && JourneyBook.get(player, false).journal() != null;
            case "work" -> BuildRelayBook.read(player, 1) != null;
            case "lesson" -> SkillNotebookData.peek(player) != null && !SkillNotebookData.peek(player).pages().isEmpty();
            case "furnace" -> near("minecraft:furnace");
            case "factory" -> FactoryChallengeBook.existing(player) != null && FactoryChallengeBook.existing(player).last != null;
            case "mekanism" -> fact("machines") && MekanismVersion.current().supported();
            case "no_quests" -> quests.state().equals("absent");
            case "raw" -> item("alltheores:raw_osmium") && open(RAW);
            case "osmium" -> item("alltheores:osmium_ingot") && open(OSMIUM);
            case "infuser" -> fact("mekanism") && item(INJECTOR) && open(INFUSER);
            case "steel" -> item(STEEL_ITEM) && (open(STEEL) && fact("mekanism") || open(IE) && fact("mod/immersiveengineering")
                    || open(STEAM) && fact("mod/modern_industrialization") && fact("iron"));
            case "star" -> item(STAR_ITEM) && (open(STAR) || open(AUTOMATION));
            case "altar" -> fact("star") && fact("machines") && fact("inventory") && altar().known();
            case "prepared" -> fact("altar") && altar().ready();
            case "graduation" -> fact("star") && amount(player, STAR_ITEM) > 0;
            default -> false;
        };
    }

    private boolean available(String key) {
        for (var idea : WishBook.Idea.values()) {
            if (!idea.key().equals(key) || !idea.available(fact("sale"), fact("memory"))) continue;
            var wishes = WishBook.get(player, false);
            var page = wishes == null ? null : wishes.entry(idea);
            return page == null || page.state() == WishBook.State.ACCEPTED || page.state() == WishBook.State.PROPOSED;
        }
        return false;
    }

    private boolean open(String id) {
        return matches(id, quests.entries().get(id));
    }

    static boolean matches(String id, GrowthQuests.Entry row) {
        if (row == null) return false;
        String expected = switch (id) {
            case LOGS -> "#minecraft:logs";
            case TABLE -> "minecraft:crafting_table";
            case STEEL, IE, STEAM -> STEEL_ITEM;
            case STAR, AUTOMATION -> STAR_ITEM;
            case RAW -> "alltheores:raw_osmium";
            case OSMIUM -> "alltheores:osmium_ingot";
            case INFUSER -> INJECTOR;
            default -> row.item();
        };
        return row.item().equals(expected);
    }

    StarAltar.Assessment altar() {
        return materials().summary();
    }

    StarAltar.Manifest materials() {
        if (altar == null) altar = StarAltar.inventory(player);
        return altar;
    }

    private boolean near(String id) {
        if (nearby == null) {
            nearby = new HashSet<>();
            var origin = player.blockPosition();
            var level = player.serverLevel();
            for (var pos : BlockPos.betweenClosed(origin.offset(-5, -3, -5), origin.offset(5, 4, 5))) {
                if (!level.hasChunkAt(pos)) continue;
                var state = level.getBlockState(pos);
                if (!state.isAir()) nearby.add(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
            }
        }
        return nearby.contains(id);
    }

    private boolean made(net.minecraft.world.item.Item item) {
        return player.getStats().getValue(Stats.ITEM_CRAFTED, item) > 0;
    }

    static boolean done(ServerPlayer player, String name) {
        var id = ResourceLocation.tryParse(name);
        if (id == null) return false;
        var holder = player.serverLevel().getServer().getAdvancements().get(id);
        return holder != null && player.getAdvancements().getOrStartProgress(holder).isDone();
    }

    private boolean advancement(ResourceLocation id) {
        var node = player.serverLevel().getServer().getAdvancements().tree().get(id);
        if (node == null || node.advancement().display().filter(view -> !view.isHidden()).isEmpty()) return false;
        boolean[] visible = {false};
        net.minecraft.server.advancements.AdvancementVisibilityEvaluator.evaluateVisibility(node.root(),
                n -> player.getAdvancements().getOrStartProgress(n.holder()).isDone(),
                (n, shown) -> { if (n == node) visible[0] = shown; });
        return visible[0];
    }

    private boolean item(String name) {
        var id = ResourceLocation.tryParse(name);
        return id != null && !id.getPath().equals("air") && BuiltInRegistries.ITEM.containsKey(id)
                && BuiltInRegistries.ITEM.get(id).isEnabled(player.level().enabledFeatures());
    }

    /** Narrative suggestions share the same spoiler rules as the deck. The player's tools do not. */
    boolean supports(StarDeck.Goal goal) {
        var target = goal.target();
        if (target.equals(STAR_ITEM) && !fact("star")) return false;
        if (target.equals(STEEL_ITEM) && !fact("steel") && !fact("no_quests")) return false;
        if (target.equals(INJECTOR) && !fact("infuser") && !fact("no_quests")) return false;
        if (target.equals("minecraft:ender_dragon") && !fact("end")) return false;
        if (target.equals("minecraft:the_end") && !fact("end") && !done(player, "story/follow_ender_eye")) return false;
        if (target.equals("minecraft:the_nether") && !fact("portal") && !fact("nether")) return false;
        var id = ResourceLocation.tryParse(target);
        return switch (goal.kind()) {
            case "visit" -> id != null && player.serverLevel().getServer().levelKeys().stream()
                    .anyMatch(key -> key.location().equals(id));
            case "obtain", "hold" -> fact("inventory") && (item(target) || target.equals("#minecraft:logs"));
            case "craft", "smelt" -> item(target);
            case "defeat" -> id != null && BuiltInRegistries.ENTITY_TYPE.containsKey(id)
                    && (player.level().getDifficulty() != net.minecraft.world.Difficulty.PEACEFUL
                    || BuiltInRegistries.ENTITY_TYPE.get(id).getCategory() != net.minecraft.world.entity.MobCategory.MONSTER
                    || target.equals("minecraft:ender_dragon"));
            case "station", "machine", "master" -> (goal.kind().equals("station") || fact("machines"))
                    && (target.isEmpty() && !goal.kind().equals("station") || id != null && !id.getPath().equals("air")
                    && BuiltInRegistries.BLOCK.containsKey(id));
            case "advancement" -> id != null && advancement(id);
            case "quest" -> open(target);
            case "line" -> fact("inventory") && fact("machines");
            case "steel" -> fact("steel") && fact("machines");
            case "star_forged" -> fact("star");
            case "carry_star" -> fact("star") && fact("inventory");
            case "sleep", "sunset", "dawn" -> fact("overworld");
            case "materials" -> fact("altar");
            case "factory" -> fact("inventory") && (!Set.of("energy", "power").contains(target) || fact("mekanism"));
            default -> true;
        };
    }

    boolean alreadyDone(StarDeck.Goal goal) {
        return switch (goal.kind()) {
            case "quest" -> {
                var q = quests.entries().get(goal.target());
                yield q != null && q.status().equals("done");
            }
            case "advancement" -> done(player, goal.target());
            default -> false;
        };
    }
}
