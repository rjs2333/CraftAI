package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import static longlong.learning.EnrichmentLocator.*;
import mekanism.common.recipe.MekanismRecipeType;
import mekanism.common.tile.machine.TileEntityEnrichmentChamber;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.SingleRecipeInput;

import java.util.Map;
import java.util.OptionalLong;

/** QA orchestration only. Two separate local Stores, one actual host scope and recipe sampler. */
public final class LocatorFixtureComparison {
    private static final ResourceLocation RECIPE=ResourceLocation.parse("mekanism:processing/iron/dust/from_ore");
    private final NumenPlayer body;
    private final Point a,b;
    private final MekanismEnrichmentHostBridge bridge;
    private final Store control=new Store(), automatic=new Store();
    private final Object originalResources,originalHolder;
    private final TileEntityEnrichmentChamber originalA,originalB;
    private long grant,reload;
    private long stockObservationCount,recipeObservationCount;

    public LocatorFixtureComparison(NumenPlayer body,BlockPos a,BlockPos b) {
        this.body=body; this.a=point(a); this.b=point(b);
        need(!this.a.equals(this.b));
        bridge=new MekanismEnrichmentHostBridge(body,new MekanismEnrichmentHostBridge.Epochs() {
            @Override public OptionalLong authorization(){return OptionalLong.of(grant);}
            @Override public OptionalLong reload(){return OptionalLong.of(reload);}
        });
        originalA=tile(this.a);
        originalB=tile(this.b);
        need(originalA!=originalB && powered(this.a) && !powered(this.b));
        originalResources=level().getServer().getResourceManager();
        originalHolder=bridge.withApprovedTile(this.a,ignored->{
            recipeObservationCount++;
            return level().getRecipeManager().byKey(RECIPE).orElseThrow().value();
        }).orElseThrow();
    }

    /** A visible authorized station set, not a world scan. Choose the single currently powered instance. */
    private Point findPrimary() {
        var policy=Observer.authorized(body);
        need(policy!=null && policy.bag());
        Point found=null;
        for (var allowed:policy.scope().approved()) {
            if (allowed.kind()!=Policy.Kind.STATION || !BLOCK.equals(allowed.expectedBlock())) continue;
            var c=allowed.at();
            Point at=new Point(c.x(),c.y(),c.z());
            if (!powered(at)) continue;
            need(found==null);
            found=at;
        }
        need(a.equals(found));
        return found;
    }

    public Map<String,Object> control(boolean second) {
        long before=bridge.samples();
        Session s=control.session(bridge.scope(),bridge);
        if (second) {
            var miss=s.recall(); // instrumented control only, not a normal task tool
            need(miss.status()==Status.NO_LOCATOR && miss.route()==null && bridge.samples()==before);
        }
        var read=s.read(findPrimary());
        verify(a,read,Items.IRON_ORE,Items.IRON_NUGGET);
        need(stock(a) && bridge.samples()==before+1);
        return result(2,before);
    }

    public Map<String,Object> automaticCold() {
        long before=bridge.samples();
        var read=automatic.automaticSession(bridge.scope(),bridge).read(findPrimary());
        verify(a,read,Items.IRON_ORE,Items.IRON_NUGGET);
        need(stock(a) && bridge.samples()==before+1);
        return result(2,before);
    }

    public Map<String,Object> automaticWarm() {
        long before=bridge.samples();
        need(!powered(b));
        var read=automatic.automaticSession(bridge.scope(),bridge).recall();
        verify(a,read,Items.IRON_ORE,Items.IRON_NUGGET);
        need(stock(a) && bridge.samples()==before+1);
        return result(1,before);
    }

    /** A remains a viable remembered target, but explicit B is currently unpowered. */
    public Map<String,Object> explicitOtherOff() {
        long before=bridge.samples();
        need(powered(a) && !powered(b) && tile(b)==originalB);
        var rejected=automatic.automaticSession(bridge.scope(),bridge).read(b);
        need(rejected.status()==Status.NO_VIABLE_ROUTE && rejected.route()==null && bridge.samples()==before);
        return result(1,before);
    }

    /** Only B is powered. The explicit B call may replace the note, never answer from A. */
    public Map<String,Object> explicitOtherOn() {
        long before=bridge.samples();
        need(!powered(a) && powered(b) && tile(b)==originalB);
        var read=automatic.automaticSession(bridge.scope(),bridge).read(b);
        verify(b,read,Items.IRON_ORE,Items.IRON_NUGGET);
        need(stock(b) && bridge.samples()==before+1);
        return result(1,before);
    }

