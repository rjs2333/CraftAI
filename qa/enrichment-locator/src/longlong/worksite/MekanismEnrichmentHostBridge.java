package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import longlong.learning.EnrichmentLocator;
import static longlong.learning.EnrichmentLocator.*;
import mekanism.api.security.IBlockSecurityUtils;
import mekanism.common.inventory.slot.InputInventorySlot;
import mekanism.common.inventory.slot.OutputInventorySlot;
import mekanism.common.recipe.MekanismRecipeType;
import mekanism.common.tile.machine.TileEntityEnrichmentChamber;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.neoforged.fml.ModList;

import java.lang.ref.WeakReference;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** QA overlay only, in the same CraftAI artifact and package as Observer. No Lua registration. */
public final class MekanismEnrichmentHostBridge implements EnrichmentLocator.Bridge {
    public enum Provenance { READY, AUTHORITY_EPOCH_UNKNOWN, RELOAD_EPOCH_UNKNOWN, UNAVAILABLE }
    private static final int LIMIT=32;
    private final ServerLevel level;
    private final NumenPlayer companion;
    private final Scope scope;
    private final Epochs epochs;
    private final LocatorOwnerInput.NativePermit ownerPermit;
    private final EnrichmentLocator.Store book;
    private final Map<Point,PlacementRef> placements=new HashMap<>();
    private long lastGrant=-1, lastReload=-1, samples=0;
    private Object resources, manager;
    private Provenance provenance=Provenance.UNAVAILABLE;

    /** Installed by the trusted host, not Lua. Unknown must not be coerced to zero.
     * Authorization: native grant observer/fixture with tracked policy transitions.
     * Reload: epoch backed by confirmed logical-server resource publication; not a guessed timer.
     */
    public interface Epochs {
        OptionalLong authorization();
        OptionalLong reload();
    }

    private record PlacementRef(Placement placement, WeakReference<TileEntityEnrichmentChamber> entity) {}
    private record NativeSite(Site site, TileEntityEnrichmentChamber tile) {}
    private record Candidate(Route route, int count) {}
    private record Allowed(Grant grant, Observer.Settings policy) {}
    private record Published(Object resources,Object recipes) {}

    static final class Gate {
        private Gate() {}
        static boolean both(UUID owner,UUID companion,Predicate<UUID> nativeAccess) {
            return owner!=null && companion!=null && !owner.equals(companion)
                    && nativeAccess.test(owner) && nativeAccess.test(companion);
        }
        static <T> Optional<T> afterEpoch(OptionalLong epoch,long previous,Supplier<T> grabReferences) {
            if (epoch==null || epoch.isEmpty() || epoch.getAsLong()<0 || epoch.getAsLong()<previous)
                return Optional.empty();
            return Optional.ofNullable(grabReferences.get());
        }
        static <T,R> Optional<R> after(Optional<T> approved,Function<T,R> read) {
            return approved.map(read);
        }
    }

    public MekanismEnrichmentHostBridge(NumenPlayer companion, Epochs epochs) { this(companion,epochs,null); }

    static MekanismEnrichmentHostBridge fromOwner(LocatorOwnerInput.NativePermit permit) {
        Objects.requireNonNull(permit);
        return new MekanismEnrichmentHostBridge(permit.body(),new Epochs(){
            @Override public OptionalLong authorization(){ return permit.authority(); }
            @Override public OptionalLong reload(){ return permit.publication(); }
        },permit);
    }

    private MekanismEnrichmentHostBridge(NumenPlayer companion, Epochs epochs,LocatorOwnerInput.NativePermit ownerPermit) {
        this.ownerPermit=ownerPermit;
        this.companion=Objects.requireNonNull(companion);
        this.level=companion.serverLevel();
        this.epochs=Objects.requireNonNull(epochs);
        if (level==null || !level.getServer().isSameThread() || companion.getOwnerUuid()==null
                || ModList.get().getModContainerById("mekanism")
                   .map(x->x.getModInfo().getVersion().toString()).filter("10.7.19"::equals).isEmpty()) {
            throw new IllegalArgumentException("unsupported native locator scope");
        }
        scope=new Scope(UUID.randomUUID(),level.dimension().location().toString(),companion.getOwnerUuid(),companion.getUUID());
        book=new EnrichmentLocator.Store();
    }

