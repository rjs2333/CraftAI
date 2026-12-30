package ourscraft.trial;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import ourscraft.trial.StarAltarQaMaterials.Route;
import static ourscraft.trial.StarAltarQaMaterials.*;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** Full ATM10 only. Each star in the bag must have been extracted from this controller's real output hatch. */
final class StarAltarStage implements Stage {
    private enum Phase { MATERIALS, ASSEMBLE, FORMING, UNPOWERED, STARTING, PAUSED, RUNNING, COLLECT, HELD }

    private Phase phase = Phase.MATERIALS;
    private List<ItemStack> original;
    private Vec3 start;
    private List<Route> routes;
    private final List<ItemStack> produced = new ArrayList<>();
    private StarAltarQaMachine machine;
    private StarAltarQaJournal journal;
    private ItemStack held;
    private int since, batch, loaded;
    private long supplied;

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        try {
            return advance(player, origin, tick);
        } catch (Exception | AssertionError | LinkageError failure) {
            var cause = failure instanceof InvocationTargetException wrapped ? wrapped.getCause() : failure;
            log("starsaltar FAILED phase=" + phase + " tick=" + tick + " batch=" + batch
                    + " completed=" + produced.size() + " supplied=" + supplied + " cause=" + cause);
            if (machine != null) {
                try {
                    log("starsaltar diagnostic " + machine.status());
                    if (!machine.formed()) log("starsaltar template " + machine.shapeDiagnostic());
                } catch (ReflectiveOperationException | RuntimeException | LinkageError diagnostic) {
                    log("starsaltar diagnostic unavailable " + diagnostic);
                }
            }
            restore(player);
            throw new IllegalStateException("starsaltar " + phase + " failed", cause);
        }
    }

    private boolean advance(ServerPlayer player, BlockPos origin, int tick) throws ReflectiveOperationException {
        int age = tick - since;
        switch (phase) {
            case MATERIALS -> {
                original = player.getInventory().items.stream().map(ItemStack::copy).toList();
                start = player.position();
                routes = discover(player);
                journal = new StarAltarQaJournal(player);
                journal.hidden("fresh");
                journal.firsts("fresh", false, false, false);
                testBags(player, routes);
                phase = Phase.ASSEMBLE;
            }
            case ASSEMBLE -> {
                machine = new StarAltarQaMachine(player, origin);
                phase = Phase.FORMING;
                since = tick;
            }
            case FORMING -> {
                if (!machine.formed()) {
                    if (age == 20 || age == 100) log("starsaltar waiting for MI link " + machine.status());
                    check(age < 200, "controller did not validate its template");
                    return false;
                }
                machine.verifyLinksAndUpgrade(routes.stream().mapToInt(Route::eu).max().orElseThrow());
                load(tick);
            }
            case UNPOWERED -> {
                var route = current(player);
                check(machine.inputCount() == loaded && machine.outputCount(route) == 0 && machine.stored() == 0,
                        "items moved before power");
                if (age < 12) return false;
                supplied = machine.charge(Math.min(route.eu(), route.total() - 1));
                check(supplied > 0, "energy hatch refused initial pulse");
                log("starsaltar first pulse route=" + route.id() + " tick=" + tick + " EU=" + supplied);
                phase = Phase.STARTING;
                since = tick;
            }
            case STARTING -> {
                var route = current(player);
                check(machine.outputCount(route) == 0, "output appeared without enough energy");
                if (machine.stored() != 0) {
                    if (age == 20 || age == 100) log("starsaltar waiting for start " + machine.status());
                    check(age < 200, "MI did not accept the loaded inputs and first pulse");
                    return false;
                }
                log("starsaltar started tick=" + tick + " " + machine.status());
                check(machine.inputCount() == 0, "MI did not consume the actual inputs");
                machine.checkProgress(route, supplied, "started");
                // The first real production is deliberately unwatched. Begin the second via the
                // advertised journal action while MI still has only the first pulse of energy.
                if (batch == 1) journal.begin(machine.aim());
                phase = Phase.PAUSED;
                since = tick;
            }
            case PAUSED -> {
                var route = current(player);
                check(machine.outputCount(route) == 0 && machine.inputCount() == 0 && machine.stored() == 0,
                        "unexpected transfer during power cut");
                if (age < 20) return false;
                log("starsaltar no-power plateau tick=" + tick + " " + machine.status());
                machine.checkProgress(route, supplied, "paused");
                if (batch == 1) journal.state(machine.aim(), "power", true);
                phase = Phase.RUNNING;
                since = tick;
            }
            case RUNNING -> {
                var route = current(player);
                int count = machine.outputCount(route);
                if (count == 0) {
                    check(age < 900, "no real output after power was restored");
                    if (supplied < route.total()) supplied += machine.charge(route.total() - supplied);
                    if (age == 10) {
                        long spent = supplied - machine.stored();
                        check(spent > route.eu(), "MI did not resume after the power cut");
                        machine.checkProgress(route, spent, "resumed");
                        if (batch == 1) {
                            journal.state(machine.aim(), "running", true);
                            journal.firsts("still-running", true, false, false);
                        }
                    }
                    if (age == 1 || age % 100 == 0) log("starsaltar running tick=" + tick
                            + " deliveredEU=" + supplied + " " + machine.status());
                    return false;
                }
                log("starsaltar output tick=" + tick + " route=" + route.id() + " units=" + count
                        + " deliveredEU=" + supplied + " " + machine.status());
                check(count == route.output().getCount() && machine.inputCount() == 0 && machine.stored() == 0
                        && supplied == route.total(), "batch material, energy or output delta");
                machine.compareAim("output", true, "", 0, 0, count);
                phase = Phase.COLLECT;
                since = tick;
            }
            case COLLECT -> {
                var route = current(player);
                if (age < 5) return false;
                check(player.getInventory().items.stream().allMatch(ItemStack::isEmpty), "unexpected bag ingress");
                journal.state(machine.aim(), batch == 0 ? "idle" : "done", false);
                journal.firsts("before-take-" + batch, batch == 1, batch == 1, batch == 1);
                held = machine.take(route);
                player.getInventory().setItem(0, held);
                check(ItemStack.matches(player.getInventory().getItem(0), route.output()),
                        "extracted star did not reach the main inventory");
                verify(player, "only-real-output", null, "");
                machine.compareAim("collected", true, "", 0, 0, 0);
                phase = Phase.HELD;
                since = tick;
            }
            case HELD -> {
                var route = current(player);
                check(machine.inputCount() == 0 && machine.outputCount(route) == 0 && machine.stored() == 0
                        && ItemStack.matches(player.getInventory().getItem(0), route.output()), "unstable output custody");
                // StarEvents samples the real bag every ten server ticks. Leave the star there
                // across two samples so a carry event cannot be confused with a transient fixture.
                if (age < 21) return false;
                journal.firsts("holding-" + batch, true, batch == 1, batch == 0);
                journal.hidden("holding-" + batch);
                collect(player);
                log("starsaltar BATCH PASS id=" + route.id() + " consumed=" + loaded
                        + " EU=" + supplied + " extracted=" + route.output().getCount() + " held-only=not-ready");
                if (++batch < routes.size()) {
                    load(tick);
                    return false;
                }
                restore(player);
                log("starsaltar MACHINE PASS: two separate native batches on one altar; no synthetic output");
                check(machine.observationsOk(), "native output confirmed; one or more AIMED checks failed");
                log("starsaltar AIMED PASS: controller observations match independent native readings");
                check(journal.passed(), "see JOURNAL MISMATCH: FTB visibility, live watch or separate firsts");
                log("starsaltar JOURNAL PASS: acquisition only -> witnessed batch before pickup; no personal craft; star options hidden");
                return true;
            }
        }
        return false;
    }

    private Route current(ServerPlayer player) throws ReflectiveOperationException {
        var route = routes.get(batch);
        check(machine.formed(), "controller lost shape");
        if (batch == 1 && phase != Phase.HELD) machine.aim();
        check(player.serverLevel().getRecipeManager().byKey(route.holder().id()).orElseThrow().value()
                == route.holder().value(), "recipe changed mid-batch: " + route.id());
        return route;
    }

    private void load(int tick) throws ReflectiveOperationException {
        var route = routes.get(batch);
        machine.load(route, journal);
        loaded = machine.inputCount();
        check(loaded == route.parts().stream().mapToInt(Part::amount).sum(), "loaded total");
        supplied = 0;
        phase = Phase.UNPOWERED;
        since = tick;
    }

    private void collect(ServerPlayer player) {
        if (held == null) return;
        produced.add(player.getInventory().removeItem(0, held.getCount()));
        held = null;
    }

    private void restore(ServerPlayer player) {
        if (original == null) return;
        collect(player);
        bag(player, original);
        original = null;
        for (var real : produced) {
            if (!player.getInventory().add(real)) player.drop(real, false);
        }
        player.teleportTo(start.x, start.y, start.z);
        player.inventoryMenu.broadcastChanges();
    }
}