    public Map<String,Object> changed() {
        need(level().getServer().getResourceManager()!=originalResources);
        reload++;
        need(tile(a)==originalA && tile(b)==originalB);
        var holder=bridge.withApprovedTile(b,ignored->{
            recipeObservationCount++;
            return level().getRecipeManager().byKey(RECIPE).orElseThrow().value();
        }).orElseThrow();
        need(holder!=originalHolder && !powered(a) && powered(b));
        long before=bridge.samples();
        verify(b,automatic.automaticSession(bridge.scope(),bridge).recall(),Items.IRON_NUGGET,Items.IRON_ORE);
        need(stock(b) && bridge.samples()==before+1);
        return result(1,before);
    }

    public Map<String,Object> afterRebuild() {
        need(tile(b)!=originalB && powered(b));
        long before=bridge.samples();
        Session restarted=automatic.automaticSession(bridge.scope(),bridge);
        var rejected=restarted.recall();
        need(rejected.status()==Status.NO_LOCATOR && rejected.route()==null && bridge.samples()==before);
        verify(b,restarted.read(b),Items.IRON_NUGGET,Items.IRON_ORE);
        need(stock(b) && bridge.samples()==before+1);
        var r=new java.util.HashMap<>(result(2,before));
        r.put("old_locator_samples",0);
        return r;
    }

    public Map<String,Object> revoked() {
        need(Observer.authorized(body)==null && body.isAlive() && body.resolveOwnerPlayer()!=null);
        grant++;
        long before=bridge.samples(), bagBefore=stockObservationCount, checkBefore=recipeObservationCount;
        var direct=automatic.automaticSession(bridge.scope(),bridge).read(b);
        var recall=automatic.automaticSession(bridge.scope(),bridge).recall();
        var noRecipe=bridge.withApprovedTile(b,tile->{throw new AssertionError("denied recipe probe");});
        need(!stock(b) && noRecipe.isEmpty() && direct.status()==Status.NOT_AVAILABLE && recall.status()==Status.NOT_AVAILABLE
                && direct.route()==null && recall.route()==null && bridge.samples()==before
                && stockObservationCount==bagBefore && recipeObservationCount==checkBefore);
        var r=new java.util.HashMap<>(result(2,before));
        r.put("stock_reads_after_revoke",0);
        r.put("comparator_reads_after_revoke",0);
        return r;
    }

    private Map<String,Object> result(int visible,long before) {
        return Map.of("visible_steps",visible,"new_native_samples",bridge.samples()-before,
                      "native_samples",bridge.samples(),"registration_calls",0);
    }
    private void verify(Point at,Reply receipt,Item expected,Item unexpected) {
        need(receipt.status()==Status.READ_CURRENT && receipt.observation()!=null
                && bridge.withApprovedTile(at,tile->{
            recipeObservationCount++;
            var manager=level().getRecipeManager();
            var yes=new ItemStack(expected);
            var no=new ItemStack(unexpected);
            var positives=manager.getRecipesFor(MekanismRecipeType.ENRICHING.getRecipeType(),new SingleRecipeInput(yes),level())
                    .stream().filter(h->TARGET.equals(id(h.value().getOutput(yes)))).toList();
            need(positives.size()==1 && positives.getFirst().id().equals(RECIPE));
            var recipe=positives.getFirst().value();
            need(recipe.getInput().getNeededAmount(yes)==1 && recipe.getOutput(yes).getCount()==2
                    && manager.getRecipesFor(MekanismRecipeType.ENRICHING.getRecipeType(),new SingleRecipeInput(no),level())
                    .stream().noneMatch(h->TARGET.equals(id(h.value().getOutput(no)))));
            return receipt.route().equals(new Route(RECIPE.toString(),id(yes),1,TARGET,2));
        }).orElse(false));
    }
    private net.minecraft.server.level.ServerLevel level() { return body.serverLevel(); }
    private TileEntityEnrichmentChamber tile(Point at) {
        return bridge.withApprovedTile(at,x->x).orElseThrow();
    }
    private boolean powered(Point at) {
        return bridge.withApprovedTile(at,t->t.getEnergyContainer()!=null && t.getEnergyContainer().getEnergy()>0).orElse(false);
    }
    private boolean stock(Point at) {
        return bridge.withApprovedTile(at,t->{
            stockObservationCount++;
            var bag=body.getInventory();
            return bag.countItem(Items.IRON_ORE)==1 && bag.countItem(Items.IRON_NUGGET)==1
                   && bag.countItem(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(ResourceLocation.parse(TARGET)))==0;
        }).orElse(false);
    }
    private static Point point(BlockPos p){return new Point(p.getX(),p.getY(),p.getZ());}
    private static String id(ItemStack stack){
        return net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }
    private static void need(boolean ok){if(!ok)throw new IllegalStateException("isolated_auto_locator_comparison");}
}
