package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import longlong.learning.EnrichmentLocator;
import static longlong.learning.EnrichmentLocator.*;
import mekanism.common.recipe.MekanismRecipeType;
import mekanism.common.tile.machine.TileEntityEnrichmentChamber;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.SingleRecipeInput;

import java.util.OptionalLong;

/** Optional delegate for an existing one-world server post-tick witness. No writes or automatic registration. */
public final class EnrichmentLocatorNativeCheck {
    private static final ResourceLocation RECIPE=ResourceLocation.parse("mekanism:processing/iron/dust/from_ore");
    private final ServerLevel level;
    private final NumenPlayer body;
    private final Point point;
    private final Object originalResources;
    private final Object originalHolder;
    private final TileEntityEnrichmentChamber originalMachine;
    private TileEntityEnrichmentChamber lastWitnessedMachine;
    private final ControlledEpochs epochs=new ControlledEpochs();
    private final MekanismEnrichmentHostBridge bridge;
    private final EnrichmentLocator.Session first, revisit;
    private long stageTick;
    private int stage;
    private int stockReads;
    private int recipeChecks;
    private boolean rebuildChecked;

    /** This witness alone owns the known transitions. Not a substitute for a formal authorization listener. */
    private static final class ControlledEpochs implements MekanismEnrichmentHostBridge.Epochs {
        long authority=0, recipe=0;
        @Override public OptionalLong authorization() { return OptionalLong.of(authority); }
        @Override public OptionalLong reload() { return OptionalLong.of(recipe); }
    }

    public EnrichmentLocatorNativeCheck(NumenPlayer body,BlockPos at) {
        this.body=body;
        level=body.serverLevel();
        point=new Point(at.getX(),at.getY(),at.getZ());
        need(level.getServer().isSameThread());
        bridge=new MekanismEnrichmentHostBridge(body,epochs);
        var baseline=baseline();
        originalResources=baseline.resources;
        originalHolder=baseline.holder;
        originalMachine=baseline.tile;
        lastWitnessedMachine=baseline.tile;
        first=bridge.session();
        revisit=bridge.session();
    }

    public void coldAndExplicitRegister() {
        sameStage(0);
        stock();
        var unknown=new MekanismEnrichmentHostBridge(body,new MekanismEnrichmentHostBridge.Epochs() {
            @Override public OptionalLong authorization() { return OptionalLong.empty(); }
            @Override public OptionalLong reload() { return OptionalLong.empty(); }
        });
        need(unknown.session().read(point).status()==Status.NOT_AVAILABLE && unknown.samples()==0
                && unknown.provenance()==MekanismEnrichmentHostBridge.Provenance.AUTHORITY_EPOCH_UNKNOWN);
        var reloadUnknown=new MekanismEnrichmentHostBridge(body,new MekanismEnrichmentHostBridge.Epochs() {
            @Override public OptionalLong authorization() { return OptionalLong.of(0); }
            @Override public OptionalLong reload() { return OptionalLong.empty(); }
        });
        need(reloadUnknown.session().read(point).status()==Status.NOT_AVAILABLE && reloadUnknown.samples()==0
                && reloadUnknown.provenance()==MekanismEnrichmentHostBridge.Provenance.RELOAD_EPOCH_UNKNOWN);
        need(first.recall().status()==Status.NO_LOCATOR && bridge.samples()==0);
        var read=first.read(point);
        verify(read,Items.IRON_ORE,Items.IRON_NUGGET);
        need(revisit.recall().status()==Status.NO_LOCATOR && bridge.samples()==1);
        need(first.remember(read.observation()).status()==Status.LOCATOR_SAVED && bridge.samples()==1);
        stock();
        next();
    }

    public void warm() {
        sameStage(1);
        var current=baseline();
        need(current.tile==originalMachine && current.resources==originalResources && current.holder==originalHolder);
        verify(revisit.recall(),Items.IRON_ORE,Items.IRON_NUGGET);
        need(bridge.samples()==2);
        stock();
        next();
    }

    /** Normal scheduled path; observes confirmed publication before any attempt to recall. */
    public void afterConfirmedReload() {
        sameStage(2);
        // Resource publication identity is metadata; only look up the recipe holder after the native gate.
        need(level.getServer().getResourceManager()!=originalResources);
        epochs.recipe++;
        var current=baseline();
        need(current.tile==originalMachine && current.resources!=originalResources && current.holder!=originalHolder);
        verify(revisit.recall(),Items.IRON_NUGGET,Items.IRON_ORE);
        need(bridge.samples()==3);
        stock();
        next();
    }

