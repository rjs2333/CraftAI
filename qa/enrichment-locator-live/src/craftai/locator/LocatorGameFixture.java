package craftai.locator;

import com.dwinovo.numen.client.agent.ClientNumenLookup;
import com.dwinovo.numen.entity.Companions;
import com.dwinovo.numen.entity.NumenPlayer;
import com.google.gson.Gson;
import longlong.worksite.EnrichmentLocatorNativeCheck;
import longlong.worksite.LocatorFixtureDirectory;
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
    private final String world="craftai-locator-native-"+run;
    private volatile boolean entered,closed,ack;
    private boolean stopped;
    private volatile UUID wanted;
    private String phase="world";
    private ServerLevel level;
    private UUID owner;
    private NumenPlayer companion;
    private Path game, trace, policy;
    private BlockPos station;
    private EnrichmentLocatorNativeCheck checks;
    private CompletableFuture<Void> reload;
    private long started, reloading, priorTick;
    private int step;

    public LocatorGameFixture() {
        need(run.matches("[a-f0-9]{16}") && "enrichment_locator_native".equals(System.getProperty("craftai.live.mode"))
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
                    station=human.blockPosition().offset(1,0,2);
                    need(level.hasChunkAt(station) && level.getBlockState(station).isAir());
                    need(level.setBlockAndUpdate(station,MekanismBlocks.ENRICHMENT_CHAMBER.get().defaultBlockState()));
                    need(level.getBlockEntity(station) instanceof TileEntityEnrichmentChamber);
                    var machine=(TileEntityEnrichmentChamber)level.getBlockEntity(station);
                    machine.getEnergyContainer().setEnergy(machine.getEnergyContainer().getMaxEnergy());
                    companion.getInventory().setItem(0,new ItemStack(Items.IRON_ORE));
                    companion.getInventory().setItem(1,new ItemStack(Items.IRON_NUGGET));
                    policy=save.resolve("serverconfig/worksite-observer.json");
                    Files.createDirectories(policy.getParent()); policy(true);
                    row("staged",Map.of("tick",tick));
                    step++;
                }
                case 1 -> {
                    phase="cold";
                    var found=LocatorFixtureDirectory.findOne(companion);
                    need(station.equals(found));
                    checks=new EnrichmentLocatorNativeCheck(companion,found);
                    checks.coldAndExplicitRegister();
                    row("cold",Map.of("tick",tick,"directory_calls",1,"recipe_calls",1,"registration_calls",1,
                            "bridge_samples",checks.freshReads(),"input","minecraft:iron_ore"));
                    step++;
                }
                case 2 -> {
                    phase="warm";
                    checks.warm();
                    row("warm",Map.of("tick",tick,"recall_calls",1,"bridge_samples",checks.freshReads(),"input","minecraft:iron_ore"));
                    step++;
                }
                case 3 -> {
                    phase="reload";
                    reloading=tick;
                    reload=replace(srv);
                    step++;
                }
                case 4 -> {
                    need(tick-reloading<400);
                    if (!reload.isDone()) return;
                    reload.join();
                    need(srv.getPackRepository().getSelectedIds().contains("file/"+PACK));
                    checks.afterConfirmedReload();
                    row("changed",Map.of("tick",tick,"recall_calls",1,"bridge_samples",checks.freshReads(),
                            "same_recipe",true,"input","minecraft:iron_nugget"));
                    policy(false);
                    step++;
                }
                case 5 -> {
                    phase="revoked";
                    checks.revoked();
                    need(checks.complete() && !checks.rebuildChecked());
                    row("revoked",Map.of("tick",tick,"bridge_samples",checks.freshReads(),"reads_after_revoke",0));
                    step++;
                }
                case 6 -> {
                    phase="save";
                    srv.saveEverything(true,true,true);
                    row("saved",Map.of("tick",tick,"owner",owner,"companion",wanted,"world",world,
                            "pack","file/"+PACK,"models",0));
                    closed=true;
                }
                default -> throw new IllegalStateException("locator_stage");
            }
        } catch (Throwable failure) { fail("server"); }
    }

    private void policy(boolean on) throws Exception {
        var data=Map.of("isolated_fixture",true,"enabled",on,"owner",owner,"dimension","minecraft:overworld",
                "companions",List.of(wanted),"sites",List.of(Map.of("x",station.getX(),"y",station.getY(),"z",station.getZ(),
                        "kind","station","block","mekanism:enrichment_chamber")),"radius",6,"bag_ledger_enabled",true);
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
