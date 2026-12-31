package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.task.CompanionTickDispatcher;
import com.google.gson.JsonParser;
import com.google.gson.JsonParseException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import longlong.worksite.JournalMemory.Topic;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.StructureTags;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.phys.Vec3;

/** A single local shutter, never persisted while a player is deciding or moving into frame. */
public final class PhotoSession {
    private static final Map<MinecraftServer, PhotoSession> ACTIVE = new HashMap<>();
    private static final Set<String> STYLES = Set.of("auto","front","oblique","side","rear","wide");
    private final Map<String, Job> requests = new HashMap<>();
    private Job current;

    public static final class Job {
        final String id = UUID.randomUUID().toString();
        final UUID owner, partner;
        final String scope, style;
        final boolean remote;
        public final boolean posed;
        final int start;
        Vec3 origin, standing;
        int accepted;
        public volatile String state;
        public volatile boolean cancelled, previewOpen;

        Job(ServerPlayer p, UUID partner, String style, boolean posed, boolean remote) {
            this.owner = p.getUUID();
            this.partner = partner;
            this.scope = DesktopScopeApi.togetherScope(p.serverLevel().getServer(), owner);
            this.style = style;
            this.remote = remote;
            this.posed = posed;
            this.start = p.serverLevel().getServer().getTickCount();
            state = posed ? "offered" : "accepted";
        }
    }

    static NumenPlayer nearby(ServerPlayer p) {
        var server = p.serverLevel().getServer();
        var sel = DesktopConnectionPreferences.find(server, p.getUUID());
        if (sel == null || !sel.dimension().equals(p.level().dimension().location().toString())) return null;
        if (p.serverLevel().getEntity(sel.companion()) instanceof NumenPlayer friend
                && friend.resolveOwnerPlayer() == p && friend.isAlive() && !friend.isInvisible()
                && !friend.isSpectator() && p.distanceTo(friend) <= 8) return friend;
        return null;
    }

    static boolean samePartner(ServerPlayer p, UUID partner) {
        if (partner == null) return nearby(p) == null;
        var friend = nearby(p);
        return friend != null && partner.equals(friend.getUUID());
    }

    static Vec3 landmark(ServerPlayer p, String key) {
        if (key.equals("village")) {
            var manager = p.serverLevel().structureManager();
            var village = manager.getStructureWithPieceAt(p.blockPosition(), StructureTags.VILLAGE);
            if (!village.isValid()) village = manager.getStructureWithPieceAt(p.blockPosition().below(), StructureTags.VILLAGE);
            if (village.isValid()) return Vec3.atCenterOf(village.getBoundingBox().getCenter());
        }
        // The view is a useful cue for the building or workbench the player is looking at.
        var look = p.getLookAngle().multiply(1,0,1).normalize();
        return p.getEyePosition().add(look.scale(12));
    }

    static String request(ServerPlayer p, UUID companion, String json) {
        if (json == null || json.length() > 512) return "invalid_request";
        String mode, style, key;
        try {
            var obj = JsonParser.parseString(json).getAsJsonObject();
            if (!obj.keySet().equals(Set.of("mode","framing","request"))
                    || obj.entrySet().stream().anyMatch(e -> !e.getValue().isJsonPrimitive()
                    || !e.getValue().getAsJsonPrimitive().isString())) return "invalid_request";
            mode = obj.get("mode").getAsString();
            style = obj.get("framing").getAsString();
            key = obj.get("request").getAsString();
        } catch (JsonParseException | IllegalStateException malformed) { return "invalid_request"; }
        boolean posed = mode.equals("invite");
        if (!posed && !mode.equals("candid") || !STYLES.contains(style)
                || !key.matches("[a-zA-Z0-9_:-]{8,80}")) return "invalid_request";
        var book = StarBook.get(p, true);
        if (book == null || !DesktopScopeApi.studio(p)) return "";
        var camera = book.camera;
        String token = companion + ":" + key;
        var seen = camera.requests.get(token);
        if (seen != null) return seen.posed == posed && seen.style.equals(style) ? seen.state : "conflict";
        if (camera.requests.size() >= 256) return "full";
        var job = new Job(p, companion, style, posed, true);
        String reason = camera.check(p, book, job);
        if (reason != null) return reason;
        if (camera.current != null) return "busy";
        camera.requests.put(token, job);
        camera.current = job;
        ACTIVE.put(p.serverLevel().getServer(), camera);
        if (posed) say(p, "合影邀请 · 在星灯 → 画卷点「一起拍张照」，也可以选「这次不了」。");
        else camera.begin(p);
        return job.state;
    }

    Job pose() { return current != null && current.posed && current.state.equals("accepted") ? current : null; }

    String invitation() { return current != null && current.state.equals("offered") ? current.id : ""; }

    String answer(ServerPlayer p, StarBook book, String action, String offer) {
        if (!invitation().equals(offer)) return "邀请已变化，请重新打开画卷";
        if (action.equals("decline")) {
            if (!offer.isEmpty()) end(p, "cancelled");
            return "已谢绝合影";
        }
        if (current != null && offer.isEmpty()) return "相机正在忙";
        var friend = nearby(p);
        if (friend == null) return "先选好同伴，等她来到八格以内";
        var job = current == null ? new Job(p, friend.getUUID(), "auto", true, false) : current;
        String reason = check(p, book, job);
        if (reason != null) return switch (reason) {
            case "full" -> "相册的合影页已满";
            case "off" -> "请检查安静记录与地点记忆设置";
            default -> "先在安全的平地站稳，等同伴空下来";
        };
        current = job;
        ACTIVE.put(p.serverLevel().getServer(), this);
        begin(p);
        return "";
    }

