package longlong.worksite;

import com.dwinovo.numen.api.NumenPlugins;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.Example;
import com.dwinovo.numen.sdk.Fn;
import com.dwinovo.numen.sdk.Note;
import com.dwinovo.numen.sdk.ServerCall;
import com.dwinovo.numen.pathing.world.Sight;
import com.google.gson.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.LockCode;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import longlong.worksite.WorkshopFeatures.Feature;

import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.charset.StandardCharsets;
import java.io.IOException;
import java.lang.reflect.Field;
import java.util.*;

/** Optional test addon. No network, credentials, or default mutation permissions. */
@Mod(WorkshopConfig.MOD_ID)
public final class Observer {
    private static final int MAX_POLICY_BYTES=8192, MAX_BFS=96;
    static final String POLICY="serverconfig/worksite-observer.json";

    record Settings(UUID owner, Set<UUID> companions, String dimension, Policy.Scope scope,
                    boolean review, boolean roles, boolean bag, boolean ledgerEnabled, boolean fixtureLift, boolean fixtureGuard,
                    List<LayoutPlanner.Plot> layoutPlots, DeliveryOwnerBinding.Declaration delivery) {
        Settings(UUID owner, Set<UUID> companions, String dimension, Policy.Scope scope,
                 boolean review, boolean roles, boolean bag, boolean ledgerEnabled, boolean fixtureLift, boolean fixtureGuard,
                 List<LayoutPlanner.Plot> layoutPlots) {
            this(owner,companions,dimension,scope,review,roles,bag,ledgerEnabled,fixtureLift,fixtureGuard,layoutPlots,null);
        }
    }

    record Context(Path root, UUID owner, UUID companion, String dimension, long tick) {}
    record Session(Context context, Settings settings) {}

    static Session ledgerSession(NumenPlayer body, Settings settings) {
        var level = body.serverLevel();
        return new Session(new Context(level.getServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize(),
                settings.owner(), body.getUUID(), settings.dimension(), level.getGameTime()), settings);
    }

    public Observer(ModContainer container, net.neoforged.bus.api.IEventBus modBus) {
        this();
        WorkshopConfig.register(container);
        JournalItems.register(modBus);
    }

