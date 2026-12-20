package craftai.wave.meksides;

import static craftai.wave.meksides.MenuMatrix.*;

import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import mekanism.api.RelativeSide;
import mekanism.api.security.IBlockSecurityUtils;
import mekanism.client.gui.GuiMekanismTile;
import mekanism.client.gui.element.GuiElement;
import mekanism.client.gui.element.button.SideDataButton;
import mekanism.client.gui.element.tab.GuiConfigTypeTab;
import mekanism.client.gui.element.tab.window.GuiSideConfigurationTab;
import mekanism.client.gui.element.window.GuiSideConfiguration;
import mekanism.common.inventory.container.tile.MekanismTileContainer;
import mekanism.common.lib.transmitter.TransmissionType;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.tile.interfaces.ISideConfiguration;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** QA only: normal block interaction and screen clicks; never constructs or dispatches a Mek packet. */
public final class MekMenuCase {
    private static final int SIDE_X=90, SIDE_Y=69;
    private static final long WAIT=12_000_000_000L;
    private enum Op { OPEN, SELECT, CHANGE, REVERSE, CLOSE }
    private record Step(Op op,int container,long deadline) {}
    private record Ack(Step step,int container) {}
    public record Result(String status,String resource,String relative,String world, List<String> nativeModes,
                         int targetChanges,int otherFacesUnchanged,int nativeOpenCount,
                         int modeClicks,boolean allOtherResourcesUnchanged,boolean restored,boolean menuClosed) {}

    private final ServerLevel level;
    private final BlockEntity tile;
    private final UUID ownerId;
    private final NumenPlayer body;
    private final BlockPos at;
    private final Matrix initial, changed;
    private final Path authorization;
    private final byte[] policy;
    private volatile Step request;
    private volatile Ack received;
    private Result result;

    public MekMenuCase(ServerLevel level,ServerPlayer owner,NumenPlayer body,BlockPos at,Path authorization) {
        this.level=level; this.body=body; this.at=at.immutable(); ownerId=owner.getUUID();
        tile=level.getBlockEntity(at);
        this.authorization=authorization; policy=readPolicy(authorization);
        checkNative(level,owner,body);
        var scope=JsonParser.parseString(new String(policy,StandardCharsets.UTF_8)).getAsJsonObject();
        need(scope.get("isolated_fixture").getAsBoolean()&&scope.get("enabled").getAsBoolean()
                &&scope.get("owner").getAsString().equals(ownerId.toString())
                &&scope.get("dimension").getAsString().equals("minecraft:overworld")
                &&scope.getAsJsonArray("companions").size()==1
                &&scope.getAsJsonArray("companions").get(0).getAsString().equals(body.getUUID().toString()),"menu_wrong_scope");
        need(owner.containerMenu==owner.inventoryMenu && visible(level,owner,at)!=null,"menu_initial_visibility");
        initial=read(tile);
        need(initial.direction()==Direction.EAST&&SIDE.getDirection(initial.direction())==Direction.NORTH, "menu_native_direction");
        var typed=((ISideConfiguration)tile).getConfig().getConfig(RESOURCE);
        need(typed!=null&&typed.isSideEnabled(SIDE)&&typed.getSupportedDataTypes().containsAll(List.of(BEFORE,DURING)),
                "menu_native_side_targets");
        var ordered=DataType.values();
        need(next(ordered,typed.getSupportedDataTypes(),BEFORE,1)==DURING
                &&next(ordered,typed.getSupportedDataTypes(),DURING,-1)==BEFORE,"menu_cannot_change_in_one_click");
        changed=onlyTarget(initial,DURING);
        request=step(Op.OPEN,-1);
    }

    private void advance(String proof,Op op,int id) {
        System.out.println("CRAFTAI_MEK_FOCUS_STEP "+proof);
        request=step(op,id);
    }

    private static Step step(Op op,int id) { return new Step(op,id,System.nanoTime()+WAIT); }

