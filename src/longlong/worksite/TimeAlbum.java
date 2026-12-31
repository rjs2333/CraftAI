package longlong.worksite;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import longlong.worksite.JournalMemory.Topic;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Local, owner-only companion to scene v1. No coordinates or pixels on the studio channel. */
public final class TimeAlbum {
    private TimeAlbum() {}

    private static final byte[] NO_PHOTO = new byte[0];
    private static volatile Consumer<Exposure> shutter;
    private static final Set<String> PORTRAITS = Set.of("village", "log", "steel", "infuser", "machine", "star");

    public record Exposure(MinecraftServer server, UUID owner, ResourceKey<Level> dimension, String identity,
                           String key, Vec3 origin, int tick, UUID partner, Vec3 backdrop,
                           String framing, PhotoSession.Job job) {
        public boolean posed() { return job != null && job.posed; }
    }
    public record Print(String place, byte[] png) {}
    public record Book(ShoreData.Scene scene, String world, boolean automatic, Map<String, Print> prints, String invitation, String notice, PhotoSession.Job pose) {}

    public static void camera(Consumer<Exposure> receiver) { shutter = receiver; }

    static void enqueue(Exposure shot) { shutter.accept(shot); }

    private static boolean allowed(ServerPlayer player, StarBook book, String key) {
        var rules = JournalMemory.rules(player);
        var topic = key.equals("village") ? Topic.TRIP : Topic.FACTORY;
        return book.data.autoPhotography && !book.data.silent && rules.automatic().contains(topic)
                && rules.shown().contains(Topic.HERE) && StarJournal.mayMentionFirst(player, key);
    }

    static void arrive(ServerPlayer player, StarBook book, String key) {
        if (!PORTRAITS.contains(key) || shutter == null || !allowed(player, book, key)) return;
        var server = player.serverLevel().getServer();
        var dimension = player.level().dimension();
        var scene = Shore.request(server, player.getUUID(), dimension, "", "", 0, "");
        if (scene == null || scene.memories().stream().noneMatch(m -> m.id().equals("first:" + key))) return;
        var friend = PhotoSession.nearby(player);
        var focus = PhotoSession.landmark(player, key);
        shutter.accept(new Exposure(server, player.getUUID(), dimension, scene.identity(), key,
                player.position(), server.getTickCount(), friend == null ? null : friend.getUUID(), focus, "auto", null));
    }

    static CompoundTag negative(ServerPlayer player, byte[] png) {
        var negative = new CompoundTag();
        negative.putLong("block", player.blockPosition().asLong());
        negative.putString("world", player.level().dimension().location().toString());
        negative.putInt("time", Math.floorMod(player.level().getDayTime(), 24000));
        negative.putByteArray("png", png);
        return negative;
    }

    public static void develop(Exposure shot, byte[] png) {
        var player = JournalCare.owner(shot.server, shot.owner, shot.dimension);
        if (player == null || !StarEvents.local(player)) return;
        var book = StarBook.get(player, false);
        if (book == null) return;
        if (shot.job != null) {
            book.camera.finish(player, book, shot.job, png);
            return;
        }
        if (!allowed(player, book, shot.key)) return;
        var scene = Shore.request(shot.server, shot.owner, shot.dimension, "", "", 0, "");
        String id = "first:" + shot.key;
        if (scene == null || !scene.identity().equals(shot.identity)
                || scene.memories().stream().noneMatch(m -> m.id().equals(id))
                || book.negatives.contains(id) || !player.position().closerThan(shot.origin, 7)
                || !PhotoSession.samePartner(player, shot.partner)) return;
        book.negatives.put(id, negative(player, png));
        book.setDirty();
    }

    public static Book open(MinecraftServer server, UUID owner, ResourceKey<Level> dimension,
                            String identity, String action, long day, String choice) {
        var scene = Shore.request(server, owner, dimension, identity, action, day, choice);
        if (scene == null) return null;
        var player = server.getPlayerList().getPlayer(owner);
        var book = StarBook.get(player, false);
        String notice = "";
        if (scene.identity().equals(identity)) {
            if (action.equals("camera")) {
                book.data.autoPhotography = !book.data.autoPhotography;
                book.setDirty();
            }
            if (action.equals("pose") || action.equals("decline"))
                notice = book.camera.answer(player, book, action, choice);
        }
        var prints = new LinkedHashMap<String, Print>();
        if (JournalMemory.rules(player).shown().contains(Topic.HERE)) {
            for (var memory : scene.memories()) {
                if (!book.negatives.contains(memory.id())) continue;
                var entry = book.negatives.getCompound(memory.id());
                var pos = BlockPos.of(entry.getLong("block"));
                String place = switch (entry.getString("world")) {
                    case "minecraft:overworld" -> "主世界";
                    case "minecraft:the_nether" -> "下界";
                    case "minecraft:the_end" -> "末地";
                    default -> entry.getString("world");
                };
                int time = (entry.getInt("time") + 6000) % 24000;
                String caption = "%s  ·  %02d:%02d  ·  %s".formatted(place, time / 1000,
                        time % 1000 * 60 / 1000, pos.toShortString());
                prints.put(memory.id(), new Print(caption, entry.contains("png") ? entry.getByteArray("png") : NO_PHOTO));
            }
        }
        return new Book(scene, server.getWorldData().getLevelName(), book.data.autoPhotography, Map.copyOf(prints), book.camera.invitation(), notice, action.equals("pose") ? book.camera.pose() : null);
    }
}
