package longlong.worksite;

import java.util.IdentityHashMap;
import java.util.Map;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.StructureTags;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.player.ItemFishedEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** Logical-server observations. No client may mark a verifiable goal done. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class StarEvents {
    private static final Map<ServerPlayer, Inventory> sampled = new IdentityHashMap<>();

    private record Inventory(int stars, int emeralds, int steel, int infusers, int logs) {
        static Inventory read(ServerPlayer p) {
            return new Inventory(StarProgress.amount(p, StarProgress.STAR_ITEM), StarProgress.amount(p, "minecraft:emerald"),
                    StarProgress.amount(p, StarProgress.STEEL_ITEM), StarProgress.amount(p, StarProgress.INJECTOR),
                    StarProgress.amount(p, "#minecraft:logs"));
        }
    }

    // A player can pick up a log and craft it into planks between two inventory samples.
    @SubscribeEvent
    public static void pickedUp(ItemEntityPickupEvent.Post event) {
        if (!(event.getPlayer() instanceof ServerPlayer player) || !WorkshopConfig.enabled(Feature.INVENTORY)) return;
        var stack = event.getOriginalStack();
        if (stack.is(ItemTags.LOGS) && stack.getCount() > event.getCurrentStack().getCount())
            first(player, "log", item(stack));
    }

    static boolean local(ServerPlayer player) {
        return JournalMemory.privateOwner(player) && WorkshopConfig.enabled(Feature.LEARNING);
    }

    static void emit(ServerPlayer player, String kind, String target, int count) {
        if (count < 1 || !local(player)) return;
        var book = StarBook.get(player, false);
        if (book != null && book.data.trip != null) StarTrail.event(player, book, kind, target, count);
    }

    static void first(ServerPlayer player, String key, String item) {
        if (!local(player)) return;
        var b = StarBook.get(player, true);
        if (b == null || b.data.firsts.containsKey(key) || b.data.retired.contains(key)) return;
        b.data.firsts.put(key, new StarBook.Footprint(key, item, StarBook.day(player)));
        b.changed();
        TimeAlbum.arrive(player, b, key);
        if (StarTrail.canSpeak(player, b) && StarJournal.mayMentionFirst(player, key))
            player.displayClientMessage(StarJournal.text("first.notice", StarJournal.text("first." + key)), true);
    }

    static String item(ItemStack stack) {
        return stack.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    @SubscribeEvent
    public static void crafted(PlayerEvent.ItemCraftedEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !local(p)) return;
        var stack = event.getCrafting();
        if (stack.isEmpty()) return;
        String id = item(stack);
        emit(p, "craft", id, stack.getCount());
        if (id.equals("minecraft:crafting_table")) first(p, "table", id);
        if (id.equals(StarProgress.INJECTOR)) first(p, "infuser_craft", id);
        made(p, id, true);
    }

    static void made(ServerPlayer p, String id, boolean crafted) {
        if (id.equals(StarProgress.STEEL_ITEM) || id.equals("mekanism:ingot_steel")) {
            first(p, "steel_made", id);
            emit(p, "steel", id, 1);
        }
        if (id.equals(StarProgress.STAR_ITEM)) {
            first(p, crafted ? "star_craft" : "star_altar", id);
            emit(p, "star_forged", id, 1);
        }
    }

    @SubscribeEvent
    public static void smelted(PlayerEvent.ItemSmeltedEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && !event.getSmelting().isEmpty())
            emit(p, "smelt", item(event.getSmelting()), event.getSmelting().getCount());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void placed(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || event.isCanceled() || !local(p)) return;
        var state = event.getPlacedBlock();
        String key = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        emit(p, "station", key, 1);
        if (state.is(BlockTags.SAPLINGS)) emit(p, "sapling", key, 1);
        if (key.equals(StarProgress.INJECTOR)) first(p, "infuser_placed", key);
    }

    @SubscribeEvent
    public static void travel(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        String id = event.getTo().location().toString();
        emit(p, "visit", id, 1);
        if (event.getTo() == Level.NETHER) first(p, "nether", id);
        if (event.getTo() == Level.END) first(p, "end", id);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void fight(LivingDeathEvent event) {
        if (!event.isCanceled() && event.getSource().getEntity() instanceof ServerPlayer p) {
            String id = BuiltInRegistries.ENTITY_TYPE.getKey(event.getEntity().getType()).toString();
            emit(p, "defeat", id, 1);
            if (id.equals("minecraft:ender_dragon")) first(p, "dragon", id);
        }
    }

    @SubscribeEvent
    public static void advancement(AdvancementEvent.AdvancementEarnEvent event) {
        if (event.getEntity() instanceof ServerPlayer p)
            emit(p, "advancement", event.getAdvancement().id().toString(), 1);
    }

    @SubscribeEvent
    public static void finish(LivingEntityUseItemEvent.Finish event) {
        if (event.getEntity() instanceof ServerPlayer p && event.getItem().has(net.minecraft.core.component.DataComponents.FOOD))
            emit(p, "eat", item(event.getItem()), 1);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void catchFish(ItemFishedEvent event) {
        if (!event.isCanceled() && event.getEntity() instanceof ServerPlayer p && !event.getDrops().isEmpty())
            emit(p, "fish", "", 1);
    }

    // Joining inside a village is a baseline, not a new journey. Observe the player, not nearby villagers.
    private static final Map<ServerPlayer, Boolean> insideVillage = new IdentityHashMap<>();

    private static void visit(ServerPlayer player, StarBook book) {
        if (book != null && (book.data.firsts.containsKey("village") || book.data.retired.contains("village"))) return;
        var manager = player.serverLevel().structureManager();
        var pos = player.blockPosition();
        boolean inside = manager.getStructureWithPieceAt(pos, StructureTags.VILLAGE).isValid()
                || manager.getStructureWithPieceAt(pos.below(), StructureTags.VILLAGE).isValid();
        Boolean previous = insideVillage.put(player, inside);
        if (inside && Boolean.FALSE.equals(previous)) first(player, "village", "minecraft:village");
    }

    private static void forgetPlayer(ServerPlayer player) {
        sampled.remove(player);
        insideVillage.remove(player);
    }

    @SubscribeEvent
    public static void clonePlayer(PlayerEvent.Clone event) {
        if (event.getOriginal() instanceof ServerPlayer old) forgetPlayer(old);
    }

    @SubscribeEvent
    public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            PhotoSession.leave(p);
            forgetPlayer(p);
        }
    }

    @SubscribeEvent
    public static void stop(ServerStoppedEvent event) {
        PhotoSession.stop(event.getServer());
        insideVillage.keySet().removeIf(p -> p.getServer() == event.getServer());
        sampled.keySet().removeIf(p -> p.getServer() == event.getServer());
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        PhotoSession.tick(server);
        if (server.isDedicatedServer() || server.isPublished() || server.getTickCount() % 10 != 0) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!local(player)) continue;
            if (WorkshopConfig.enabled(Feature.INVENTORY)) sample(player);
            else sampled.remove(player);
            var b = StarBook.get(player, false);
            visit(player, b);
            if (b == null) return;
            if (b.data.trip != null && !b.data.trip.paused) StarTrail.observe(player, b);
            if (server.getTickCount() % 60 == 0) StarDreams.consider(player, b);
            return;
        }
    }

    private static void sample(ServerPlayer player) {
        var now = Inventory.read(player);
        var old = sampled.put(player, now);
        // Rejoining with an old bag, including an upgraded 0.5 save, is not a new acquisition.
        if (old == null || old.equals(now)) return;
        if (now.logs > old.logs) first(player, "log", "#minecraft:logs");
        if (now.stars > old.stars) first(player, "star", StarProgress.STAR_ITEM);
        if (now.emeralds > old.emeralds) first(player, "emerald", "minecraft:emerald");
        if (now.steel > old.steel) first(player, "steel", StarProgress.STEEL_ITEM);
        if (now.infusers > old.infusers) first(player, "infuser", StarProgress.INJECTOR);
    }

    private StarEvents() {}
}