    private static boolean safe(ServerPlayer p) {
        return p.onGround() && !p.isPassenger() && !p.isSleeping() && !p.isOnFire()
                && !p.isInWaterOrBubble() && p.hurtTime == 0 && p.isAlive() && !p.isInvisible();
    }

    private String check(ServerPlayer p, StarBook book, Job job) {
        var server = p.serverLevel().getServer();
        if (!StarEvents.local(p) || job.scope == null || !job.scope.equals(DesktopScopeApi.togetherScope(server, job.owner))
                || job.remote && !DesktopScopeApi.studio(p) || job.cancelled) return "cancelled";
        var friend = nearby(p);
        if (friend == null || !friend.getUUID().equals(job.partner)) return "absent";
        var rules = JournalMemory.rules(p);
        if (book.data.silent || !rules.mentioned().contains(Topic.HERE)
                || !job.posed && !book.data.autoPhotography) return "off";
        var page = book.data.shores.get(job.partner.toString());
        if (page != null && page.prints.size() >= 24) return "full";
        if (job.posed && job.origin != null && (!safe(p) || !safe(friend)
                || !p.position().closerThan(job.origin, .2) || CompanionTickDispatcher.currentTaskFor(job.partner) != null
                || friend.containerMenu != friend.inventoryMenu
                || job.standing != null && !friend.position().closerThan(job.standing, .2))) return "cancelled";
        return null;
    }

    private void begin(ServerPlayer p) {
        current.origin = p.position();
        current.accepted = p.serverLevel().getServer().getTickCount();
        current.state = "accepted";
    }

    // Approach only over clear, level ground. Never teleport, alter terrain or interrupt a MineAI task.
    private boolean approach(ServerPlayer owner, NumenPlayer friend) {
        var delta = owner.position().subtract(friend.position()).multiply(1,0,1);
        var side = Vec3.directionFromRotation(0, owner.getYRot()+90);
        var goal = owner.position().add(side.scale(delta.dot(side) > 0 ? -1.55 : 1.55));
        var step = goal.subtract(friend.position()).multiply(1,0,1);
        if (step.length() < .18) return true;
        step = step.normalize().scale(.14);
        var level = owner.serverLevel();
        var pos = BlockPos.containing(friend.position().add(step.scale(3)));
        var floor = level.getBlockState(pos.below());
        if (floor.isCollisionShapeFullBlock(level, pos.below()) && !floor.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK)
                && (level.getBlockState(pos).isAir() || level.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.SNOW))
                && level.getBlockState(pos.above()).isAir()
                && level.noCollision(friend, friend.getBoundingBox().move(step)))
            friend.move(MoverType.SELF, step);
        else if (delta.length() >= 1 && delta.length() <= 2.6) return true;
        return false;
    }

    static void tick(MinecraftServer server) {
        var camera = ACTIVE.get(server);
        if (camera == null) return;
        var job = camera.current;
        var owner = server.getPlayerList().getPlayer(job.owner);
        if (owner == null) { stop(server); return; }
        var book = StarBook.get(owner, false);
        String failure = book == null || camera != book.camera ? "cancelled" : camera.check(owner, book, job);
        if (failure != null) { camera.end(owner, "cancelled"); return; }
        int now = server.getTickCount();
        if (job.origin == null) {
            if (now - job.start > 1200) camera.end(owner, "expired");
            return;
        }
        if (now - job.accepted > 260) { camera.end(owner, "blocked"); return; }
        if (job.posed && !job.previewOpen) {
            if (now - job.accepted > 20) camera.end(owner, "cancelled");
            return;
        }
        if (job.standing != null) return;
        var friend = nearby(owner);
        if (job.posed && !camera.approach(owner, friend)) {
            if (now - job.accepted >= 65) camera.end(owner, "blocked");
            return;
        }
        job.standing = friend.position();
        var scene = Shore.read(owner, job.partner);
        TimeAlbum.enqueue(new TimeAlbum.Exposure(server, job.owner, owner.level().dimension(), scene.identity(),
                job.id, owner.position(), now, job.partner, landmark(owner, ""), job.style, job));
    }

    void finish(ServerPlayer p, StarBook book, Job job, byte[] png) {
        if (job != current) return;
        if (check(p, book, job) != null || !job.posed && !p.position().closerThan(job.origin, 7)) { end(p, "cancelled"); return; }
        var page = book.data.shores.get(job.partner.toString());
        String key = (job.posed ? "duo:" : "snap:") + job.id;
        book.negatives.put(key, TimeAlbum.negative(p, png));
        page.prints.put(key, StarBook.day(p));
        book.setDirty();
        end(p, "saved");
    }

    private static void say(ServerPlayer p, String text) {
        p.displayClientMessage(Component.literal(text), true);
    }

    private void end(ServerPlayer p, String state) {
        current.state = state;
        if (current.origin != null) say(p, switch (state) {
            case "saved" -> "已收进时光画卷 · 最新一页";
            case "blocked" -> "这里站不开，换个开阔的地方吧";
            default -> "这次不拍了";
        });
        ACTIVE.remove(p.serverLevel().getServer());
        current = null;
    }

    static void leave(ServerPlayer p) {
        var server = p.serverLevel().getServer();
        var camera = ACTIVE.get(server);
        if (camera != null && (p.getUUID().equals(camera.current.owner)
                || p.getUUID().equals(camera.current.partner))) stop(server);
    }

    static void stop(MinecraftServer server) {
        var camera = ACTIVE.remove(server);
        if (camera != null) {
            camera.current.state = "cancelled";
            camera.current = null;
        }
    }
}