    public Result server(ServerLevel level,ServerPlayer owner,NumenPlayer body) {
        if (result!=null) return result;
        var request=this.request;
        need(System.nanoTime()<request.deadline,"menu_transition_timeout");
        checkNative(level,owner,body);
        need(visible(level,owner,at)!=null,"menu_owner_no_longer_visible");
        var actual=read(tile); var ack=received;
        boolean acknowledged=ack!=null&&ack.step==request;
        need(!acknowledged||ack.container==request.container,"menu_ack_container_changed");
        int id=actualMenu(owner);
        switch (request.op) {
            case OPEN -> {
                need(actual.equals(initial),"menu_early_mutation");
                if (acknowledged&&id>=0) advance("native_container_confirmed",Op.SELECT,id);
            }
            case SELECT -> {
                need(id==request.container&&actual.equals(initial),"menu_selection_mutated_machine");
                if (acknowledged) advance("item_tab_selected",Op.CHANGE,id);
            }
            case CHANGE -> {
                need(id==request.container&&(actual.equals(initial)||actual.equals(changed)),"menu_extra_face_or_resource_changed");
                if (acknowledged&&actual.equals(changed)) advance("native_one_face_changed",Op.REVERSE,id);
            }
            case REVERSE -> {
                need(id==request.container&&(actual.equals(initial)||actual.equals(changed)),"menu_invalid_restore");
                if (acknowledged&&actual.equals(initial)) advance("native_one_face_restored",Op.CLOSE,id);
            }
            case CLOSE -> {
                need(actual.equals(initial)&&(id==request.container||owner.containerMenu==owner.inventoryMenu),"menu_close_mutated_machine");
                if (acknowledged&&owner.containerMenu==owner.inventoryMenu) {
                    System.out.println("CRAFTAI_MEK_FOCUS_STEP native_container_closed");
                    result=new Result("native_menu_roundtrip","item","right","north",
                            List.of("output","input_output","output"),1,5,1,2,true,true,true);
                    return result;
                }
            }
        }
        return null;
    }

    public void client(Minecraft mc) {
        var step=request;
        if (received!=null&&received.step==step) return;
        need(System.nanoTime()<step.deadline&&mc.getSingleplayerServer()==level.getServer()&&mc.level!=null
                &&mc.level.dimension().equals(Level.OVERWORLD)&&mc.player!=null&&mc.player.getUUID().equals(ownerId)
                &&!Screen.hasShiftDown()&&!Screen.hasControlDown()&&!Screen.hasAltDown(),"menu_client_context");
        if (step.op==Op.OPEN) {
            need(mc.screen==null&&mc.gameMode!=null&&mc.player.getMainHandItem().isEmpty(),"menu_client_not_clean");
            var hit=visible(mc.level,mc.player,at);
            need(hit!=null&&mc.gameMode.useItemOn(mc.player,InteractionHand.MAIN_HAND,hit).consumesAction(),"menu_native_use_failed");
            received=new Ack(step,-1);
            return;
        }
        if (!(mc.screen instanceof GuiMekanismTile<?,?> gui)) return; // normal client-open may follow server menu tick
        need(gui.getTileEntity().getBlockPos().equals(at)&&gui.getTileEntity()==mc.level.getBlockEntity(at)
                &&gui.getMenu()==mc.player.containerMenu&&gui.getMenu().containerId==step.container
                &&visible(mc.level,mc.player,at)!=null,"menu_client_container_mismatch");
        switch (step.op) {
            case SELECT -> {
                if (gui.getWindows().isEmpty()) {
                    var tabs=gui.children().stream().filter(e->e instanceof GuiSideConfigurationTab<?>).toList();
                    need(tabs.size()==1,"menu_side_tab_missing");
                    click(gui,(GuiElement)tabs.getFirst(),0);
                }
                var window=window(gui);
                var tabs=window.children().stream().filter(e->e instanceof GuiConfigTypeTab)
                        .map(e->(GuiConfigTypeTab)e).toList();
                var item=tabs.stream().filter(t->t.getTransmissionType()==RESOURCE).toList();
                need(tabs.size()>=2&&item.size()==1,"menu_target_resource_unobservable");
                if (item.getFirst().visible) click(gui,item.getFirst(),0);
                need(!item.getFirst().visible&&tabs.stream().filter(t->!t.visible).count()==1,"menu_wrong_resource_selection");
                received=new Ack(step,step.container);
            }
            case CHANGE, REVERSE -> {
                var w=window(gui);
                need(w.children().stream().filter(e->e instanceof GuiConfigTypeTab t&&!t.visible)
                        .map(e->((GuiConfigTypeTab)e).getTransmissionType()).toList().equals(List.of(RESOURCE)),
                     "menu_resource_changed");
                var side=w.children().stream().filter(e->e instanceof SideDataButton&&e.getX()==w.getX()+SIDE_X
                        &&e.getY()==w.getY()+SIDE_Y).map(e->(SideDataButton)e).toList();
                need(side.size()==1,"menu_side_button_missing");
                var button=side.getFirst();
                var expected=step.op==Op.CHANGE?BEFORE:DURING;
                if (button.getDataType()!=expected) return; // wait for native client slot sync, never click twice
                click(gui,button,step.op==Op.CHANGE?0:1);
                received=new Ack(step,step.container);
            }
            case CLOSE -> {
                gui.onClose();
                received=new Ack(step,step.container);
            }
            default -> throw new IllegalStateException("menu_bad_action");
        }
    }