    public Scope scope() { return scope; }
    public EnrichmentLocator.Session session() { return book.session(scope,this); }
    /** Optional local-host workflow only. No public MineAI/Lua endpoint is registered here. */
    public EnrichmentLocator.Session automaticSession() { return book.automaticSession(scope,this); }
    /** A real local host must both enable startup registration and bind this currently authorized body.
     * Hold the returned lease on the logical server and close it on world/companion shutdown.
     */
    public AutoCloseable enableLua(Duration lifetime) {
        requireThread();
        if (!EnrichmentLocatorLua.enabled()) throw new IllegalStateException("locator_lua_host_unavailable");
        var installed=authorize(scope).orElseThrow(()->new IllegalStateException("locator_lua_host_unavailable"));
        // Each opt-in is a fresh position-only store. Expired or revoked leases can never resurrect a note.
        var local=new EnrichmentLocator.Store();
        if (ownerPermit!=null) return EnrichmentLocatorLua.installOwner(ownerPermit,lifetime,
                ()->local.automaticSession(scope,this));
        return EnrichmentLocatorLua.install(companion,lifetime,
                ()->authorize(scope).filter(installed::equals).isPresent(),
                ()->local.automaticSession(scope,this));
    }
    public long samples() { requireThread(); return samples; }
    public Provenance provenance() { requireThread(); return provenance; }

    @Override public Optional<Grant> authorize(Scope wanted) {
        var allowed=allowed(wanted);
        return allowed==null?Optional.empty():Optional.of(allowed.grant);
    }

    @Override public Optional<Site> approvedSite(Grant grant,Point at) {
        var allowed=allowed(grant.scope());
        if (allowed==null || !grant.equals(allowed.grant)) return Optional.empty();
        var site=site(allowed,at);
        return site==null?Optional.empty():Optional.of(site.site);
    }

    /** QA-only independent comparators use exactly the same native permission/identity path. */
    <R> Optional<R> withApprovedTile(Point at,Function<TileEntityEnrichmentChamber,R> read) {
        var fresh=allowed(scope);
        return Gate.after(Optional.ofNullable(fresh==null?null:site(fresh,at)),v->read.apply(v.tile));
    }

    @Override public Optional<NativeRead> readOnce(Grant grant,Site expected) {
        var allowed=allowed(grant.scope());
        if (allowed==null || !grant.equals(allowed.grant)) return Optional.empty();
        var current=site(allowed,expected.placement().at());
        if (current==null || !expected.equals(current.site) || samples==Long.MAX_VALUE) return Optional.empty();
        var tile=current.tile;
        if (tile.getEnergyContainer()==null || tile.getEnergyContainer().getEnergy()<=0) return Optional.empty();
        var slots=tile.getInventorySlots(null);
        var inputs=slots.stream().filter(InputInventorySlot.class::isInstance).toList();
        var outputs=slots.stream().filter(OutputInventorySlot.class::isInstance).toList();
        if (inputs.size()!=1 || outputs.size()!=1 || !inputs.getFirst().getStack().isEmpty()
                || !outputs.getFirst().getStack().isEmpty()) return Optional.empty();

        // Fixed scope of this first seam: main inventory, tested iron ore/nugget only.
        // Never manufacture a sample or combine stacks with differing components.
        var byItem=new HashMap<String,ItemStack>();
        for (int i=0;i<36;i++) {
            var stack=companion.getInventory().getItem(i);
            if (!stack.is(Items.IRON_ORE) && !stack.is(Items.IRON_NUGGET)) continue;
            String id=id(stack);
            var prior=byItem.get(id);
            if (prior!=null && !ItemStack.isSameItemSameComponents(prior,stack)) return Optional.empty();
            if (prior==null || prior.getCount()<stack.getCount()) byItem.put(id,stack.copy());
        }
        if (byItem.isEmpty()) return Optional.empty();
        var recipes=level.getRecipeManager();
        Candidate route=null;
        boolean ambiguous=false;
        for (var stack:byItem.values()) {
            var matches=recipes.getRecipesFor(MekanismRecipeType.ENRICHING.getRecipeType(),
                    new SingleRecipeInput(stack),level);
            for (var holder:matches) {
                var r=holder.value();
                var result=r.getOutput(stack);
                if (result.isEmpty() || !TARGET.equals(id(result))) continue;
                var live=recipes.byKey(holder.id()).orElse(null);
                long count=r.getInput().getNeededAmount(stack);
                if (live==null || live.value()!=r || count<1 || count>Integer.MAX_VALUE || route!=null) {
                    ambiguous=true;
                    continue;
                }
                route=new Candidate(new Route(holder.id().toString(),id(stack),(int)count,TARGET,result.getCount()),
                        stack.getCount());
            }
        }
        // Count only after bounded actual RecipeManager reads. Denial/unknown never reaches this point.
        long sequence=++samples;
        if (ambiguous || route==null) return Optional.empty();
        return Optional.of(new NativeRead(current.site,sequence,route.route,true,true,route.count));
    }

