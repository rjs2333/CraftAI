package longlong.worksite;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import longlong.worksite.WorkshopFeatures.Feature;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static longlong.worksite.StarMachine.*;

/** Live work belongs to this visit; only completed batches enter the player's notebook. */
@EventBusSubscriber(modid = WorkshopConfig.MOD_ID)
public final class StarLab {
    static final class Session {
        final ServerPlayer player;
        StarProof proof;
        String state = "idle";
        StarLine line;
        StarAltarWatch altar;
        String link;

        Session(ServerPlayer p) { player = p; }
        boolean busy() { return proof != null || altar != null || line != null && line.running(); }
        void stop() {
            proof = null;
            line = null;
            altar = null;
            state = "stopped";
            link = null;
        }
    }

    private static final Map<MinecraftServer, Session> LIVE = new IdentityHashMap<>();
    private StarLab() {}

    static Session session(ServerPlayer p) {
        var server = p.serverLevel().getServer();
        var old = LIVE.get(server);
        if (old == null || old.player != p) LIVE.put(server, old = new Session(p));
        return old;
    }

    static boolean enabled(ServerPlayer p) {
        return ShopCounter.authorized(p) && WorkshopConfig.enabled(Feature.MACHINES)
                && WorkshopConfig.enabled(Feature.RECIPES);
    }

    static boolean reachable(ServerPlayer p, BlockPos pos) {
        return pos != null && p.serverLevel().getWorldBorder().isWithinBounds(pos)
                && p.serverLevel().hasChunkAt(pos) && p.serverLevel().mayInteract(p, pos);
    }

    static String status(ServerPlayer p) { return session(p).state; }

    static String watch(ServerPlayer p, BlockPos pos) { return watch(p, p, pos, "watch", null); }

    static String watch(ServerPlayer p, ServerPlayer observer, BlockPos pos, String actor, String link) {
        if (!enabled(p)) return "off";
        var session = session(p);
        if (session.busy()) return "busy";
        if (!reachable(p, pos)) return "aim";
        var tile = p.serverLevel().getBlockEntity(pos);
        var reading = tile == null ? null : read(p, pos, observer);
        if (reading == null) {
            var altar = StarAltarWatch.begin(p, pos);
            if (altar == null) return pos.equals(OrdinaryDeliveryApi.aimed(p)) && StarAltarMachine.aimed(p).known()
                    ? "altar_start" : "menu";
            session.altar = altar;
        } else {
            session.proof = new StarProof(tile, actor, observer);
            session.proof.tick(p);
        }
        session.link = link;
        return session.state = "watching";
    }

    static List<Plan> recipes(ServerPlayer p, BlockPos pos, Player actor) {
        if (!enabled(p) || !reachable(p, pos)) return List.of();
        var tile = StarCook.kiln(p, pos);
        return tile != null ? StarCook.recipes(p, tile, actor) : StarMetal.recipes(p, pos, actor);
    }

    static String run(ServerPlayer p, ServerPlayer actor, BlockPos pos, String recipeId, String link) {
        if (!enabled(p) || !reachable(p, pos)) return "off";
        var session = session(p);
        if (session.busy()) return "busy";
        var tile = StarCook.kiln(p, pos);
        if (tile == null) return "manual";
        var recipe = StarCook.recipes(p, tile, actor).stream().filter(r -> r.id().equals(recipeId)).findFirst().orElse(null);
        if (recipe == null) return "recipe";
        var batch = StarCook.prepare(tile, recipe, actor.getInventory().items, heat(p, tile));
        if (!batch.problem().isEmpty()) return batch.problem();
        // Only the fuel side has a conditional filter. Resolve it before feeding the empty top slot.
        if (!batch.fuel().isEmpty() && !StarCook.insert(tile, batch.fuel(), Direction.NORTH)) return "fuel";
        if (!StarCook.insert(tile, batch.raw(), Direction.UP)) return "full";
        return watch(p, actor, pos, p == actor ? "journal" : "lua", link);
    }

    private static long heat(ServerPlayer p, AbstractFurnaceBlockEntity tile) {
        return StarCook.heat(tile, tile.saveWithoutMetadata(p.registryAccess()).getInt("BurnTime"));
    }

    static boolean needsFuel(ServerPlayer p, AbstractFurnaceBlockEntity tile, Plan plan) {
        return heat(p, tile) < plan.ticks();
    }

