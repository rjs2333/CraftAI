package longlong.worksite;

import java.nio.file.Path;
import java.util.UUID;
import longlong.worksite.WorkshopFeatures.Layer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** Server-side access to the two settings layers. No client class or world authorization is stored here. */
public final class JournalSettings {
    public static final String MOD_ID = WorkshopConfig.MOD_ID;
    public static final String CONFIG_KEY = WorkshopConfig.KEY;
    public enum Source { INSTANCE, WORLD_FILE }
    public enum Scope { CONFIG, WORLD }
    public enum Result { READY, SAVED, STALE, UNAVAILABLE }
    public record Snapshot(Source source, Layer config, Layer world) {
        public Layer layer(Scope scope) { return scope == Scope.WORLD ? world : config; }
    }
    public record Reply(Result result, Snapshot snapshot) {}

    private record Active(MinecraftServer server, UUID owner, Layer world) {}
    private static volatile Active active;

    private JournalSettings() {}

    static Source source(Path loaded, Path instance, Path world) {
        if (loaded.equals(instance)) return Source.INSTANCE;
        if (loaded.equals(world)) return Source.WORLD_FILE;
        return null;
    }

    static void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        var server = player.serverLevel().getServer();
        if (!privateOwner(server, player)) return;
        UUID owner = player.getUUID();
        active = new Active(server, owner, JournalSettingsData.read(server, owner));
    }

    static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        Active session = active;
        if (session != null && event.getEntity() instanceof ServerPlayer player
                && session.server() == player.serverLevel().getServer() && session.owner().equals(player.getUUID())) {
            active = null;
        }
    }

    static void stopping(ServerStoppingEvent event) {
        Active session = active;
        if (session != null && session.server() == event.getServer()) active = null;
    }

    /** Synchronous feature gates may also be read from a client screen. Never load SavedData on that thread. */
    static Layer activeLayer() {
        Active session = active;
        return session != null && session.server() == ServerLifecycleHooks.getCurrentServer()
                && !session.server().isPublished() ? session.world() : Layer.INHERIT;
    }

    private static boolean privateOwner(MinecraftServer server, ServerPlayer player) {
        return server.isSameThread() && server == ServerLifecycleHooks.getCurrentServer()
                && server.isRunning() && !server.isDedicatedServer() && !server.isPublished()
                && player != null && server.isSingleplayerOwner(player.getGameProfile())
                && server.getPlayerList().getPlayer(player.getUUID()) == player;
    }

    private static Snapshot current(MinecraftServer server, UUID owner, ResourceKey<Level> dimension) {
        if (!server.isSameThread()) return null;
        var player = server.getPlayerList().getPlayer(owner);
        if (!privateOwner(server, player) || !player.serverLevel().dimension().equals(dimension)) return null;
        var session = active;
        if (session == null || server != session.server() || !session.owner().equals(owner)) return null;
        var source = WorkshopConfig.source(server);
        return source == null ? null : new Snapshot(source, WorkshopConfig.current(), session.world());
    }

    public static Reply read(MinecraftServer server, UUID owner, ResourceKey<Level> dimension) {
        var current = current(server, owner, dimension);
        return new Reply(current == null ? Result.UNAVAILABLE : Result.READY, current);
    }

    public static Reply save(MinecraftServer server, UUID owner, ResourceKey<Level> dimension,
                             Snapshot expected, Scope scope, Layer next) {
        var current = current(server, owner, dimension);
        if (current == null) return new Reply(Result.UNAVAILABLE, null);
        if (!current.equals(expected)) return new Reply(Result.STALE, current);
        if (!current.layer(scope).equals(next)) {
            switch (scope) {
                case CONFIG -> WorkshopConfig.save(current.config(), next);
                case WORLD -> {
                    JournalSettingsData.write(server, owner, next);
                    active = new Active(server, owner, next);
                }
            }
        }
        return new Reply(Result.SAVED, new Snapshot(current.source(), WorkshopConfig.current(), activeLayer()));
    }
}
