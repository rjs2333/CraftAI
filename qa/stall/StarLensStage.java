package ourscraft.trial;

import com.dwinovo.numen.entity.NumenPlayer;
import longlong.worksite.TimeAlbum;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import java.util.UUID;
import static ourscraft.trial.Trial.*;
import static ourscraft.trial.StarGraduateProof.read;

final class StarLensStage extends StarWorldStage {
    private boolean reload;
    private MinecraftServer original;
    private UUID partner;
    private float yaw;
    private byte[] first;
    private long started;

    boolean reload() {
        boolean value = reload;
        reload = false;
        return value;
    }

    private static TimeAlbum.Book book(ServerPlayer p) {
        return TimeAlbum.open(p.serverLevel().getServer(),p.getUUID(),p.level().dimension(),"","",0,"");
    }

    private static long portraits(ServerPlayer p) {
        return book(p).prints().keySet().stream().filter(k->k.startsWith("duo:")).count();
    }

    private void click(String name) { button(Component.literal(name), false); }
    private void album() { journal(); press("shore"); }

    private static Object lens(String name) {
        try {
            var f=Class.forName("longlong.worksite.client.MemoryCamera").getDeclaredField(name);
            f.setAccessible(true);
            var value=f.get(null);
            if(value instanceof java.util.Queue<?> q) return q.size();
            return value;
        } catch(ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static void renderPass(net.neoforged.neoforge.client.event.RenderPlayerEvent.Post event) {
        if (event.getEntity() == net.minecraft.client.Minecraft.getInstance().player && (boolean)lens("exposing"))
            log("lens winner "+lens("chosen")+" / "+((java.util.List<?>)lens("ANGLES")).size());
    }

    private void preview() {
        client("real countdown",mc -> {
            if (mc.screen == null || !mc.screen.getClass().getSimpleName().equals("PortraitPreview")) return false;
            started = (long)read(mc.screen,"start");
            return started > 0;
        });
    }

    @Override protected void setup(ServerPlayer owner, BlockPos site) {
        original = owner.serverLevel().getServer();
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(StarLensStage::renderPass);
        var her = original.getPlayerList().getPlayers().stream().filter(NumenPlayer.class::isInstance)
                .map(NumenPlayer.class::cast).findFirst().orElseThrow();
        partner = her.getUUID();
        if (pairedScenario()) {
            studio(her);
            return;
        }
        album();
        click("翻开相册");
        click("开启自动摄影");
        client("camera enabled", mc -> ((TimeAlbum.Book)read(mc.screen,"book")).automatic());
        doNext("return", mc -> mc.setScreen(null));
        server("snow village together", p -> {
            ShoreStage.arrive(p);
            var level=p.serverLevel();
            // The first walkable piece can be a one-block step occupied by the village golem.
            // Walkable ground for a pair needs a wider landing. Do not clear residents or edit the village.
            boolean found=false;
            for (var at : BlockPos.spiralAround(p.blockPosition(),24,net.minecraft.core.Direction.EAST,
                    net.minecraft.core.Direction.SOUTH)) {
                level.getChunkAt(at);
                var step=level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,at);
                if(!level.structureManager().getStructureWithPieceAt(step.below(),net.minecraft.tags.StructureTags.VILLAGE).isValid()
                        && !level.structureManager().getStructureWithPieceAt(step,net.minecraft.tags.StructureTags.VILLAGE).isValid()) continue;
                if(!level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class,
                        new net.minecraft.world.phys.AABB(step).inflate(2), e -> e != p && e != her).isEmpty()) continue;
                boolean clear=true;
                for(int i=-1;i<=2;i++) for(int j=-1;j<=1;j++) {
                    var v=step.offset(i,0,j);
                    if(!level.getBlockState(v.below()).isCollisionShapeFullBlock(level,v.below())
                            || !level.getBlockState(v).getCollisionShape(level,v).isEmpty()
                            || !level.getBlockState(v.above()).getCollisionShape(level,v.above()).isEmpty()) clear=false;
                }
                if(!clear) continue;
                p.teleportTo(level,step.getX()+.5,step.getY(),step.getZ()+.5,0,0);
                her.teleportTo(level,p.getX()+1.55,p.getY(),p.getZ(),0,0);
                found=true; break;
            }
            check(found,"two-person landing");
            log("pair distance "+p.distanceTo(her)+" at "+p.blockPosition());
            return true;
        });
        client("both subjects rendered",mc->Boolean.TRUE.equals(lens("subjectRendered"))
                && Boolean.TRUE.equals(lens("partnerRendered")) && lens("queue").equals(0));
        server("first village negative", p -> {
            var print=book(p).prints().get("first:village");
            if (print==null || print.png().length==0) return false;
            first=print.png().clone();
            return true;
        });
        album();
        click("翻开相册");
        click("下一页");
        click("下一页");
        shot("duo-village");
        click("封面");
        shot("duo-cover");
        doNext("sample album", mc->ShoreFrames.begin("TimeAlbumScreen"));
        client("album frame times", ShoreFrames::report);
        doNext("record main view",mc -> yaw=mc.player.getYRot());
        click("一起拍张照");
        preview();
        shot("portrait-preview");
        click("取消");
        server("cancelled cleanly",p->portraits(p)==0 && book(p).prints().size()==1);
        album();
        click("一起拍张照");
        preview();
        server("interrupt with damage",p->{p.hurt(p.damageSources().generic(),1f);return true;});
        client("exited on damage",mc->mc.screen==null);
        server("no damage photo",p->p.hurtTime==0 && portraits(p)==0 && book(p).prints().size()==1);
        album();
        click("一起拍张照");
        preview();
        doNext("sample preview",mc->ShoreFrames.begin("PortraitPreview"));
        shot("portrait-confirmed");
        client("restored after countdown",mc -> {
            if (mc.screen!=null) return false;
            long duration=(System.nanoTime()-started)/1000000;
            check(duration>=3000 && mc.getCameraEntity()==mc.player && mc.player.getYRot()==yaw,"timer or rotation");
            ShoreFrames.report(mc);
            log("PASS timer ms="+duration+" original yaw="+yaw);
            return true;
        });
        server("independent portrait",p->portraits(p)==1);
        album();
        click("最新一页");
        shot("portrait-album");
        doNext("zoom",mc->check(mc.screen.mouseClicked(mc.screen.width*.3,mc.screen.height*.5,0),"zoom"));
        shot("portrait-zoom");
        doNext("close",mc->mc.setScreen(null));
        running(her);
        server("same save reload",p->{reload=true;return true;});
        server("preserved first and portrait",p->{
            if (p.serverLevel().getServer()==original || portraits(p)!=1) return false;
            check(java.util.Arrays.equals(first,book(p).prints().get("first:village").png()),"overwrote village");
            return true;
        });
        client("game ready again",mc->mc.screen==null&&mc.player!=null);
        album();
        click("最新一页");
        click("上一页");
        shot("portrait-reloaded");
    }