    // Package-private for the standalone SDK registration tests (no mod container).
    Observer() {
        NumenPlugins.register("workshop", numen -> {
            numen.api("ae2", "Read installed local AE2 processing patterns without submitting a craft.", Ae2ProcessingApi.class);
            numen.api("ars", "Read current Ars apparatus recipes.", ArsApparatusApi.class);
            numen.api("bees", "Read current native advanced beehive recipe declarations.", ProductiveBeesHiveApi.class);
            numen.api("layout", "Preview a bounded owner-approved layout without placing or changing anything.", LayoutPreviewApi.class);
            numen.api("evilcraft", "Read effective EvilCraft blood recipes and one authorized local machine.", EvilCraftBloodApi.class);
            numen.api("forbidden_forge", "Observe one original Forbidden Arcanus forge and its actual ritual state.", ForbiddenForgeApi.class);
            numen.api("industrial", "Read current fluid laser recipes or one authorized real base/head pair.", IndustrialFluidLaserApi.class);
            numen.api("occultism", "Read current Occultism ritual declarations without performing them.", OccultismRitualApi.class);
            numen.api("pneumatic", "Read exact effective PneumaticCraft pressure chamber recipes.", PneumaticPressureApi.class);
            numen.api("powah", "Read an authorized local Powah Energizing Orb.", PowahOrbApi.class);
            numen.api("hnn", "Read authorized Hostile Neural Networks machines.", HnnMachineApi.class);
            numen.api("atm", "Read stock ATM10 alloy variants in your own bag.", AtmAlloyApi.class);
            numen.api("bag", "Optional own-inventory record and exact lookup.", OwnBagApi.class);
            numen.api("ledger", "Search authorized historical warehouse stock.", LedgerApi.class);
            numen.api("production", "Observe current delivery stock and an authorized work machine.", ProductionEvidenceApi.class);
            numen.api("desktop", "Local connection, enrolled companion inventory and separately consented, bounded follow.", DesktopScopeApi.class);
            numen.api("desktop_delivery", "Owner-consented ordinary singleplayer stock delivery.", OrdinaryDeliveryApi.class);
            numen.api("delivery", "Operate a previously owner-bound local delivery order.", DeliveryOrderApi.class);
            numen.api("play", "Read one current owner-scoped snapshot for two play routes.", PlaySnapshotApi.class);
            numen.api("survey", "Voluntary owner-approved local observation.", Observer.class);
            numen.api("learning", "Compare local observations and review uncertain outcomes.", ReviewApi.class);
            numen.api("mekanism", "Read exact effective Mekanism recipes.", MekanismRecipeApi.class);
            numen.api("mekanism_machine", "Read the sided configuration of one authorized Mekanism station.", MekanismMachineSidesApi.class);
            numen.api("mekanism_multiblock", "Read one approved actual Mekanism multiblock port.", MekanismSpsPortApi.class);
            numen.api("mekanism_sidecheck", "Fail-closed single-face Mekanism menu preflight; does not write.", MekanismSideControlApi.class);
            numen.api("mekanism_configurator", "Read-only check of one native ITEM Configurator step; cannot write.", MekanismConfiguratorApi.class);
            numen.api("mystical", "Read the current Mystical Agriculture Awakening recipe and one authorised altar.", MysticalAwakeningApi.class);
            numen.api("runic", "Read the approved local runic altar.", RunicAltarApi.class);
            numen.api("cooperation", "Read the local division of labour.", CooperationApi.class);
            numen.api("studio", "Compose stories, explore machines and record your own methods.", StarStudio.class);
        });
    }
    public record Observation(@Doc("observed, partial, or scope_unavailable; never a claim about all worksite stock") String status,
            @Doc("Observed approved storage count") int observedStock,
            @Doc("Observed approved station count") int observedStations,
            @Doc("Approved local sites deliberately withheld or unsupported") int unknown,
            @Doc("Candidates beyond the per-category budget") int limited,
            @Doc("Approved visible accessible stock positions; grouped by slot_group") List<Policy.StockRow> stocks,
            @Doc("Actual stock item IDs and counts paired by slot_group") List<Policy.ItemRow> items,
            @Doc("Approved visible workstation positions and approach evidence") List<Policy.StationRow> stations,
            @Doc("Unknown reasons and counts with no hidden locations or contents") List<Policy.WithheldRow> withheld,
            @Doc("History update: disabled, saved, unchanged, storage_error or scope_unavailable") String ledger){}
    private static Observation unavailable(){return new Observation("scope_unavailable",0,0,0,0,List.of(),List.of(),List.of(),List.of(),"scope_unavailable");}
    @Fn("Inspect nearby approved workshop stock and workstations without opening or changing anything.")
    @Example("return workshop.survey.inspect()")
    @Note("The isolated owner can approve a bounded set of worksite cells. Hidden, inaccessible, locked, unloaded and unapproved contents are never read. Unknown is not empty. This never selects a recipe, moves, or transfers an item.")
    @Note("If the scope is unavailable or the report is partial, verify what you can using ordinary tools and do not claim there are no resources.")
    public static Observation inspect(ServerCall call){
        if (call.isReplay()) return unavailable();
        var body = call.her();
        var settings = authorized(body, Feature.MACHINES);
        if (settings == null) return unavailable();
        var observed = measure(body, settings);
        boolean complete = observed.visibleStock() + observed.visibleStations() > 0
                && observed.unknown() == 0 && observed.evidenceLimited() == 0
                && observed.stocks().stream().noneMatch(Policy.StockRow::truncated);
        var ledger = settings.ledgerEnabled() && WorkshopConfig.enabled(Feature.LEARNING) ? Ledger.recordSurvey(ledgerSession(body, settings), observed) : "disabled";
        return new Observation(complete ? "observed" : "partial", observed.visibleStock(), observed.visibleStations(),
                observed.unknown(), observed.evidenceLimited(), observed.stocks(), observed.items(),
                observed.stations(), observed.withheld(), ledger);
    }

    static Settings authorized(NumenPlayer body, Feature feature) {
        return body != null && WorkshopConfig.enabled(feature) ? authorized(body) : null;
    }

