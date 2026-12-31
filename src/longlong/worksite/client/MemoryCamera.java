package longlong.worksite.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.List;
import longlong.worksite.TimeAlbum;
import longlong.worksite.TimeAlbum.Exposure;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.player.Player;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** A separate world pass before the player's regular frame. Never switches the view entity or HUD. */
final class MemoryCamera extends Camera {
    private static final ArrayDeque<Exposure> queue = new ArrayDeque<>();

    private record View(Vec3 lens, Vec3 aim, String style, Vec3 center) {}
    private record Angle(String style, float turn, double distance, double height) {}
    private static final List<Angle> ANGLES = List.of(
            new Angle("front", 0, 4, 1.65), new Angle("front", 12, 3.1, 1.7),
            new Angle("front", -12, 3.1, 1.7), new Angle("oblique", 38, 4.7, 1.55),
            new Angle("oblique", -38, 4.7, 1.55), new Angle("side", 78, 5, 1.6),
            new Angle("side", -78, 5, 1.6), new Angle("rear", 145, 4.5, 2.1),
            new Angle("rear", -145, 4.5, 2.1), new Angle("rear", 180, 3.2, 1.9),
            new Angle("wide", 155, 7.8, 5), new Angle("wide", -155, 7.8, 5),
            new Angle("wide", 20, 7.8, 5), new Angle("wide", -20, 7.8, 5));
    private static View chosen;
    private static int earliest;
    private static boolean exposing, subjectRendered, partnerRendered, counting;
    private static Player partner;
    private static String lastStyle = "", lastAlbum = "";

    static void register() {
        TimeAlbum.camera(shot -> Minecraft.getInstance().execute(() -> queue.addLast(shot)));
        NeoForge.EVENT_BUS.addListener(MemoryCamera::expose);
        NeoForge.EVENT_BUS.addListener(MemoryCamera::subject);
        NeoForge.EVENT_BUS.addListener(MemoryCamera::nameTag);
    }

    private static void nameTag(net.neoforged.neoforge.client.event.RenderNameTagEvent event) {
        if (exposing) event.setCanRender(net.neoforged.neoforge.common.util.TriState.FALSE);
    }

    private static void subject(net.neoforged.neoforge.client.event.RenderPlayerEvent.Post event) {
        if (!exposing) return;
        if (event.getEntity() == Minecraft.getInstance().player) subjectRendered = true;
        if (event.getEntity() == partner) partnerRendered = true;
    }

    private static void drop() {
        queue.removeFirst();
        chosen = null;
        earliest = 0;
        counting = false;
    }