    private Allowed allowed(Scope wanted) {
        if (!level.getServer().isSameThread()) return null;
        provenance=Provenance.UNAVAILABLE;
        if (!scope.equals(wanted) || companion.serverLevel()!=level || companion.isRemoved()
                || level.getServer().getPlayerList().getPlayer(companion.getUUID())!=companion) return null;
        var policy=ownerPermit==null?Observer.authorized(companion):null;
        var owner=companion.resolveOwnerPlayer();
        if ((ownerPermit==null && (policy==null || !policy.bag())) || owner==null || owner.serverLevel()!=level
                || level.getServer().getPlayerList().getPlayer(owner.getUUID())!=owner) return null;
        var grantEpoch=epochs.authorization();
        if (grantEpoch==null || grantEpoch.isEmpty() || grantEpoch.getAsLong()<0 || grantEpoch.getAsLong()<lastGrant) {
            provenance=Provenance.AUTHORITY_EPOCH_UNKNOWN;
            return null;
        }
        var recipeEpoch=epochs.reload();
        var published=Gate.afterEpoch(recipeEpoch,lastReload,
                ()->new Published(level.getServer().getResourceManager(),level.getRecipeManager())).orElse(null);
        if (published==null || published.resources==null || published.recipes==null || (resources!=null
                && ((resources!=published.resources || manager!=published.recipes)!=(recipeEpoch.getAsLong()>lastReload)))) {
            provenance=Provenance.RELOAD_EPOCH_UNKNOWN;
            return null;
        }
        resources=published.resources;
        manager=published.recipes;
        lastReload=recipeEpoch.getAsLong();
        lastGrant=grantEpoch.getAsLong();
        provenance=Provenance.READY;
        return new Allowed(new Grant(scope,lastGrant),policy);
    }

    private NativeSite site(Allowed allowed,Point at) {
        var p=new BlockPos(at.x(),at.y(),at.z());
        if (!(ownerPermit!=null?ownerPermit.approved(p)
                :Observer.visibleStation(companion,allowed.policy,new Policy.Cell(at.x(),at.y(),at.z()),BLOCK))) {
            placements.remove(at);
            return null;
        }
        if (!(level.getBlockEntity(p) instanceof TileEntityEnrichmentChamber tile) || tile.isRemoved()
                || tile.getLevel()!=level || !p.equals(tile.getBlockPos())) {
            placements.remove(at);
            return null;
        }
        var owner=companion.resolveOwnerPlayer();
        var state=level.getBlockState(p);
        if (owner==null || !Gate.both(owner.getUUID(),companion.getUUID(),
                (UUID id)->IBlockSecurityUtils.INSTANCE.canAccess(id,level,p,state,tile))) {
            placements.remove(at);
            return null;
        }
        var tracked=placements.get(at);
        if (tracked==null || tracked.entity.get()!=tile) {
            if (tracked==null && placements.size()>=LIMIT) return null;
            tracked=new PlacementRef(new Placement(at,UUID.randomUUID(),BLOCK),new WeakReference<>(tile));
            placements.put(at,tracked);
        }
        return new NativeSite(new Site(tracked.placement,level.getGameTime(),lastReload),tile);
    }

    private void requireThread() {
        if (!level.getServer().isSameThread()) throw new IllegalStateException("native locator thread");
    }
    private static String id(ItemStack stack) { return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(); }
}
