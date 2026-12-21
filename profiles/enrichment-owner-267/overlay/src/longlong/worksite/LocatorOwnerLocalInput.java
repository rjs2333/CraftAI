package longlong.worksite;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Opt-in integrated-client adapter candidate, intentionally not called by the mod entry. */
final class LocatorOwnerLocalInput {
    private LocatorOwnerLocalInput() {}

    static LocatorOwnerInput register(LocatorOwnerInput.StationAccess exactNativeStation) {
        return register(exactNativeStation,null);
    }

    static LocatorOwnerInput register(LocatorOwnerInput.StationAccess exactNativeStation,
            java.util.function.Function<LocatorOwnerInput.NativePermit,AutoCloseable> attach) {
        if (!Boolean.getBoolean("craftai.learning.enrichment.owner_input") || !EnrichmentLocatorLua.enabled()) return null;
        var host=new LocatorOwnerInput(exactNativeStation,attach);
        NeoForge.EVENT_BUS.addListener((InputEvent.Key event)->{
            // Standard GLFW key 297 = F8, press = 1, Ctrl|Shift = 3. Followed by the local confirmation. No commands or custom packet receiver.
            boolean withdraw=event.getKey()==296; // F7 (only when this opt-in host is registered)
            if ((!withdraw && event.getKey()!=297) || event.getAction()!=1
                    || (event.getModifiers()&3)
                       !=3) return;
            var mc=Minecraft.getInstance();
            if (!mc.isSameThread() || mc.screen!=null || !mc.isWindowActive() || mc.getOverlay()!=null) return;
            var local=mc.player;
            var initial=mc.getSingleplayerServer();
            var clientLevel=mc.level;
            if (local==null || initial==null || clientLevel==null || initial.isPublished()) return;
            var identity=local.getUUID();
            var dimension=clientLevel.dimension();
            if (withdraw) {
                initial.execute(()->{
                    var owner=initial.getPlayerList().getPlayer(identity);
                    if (owner!=null && owner.serverLevel().dimension().equals(dimension)) host.withdrawFromOwner(owner);
                });
                return;
            }
            if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType()!=HitResult.Type.BLOCK) return;
            var point=hit.getBlockPos().immutable();
            host.observeApproval(LocatorOwnerInput.ApprovalStep.client_confirm_opened);
            mc.setScreen(new ConfirmScreen(accepted->{
                host.observeApproval(accepted?LocatorOwnerInput.ApprovalStep.client_yes
                        :LocatorOwnerInput.ApprovalStep.client_declined);
                mc.setScreen(null);
                if (!accepted) return;
                if (mc.player!=local || mc.level!=clientLevel || mc.getSingleplayerServer()!=initial) {
                    host.observeApproval(LocatorOwnerInput.ApprovalStep.client_context_denied);
                    return;
                }
                initial.execute(()->{
                    var owner=initial.getPlayerList().getPlayer(identity);
                    boolean matches=owner!=null && owner.serverLevel().dimension().equals(dimension);
                    if (!matches) host.observeApproval(LocatorOwnerInput.ApprovalStep.server_owner_missing);
                    boolean admitted=matches && host.approve(owner,point);
                    mc.execute(()->{
                        if (mc.player!=local || mc.level!=clientLevel || mc.getSingleplayerServer()!=initial) return;
                        mc.gui.setOverlayMessage(Component.literal(admitted?"富集室只读授权：30 秒":"没有授予富集室读取权限"),false);
                    });
                });
            },Component.literal("只读授权这台富集室？"),
            Component.literal("坐标 "+point.toShortString()+"。仅当前唯一同伴，可查当前铁粉配方与自有材料，30 秒；不放物、不改机台。")));
        });
        return host;
    }
}