    static Settings authorized(NumenPlayer body) {
        if (body == null) return null;
        var level = body.serverLevel();
        var game = level.getServer();
        var owner = body.resolveOwnerPlayer();
        if (game.isDedicatedServer() || body.getOwnerUuid() == null || owner == null
                || owner.serverLevel() != level || !body.isAlive() || !owner.isAlive()) return null;
        var settings = readSettings(game);
        if (settings == null || !settings.owner().equals(body.getOwnerUuid())
                || !settings.owner().equals(owner.getUUID()) || !settings.companions().contains(body.getUUID())
                || !settings.dimension().equals(level.dimension().location().toString())) return null;
        return settings;
    }

    static Policy.Snapshot measure(NumenPlayer body, Settings settings) {
        return Policy.observe(cell(body.blockPosition()), settings.scope(),
                new View(body.serverLevel(), body, settings.scope().radius()));
    }

    static boolean layoutAnchorOutside(NumenPlayer body, Settings settings, LayoutPlanner.Site anchor) {
        return cell(body.blockPosition()).distance2(anchor.policyCell()) > (long) settings.scope().radius() * settings.scope().radius();
    }

    /** One approved, loaded, visible exact block; never enumerate other catalogued sites. */
    static boolean visibleStation(NumenPlayer body, Settings settings, Policy.Cell at, String block) {
        return settings.scope().approved().contains(new Policy.Site(at, Policy.Kind.STATION, block))
                && stationInSight(body, at, block, settings.scope().radius());
    }

    /** Geometry and interaction checks only. The caller must already have authority for this site. */
    static boolean stationInSight(NumenPlayer body, Policy.Cell at, String block, int radius) {
        if (cell(body.blockPosition()).distance2(at) > (long) radius * radius) return false;
        var view = new View(body.serverLevel(), body, radius);
        return view.loaded(at) && view.permitted(at) && view.visible(at) && block.equals(view.identity(at));
    }

    /** Exact current local slots, using the same chest lock and visibility rules as the survey. */
    static List<Policy.Stack> exactStock(NumenPlayer body, Settings settings, Policy.Cell at) {
        if (cell(body.blockPosition()).distance2(at) > (long) settings.scope().radius() * settings.scope().radius())
            return null;
        for (var site : settings.scope().approved()) {
            if (site.kind() != Policy.Kind.STOCK || !site.at().equals(at)) continue;
            var view = new View(body.serverLevel(), body, settings.scope().radius());
            if (!view.loaded(at) || !view.permitted(at) || !view.visible(at)
                    || !site.expectedBlock().equals(view.identity(at))
                    || view.approach(at) == Policy.Approach.UNKNOWN) return null;
            return view.stored(at);
        }
        return null;
    }

    /** Flint supplies already principal- and world-scoped hits, still unpaged and unaggregated. */
    static <T> List<T> visibleHistory(NumenPlayer body, List<T> hits, java.util.function.Function<T, Policy.Site> site) {
        var settings = authorized(body);
        if (settings == null) return List.of();
        // Run the live view again. Locked, no longer allowed or unloaded containers vanish here.
        return longlong.ledger.FlintVisibility.restrict(hits, site, measure(body, settings));
    }

