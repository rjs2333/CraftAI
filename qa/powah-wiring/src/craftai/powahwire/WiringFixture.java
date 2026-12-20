package craftai.powahwire;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import owmii.powah.block.cable.CableTile;
import owmii.powah.block.energizing.EnergizingOrbTile;
import owmii.powah.block.energizing.EnergizingRecipe;
import owmii.powah.block.energizing.EnergizingRodTile;
import owmii.powah.block.energycell.EnergyCellTile;
import owmii.powah.lib.logistics.Transfer;

@Mod("craftai_powah_wiring_witness")
public final class WiringFixture {
    private static final Gson JSON=new Gson();
    private static final int TICKS=1200, MAX_PAIRS=96, SOURCE_FE=2_000_000;
    private static final String RECIPE="powah:energizing/energized_steel", STEEL="powah:steel_energized";
    private static final String SOURCE="powah:energy_cell_nitro", CABLE="powah:energy_cable_starter";
    private static final String ROD="powah:energizing_rod_starter", ORB="powah:energizing_orb";
    private static final List<BlockPos> SURFACE=List.of(new BlockPos(1,0,0),new BlockPos(2,0,0));
    private static final List<BlockPos> TRENCH=List.of(new BlockPos(0,-1,0),new BlockPos(0,-2,0),
            new BlockPos(1,-2,0),new BlockPos(2,-2,0),new BlockPos(3,-2,0),new BlockPos(3,-1,0));
    private final String run=System.getProperty("craftai.live.run",""), dir=System.getProperty("craftai.live.game","");
    private final String worldName="craftai-powah-wire-"+run;
    private volatile boolean entered,closed;
    private volatile long worldDeadline;
    private volatile String stage="boot";
    private boolean stopping;
    private volatile boolean initialized;
    private Path game,privateLog;
    private ServerLevel exactLevel;
    private List<Lane> lanes;
    private long built,start=-1,scale;
    private int recipeYield;

    private static final class Lane {
        final String id; final BlockPos anchor; final List<BlockPos> profile; final Direction supply,entry,facing;
        final BlockPos cell,rod,orb,bucket,isolatedBacking;
        int fed,batches,product,first=-1,last=-1; long rodPeak,orbPeak,cablePeak,backingPeak;
        Lane(String id,BlockPos anchor,List<BlockPos> profile,Direction supply,Direction entry,Direction facing) {
            this.id=id;this.anchor=anchor;this.profile=profile;this.supply=supply;this.entry=entry;this.facing=facing;
            cell=anchor;rod=anchor.offset(3,0,0);orb=anchor.offset(4,0,0);bucket=anchor.offset(4,0,2);
            isolatedBacking=id.equals("wrong_face")?rod.above():null;
        }
    }