    /** Optional after real same-position replacement by the surrounding fixture; no replacement here. */
    public void afterSameCellReplacement() {
        sameStage(3);
        var approved=bridge.withApprovedTile(point,tile->tile).orElseThrow();
        need(approved!=originalMachine);
        lastWitnessedMachine=approved;
        need(revisit.recall().status()==Status.NO_LOCATOR && bridge.samples()==3);
        var current=revisit.read(point);
        verify(current,Items.IRON_NUGGET,Items.IRON_ORE);
        need(revisit.remember(current.observation()).status()==Status.LOCATOR_SAVED && bridge.samples()==4);
        rebuildChecked=true;
        stock();
        next();
    }

    /** Invoke after changing actual Observer policy; the deny is real, not an injected reply. */
    public void revoked() {
        need(stage==3 || stage==4);
        sameStage(stage);
        var owner=body.resolveOwnerPlayer();
        need(owner!=null && owner.isAlive() && owner.serverLevel()==level && body.isAlive()
                && !lastWitnessedMachine.isRemoved() && Observer.authorized(body)==null);
        epochs.authority++;
        int priorStockReads=stockReads, priorRecipeChecks=recipeChecks;
        var observerProbe=bridge.withApprovedTile(point,tile->{throw new AssertionError("denied native comparator ran");});
        need(observerProbe.isEmpty() && !observeStock()
                && revisit.recall().status()==Status.NOT_AVAILABLE && first.read(point).status()==Status.NOT_AVAILABLE
                && stockReads==priorStockReads && recipeChecks==priorRecipeChecks
                && bridge.samples()==(rebuildChecked?4:3));
        stage=5;
    }

    public boolean complete() { return stage==5; }
    public long freshReads() { return bridge.samples(); }
    public boolean rebuildChecked() { return rebuildChecked; }

    private void verify(Reply got,Item selected,Item notSelected) {
        need(got.status()==Status.READ_CURRENT && got.observation()!=null && got.route()!=null);
        need(bridge.withApprovedTile(point,tile->{ verifyNative(got,selected,notSelected); return true; }).orElse(false));
    }

    private void verifyNative(Reply got,Item selected,Item notSelected) {
        recipeChecks++;
        var recipes=level.getRecipeManager();
        var sample=new ItemStack(selected);
        var matches=recipes.getRecipesFor(MekanismRecipeType.ENRICHING.getRecipeType(),new SingleRecipeInput(sample),level)
                .stream().filter(h->TARGET.equals(id(h.value().getOutput(sample)))).toList();
        need(matches.size()==1 && matches.getFirst().id().equals(RECIPE));
        var holder=matches.getFirst();
        var negative=new ItemStack(notSelected);
        need(recipes.getRecipesFor(MekanismRecipeType.ENRICHING.getRecipeType(),new SingleRecipeInput(negative),level)
                .stream().noneMatch(h->TARGET.equals(id(h.value().getOutput(negative)))));
        long consume=holder.value().getInput().getNeededAmount(sample);
        int result=holder.value().getOutput(sample).getCount();
        need(consume==1 && result==2 && got.route().equals(new Route(RECIPE.toString(),id(sample),1,TARGET,2)));
    }

    private record Baseline(TileEntityEnrichmentChamber tile,Object resources,Object holder) {}
    private Baseline baseline() {
        return bridge.withApprovedTile(point,tile->{
            recipeChecks++;
            return new Baseline(tile,level.getServer().getResourceManager(),
                    level.getRecipeManager().byKey(RECIPE).orElseThrow().value());
        }).orElseThrow(()->new IllegalStateException("native_locator_baseline_withheld"));
    }

    private void stock() { need(observeStock()); }

    /** No scope, bag or site result from a previous stage is sufficient to reach this read. */
    private boolean observeStock() {
        return bridge.withApprovedTile(point,tile->{
            stockReads++;
            var bag=body.getInventory(); // current inventory of the same verified final NumenPlayer
            return bag.countItem(Items.IRON_ORE)==1 && bag.countItem(Items.IRON_NUGGET)==1
                    && bag.countItem(BuiltInRegistries.ITEM.get(ResourceLocation.parse(TARGET)))==0;
        }).orElse(false);
    }

    private void sameStage(int expected) {
        need(level.getServer().isSameThread() && body.serverLevel()==level && stage==expected
                && (stage==0 || level.getGameTime()>stageTick));
    }

    private void next() { stage++; stageTick=level.getGameTime(); }
    private static String id(ItemStack stack) { return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(); }
    private static void need(boolean passed) { if (!passed) throw new IllegalStateException("native_enrichment_locator_contract"); }
}