    private static Settings readSettings(MinecraftServer game) {
        var root=game.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        var file=root.resolve(POLICY).toAbsolutePath().normalize();
        Path parent=file.getParent();
        if(!file.startsWith(root) || Files.isSymbolicLink(root) || Files.isSymbolicLink(parent) || Files.isSymbolicLink(file)
                || !Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)){
            return null;
        }
        Settings st=null;
        try {
            if(!parent.toRealPath().startsWith(root.toRealPath()))return null;
            BasicFileAttributes attrs=Files.readAttributes(file,BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
            if(!attrs.isRegularFile()||attrs.size()<2||attrs.size()>MAX_POLICY_BYTES)return null;
            byte[] data;try(var in=Files.newInputStream(file,StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS)){data=in.readNBytes(MAX_POLICY_BYTES+1);}
            if(data.length<2||data.length>MAX_POLICY_BYTES)return null;
            st=parse(new String(data,StandardCharsets.UTF_8));
        }catch(IOException|RuntimeException ignored){st=null;}
        return st;
    }
    static Settings parse(String s){
        var v=JsonParser.parseString(s).getAsJsonObject();
        if(!bool(v,"isolated_fixture")||!bool(v,"enabled"))return null;
        UUID owner=UUID.fromString(string(v,"owner"));
        String dimension=string(v,"dimension");
        if(!Policy.registryId(dimension))throw new IllegalArgumentException("dimension");
        var bots=v.getAsJsonArray("companions");
        if(bots==null||bots.isEmpty()||bots.size()>4)throw new IllegalArgumentException("companions");
        var selected=new HashSet<UUID>();for(JsonElement e:bots){selected.add(UUID.fromString(e.getAsString()));}
        var rows=v.getAsJsonArray("sites");
        if(rows==null||rows.size()>Policy.MAX_APPROVED)throw new IllegalArgumentException("sites");
        var approved=new ArrayList<Policy.Site>();
        for(var e:rows){
            var row=e.getAsJsonObject();
            int x=integer(row,"x"),y=integer(row,"y"),z=integer(row,"z");
            if(x < -29_999_984 || x > 29_999_984 || z < -29_999_984 || z > 29_999_984 || y < -2048 || y > 2047)
                throw new IllegalArgumentException("coordinate");
            String block=string(row,"block");
            Policy.Kind kind=Policy.Kind.valueOf(string(row,"kind").toUpperCase(Locale.ROOT));
            approved.add(new Policy.Site(new Policy.Cell(x,y,z),kind,block));
        }
        var base = new Settings(owner,Set.copyOf(selected),dimension,new Policy.Scope(integer(v,"radius"),approved),
                bool(v, "review_enabled"), bool(v, "roles_enabled"), bool(v, "bag_ledger_enabled"), bool(v,"ledger_enabled"), bool(v,"lift_enabled"), bool(v,"guard_enabled"), LayoutPreviewApi.parsePlots(v));
        var delivery = DeliveryOwnerBinding.parse(v,base);
        return delivery == null ? base : new Settings(base.owner(),base.companions(),base.dimension(),base.scope(),
                base.review(),base.roles(),base.bag(),base.ledgerEnabled(),base.fixtureLift(),base.fixtureGuard(),base.layoutPlots(),delivery);
    }
    private static int integer(JsonObject j,String k){
        var v=j.get(k).getAsJsonPrimitive();
        if(!v.isNumber())throw new IllegalArgumentException("numeric field");
        return v.getAsBigDecimal().intValueExact();
    }
    private static boolean bool(JsonObject j,String k){
        var p=j.get(k);return p instanceof JsonPrimitive a && a.isBoolean() && a.getAsBoolean();
    }
    private static String string(JsonObject j,String k){
        var p=j.get(k).getAsJsonPrimitive();
        if(!p.isString()||p.getAsString().length()>128)throw new IllegalArgumentException("string field");
        return p.getAsString();
    }
    private static Policy.Cell cell(BlockPos p){return new Policy.Cell(p.getX(),p.getY(),p.getZ());}
    private static BlockPos pos(Policy.Cell c){return new BlockPos(c.x(),c.y(),c.z());}

    /**
     * NeoForge/Minecraft 1.21.1 locked input: the private BaseContainerBlockEntity.lockKey
     * is metadata. Do not serialize inventory or call canOpen (sound/message side effects).
     * If names, modules or field type differ, deny every otherwise eligible stock read.
     */
    static final class LockMetadata {
        private static final Field FIELD=resolve();
        private static Field resolve(){
            try {
                var f=BaseContainerBlockEntity.class.getDeclaredField("lockKey");
                return f.getType()==LockCode.class && f.trySetAccessible() ? f : null;
            } catch (ReflectiveOperationException|RuntimeException unavailable) {
                return null;
            }
        }
        static boolean unlocked(BaseContainerBlockEntity container){
            if(FIELD==null)return false;
            try {
                return LockCode.NO_LOCK.equals(FIELD.get(container));
            } catch (IllegalAccessException|RuntimeException unavailable) {
                return false;
            }
        }
    }