    private static void expose(RenderFrameEvent.Pre event) {
        if (queue.isEmpty()) return;
        var mc = Minecraft.getInstance();
        var shot = queue.getFirst();
        int age = shot.server().getTickCount() - shot.tick();
        var job = shot.job();
        if (mc.getSingleplayerServer() != shot.server() || shot.server().isPublished()
                || mc.level == null || mc.level.dimension() != shot.dimension()
                || mc.player == null || !mc.player.getUUID().equals(shot.owner()) || !mc.player.isAlive()
                || mc.player.isSpectator() || age > (shot.posed() ? 240 : 100)
                || job != null && (job.cancelled || !job.state.equals("accepted"))) {
            drop();
            return;
        }
        var screen = mc.screen instanceof PortraitPreview p && p.job == job ? p : null;
        if (shot.posed() && (screen == null || counting && !screen.ready())) return;
        if (mc.isPaused() || mc.getOverlay() != null || mc.noRender || age < Math.max(3, earliest)) return;

        var player = mc.player;
        if (player.position().distanceToSqr(shot.origin()) > 36 || !ready(mc, player.blockPosition())) {
            earliest = age + 10;
            return;
        }
        var friend = shot.partner() == null ? null : mc.level.getPlayerByUUID(shot.partner());
        if (shot.partner() != null && (friend == null || !friend.isAlive() || friend.isInvisible()
                || player.distanceTo(friend) > 8 || !ready(mc, friend.blockPosition()))) return;
        var delta = event.getPartialTick();
        float partial = delta.getGameTimeDeltaPartialTick(false);
        boolean warm = chosen == null;
        earliest = age + (warm ? 5 : 3);
        if (warm) {
            chosen = choose(mc, shot, friend, partial);
            if (chosen == null) return;
        } else if (!shot.posed()) {
            // Keep the winning angle and track both subjects while they run.
            var focus = player.getPosition(partial);
            if (friend != null) focus = focus.lerp(friend.getPosition(partial), .5);
            var offset = focus.subtract(chosen.center);
            chosen = new View(chosen.lens.add(offset), chosen.aim.add(offset), chosen.style, focus);
        }
        if (!warm && !visible(mc, chosen, friend, partial)) {
            if (counting) job.cancelled = true;
            else chosen = null;
            return;
        }
        var camera = new MemoryCamera();
        camera.setup(mc.level, player, true, false, partial);
        camera.setPosition(chosen.lens);
        var aim = chosen.aim.subtract(chosen.lens);
        camera.setRotation(yaw(aim), pitch(aim));
        var renderer = mc.gameRenderer;
        var projection = renderer.getProjectionMatrix(58);
        var view = new Matrix4f().rotation(camera.rotation().conjugate(new Quaternionf()));
        renderer.resetProjectionMatrix(projection);
        mc.levelRenderer.prepareCullFrustum(camera.getPosition(), view, projection);
        subjectRendered = partnerRendered = false;
        partner = friend;
        exposing = true;
        try (var first = shot.posed() ? new Pose(player, chosen.lens) : null;
             var second = shot.posed() ? new Pose(friend, chosen.lens) : null) {
            mc.levelRenderer.renderLevel(delta, false, camera, renderer, renderer.lightTexture(), view, projection);
        } finally {
            exposing = false;
            partner = null;
        }
        if (warm || !subjectRendered || friend != null && !partnerRendered) return;
        try (var frame = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int w = frame.getWidth(), h = frame.getHeight(), scale = Math.min(w / 16, h / 9);
            if (scale == 0) return;
            var print = new NativeImage(960, 540, false);
            frame.resizeSubRectTo((w - scale*16)/2, (h - scale*9)/2, scale*16, scale*9, print);
            if (screen != null && !counting) {
                screen.show(print);
                counting = true;
                return;
            }
            try (print) {
                var bytes = print.asByteArray();
                if (screen != null) screen.submitted();
                lastStyle = chosen.style;
                lastAlbum = shot.identity();
                shot.server().execute(() -> TimeAlbum.develop(shot, bytes));
            }
        } catch (IOException failed) {
            if (job != null) job.cancelled = true;
            LogUtils.getLogger().warn("Could not develop a journal photo", failed);
        }
        drop();
    }

    // Pose only the client-side models in the lens pass. The server and main view keep their real rotations.
    private static final class Pose implements AutoCloseable {
        final Player p;
        final float head, headOld, body, bodyOld, tilt, tiltOld;

        Pose(Player p, Vec3 lens) {
            this.p = p;
            head = p.yHeadRot; headOld = p.yHeadRotO;
            body = p.yBodyRot; bodyOld = p.yBodyRotO;
            tilt = p.getXRot(); tiltOld = p.xRotO;
            Vec3 to = lens.subtract(p.getEyePosition());
            p.yHeadRot = p.yHeadRotO = yaw(to);
            p.yBodyRot = p.yBodyRotO = yaw(to);
            p.setXRot(pitch(to));
            p.xRotO = p.getXRot();
        }

        public void close() {
            p.yHeadRot = head; p.yHeadRotO = headOld;
            p.yBodyRot = body; p.yBodyRotO = bodyOld;
            p.setXRot(tilt); p.xRotO = tiltOld;
        }
    }

    private static float yaw(Vec3 v) { return (float)Math.toDegrees(Math.atan2(-v.x, v.z)); }
    private static float pitch(Vec3 v) { return (float)-Math.toDegrees(Math.atan2(v.y, v.horizontalDistance())); }

    // After a portal or teleport the player section arrives before the surrounding scenery.
    private static boolean ready(Minecraft mc, BlockPos pos) {
        // Only the ground around the subject needs a mesh. Empty sky and sections behind
        // the player's view may legitimately never be compiled by the vanilla renderer.
        if (!mc.levelRenderer.isSectionCompiled(pos)) return false;
        for (int x : new int[] {-3, 0, 3}) {
            for (int z : new int[] {-3, 0, 3}) {
                var ground = pos.offset(x, -1, z);
                if (!mc.level.hasChunkAt(ground)) return false;
                if (!mc.level.getBlockState(ground).isAir() && !mc.levelRenderer.isSectionCompiled(ground))
                    return false;
            }
        }
        return true;
    }