    private static GuiSideConfiguration<?> window(GuiMekanismTile<?,?> gui) {
        var windows=gui.getWindows();
        need(windows.size()==1&&windows.iterator().next() instanceof GuiSideConfiguration<?>,"menu_side_window_missing");
        return (GuiSideConfiguration<?>)windows.iterator().next();
    }

    private static void click(GuiMekanismTile<?,?> gui,GuiElement element,int button) {
        var bounds=element.getRectangle();
        var x=bounds.left()+bounds.width()/2d;
        var y=bounds.top()+bounds.height()/2d;
        need(element.visible&&element.active&&element.isMouseOver(x,y)&&gui.mouseClicked(x,y,button),"menu_widget_click_rejected");
        gui.mouseReleased(x,y,button);
    }

    private int actualMenu(ServerPlayer owner) {
        if (owner.containerMenu==owner.inventoryMenu) return -1;
        need(owner.containerMenu instanceof MekanismTileContainer<?> menu&&menu.getTileEntity()==tile
                &&menu.stillValid(owner),"menu_wrong_server_container");
        return owner.containerMenu.containerId;
    }

    private void checkNative(ServerLevel level,ServerPlayer owner,NumenPlayer body) {
        need(level==this.level&&level.getServer() instanceof IntegratedServer s&&s.isSameThread()&&!s.isPublished()
                &&"mek_sides_readonly".equals(System.getProperty("craftai.live.mode"))
                &&Boolean.getBoolean("craftai.live.menu")
                &&owner.getUUID().equals(ownerId)&&owner.isCreative()&&owner.serverLevel()==level
                &&body==this.body&&body.isAlive()&&body.serverLevel()==level&&body.resolveOwnerPlayer()==owner
                &&level.hasChunkAt(at)&&tile!=null&&tile==level.getBlockEntity(at)&&tile.getLevel()==level&&!tile.isRemoved()
                &&authorization.equals(s.getWorldPath(LevelResource.ROOT).normalize().resolve("serverconfig/worksite-observer.json"))
                &&Arrays.equals(policy,readPolicy(authorization)),"menu_unauthorized_or_rebound");
        var state=level.getBlockState(at);
        need(IBlockSecurityUtils.INSTANCE.canAccess(ownerId,level,at,state,tile)
                &&IBlockSecurityUtils.INSTANCE.canAccess(body.getUUID(),level,at,state,tile),"menu_native_security");
    }

    private static byte[] readPolicy(Path path) {
        try (var in=Files.newInputStream(path)) {
            need(!Files.isSymbolicLink(path),"menu_policy_link");
            var contents=in.readNBytes(8193);
            need(contents.length>0&&contents.length<8193,"menu_policy_size");
            return contents;
        } catch (IOException e) { throw new IllegalStateException("menu_policy_missing"); }
    }

    private static BlockHitResult visible(Level level,Player who,BlockPos at) {
        if (!who.canInteractWithBlock(at,0)||!level.hasChunkAt(at)) return null;
        var hit=level.clip(new ClipContext(who.getEyePosition(),Vec3.atCenterOf(at),ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,who));
        return hit.getType()==HitResult.Type.BLOCK&&hit.getBlockPos().equals(at)?hit:null;
    }

    static Matrix read(BlockEntity tile) {
        need(tile instanceof ISideConfiguration,"menu_native_config_missing");
        var m=(ISideConfiguration)tile;
        var rows=new EnumMap<TransmissionType,Resource>(TransmissionType.class);
        for (var type:m.getConfig().getTransmissions()) {
            var c=m.getConfig().getConfig(type);
            rows.put(type,new Resource(Arrays.stream(RelativeSide.values()).map(c::getDataType).toList(),
                    Arrays.stream(RelativeSide.values()).map(c::isSideEnabled).toList(),c.isEjecting()));
        }
        return new Matrix(m.getDirection(),rows);
    }

    private static void need(boolean condition,String code) {
        if (!condition) throw new IllegalStateException(code);
    }
}