    static String key(String machine, String recipe) { return machine + "|" + recipe; }

    static boolean mastered(ServerPlayer p, String machine, String recipe) {
        var book = StarBook.get(p, false);
        var row = book == null ? null : book.data.lessons.get(key(machine, recipe));
        if (row == null || !row.rotated()) return false;
        return valid(p, row);
    }

    static boolean valid(ServerPlayer p, StarBook.Lesson row) {
        if (row.version().startsWith("menu:")) {
            if (!StarField.version(row.block()).equals(row.version())) return false;
        } else if (row.block().startsWith("mekanism:") && MekanismVersion.identify(row.version()) != MekanismVersion.current())
            return false;
        var id = net.minecraft.resources.ResourceLocation.tryParse(row.recipe());
        var active = id == null ? null : p.serverLevel().getRecipeManager().byKey(id).orElse(null);
        if (active == null) return false;
        var revision = StarProof.revision(p, active, row.version());
        return !revision.isEmpty() && row.signature().startsWith(revision + "\n");
    }

    static void credit(ServerPlayer p, StarProof proof) {
        if (!proof.state().equals("done")) return;
        var b = StarBook.get(p, true);
        if (b == null) return;
        var reading = proof.last();
        var recipe = proof.plan();
        String machine = reading.block();
        String signature = StarProof.signature(p, recipe, reading.version());
        String key = key(machine, recipe.id());
        var older = b.data.lessons.get(key);
        if (older != null && (signature.startsWith("\n") || !older.signature().equals(signature))) older = null;
        var place = StarBook.Site.of(p, proof.pos);
        boolean rotated = older != null && (older.rotated()
                || !place.equals(older.first()) && !reading.front().equals(older.front()));
        var row = new StarBook.Lesson(machine, reading.version(), recipe.id(), signature,
                StarEvents.item(recipe.input()), StarEvents.item(recipe.output()), recipe.output().getCount(),
                recipe.ticks(), older == null ? place : older.first(), older == null ? reading.front() : older.front(),
                older == null ? 1 : older.batches() + 1, rotated, proof.actor, StarBook.day(p));
        b.data.lessons.put(key, row);
        b.changed();
        StarTrail.batch(p, b, row, place, reading.front(), rotated && !place.equals(older.first())
                && !reading.front().equals(older.front()));
        StarEvents.made(p, row.output(), false);
        StarEvents.first(p, "machine", machine);
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post event) {
        var server = event.getServer();
        var s = LIVE.get(server);
        if (s == null) return;
        ServerPlayer p = s.player;
        if (!enabled(p)) { LIVE.remove(server); return; }
        if (s.link != null && (!DesktopScopeApi.studio(p)
                || !s.link.equals(DesktopScopeApi.togetherScope(server, p.getUUID())))) { s.stop(); return; }
        if (s.proof != null) {
            s.state = s.proof.tick(p);
            if (s.state.equals("done")) credit(p, s.proof);
            if (s.state.equals("done") || s.state.equals("changed")) s.proof = null;
        } else if (s.altar != null) {
            s.state = s.altar.tick(p);
            if (s.state.equals("done")) StarEvents.made(p, StarProgress.STAR_ITEM, false);
            if (s.state.equals("done") || s.state.equals("changed")) s.altar = null;
        } else if (s.line != null && s.line.running()) {
            s.state = s.line.tick(p);
        }
        if (!s.busy()) s.link = null;
    }

    private static void leave(PlayerEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            var server = p.serverLevel().getServer();
            var session = LIVE.get(server);
            if (session != null && session.player == p) LIVE.remove(server);
        }
    }

    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { leave(event); }
    @SubscribeEvent public static void changed(PlayerEvent.PlayerChangedDimensionEvent event) { leave(event); }
    @SubscribeEvent public static void closed(ServerStoppedEvent event) { LIVE.remove(event.getServer()); }

    static StarMachine.Sample read(ServerPlayer owner, BlockPos pos) {
        return read(owner, pos, owner);
    }

    static StarMachine.Sample read(ServerPlayer owner, BlockPos pos, Player actor) {
        var tile = StarCook.kiln(owner, pos);
        return tile == null ? StarMetal.read(owner, pos, actor) : StarCook.read(owner, tile);
    }
}