    private static final class View implements Policy.ReadOnlyView {
        private final ServerLevel level;
        private final NumenPlayer body;
        private final ReadBoundary boundary;
        private final Policy.Cell origin;
        private final int radius;
        private Set<BlockPos> flat;
        private View(ServerLevel level,NumenPlayer body,int radius){
            this.level=level;this.body=body;this.radius=radius;this.boundary=new ReadBoundary(level);origin=cell(body.blockPosition());
        }
        @Override public boolean loaded(Policy.Cell c){return boundary.present(pos(c));}
        @Override public boolean permitted(Policy.Cell c){
            BlockPos p=pos(c);
            var owner=body.resolveOwnerPlayer();
            return owner!=null && owner.serverLevel()==level && level.getWorldBorder().isWithinBounds(p)
                    && level.mayInteract(owner,p) && level.mayInteract(body,p);
        }
        private boolean hasOutline(BlockPos target) {
            // Faces.point rejects an empty outline. Do not use the collision shape:
            // MineAI aims at the selection outline, and ReadBoundary must not load chunks.
            return boundary.present(target) && !boundary.getBlockState(target).getShape(boundary,target).isEmpty();
        }
        @Override public boolean visible(Policy.Cell c){
            BlockPos p=pos(c);
            if(!hasOutline(p))return false;
            var eye=body.getEyePosition();
            for(Vec3 at:Sight.faces(boundary,eye,p))if(Sight.trace(boundary,eye,at,p).clear(null))return true;
            return false;
        }
        @Override public String identity(Policy.Cell c){return BuiltInRegistries.BLOCK.getKey(boundary.getBlockState(pos(c)).getBlock()).toString();}
        @Override public List<Policy.Stack> stored(Policy.Cell c){
            BlockPos at=pos(c);
            BlockEntity be=boundary.present(at)?level.getBlockEntity(at):null;
            if(!(be!=null && (be.getClass()==ChestBlockEntity.class || be.getClass()==BarrelBlockEntity.class)))return null;
            var container=(RandomizableContainerBlockEntity)be;
            if(container.getLootTable()!=null || !LockMetadata.unlocked(container))return null;
            if(be.getClass()==ChestBlockEntity.class){
                var state=boundary.getBlockState(at);
                // Compound chests are unsupported: neither half may expose even local slots.
                if(!(state.getBlock() instanceof ChestBlock) || state.getValue(ChestBlock.TYPE)!=ChestType.SINGLE
                        || !boundary.present(at.above()) || ChestBlock.isChestBlockedAt(level, at))return null;
            }
            int n=container.getContainerSize();if(n<1||n>54)return null;
            var out=new ArrayList<Policy.Stack>();
            for(int i=0;i<n;i++){
                var st=container.getItem(i);
                if(!st.isEmpty())out.add(new Policy.Stack(BuiltInRegistries.ITEM.getKey(st.getItem()).toString(),st.getCount()));
            }
            return out;
        }
        @Override public Policy.Approach approach(Policy.Cell c){
            BlockPos target=pos(c);
            if(!hasOutline(target))return Policy.Approach.UNKNOWN;
            if(body.canInteractWithBlock(target,0.0) && seenFrom(body.getEyePosition(),target,body.blockInteractionRange()))
                return Policy.Approach.IN_REACH;
            if(flat==null)flat=flatCells();
            double range=Math.min(3.5,body.blockInteractionRange());
            for(var f:flat){
                Vec3 eye=new Vec3(f.getX()+.5,f.getY()+body.getEyeHeight(),f.getZ()+.5);
                if(eye.distanceToSqr(Vec3.atCenterOf(target))<=16 && seenFrom(eye,target,range))
                    return Policy.Approach.OBSERVED_FLAT_APPROACH;
            }
            return Policy.Approach.UNKNOWN;
        }
        private boolean seenFrom(Vec3 eye,BlockPos at,double reach){
            for(Direction side:Direction.values()){
                var t=Sight.use(boundary,eye,reach,at,side);
                if(t!=null&&t.clear(side))return true;
            }
            return false;
        }
        private Set<BlockPos> flatCells(){
            var found=new LinkedHashSet<BlockPos>();
            var next=new ArrayDeque<BlockPos>();
            BlockPos start=body.blockPosition();
            if(!standable(start))return found;
            next.add(start);found.add(start);
            while(!next.isEmpty()&&found.size()<MAX_BFS){
                BlockPos current=next.removeFirst();
                for(Direction d:Direction.Plane.HORIZONTAL){
                    BlockPos p=current.relative(d);
                    if(!found.contains(p)&&origin.distance2(cell(p))<=(long)radius*radius&&standable(p)){
                        found.add(p);next.add(p);if(found.size()>=MAX_BFS)break;
                    }
                }
            }
            return found;
        }
        private boolean standable(BlockPos p){
            if(!boundary.present(p)||!boundary.present(p.above())||!boundary.present(p.below()))return false;
            if(!boundary.getBlockState(p).isAir()||!boundary.getBlockState(p.above()).isAir())return false;
            return boundary.getBlockState(p.below()).isFaceSturdy(boundary,p.below(),Direction.UP);
        }
    }

