package longlong.worksite.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.util.ArrayDeque;
import longlong.worksite.TimeAlbum;
import longlong.worksite.TimeAlbum.Exposure;
import net.minecraft.client.Camera;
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

    private static Exposure preview;
    private static int earliest;
    private static boolean exposing, subjectRendered;

    static void register() {
        TimeAlbum.camera(shot -> Minecraft.getInstance().execute(() -> queue.addLast(shot)));
        NeoForge.EVENT_BUS.addListener(MemoryCamera::expose);
        NeoForge.EVENT_BUS.addListener(MemoryCamera::subject);
    }

    private static void subject(net.neoforged.neoforge.client.event.RenderPlayerEvent.Post event) {
        if (exposing && event.getEntity() == Minecraft.getInstance().player) subjectRendered = true;
    }

    private static void expose(RenderFrameEvent.Pre event) {
        var mc = Minecraft.getInstance();
        if (queue.isEmpty()) return;
        var shot = queue.getFirst();
        if (mc.getSingleplayerServer() != shot.server() || shot.server().isPublished()
                || mc.level == null || mc.level.dimension() != shot.dimension()
                || mc.player == null || !mc.player.getUUID().equals(shot.owner()) || !mc.player.isAlive()) {
            queue.removeFirst();
            preview = null;
            earliest = 0;
            return;
        }
        var player = mc.player;
        // Client game time can jump ahead while the server is generating a new village.
        int age = shot.server().getTickCount() - shot.tick();
        if (age > 100 || player.isSpectator()) {
            queue.removeFirst();
            preview = null;
            earliest = 0;
            return;
        }
        if (mc.isPaused() || mc.getOverlay() != null || mc.noRender) return;
        if (player.position().distanceToSqr(shot.origin()) > 36 || !ready(mc, player.blockPosition())) {
            earliest = age + 20;
            return;
        }
        if (age < Math.max(4, earliest)) return;

        var delta = event.getPartialTick();
        var camera = new MemoryCamera();
        if (!camera.compose(mc, delta.getGameTimeDeltaPartialTick(false))) return;
        // The first view also schedules the meshes behind a first-person player.
        // Let those uploads complete on ordinary frames before reading back the shot.
        boolean firstPass = preview != shot;
        preview = shot;
        earliest = age + 5;
        var renderer = mc.gameRenderer;
        var projection = renderer.getProjectionMatrix(58);
        var view = new Matrix4f().rotation(camera.rotation().conjugate(new Quaternionf()));
        renderer.resetProjectionMatrix(projection);
        mc.levelRenderer.prepareCullFrustum(camera.getPosition(), view, projection);
        subjectRendered = false;
        exposing = true;
        try {
            mc.levelRenderer.renderLevel(delta, false, camera, renderer, renderer.lightTexture(), view, projection);
        } finally {
            exposing = false;
        }
        if (firstPass || !subjectRendered) return;
        queue.removeFirst();
        preview = null;
        earliest = 0;
        try (var frame = Screenshot.takeScreenshot(mc.getMainRenderTarget());
             var print = new NativeImage(960, 540, false)) {
            int w = frame.getWidth(), h = frame.getHeight();
            int scale = Math.min(w / 16, h / 9);
            if (scale == 0) return;
            frame.resizeSubRectTo((w - scale * 16) / 2, (h - scale * 9) / 2, scale * 16, scale * 9, print);
            var bytes = print.asByteArray();
            shot.server().execute(() -> TimeAlbum.develop(shot, bytes));
        } catch (IOException failed) {
            LogUtils.getLogger().warn("Could not develop a journal photo", failed);
        }
    }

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

    private boolean compose(Minecraft mc, float partial) {
        var player = mc.player;
        var eye = player.getEyePosition(partial);
        setup(mc.level, player, true, false, partial);
        var others = mc.level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(6),
                entity -> entity != player && !entity.isInvisible());
        int best = Integer.MIN_VALUE;
        for (double distance : new double[] {4.8, 3.6, 2.8}) {
            for (int turn : new int[] {-32, 32, -65, 65, 0, 100, -100, 150, -150}) {
                float yaw = player.getYRot() + turn;
                Vec3 lens = eye.subtract(Vec3.directionFromRotation(0, yaw).scale(distance))
                        .add(0, distance * .24, 0);
                if (!mc.level.hasChunkAt(BlockPos.containing(lens))
                        || !clear(mc, eye, lens) || !clear(mc, eye.add(0, -1.3, 0), lens)) continue;
                // A clear block ray alone can still put a villager in front of the player.
                var chest = eye.add(0, -.65, 0);
                if (others.stream().anyMatch(entity -> {
                    AABB box = entity.getBoundingBox().inflate(.18);
                    return box.contains(lens) || box.clip(lens, chest).isPresent() || box.clip(lens, eye).isPresent();
                })) continue;
                int score = (int)(distance * 4) - Math.abs(turn) / 16;
                var side = Vec3.directionFromRotation(0, yaw + 90);
                for (int sign : new int[] {-1, 1}) {
                    // Prefer an open foreground over a lens wedged between posts or under an eave.
                    var edge = lens.add(side.scale(sign * 1.2));
                    if (clear(mc, lens, edge) && clear(mc, chest, edge)) score += 8;
                }
                if (clear(mc, lens, lens.add(0, 1.2, 0))) score += 5;
                if (score <= best) continue;
                best = score;
                setPosition(lens);
                setRotation(yaw - Integer.signum(turn) * 12, distance < 3 ? 19 : 13);
            }
        }
        return best != Integer.MIN_VALUE;
    }

    private static boolean clear(Minecraft mc, Vec3 point, Vec3 lens) {
        return mc.level.clip(new ClipContext(point, lens, ClipContext.Block.VISUAL,
                ClipContext.Fluid.ANY, mc.player)).getType() == HitResult.Type.MISS;
    }
}