    private static View choose(Minecraft mc, Exposure shot, Player friend, float partial) {
        var p = mc.player;
        var feet = p.getPosition(partial);
        var center = friend == null ? feet : feet.lerp(friend.getPosition(partial), .5);
        var stride = p.position().subtract(p.xo,p.yo,p.zo);
        if (friend != null) stride = stride.add(friend.position().subtract(friend.xo,friend.yo,friend.zo));
        boolean moving = !shot.posed() && stride.horizontalDistance() > .045;
        float axis = moving ? yaw(stride) : p.getYRot();
        var forward = Vec3.directionFromRotation(0, axis);
        double spread = friend == null ? 0 : p.distanceTo(friend);
        String preference = shot.framing();
        if (preference.equals("auto")) preference = shot.posed() ? "front" :
                moving ? "oblique" : shot.key().equals("village") ? "rear" :
                shot.key().equals("machine") ? "wide" : "oblique";
        double best = -Double.MAX_VALUE;
        View winner = null;
        for (var a : ANGLES) {
            var axisToLens = Vec3.directionFromRotation(0, axis + a.turn);
            var lens = center.add(axisToLens.scale(a.distance + Math.max(0, spread-2)*.8)).add(0,a.height,0);
            var aim = center.add(0,1.1,0).add(forward.scale(moving ? .6 : 0));
            var view = new View(lens, aim, a.style, center);
            if (!visible(mc, view, friend, partial)) continue;
            double score = a.style.equals(preference) ? 35 : 0;
            if (lastAlbum.equals(shot.identity()) && a.style.equals(lastStyle) && shot.framing().equals("auto")
                    && !shot.posed()) score -= 39;
            if (friend != null) {
                // Reject overlapping silhouettes. Favour shoulder separation without wasting the frame.
                var axisAcross = axisToLens.cross(new Vec3(0,1,0));
                double gap = Math.abs(feet.subtract(friend.getPosition(partial)).dot(axisAcross));
                if (gap < .78) continue;
                score += Math.min(2,gap)*5;
            }
            if (!shot.posed()) {
                score += Vec3.directionFromRotation(0,p.yHeadRot).dot(axisToLens)*5;
                if (friend != null) score += Vec3.directionFromRotation(0,friend.yHeadRot).dot(axisToLens)*5;
            } else if (a.style.equals("front")) score += 7;
            if (a.style.equals("wide")) score -= 3;
            double background = shot.backdrop().subtract(center).normalize().dot(axisToLens);
            score -= background * 8;
            if (shot.posed()) score += Math.max(0, -background) * 3;
            if (!a.style.equals("wide")) score -= Math.abs(a.distance-3.9);
            if (clear(mc,lens,lens.add(0,1,0))) score += 4;
            if (score > best) { best = score; winner = view; }
        }
        return winner;
    }

    private static boolean visible(Minecraft mc, View view, Player friend, float partial) {
        var lens = view.lens;
        if (!mc.level.hasChunkAt(BlockPos.containing(lens)) || !mc.level.noCollision(new AABB(lens,lens).inflate(.18)))
            return false;
        var obstacles = mc.level.getEntitiesOfClass(LivingEntity.class,
                new AABB(lens,view.aim).inflate(5), e -> e != mc.player && e != friend && !e.isInvisible());
        return fits(mc,view,mc.player,obstacles,partial) && (friend == null || fits(mc,view,friend,obstacles,partial));
    }

    // The saved rectangle is a centred 16:9 crop, not necessarily the full window.
    private static boolean fits(Minecraft mc, View view, Player p, List<LivingEntity> others, float partial) {
        var lens = view.lens;
        var f = view.aim.subtract(lens).normalize();
        var right = f.cross(new Vec3(0,1,0)).normalize();
        var up = right.cross(f);
        double aspect = mc.getWindow().getWidth() / (double)mc.getWindow().getHeight();
        double halfY = Math.tan(Math.toRadians(29))*Math.min(1,aspect*9/16);
        var feet = p.getPosition(partial);
        // Test the entire vertical frame, but cast the lower visibility ray above thin snow.
        for (double height : new double[]{0,p.getBbHeight()*.55,p.getBbHeight()}) {
            var at = feet.add(0,height,0);
            var line = at.subtract(lens);
            double depth = line.dot(f);
            if (depth < 1.5 || Math.abs(line.dot(right)) + .48 > depth*halfY*16/9*.94
                    || Math.abs(line.dot(up)) + .2 > depth*halfY*.95 || !clear(mc,height == 0 ? at.add(0,.32,0) : at,lens)) return false;
            for (var entity : others) {
                var box = entity.getBoundingBox().inflate(.18);
                if (box.contains(lens) || box.clip(lens,at).isPresent()) return false;
            }
        }
        return true;
    }

    private static boolean clear(Minecraft mc, Vec3 point, Vec3 lens) {
        return mc.level.clip(new ClipContext(point, lens, ClipContext.Block.VISUAL,
                ClipContext.Fluid.ANY, mc.player)).getType() == HitResult.Type.MISS;
    }
}