    /** Layout-only world view. Vanilla/mod shapes and MineAI visibility get this same checked BlockGetter. */
    static final class LayoutView implements BlockGetter {
        private final ServerLevel level;
        private final NumenPlayer body;
        private final Settings settings;
        private final LayoutFence fence;

        LayoutView(NumenPlayer body, Settings settings, LayoutPlanner.Plot plot){
            this.body=body;this.settings=settings;this.level=body.serverLevel();
            var shared=new View(level,body,settings.scope().radius());
            var origin=cell(body.blockPosition());
            this.fence=new LayoutFence(plot, new LayoutFence.Permissions(){
                @Override public boolean local(LayoutPlanner.Site site){
                    return origin.distance2(site.policyCell())<=(long)settings.scope().radius()*settings.scope().radius()
                            && !level.isOutsideBuildHeight(pos(site.policyCell()));
                }
                @Override public boolean permitted(LayoutPlanner.Site site){return shared.permitted(site.policyCell());}
                @Override public boolean loaded(LayoutPlanner.Site site){return shared.loaded(site.policyCell());}
            });
        }

        private static LayoutPlanner.Site site(BlockPos p){return new LayoutPlanner.Site(p.getX(),p.getY(),p.getZ());}

        LayoutPlanner.Sample geometry(LayoutPlanner.Site site) {
            var access=fence.access(site);
            if(access!=LayoutPlanner.Access.SEEN)return LayoutPlanner.Sample.withheld(access);
            var p=pos(site.policyCell());
            var state=fence.guarded(()->getBlockState(p));
            if(state==null)return LayoutPlanner.Sample.withheld(LayoutPlanner.Access.OUTSIDE);
            // If a mod's floor shape needs a hidden neighbor, do not treat the opaque stand-in as actual evidence.
            var sturdy=fence.guarded(()->!state.isAir() && state.isFaceSturdy(this,p,Direction.UP));
            if(sturdy==null)return LayoutPlanner.Sample.withheld(LayoutPlanner.Access.OUTSIDE);
            return new LayoutPlanner.Sample(LayoutPlanner.Access.SEEN,state.isAir(),state.getFluidState().isEmpty(),sturdy,
                    BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
        }

        boolean visibleStation(LayoutPlanner.Site site, String expected){
            var c=site.policyCell();
            if(!settings.scope().approved().contains(new Policy.Site(c, Policy.Kind.STATION, expected))
                    || fence.access(site)!=LayoutPlanner.Access.SEEN)return false;
            var p=pos(c);
            var state=fence.guarded(()->getBlockState(p));
            if(state==null || !expected.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()))return false;
            var outline=fence.guarded(()->!state.getShape(this,p).isEmpty());
            if(!Boolean.TRUE.equals(outline))return false;
            var eye=body.getEyePosition();
            var faces=fence.guarded(()->Sight.faces(this,eye,p));
            if(faces==null)return false;
            for(var point:faces){
                var clear=fence.guarded(()->Sight.trace(this,eye,point,p).clear(null));
                if(Boolean.TRUE.equals(clear))return true;
            }
            return false;
        }