    public WiringFixture() {
        need(run.matches("[a-f0-9]{16}") && !dir.isEmpty() && "powah_wiring".equals(System.getProperty("craftai.live.mode"))
                && Boolean.getBoolean("craftai.live.wiring.trace"),"entry_flags");
        NeoForge.EVENT_BUS.addListener(this::clientTick);
        NeoForge.EVENT_BUS.addListener(this::serverTick);
        marker("entry");
    }
    private static void need(boolean ok,String code) { if (!ok) throw new IllegalStateException(code); }
    private static void marker(String stage) { System.out.println("CRAFTAI_WIRING " + stage); }
    private synchronized void log(String event,Map<String,Object> data) throws Exception {
        Files.writeString(privateLog,JSON.toJson(Map.of("event",event,"data",data))+"\n",StandardOpenOption.APPEND);
    }
    private synchronized void fail(Throwable x) {
        if (closed) return;
        closed=true;
        // Only fixed local failure codes; do not echo exceptions, paths or game logs.
        var valid=List.of("entry_flags","fresh_private_directory","wrong_thin_mods","existing_save","invalid_save_root","existing_server_list","world_timeout",
                "identity_changed","owner_missing","unloaded_layout","place_conflict","place_failed","native_type",
                "recipe_changed","wrong_stock_inputs","energy_nonzero_start","port_or_binding_lost","cable_capability",
                "precharge_failed","isolated_sources","invalid_rod_backing","isolated_backing_connected","isolated_backing_energized","materials_not_accepted","wrong_output_or_count","barrel_refused",
                "stale_inventory","walking_access","clock_exceeded");
        String code=x instanceof IllegalStateException && x.getMessage()!=null && valid.contains(x.getMessage()) ? x.getMessage() : "unexpected";
        marker("failed_"+stage+"_"+code);
        if (privateLog!=null) try { log("failed",Map.of("stage",stage,"code",code)); } catch (Exception ignored) {}
    }
    private void clientTick(ClientTickEvent.Post e) {
        var mc=Minecraft.getInstance();
        if (closed) {
            if (!stopping) {
                stopping=true;
                marker("shutdown_requested");
                mc.stop();
            }
            return;
        }
        try {
            if (!entered && mc.screen instanceof TitleScreen) {
                stage="world";
                game=Path.of(dir);
                need(game.isAbsolute()&&game.equals(game.toRealPath())&&game.equals(mc.gameDirectory.toPath().toRealPath()),
                        "fresh_private_directory");
                need("21.1.267".equals(FMLLoader.versionInfo().neoForgeVersion())&&ModList.get().isLoaded("powah"),"wrong_thin_mods");
                var gate=FreshSaveGate.inspect(game,worldName);
                switch (gate) {
                    case ABSENT -> marker("fresh_saves_absent");
                    case PRECREATED_EMPTY -> marker("fresh_saves_precreated_empty");
                    case NONEMPTY -> need(false,"existing_save");
                    case NOT_A_REAL_DIRECTORY -> need(false,"invalid_save_root");
                    case SERVER_LIST_PRESENT -> need(false,"existing_server_list");
                }
                privateLog=Files.createFile(game.resolve("powah-wiring-private.jsonl"));
                log("launch",Map.of("run",run,"world",worldName,"mode","single_thin_creative","models",0));
                var settings=new LevelSettings(worldName,GameType.CREATIVE,false,Difficulty.PEACEFUL,false,
                        new GameRules(),WorldDataConfiguration.DEFAULT);
                worldDeadline=System.nanoTime()+120_000_000_000L;
                entered=true;
                marker("world_requested");
                mc.createWorldOpenFlows().createFreshLevel(worldName,settings,new WorldOptions(291217L,false,false),
                        access->access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT)
                                .value().createWorldDimensions(),mc.screen);
            }
            if (entered&&!initialized) need(System.nanoTime()<worldDeadline,"world_timeout");
        } catch (Throwable x) { fail(x); }
    }
    private void serverTick(ServerTickEvent.Post e) {
        if (!entered||closed||!(e.getServer() instanceof IntegratedServer server)) return;
        try {
            var level=server.overworld(); long tick=level.getGameTime();
            need(server.getWorldPath(LevelResource.ROOT).normalize().equals(game.resolve("saves").resolve(worldName))
                    && !server.isPublished()&&!server.getWorldData().isAllowCommands(),"identity_changed");
            if (!initialized) {
                var players=server.getPlayerList().getPlayers();
                if (players.isEmpty()) return;
                need(players.size()==1&&players.getFirst().serverLevel()==level
                        &&players.getFirst().gameMode.getGameModeForPlayer()==GameType.CREATIVE,"owner_missing");
                var player=players.getFirst().blockPosition();
                // Keep each lane, including the negative cable's five empty neighbors, within
                // a single persisted chunk. Relative geometry is unchanged.
                var o=new BlockPos((player.getX() & ~15)+6,player.getY()+4,(player.getZ() & ~15)+8);
                var targets=List.of(
                        new Lane("surface",o,SURFACE,Direction.EAST,Direction.WEST,Direction.WEST),
                        new Lane("trench",o.offset(0,0,16),TRENCH,Direction.DOWN,Direction.DOWN,Direction.DOWN),
                        new Lane("wrong_face",o.offset(0,0,-16),SURFACE,Direction.EAST,Direction.WEST,Direction.UP));
                for (var n:targets) for (int x=0;x<=4;x++) for(int z=0;z<=2;z++)
                    if (!level.hasChunkAt(n.anchor.offset(x,0,z))) return;
                stage="setup";
                exactLevel=level;
                lanes=targets;
                var recipe=level.getRecipeManager().byKey(ResourceLocation.parse(RECIPE)).orElseThrow().value();
                need(recipe instanceof EnergizingRecipe,"recipe_changed");
                var r=(EnergizingRecipe)recipe;
                scale=r.getScaledEnergy();
                var result=r.getResultItem();
                recipeYield=result.getCount();
                need(result.is(item(STEEL)) && recipeYield==2 && scale>0 && SOURCE_FE/scale>=MAX_PAIRS,"recipe_changed");
                var ingredients=r.getIngredients();
                var iron=new ItemStack(Items.IRON_INGOT);
                var gold=new ItemStack(Items.GOLD_INGOT);
                need(ingredients.size()==2 && (ingredients.get(0).test(iron)&&ingredients.get(1).test(gold)
                        ||ingredients.get(0).test(gold)&&ingredients.get(1).test(iron)),"wrong_stock_inputs");
                for(var n:lanes) build(level,n);
                initialized=true;
                built=tick;
                log("fixture",Map.of("recipe",RECIPE,"scaled_fe",scale,"output_count",recipeYield,
                        "initial_source_per_lane",SOURCE_FE,"window",TICKS,"input_limit",MAX_PAIRS,
                        "source_setup","precharged_normal_cell_only"));
                marker("native_blocks_placed");
                return;
            }
            need(exactLevel==level,"identity_changed");
            if (start<0) {
                if (tick<built+40) return; // let original block entities initialize, with sources still empty
                stage="ports";
                for (var n:lanes) baseline(level,n);
                // Both source outputs are opened at this same POST tick; no future cell/rod/orb write.
                for (var n:lanes) arm(level,n);
                start=tick;
                stage="window";
                log("start",Map.of("tick",start));
                marker("window_started");
                return;
            }
            var elapsed=Math.toIntExact(tick-start);
            need(elapsed<=TICKS,"clock_exceeded");
            for (var n:lanes) sample(level,n,elapsed,elapsed<TICKS);
            if (elapsed<TICKS) return;
            stage="save";
            for (var n:lanes) log("lane",snapshot(level,n,tick));
            server.saveEverything(true,true,true);
            log("saved",Map.of("tick",tick,"window",TICKS));
            marker("save_recorded");
            closed=true;
        } catch (Throwable x) { fail(x); }
    }
    private static net.minecraft.world.item.Item item(String id) {
        var key=ResourceLocation.parse(id);
        need(BuiltInRegistries.ITEM.containsKey(key),"native_type");
        return BuiltInRegistries.ITEM.get(key);
    }
    private static Block block(String id) {
        var key=ResourceLocation.parse(id);
        need(BuiltInRegistries.BLOCK.containsKey(key),"native_type");
        return BuiltInRegistries.BLOCK.get(key);
    }
    private static void put(ServerLevel level,BlockPos at,net.minecraft.world.level.block.state.BlockState st) {
        need(level.hasChunkAt(at),"unloaded_layout");
        need(level.getBlockState(at).isAir(),"place_conflict");
        need(level.setBlockAndUpdate(at,st),"place_failed");
    }
    private static void build(ServerLevel l,Lane n) {
        for(int x=0;x<=4;x++) put(l,n.anchor.offset(x,-1,1),Blocks.STONE.defaultBlockState());
        if(n.profile.size()==6) for(int x=1;x<=2;x++) put(l,n.anchor.offset(x,-1,0),Blocks.STONE.defaultBlockState());
        put(l,n.bucket,Blocks.BARREL.defaultBlockState());
        put(l,n.cell,block(SOURCE).defaultBlockState());
        put(l,n.orb,block(ORB).defaultBlockState()); // native rod onPlace scans an already present orb
        // Native player placement needs a real adjacent connector on the facing side.
        // Existing fixture placement is still a normal block update, not a survival bypass.
        for(var p:n.profile) put(l,n.anchor.offset(p),block(CABLE).defaultBlockState());
        if(n.isolatedBacking!=null) put(l,n.isolatedBacking,block(CABLE).defaultBlockState());
        var rodState=block(ROD).defaultBlockState().setValue(BlockStateProperties.FACING,n.facing);
        if (!rodState.canSurvive(l,n.rod)) {
            tileDiagnostic(l,n,n.rod,EnergizingRodTile.class);
            need(false,"invalid_rod_backing");
        }
        put(l,n.rod,rodState);
        tile(l,n,n.rod,EnergizingRodTile.class);
    }
    private static String species(Object entity) {
        if(entity==null) return "no_entity";
        if(entity instanceof EnergyCellTile) return "cell";
        if(entity instanceof EnergizingRodTile) return "rod";
        if(entity instanceof EnergizingOrbTile) return "orb";
        if(entity instanceof CableTile) return "cable";
        if(entity instanceof BarrelBlockEntity) return "barrel";
        return "other_entity";
    }
    private static String expectedRole(Class<?> c) {
        if(c==EnergyCellTile.class) return "cell";
        if(c==EnergizingRodTile.class) return "rod";
        if(c==EnergizingOrbTile.class) return "orb";
        if(c==CableTile.class) return "cable";
        if(c==BarrelBlockEntity.class) return "barrel";
        return "other_entity";
    }
    private static void tileDiagnostic(ServerLevel l,Lane n,BlockPos p,Class<?> c) {
        var state=l.getBlockState(p);
        String blockKind=state.isAir()?"air":state.is(block(SOURCE))?"cell":state.is(block(ROD))?"rod":
                state.is(block(ORB))?"orb":state.is(block(CABLE))?"cable":
                state.is(Blocks.BARREL)?"barrel":"other_block";
        var rel=p.subtract(n.anchor);
        // Only fixed vocabulary and fixture-relative locations, never player/world locations.
        System.out.println("CRAFTAI_WIRING_TILE "+n.id+" "+rel.getX()+" "+rel.getY()+" "+rel.getZ()
                +" "+expectedRole(c)+" "+blockKind+" "+species(l.getBlockEntity(p)));
    }
    private static <T> T tile(ServerLevel l,Lane n,BlockPos p,Class<T> c) {
        var entity=l.getBlockEntity(p);
        if (!c.isInstance(entity)) {
            tileDiagnostic(l,n,p,c);
            need(false,"native_type");
        }
        return c.cast(entity);
    }
    private static long cableFE(ServerLevel l,Lane n) {
        long sum=0;
        for(var p:n.profile) sum+=tile(l,n,n.anchor.offset(p),CableTile.class).getEnergy().getStored();
        return sum;
    }
    private static long inspectBacking(ServerLevel l,Lane n) {
        if(n.isolatedBacking==null) return 0;
        need(n.isolatedBacking.equals(n.rod.above()) && n.facing==Direction.UP && n.entry==Direction.WEST,
                "isolated_backing_connected");
        for(var d:Direction.values())
            if(d!=Direction.DOWN) need(l.getBlockState(n.isolatedBacking.relative(d)).isAir(),"isolated_backing_connected");
        for(var p:n.profile) {
            var cable=n.anchor.offset(p);
            need(Math.abs(cable.getX()-n.isolatedBacking.getX())+Math.abs(cable.getY()-n.isolatedBacking.getY())
                    +Math.abs(cable.getZ()-n.isolatedBacking.getZ())>1,"isolated_backing_connected");
        }
        need(receives(l,n.rod,Direction.UP)&&!receives(l,n.rod,Direction.WEST),"port_or_binding_lost");
        return tile(l,n,n.isolatedBacking,CableTile.class).getEnergy().getStored();
    }
    private static boolean receives(ServerLevel l,BlockPos p,Direction face) {
        var e=l.getCapability(Capabilities.EnergyStorage.BLOCK,p,face);
        return e!=null&&e.canReceive();
    }
    private static void room(ServerLevel l,Lane n) {
        for(int x=0;x<=4;x++) {
            need(l.getBlockState(n.anchor.offset(x,-1,1)).is(Blocks.STONE)
                    &&l.getBlockState(n.anchor.offset(x,0,1)).isAir()
                    &&l.getBlockState(n.anchor.offset(x,1,1)).isAir(),"walking_access");
        }
    }
    private static void baseline(ServerLevel l,Lane n) {
        var cell=tile(l,n,n.cell,EnergyCellTile.class);
        var rod=tile(l,n,n.rod,EnergizingRodTile.class);
        var orb=tile(l,n,n.orb,EnergizingOrbTile.class);
        need(!cell.isCreative() && cell.getEnergy().getStored()==0 && rod.getEnergy().getStored()==0
                &&orb.getBuffer().getStored()==0&&cableFE(l,n)==0&&orb.getInventory().isEmpty()
                &&tile(l,n,n.bucket,BarrelBlockEntity.class).isEmpty(),"energy_nonzero_start");
        room(l,n);
        ports(l,n);
        need(inspectBacking(l,n)==0,"isolated_backing_energized");
        need(receives(l,n.anchor.offset(n.profile.getFirst()),n.supply.getOpposite()),"cable_capability");
    }
    private static void ports(ServerLevel l,Lane n) {
        var rod=tile(l,n,n.rod,EnergizingRodTile.class);
        need(rod.getOrbPos().equals(n.orb) && l.getBlockState(n.rod).getValue(BlockStateProperties.FACING)==n.facing
                && rod.isEnergyPresent(n.facing)
                && receives(l,n.rod,n.entry)==(n.entry==n.facing),"port_or_binding_lost");
    }
    private static void feed(ServerLevel l,Lane n) {
        var i=tile(l,n,n.orb,EnergizingOrbTile.class).getInventory();
        need(i.isEmpty(),"stale_inventory");
        need(i.insertItem(1,new ItemStack(Items.IRON_INGOT),false).isEmpty()
                &&i.insertItem(2,new ItemStack(Items.GOLD_INGOT),false).isEmpty(),"materials_not_accepted");
        n.fed++;
    }
    private static void arm(ServerLevel l,Lane n) {
        var cell=tile(l,n,n.cell,EnergyCellTile.class);
        var cfg=cell.getSideConfig();
        for(var side:Direction.values()) cfg.setType(side,Transfer.NONE);
        cfg.setType(Direction.UP,Transfer.RECEIVE);
        long pending=SOURCE_FE;
        for(int calls=0;pending>0&&calls<512;calls++) {
            long got=cell.receiveEnergy(pending,false,Direction.UP);
            need(got>0&&got<=pending,"precharge_failed");
            pending-=got;
        }
        need(pending==0&&cell.getEnergy().getStored()==SOURCE_FE,"precharge_failed");
        cfg.setType(Direction.UP,Transfer.NONE);
        cfg.setType(n.supply,Transfer.EXTRACT);
        for(var side:Direction.values()) need(cell.canExtractEnergy(side)==(side==n.supply)
                && !cell.canReceiveEnergy(side),"isolated_sources");
        cell.setChanged();
        feed(l,n);
    }
    private void sample(ServerLevel l,Lane n,int elapsed,boolean allowFeed) {
        var orb=tile(l,n,n.orb,EnergizingOrbTile.class);
        var inv=orb.getInventory();
        n.rodPeak=Math.max(n.rodPeak,tile(l,n,n.rod,EnergizingRodTile.class).getEnergy().getStored());
        n.orbPeak=Math.max(n.orbPeak,orb.getBuffer().getStored());
        n.cablePeak=Math.max(n.cablePeak,cableFE(l,n));
        if(n.isolatedBacking!=null) {
            n.backingPeak=Math.max(n.backingPeak,inspectBacking(l,n));
            need(n.backingPeak==0,"isolated_backing_energized");
        }
        var stack=inv.getStackInSlot(0);
        if (!stack.isEmpty()) {
            need(stack.is(item(STEEL))&&stack.getCount()==recipeYield,"wrong_output_or_count");
            // Transfer only the actual native output; never manufacture an output or write the orb's FE.
            var extracted=inv.extractItem(0,recipeYield,false);
            need(extracted.is(item(STEEL))&&extracted.getCount()==recipeYield,"wrong_output_or_count");
            var barrel=new InvWrapper(tile(l,n,n.bucket,BarrelBlockEntity.class));
            int count=extracted.getCount();
            ItemStack remainder=extracted;
            for(int s=0;s<barrel.getSlots()&&!remainder.isEmpty();s++) remainder=barrel.insertItem(s,remainder,false);
            need(remainder.isEmpty()&&inv.isEmpty(),"barrel_refused");
            n.product+=count;
            n.batches++;
            if(n.first<0) n.first=elapsed;
            n.last=elapsed;
            if(allowFeed&&n.fed<MAX_PAIRS) feed(l,n);
        }
    }
    private Map<String,Object> snapshot(ServerLevel l,Lane n,long tick) {
        ports(l,n);
        room(l,n);
        var cell=tile(l,n,n.cell,EnergyCellTile.class);
        var rod=tile(l,n,n.rod,EnergizingRodTile.class);
        var orb=tile(l,n,n.orb,EnergizingOrbTile.class);
        var inv=orb.getInventory();
        int iron=0,gold=0;
        for(int i=1;i<7;i++) {
            var s=inv.getStackInSlot(i);
            if(s.is(Items.IRON_INGOT)) iron+=s.getCount();
            else if(s.is(Items.GOLD_INGOT)) gold+=s.getCount();
            else need(s.isEmpty(),"stale_inventory");
        }
        need(inv.getStackInSlot(0).isEmpty(),"stale_inventory");
        int out=0;
        var barrel=new InvWrapper(tile(l,n,n.bucket,BarrelBlockEntity.class));
        for(int i=0;i<barrel.getSlots();i++) {
            var s=barrel.getStackInSlot(i);
            if(!s.isEmpty()) { need(s.is(item(STEEL)),"wrong_output_or_count"); out+=s.getCount(); }
        }
        var row=new java.util.LinkedHashMap<String,Object>();
        row.put("lane",n.id);row.put("start",start);row.put("end",tick);row.put("cables",n.profile.size());
        row.put("exposed",n.profile.size()==6?0:2);row.put("clear_maintenance_cells",5);
        row.put("isolated_backing_cables",n.isolatedBacking!=null?1:0);
        row.put("backing_end",inspectBacking(l,n));row.put("backing_peak",n.backingPeak);
        row.put("bound",true);row.put("live_receiver",n.entry==n.facing);
        row.put("face",n.facing.getName());row.put("source_side",n.supply.getName());
        row.put("fed_pairs",n.fed);row.put("iron_left",iron);row.put("gold_left",gold);row.put("batches",n.batches);
        row.put("collected",n.product);row.put("barrel_count",out);row.put("first_elapsed",n.first);row.put("last_elapsed",n.last);
        row.put("source_end",cell.getEnergy().getStored());row.put("rod_end",rod.getEnergy().getStored());
        row.put("orb_end",orb.getBuffer().getStored());row.put("cable_end",cableFE(l,n));
        row.put("rod_peak",n.rodPeak);row.put("orb_peak",n.orbPeak);row.put("cable_peak",n.cablePeak);
        row.put("barrel_xyz",xyz(n.bucket));row.put("anchor_xyz",xyz(n.anchor));return row;
    }
    private static List<Integer> xyz(BlockPos p) { return List.of(p.getX(),p.getY(),p.getZ()); }
}
