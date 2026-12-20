package craftai.locator;

import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.entity.Companions;
import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.Gson;
import longlong.worksite.LocatorFixtureComparison;
import mekanism.common.registries.MekanismBlocks;
import mekanism.common.tile.machine.TileEntityEnrichmentChamber;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Independent keyless one-world fixture. All controller actions are scripted, no Lua/model. */
@Mod("craftai_locator_native_acceptance")
public final class LocatorGameFixture {
    private static final Gson JSON=new Gson();
    private static final String BODY="LocatorQA", PACK="craftai-locator-override";
    private final String run=System.getProperty("craftai.live.run","");
    private final String world="craftai-locator-auto-"+run;
    private volatile boolean entered,closed,ack;
    private boolean stopped;
    private volatile UUID wanted;
    private String phase="world";
    private ServerLevel level;
    private UUID owner;
    private NumenPlayer companion;
    private Path game, trace, policy;
    private BlockPos stationA,stationB;
    private LocatorFixtureComparison checks;
    private CompletableFuture<Void> reload;
    private long started, reloading, priorTick;
    private int step;

    public LocatorGameFixture() {
        need(run.matches("[a-f0-9]{16}") && "enrichment_locator_automatic".equals(System.getProperty("craftai.live.mode"))
                && Boolean.getBoolean("craftai.live.locator.explicit"));
        NeoForge.EVENT_BUS.addListener(this::client);
        NeoForge.EVENT_BUS.addListener(this::server);
    }

    private void client(ClientTickEvent.Post unused) {
        var mc=Minecraft.getInstance();
        try {
            if (closed) {
                if (!stopped) { stopped=true; mc.stop(); }
                return;
            }
            if (!entered && mc.screen instanceof TitleScreen) {
                game=Path.of(System.getProperty("craftai.live.game",""));
                need(game.isAbsolute() && game.equals(game.toRealPath()) && game.equals(mc.gameDirectory.toPath().toRealPath()));
                need("21.1.267".equals(FMLLoader.versionInfo().neoForgeVersion()) && ModList.get().isLoaded("mekanism"));
                var saves=game.resolve("saves");
                need(!Files.isSymbolicLink(saves));
                if (Files.exists(saves)) try (var entries=Files.list(saves)) { need(entries.findAny().isEmpty()); }
                trace=Files.createFile(game.resolve("locator-native-private.jsonl"));
                row("launch",Map.of("run",run,"world",world,"neo","21.1.267","models",0));
                var cfg=new LevelSettings(world,GameType.CREATIVE,false,Difficulty.PEACEFUL,false,
                        new GameRules(),WorldDataConfiguration.DEFAULT);
                started=System.nanoTime();
                entered=true;
                mc.createWorldOpenFlows().createFreshLevel(world,cfg,new WorldOptions(291217L,false,false),
                        a->a.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(),mc.screen);
            }
            if (entered && !ack) {
                need(System.nanoTime()-started<120_000_000_000L);
                var id=wanted;
                if (id!=null && ClientNumenLookup.resolve(id)!=null) ack=true;
            }
        } catch (Throwable failure) { fail("client"); }
    }

    private void server(ServerTickEvent.Post event) {
        if (!entered || closed || !(event.getServer() instanceof IntegratedServer srv)) return;
        try {
            var save=srv.getWorldPath(LevelResource.ROOT).normalize();
            need(save.equals(game.resolve("saves").resolve(world)) && !srv.isPublished() && !srv.getWorldData().isAllowCommands());
            var players=srv.getPlayerList().getPlayers().stream().filter(x->!(x instanceof NumenPlayer)).toList();
            if (players.isEmpty() && companion==null) return;
            need(players.size()==1);
            var human=players.getFirst();
            var current=srv.overworld();
            need(human.gameMode.getGameModeForPlayer()==GameType.CREATIVE && human.serverLevel()==current);
            if (companion==null) {
                phase="summon";
                owner=human.getUUID(); level=current;
                companion=Companions.summon(srv,owner,BODY,level,Vec3.atBottomCenterOf(human.blockPosition()));
                need(companion!=null);
                wanted=companion.getUUID();
                row("summoned",Map.of("owner",owner,"companion",wanted));
                return;
            }
            need(level==current && human.getUUID().equals(owner) && wanted.equals(companion.getUUID())
                    && companion.isAlive() && companion.serverLevel()==level);
            if (!ack) return;
            long tick=level.getGameTime();
            if (tick<=priorTick) return;
            priorTick=tick;
            switch(step) {
                case 0 -> {
                    phase="stage";
                    stationA=human.blockPosition().offset(1,0,2);
                    stationB=human.blockPosition().offset(-1,0,2);
                    place(stationA,true); place(stationB,false);
                    companion.getInventory().setItem(0,new ItemStack(Items.IRON_ORE));
                    companion.getInventory().setItem(1,new ItemStack(Items.IRON_NUGGET));
                    policy=save.resolve("serverconfig/worksite-observer.json");
                    Files.createDirectories(policy.getParent()); policy(true);
                    checks=new LocatorFixtureComparison(companion,stationA,stationB);
                    row("staged",Map.of("tick",tick));
                    step++;
                }
                case 1 -> { phase="control_cold"; evidence("control_cold",tick,checks.control(false)); step++; }
                case 2 -> { phase="control_repeat"; evidence("control_repeat",tick,checks.control(true)); step++; }
                case 3 -> { phase="auto_cold"; evidence("auto_cold",tick,checks.automaticCold()); step++; }
                case 4 -> { phase="auto_warm"; evidence("auto_warm",tick,checks.automaticWarm()); step++; }
                case 5 -> { phase="explicit_b_off"; evidence("explicit_b_off",tick,checks.explicitOtherOff()); step++; }
                case 6 -> {
                    phase="explicit_b_on";
                    setPower(stationA,false); setPower(stationB,true);
                    evidence("explicit_b_on",tick,checks.explicitOtherOn()); step++;
                }
                case 7 -> { phase="reload"; reloading=tick; reload=replace(srv); step++; }
                case 8 -> {
                    need(tick-reloading<400);
                    if (!reload.isDone()) return;
                    reload.join();
                    need(srv.getPackRepository().getSelectedIds().contains("file/"+PACK));
                    evidence("changed",tick,checks.changed()); step++;
                }
                case 9 -> {
                    phase="rebuild";
                    need(level.setBlockAndUpdate(stationB,Blocks.AIR.defaultBlockState()) && level.getBlockEntity(stationB)==null);
                    place(stationB,true);
                    evidence("rebuild",tick,checks.afterRebuild()); step++;
                }
                case 10 -> { phase="revoke"; policy(false); step++; }
                case 11 -> { evidence("revoked",tick,checks.revoked()); step++; }
                case 12 -> {
                    phase="save";
                    srv.saveEverything(true,true,true);
                    row("saved",Map.of("tick",tick,"owner",owner,"companion",wanted,"world",world,"pack","file/"+PACK,"models",0));
                    closed=true;
                }
                default -> throw new IllegalStateException("locator_stage");
            }
        } catch (Throwable failure) { fail("server"); }
    }