        boolean cellAllowed(LayoutPlanner.Site s){return fence.access(s)==LayoutPlanner.Access.SEEN;}

        boolean layoutCellVisibleThroughAir(LayoutPlanner.Site s) {
            return layoutCellVisibleThroughAir(s,null);
        }
        private boolean layoutCellVisibleThroughAir(LayoutPlanner.Site s,LayoutPlanner.Site avoid){
            if(!cellAllowed(s))return false;
            var p=pos(s.policyCell());
            var excluded=avoid==null?null:pos(avoid.policyCell());
            // Stop at the approved target cell without reading its contents or its multipart outline.
            var clear=fence.guarded(()->BlockGetter.traverseBlocks(body.getEyePosition(),Vec3.atCenterOf(p),p,
                    (target,pass)->pass.equals(target)?Boolean.TRUE:
                            pass.equals(excluded)?Boolean.FALSE:getBlockState(pass).isAir()?null:Boolean.FALSE,
                    target->Boolean.FALSE));
            return Boolean.TRUE.equals(clear);
        }

        BlockEntity approvedCableThroughAir(LayoutPlanner.Site s,LayoutPlanner.Site observedNeighbor,String expected,String exactClass){
            // CableBusBlock.getShape would seek the tile and potentially the arbitrary shapes of attachments.
            if(!settings.scope().approved().contains(new Policy.Site(s.policyCell(),Policy.Kind.STATION,expected))
                    || !layoutCellVisibleThroughAir(s,observedNeighbor))return null;
            var p=pos(s.policyCell());
            var state=fence.guarded(()->getBlockState(p));
            if(state==null || !expected.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString()))return null;
            return liveTile(s,exactClass);
        }

        BlockEntity approvedLiveTile(LayoutPlanner.Site site,String expectedBlock,String exactClass) {
            return visibleStation(site,expectedBlock)?liveTile(site,exactClass):null;
        }
        private BlockEntity liveTile(LayoutPlanner.Site site,String exactClass){
            var p=pos(site.policyCell());
            return fence.read(site, ()-> {
                var chunk=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
                if(chunk==null)return null;
                var tile=chunk.getBlockEntities().get(p); // never instantiate/unpack an absent entity
                return tile!=null && !tile.isRemoved() && exactClass.equals(tile.getClass().getName())?tile:null;
            }, ()->null);
        }
        @Override public BlockEntity getBlockEntity(BlockPos p){
            // Arbitrary shape callbacks never get block entity payloads, even through an approved geometry cell.
            fence.withhold();
            return null;
        }
        @Override public BlockState getBlockState(BlockPos p){
            return fence.read(site(p),()-> {
                var chunk=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
                return chunk==null?null:chunk.getBlockState(p);
            },()->Blocks.BARRIER.defaultBlockState());
        }
        @Override public FluidState getFluidState(BlockPos p) {
            return fence.read(site(p),()-> {
                var chunk=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
                return chunk==null?null:chunk.getFluidState(p);
            },()->Fluids.EMPTY.defaultFluidState());
        }
        @Override public int getHeight(){return level.getHeight();}
        @Override public int getMinBuildHeight(){return level.getMinBuildHeight();}
    }

    /** An unloaded cell is treated as solid, not opened or generated by sight/path checks. */
    private static final class ReadBoundary implements BlockGetter {
        private final ServerLevel level;
        private ReadBoundary(ServerLevel level){this.level=level;}
        boolean present(BlockPos p) {
            return !level.isOutsideBuildHeight(p)
                    && level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4) != null;
        }
        @Override public BlockEntity getBlockEntity(BlockPos p){return null;} // geometry never receives any block-entity payload
        @Override public BlockState getBlockState(BlockPos p){return present(p)?level.getBlockState(p):Blocks.BARRIER.defaultBlockState();}
        @Override public FluidState getFluidState(BlockPos p){return present(p)?level.getFluidState(p):Fluids.EMPTY.defaultFluidState();}
        @Override public int getHeight(){return level.getHeight();}
        @Override public int getMinBuildHeight(){return level.getMinBuildHeight();}
    }
}
