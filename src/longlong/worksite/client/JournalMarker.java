package longlong.worksite.client;

import longlong.worksite.JournalAction;
import longlong.worksite.JournalAction.Aim;
import longlong.worksite.JournalAction.Target;
import longlong.worksite.JournalLabels;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/** A local, temporary sighting, not a saved waypoint. No interaction packet is sent by the marker. */
final class JournalMarker {
    private record Pick(JournalController.Session session, Screen parent, String route) {}
    private static Pick pending;
    private static boolean release, releaseAttack;
    private JournalMarker() {}

    static void register() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(EventPriority.HIGH, false, InputEvent.InteractionKeyMappingTriggered.class, JournalMarker::interact);
        bus.addListener(ClientTickEvent.Post.class, JournalMarker::tick);
        bus.addListener(RenderGuiEvent.Post.class, JournalMarker::draw);
        bus.addListener(ScreenEvent.Opening.class, event -> {
            if (event.getNewScreen() != null) cancel();
        });
        bus.addListener(ClientPlayerNetworkEvent.LoggingOut.class, event -> { cancel(); release = releaseAttack = false; });
    }

    static boolean active() { return pending != null; }
    static void cancel() { pending = null; }

    static Target cursor(Minecraft mc) {
        if (mc.player == null) return null;
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK)
            return new Target(hit.getBlockPos().immutable(), hit.getDirection(), mc.player.getDirection(), null);
        if (mc.hitResult instanceof EntityHitResult hit)
            return new Target(null, null, mc.player.getDirection(), hit.getEntity().getUUID());
        return null;
    }

    static boolean matches(Aim aim, Target target) {
        return aim == Aim.NONE || target != null && (aim == Aim.BLOCK ? target.block() != null : target.entity() != null);
    }

    static void begin(Screen parent, String route) {
        var mc = Minecraft.getInstance();
        var session = JournalController.Session.capture(mc);
        if (session == null) return;
        mc.setScreen(null);
        if (mc.screen == null) pending = new Pick(session, parent, route);
    }

    private static boolean live(Minecraft mc) {
        if (pending != null && (mc.screen != null || !mc.isWindowActive() || !pending.session.current(mc)))
            cancel();
        return active();
    }

    private static void interact(InputEvent.InteractionKeyMappingTriggered event) {
        var mc = Minecraft.getInstance();
        if (!event.isUseItem() && !event.isAttack()) return;
        if (release && event.isUseItem() || releaseAttack && event.isAttack()) {
            event.setCanceled(true);
            event.setSwingHand(false);
            return;
        }
        if (!live(mc)) return;
        event.setCanceled(true);
        event.setSwingHand(false);
        if (event.isAttack()) { releaseAttack = true; cancel(); return; }
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        var pick = pending;
        var target = cursor(mc);
        release = true;
        if (!matches(JournalAction.aim(pick.route), target)) {
            mc.player.displayClientMessage(JournalAction.text("aim"), true);
            return;
        }
        cancel();
        if (pick.parent instanceof JournalForm form) form.retarget(target);
        else JournalController.choose(pick.parent, pick.route, target);
    }

    private static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!mc.options.keyUse.isDown() || !mc.isWindowActive()) release = false;
        if (!mc.options.keyAttack.isDown() || !mc.isWindowActive()) releaseAttack = false;
        if (!live(mc) || mc.player.tickCount % 4 != 0) return;
        var target = cursor(mc);
        if (matches(JournalAction.aim(pending.route), target)) outline(mc, target, pending.route);
    }

    static void outline(Minecraft mc, Target target, String route) {
        if (target == null || target.block() == null || mc.level == null) return;
        var start = target.block();
        if (route.equals("base road")) {
            for (int i = 0; i <= 6; i++) {
                var p = start.relative(target.forward(), i);
                mc.level.addParticle(i % 3 == 0 ? ParticleTypes.END_ROD : ParticleTypes.HAPPY_VILLAGER,
                        p.getX()+.5,p.getY()+1.10,p.getZ()+.5,0,.005,0);
            }
        } else if (route.equals("base annex")) {
            for (int i = -1; i <= 1; i++) for (int j = 1; j <= 3; j++) {
                var p = start.relative(target.forward().getClockWise(), i).above(j);
                mc.level.addParticle(ParticleTypes.END_ROD,p.getX()+.5,p.getY()+.5,p.getZ()+.5,0,0,0);
            }
        } else {
            for (int i = 0; i < 4; i++) mc.level.addParticle(ParticleTypes.HAPPY_VILLAGER,
                    start.getX()+.05+.9*(i%2),start.getY()+1.04,start.getZ()+.05+.9*(i/2),0,0,0);
        }
    }

    private static void draw(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!live(mc) || mc.options.hideGui) return;
        var g = event.getGuiGraphics();
        var hit = cursor(mc);
        var aim = JournalAction.aim(pending.route);
        boolean ready = matches(aim, hit);
        Component target;
        if (!ready) target = JournalFrame.ui(aim == Aim.BLOCK ? "point_block" : "point_person");
        else if (hit.block() != null) target = mc.level.getBlockState(hit.block()).getBlock().getName();
        else if (mc.hitResult instanceof EntityHitResult e) target = e.getEntity().getDisplayName();
        else return;
        var name = JournalFrame.ui("which", JournalLabels.name(pending.route), target);
        int w = Math.min(g.guiWidth()-18, 292);
        int x = (g.guiWidth()-w)/2;
        g.fill(x,8,x+w,42,0xE7173041);
        g.fill(x,8,x+3,42,ready ? 0xFF80D6BB : JournalFrame.GOLD);
        JournalFrame.center(g, mc.font, name, x+3,9,w-3,16,JournalFrame.GOLD);
        JournalFrame.center(g, mc.font, JournalFrame.ui("mark", mc.options.keyUse.getTranslatedKeyMessage(),
                mc.options.keyAttack.getTranslatedKeyMessage()),x+3,24,w-3,16,0xFFF4F1DA);
    }
}