    private void place(BlockPos at,boolean on) {
        need(level.hasChunkAt(at) && level.getBlockState(at).isAir());
        need(level.setBlockAndUpdate(at,MekanismBlocks.ENRICHMENT_CHAMBER.get().defaultBlockState()));
        setPower(at,on);
    }
    private void setPower(BlockPos at,boolean on) {
        need(level.getBlockEntity(at) instanceof TileEntityEnrichmentChamber);
        var machine=(TileEntityEnrichmentChamber)level.getBlockEntity(at);
        machine.getEnergyContainer().setEnergy(on?machine.getEnergyContainer().getMaxEnergy():0);
    }
    private void evidence(String caseName,long tick,Map<String,Object> result) throws Exception {
        var row=new HashMap<>(result);
        row.put("tick",tick);
        row(caseName,row);
    }
    private static Map<String,Object> approved(BlockPos pos) {
        return Map.of("x",pos.getX(),"y",pos.getY(),"z",pos.getZ(),"kind","station","block","mekanism:enrichment_chamber");
    }

    private void policy(boolean on) throws Exception {
        var data=Map.of("isolated_fixture",true,"enabled",on,"owner",owner,"dimension","minecraft:overworld",
                "companions",List.of(wanted),"sites",List.of(approved(stationA),approved(stationB)),"radius",6,"bag_ledger_enabled",true);
        if (on) Files.writeString(policy,JSON.toJson(data),StandardOpenOption.CREATE_NEW);
        else {
            var next=policy.resolveSibling("locator-next.json");
            Files.writeString(next,JSON.toJson(data),StandardOpenOption.CREATE_NEW);
            Files.move(next,policy,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }
    }
    private CompletableFuture<Void> replace(IntegratedServer srv) throws Exception {
        var pack=srv.getWorldPath(LevelResource.DATAPACK_DIR).resolve(PACK);
        Files.createDirectories(pack);
        int format=SharedConstants.getCurrentVersion().getPackVersion(PackType.SERVER_DATA);
        Files.writeString(pack.resolve("pack.mcmeta"),JSON.toJson(Map.of("pack",Map.of(
                "pack_format",format,"description","isolated locator QA"))),StandardOpenOption.CREATE_NEW);
        var recipe=pack.resolve("data/mekanism/recipe/processing/iron/dust/from_ore.json");
        Files.createDirectories(recipe.getParent());
        Files.writeString(recipe,JSON.toJson(Map.of("type","mekanism:enriching",
                "input",Map.of("count",1,"item","minecraft:iron_nugget"),
                "output",Map.of("count",2,"id","mekanism:dust_iron"))),StandardOpenOption.CREATE_NEW);
        var repo=srv.getPackRepository();
        var selected=new ArrayList<>(repo.getSelectedIds());
        repo.reload();
        need(repo.getAvailableIds().contains("file/"+PACK) && !selected.contains("file/"+PACK));
        selected.add("file/"+PACK);
        return srv.reloadResources(selected);
    }
    private synchronized void row(String event,Map<String,?> data) throws Exception {
        Files.writeString(trace,JSON.toJson(Map.of("event",event,"data",data))+"\n",
                StandardOpenOption.APPEND,LinkOption.NOFOLLOW_LINKS);
    }
    private synchronized void fail(String surface) {
        if (closed) return;
        try { if (trace!=null) row("failed",Map.of("surface",surface,"phase",phase)); } catch (Exception ignored) { }
        System.err.println("LOCATOR_FIXTURE_FAILED " + surface + " " + phase);
        closed=true;
    }
    private static void need(boolean ok) { if (!ok) throw new IllegalStateException("locator_native_gate"); }
}