    private static boolean pairedScenario() {
        try { return java.nio.file.Files.readString(java.nio.file.Path.of("scenario.txt")).strip().equals("starslensworld"); }
        catch (java.io.IOException ex) { throw new java.io.UncheckedIOException(ex); }
    }

    private void studio(NumenPlayer her) {
        doNext("guarded local studio",mc -> CompanionSetup.enableLoopback());
        signal("ready");
        waitFor("paired");
        journal();
        press("tab.notes");
        press("do.open");
        press("do.open");
        page("NOTES",v->v.rows().getFirst().actions().getFirst().code().equals("close"));
        signal("open");
        waitFor("decline");
        press("shore");
        shot("invited");
        click("这次不了");
        server("decline clean", p->book(p).invitation().isEmpty() && book(p).prints().isEmpty());
        signal("declined");
        waitFor("accepted-offer");
        client("fresh offer after rejection",mc -> !((TimeAlbum.Book)read(mc.screen,"book")).invitation().isEmpty());
        server("stage separation",p->{
            p.teleportTo(p.serverLevel(),p.getX(),p.getY(),p.getZ(),0,0);
            her.teleportTo(p.serverLevel(),p.getX()-4,p.getY(),p.getZ(),0,0);
            return true;
        });
        doNext("record view",mc -> yaw=mc.player.getYRot());
        click("一起拍张照");
        preview();
        server("she approached without teleport", p->{
            log("distance after approach "+p.distanceTo(her));
            check(p.distanceTo(her)<2.1 && p.distanceTo(her)>1,"not shoulder to shoulder");
            return true;
        });
        shot("invited-preview");
        client("returned",mc -> mc.screen==null);
        server("one accepted",p->portraits(p)==1);
        signal("saved");
        waitFor("auto-off");
        album();
        click("翻开相册");
        click("开启自动摄影");
        client("opt-in",mc->((TimeAlbum.Book)read(mc.screen,"book")).automatic());
        doNext("world",mc->mc.setScreen(null));
        server("stagger subjects for side tracking",p->{
            her.teleportTo(p.serverLevel(),p.getX()+1.7,p.getY(),p.getZ()-1.9,0,0);
            return true;
        });
        for (String name : java.util.List.of("side","wide")) {
            signal(name);
            waitFor(name+"-saved");
            album();
            click("最新一页");
            shot("camera-"+name);
            doNext("back",mc->mc.setScreen(null));
        }
        signal("another");
        waitFor("revoke-offer");
        album();
        click("一起拍张照");
        preview();
        doNext("move to cancel",mc->mc.screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_W,0,0));
        server("movement cancellation",p->portraits(p)==1);
        signal("moved");
        waitFor("pending");
        journal();
        press("tab.notes");
        press("do.close");
        page("NOTES",v->v.rows().getFirst().actions().getFirst().code().equals("open"));
        server("revoke discards invitation",p->book(p).invitation().isEmpty() && book(p).prints().size()==3);
        signal("closed");
        waitFor("done");
        doNext("close local MCP",mc->check(com.dwinovo.numen.mcp.server.McpMode.instance().setEnabled(false),"close MCP"));
    }

    private void running(NumenPlayer her) {
        // A flat strip in the disposable overworld, above a snowy slope; neither character is a stand-in.
        server("QA grass run", p -> {
            var level=p.serverLevel();
            level.setDayTime(24000+11500);
            for (int x=118;x<=142;x++) for(int z=-556;z<=-506;z++) {
                var pos=new BlockPos(x,132,z);
                level.setBlockAndUpdate(pos,net.minecraft.world.level.block.Blocks.GRASS_BLOCK.defaultBlockState());
                for(int y=1;y<=4;y++) if(!level.isEmptyBlock(pos.above(y)))
                    level.setBlockAndUpdate(pos.above(y),net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                if (Math.abs(x-130)>3 && Math.floorMod(x*73+z*7,11)==0)
                    level.setBlockAndUpdate(pos.above(),net.minecraft.world.level.block.Blocks.DANDELION.defaultBlockState());
            }
            p.teleportTo(level,129.5,133,-548,0,0);
            her.teleportTo(level,131.5,133,-549,0,0);
            return true;
        });
        doNext("4:3 viewport",mc->{mc.getWindow().setWindowed(960,720); mc.resizeDisplay();});
        server("settle before sprint",p->p.onGround()&&her.onGround());
        doNext("start running",mc->{mc.options.keyUp.setDown(true); mc.options.keySprint.setDown(true);});
        server("companion running",p->{
            her.setYRot(0); her.setYHeadRot(0); her.setSprinting(true);
            her.controls().press(com.dwinovo.numen.pathing.body.Controls.Key.FORWARD);
            her.controls().press(com.dwinovo.numen.pathing.body.Controls.Key.SPRINT);
            return true;
        });
        server("pick up while moving",p->{
            if(p.getZ() < -544 || her.getZ() < -548) return false;
            log("moving start "+p.position()+" and "+her.position());
            var drop = new net.minecraft.world.entity.item.ItemEntity(p.serverLevel(),p.getX(),p.getY(),p.getZ(),
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BIRCH_LOG),0,0,0);
            drop.setNoPickUpDelay();
            return p.serverLevel().addFreshEntity(drop);
        });
        server("both still moving after exposure",p->{
            if(p.getZ()>-520) throw new AssertionError("missed running shot "+p.position()+" / "+her.position());
            if(!book(p).prints().containsKey("first:log")) return false;
            log("moving end "+p.position()+" and "+her.position());
            check(p.isSprinting() && p.getYRot()==0 && her.getZ()>-548,"run interrupted");
            her.controls().stop();
            return true;
        });
        doNext("end run",mc->{
            check(mc.options.keyUp.isDown() && mc.options.getCameraType().isFirstPerson(),"camera stole input");
            mc.options.keyUp.setDown(false); mc.options.keySprint.setDown(false);
        });
        album();
        click("最新一页");
        shot("running");
        doNext("zoom run",mc->check(mc.screen.mouseClicked(mc.screen.width*.3,mc.screen.height*.5,0),"run zoom"));
        shot("running-zoom");
        doNext("back to world",mc->mc.setScreen(null));
    }
}
