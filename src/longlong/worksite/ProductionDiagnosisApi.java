package longlong.worksite;

import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.sdk.Doc;
import com.dwinovo.numen.sdk.ServerCall;
import java.lang.ref.WeakReference;
import java.lang.reflect.InvocationTargetException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.block.entity.BlockEntity;
import longlong.learning.MachineStallExperiment;

import static longlong.learning.MachineStallExperiment.*;
import static longlong.learning.MachineTrialEvidence.*;

/** Opted-in, bounded observations of one actual local enrichment chamber. Never transfers or changes anything. */
public final class ProductionDiagnosisApi {
    private static final String OPERATION = "mekanism:enriching";
    private static final String BLOCK = "mekanism:enrichment_chamber";
    private static final long MAX_TICK = 9_007_199_254_740_991L;
    private static final int MIN_WINDOW_TICKS = 4;
    private static final int RECOVERY_TICKS = 600;
    private static final String BASICS = "mekanism.api.recipes.basic.BasicEnrichingRecipe";
    private static final String SLOT_IFACE = "mekanism.api.inventory.IInventorySlot";
    private static final String SLOT_ROOT = "mekanism.common.inventory.slot.";
    private static final Map<ServerLevel, Map<UUID, Lane>> SESSIONS = new WeakHashMap<>();

    private ProductionDiagnosisApi() {}

    public record ProductionDiagnosisTarget(
            @Doc("X of an approved enrichment chamber.") int x,
            @Doc("Y of the approved chamber.") int y,
            @Doc("Z of the approved chamber.") int z,
            @Doc("Exact effective target enrichment recipe ID.") String recipe,
            @Doc("machine, or held_if_empty to inspect the companion's real held feed only if the machine input slot is empty.") String feed_source,
            @Doc("diagnose for a new staged check; recovery only to recheck a confirmed blocker after a correction.") String phase) {}

    public record ProductionDiagnosisReading(
            @Doc("Native evidence-guided diagnosis status; neither a write nor proof of delivery.") String state,
            @Doc("The next allowed check or recommended review, not a machine command.") String next,
            @Doc("Number of accepted diagnostic probes for this episode.") int probes,
            @Doc("A past blocker reordered checks; it is not a finding.") boolean used_hint,
            @Doc("Fixed evidence phase: awaiting_native_window, awaiting_next_tick, probe_requested, probe_observed, recovery_waiting, recovery_progress_observed, or withheld.") String evidence,
            @Doc("Most recent accepted/required logical tick; -1 when withheld.") long tick,
            @Doc("Accepted powered progress samples used to establish this episode's stall.") int qualification_samples,
            @Doc("INPUT_RECIPE or OUTPUT_CAPACITY for an executed probe, otherwise empty.") String probe,
            @Doc("MACHINE_INPUT or COMPANION_HAND for a real feed probe, otherwise empty.") String feed_origin,
            @Doc("CLEAR, BLOCKING or UNKNOWN for the actual executed probe, otherwise empty.") String finding) {}

    public static ProductionDiagnosisReading diagnose(ServerCall call, ProductionDiagnosisTarget query) {
        if (query == null || !Policy.registryId(query.recipe())
                || !("machine".equals(query.feed_source()) || "held_if_empty".equals(query.feed_source()))
                || !("diagnose".equals(query.phase()) || "recovery".equals(query.phase()))
                || call == null || call.isReplay() || call.her() == null) return withheld();
        var body = call.her();
        var level = body.serverLevel();
        if (!level.getServer().isSameThread()) return withheld();
        var owner = body.resolveOwnerPlayer();
        var settings = Observer.authorized(body);
        if (settings == null || !settings.review() || owner == null) {
            forget(level, body.getUUID());
            return withheld();
        }
        var cell = new Policy.Cell(query.x(), query.y(), query.z());
        var target = ProductionEvidenceApi.approvedNative(body, settings, cell);
        if (target == null || !"observed".equals(target.status()) || target.tile() == null) {
            forget(level, body.getUUID());
            return withheld();
        }
        try {
            return current(lane(level, body, owner, settings), body, level, query, cell, target.tile());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError failure) {
            if (failure instanceof InvocationTargetException invocation && invocation.getCause() instanceof Error error
                    && !(error instanceof LinkageError)) throw error;
            forget(level, body.getUUID());
            return withheld();
        }
    }

    private record Key(Policy.Cell at, String recipe, String feedSource) {}
    private record NativeRecipe(Definition definition, Object recipe, ItemStack output) {}
    record Pulse(long tick, int progress, int required, Power power) {
        boolean readable() { return tick >= 0 && required > 0 && progress >= 0 && progress < required && power == Power.ON; }
    }
    private record Device(WeakReference<BlockEntity> ref, String token) {}
    private record Flow(Key key, Stamp stamp, Pulse pulse, int qualification, Progress pending) {}
    private record Blocked(Key key, Stamp stamp, Pulse pulse, Probe reason, Progress progress, int qualification) {}
    private record Fact(Finding finding, String origin) {}

    /** These values never retain a level, player, recipe manager, recipe holder, or tile strongly. */
    private static final class Lane {
        final WeakReference<NumenPlayer> body;
        final WeakReference<Object> owner;
        final Observer.Settings settings;
        final String token = UUID.randomUUID().toString();
        final Map<Policy.Cell, Device> devices = new HashMap<>();
        WeakReference<RecipeManager> manager = new WeakReference<>(null);
        WeakReference<RecipeHolder<?>> holder = new WeakReference<>(null);
        String selected = "";
        long epoch;
        MachineStallExperiment experiment = new MachineStallExperiment(1_200);
        Flow flow;
        Blocked blocked;

        Lane(NumenPlayer body, Object owner, Observer.Settings settings) {
            this.body = new WeakReference<>(body);
            this.owner = new WeakReference<>(owner);
            this.settings = settings;
        }

        void clearEpisode() {
            if (flow != null && flow.pending() != null && flow.pending().state() == MachineStallExperiment.State.PROBING)
                experiment = new MachineStallExperiment(1_200);
            flow = null;
        }

        void bindRecipe(RecipeManager current, RecipeHolder<?> currentHolder, String id) {
            if (manager.get() != current || (selected.equals(id) && holder.get() != currentHolder)) {
                epoch++;
                flow = null;
                blocked = null;
                experiment = new MachineStallExperiment(1_200);
            }
            manager = new WeakReference<>(current);
            holder = new WeakReference<>(currentHolder);
            selected = id;
        }

        String device(Policy.Cell at, BlockEntity tile) {
            var before = devices.get(at);
            if (before != null && before.ref().get() == tile) return before.token();
            var token = UUID.randomUUID().toString();
            devices.put(at, new Device(new WeakReference<>(tile), token));
            return token;
        }
    }

    private static synchronized Lane lane(ServerLevel level, NumenPlayer body, Object owner, Observer.Settings settings) {
        var entries = SESSIONS.computeIfAbsent(level, ignored -> new HashMap<>());
        entries.entrySet().removeIf(e -> !settings.equals(e.getValue().settings) || e.getValue().body.get() == null);
        return entries.compute(body.getUUID(), (id, old) -> old != null && old.body.get() == body && old.owner.get() == owner
                ? old : new Lane(body, owner, settings));
    }

    private static synchronized void forget(ServerLevel level, UUID body) {
        var entries = SESSIONS.get(level);
        if (entries != null) entries.remove(body);
    }

    private static ProductionDiagnosisReading current(Lane lane, NumenPlayer body, ServerLevel level,
            ProductionDiagnosisTarget query, Policy.Cell at, BlockEntity tile) throws ReflectiveOperationException {
        long tick = level.getGameTime();
        if (tick < 0 || tick > MAX_TICK) return withheld();
        var manager = level.getRecipeManager();
        var byId = manager.byKey(ResourceLocation.parse(query.recipe()));
        if (byId.isEmpty()) {
            forget(level, body.getUUID());
            return withheld();
        }
        var holder = byId.orElseThrow();
        lane.bindRecipe(manager, holder, query.recipe());
        var recipe = nativeRecipe(holder);
        if (recipe == null) {
            forget(level, body.getUUID());
            return withheld();
        }
        var key = new Key(at, query.recipe(), query.feed_source());
        String device = lane.device(at, tile);
        // Do not sample power/progress or either slot on an early poll or a same-tick retry.
        var prior = lane.flow;
        if (prior != null && prior.key().equals(key) && prior.stamp().scope().instance().equals(device)
                && "diagnose".equals(query.phase()) && tick >= prior.pulse().tick()) {
            if (prior.pulse().tick() == tick) {
                var pending = prior.pending() != null && prior.pending().state() == MachineStallExperiment.State.PROBING
                        ? prior.pending() : null;
                return render(pending, "awaiting_next_tick", tick, prior.qualification());
            }
            if (prior.pending() == null && tick - prior.pulse().tick() < MIN_WINDOW_TICKS)
                return render(null, "awaiting_native_window", tick, prior.qualification());
        }
        var pulse = pulse(tile, tick);
        if ("recovery".equals(query.phase())) return recovery(lane, key, device, tile, body, recipe, pulse);
        if (lane.flow == null || !lane.flow.key().equals(key)
                || !lane.flow.stamp().scope().instance().equals(device)) {
            lane.clearEpisode();
            lane.blocked = null;
            var scope = new Scope(lane.token, lane.token, lane.settings.dimension(), UUID.randomUUID().toString(),
                    at, BLOCK, device, body.getUUID().toString());
            var initial = new Stamp(scope, lane.epoch, tick);
            lane.flow = new Flow(key, initial, pulse, pulse.readable() ? 1 : 0, null);
            if (pulse.power() == Power.OFF) return render(waitingForPower(), "awaiting_native_window", tick, 0);
            return render(null, "awaiting_native_window", tick, lane.flow.qualification());
        }
        var flow = lane.flow;
        var stamp = new Stamp(flow.stamp().scope(), lane.epoch, tick);
        if (flow.pending() == null) {
            if (pulse.power() == Power.OFF) {
                lane.flow = new Flow(key, stamp, pulse, 0, null);
                return render(waitingForPower(), "awaiting_native_window", tick, 0);
            }
            if (!pulse.readable() || !flow.pulse().readable() || tooFar(flow.pulse(), pulse)) {
                int samples = pulse.readable() ? 1 : 0;
                lane.flow = new Flow(key, stamp, pulse, samples, null);
                return render(null, "awaiting_native_window", tick, samples);
            }
            if (tick - flow.pulse().tick() < MIN_WINDOW_TICKS)
                return render(null, "awaiting_native_window", tick, flow.qualification());
            var symptom = pulse.progress() == flow.pulse().progress() ? Symptom.STALLED
                    : pulse.progress() > flow.pulse().progress() ? Symptom.RUNNING : Symptom.UNKNOWN;
            if (symptom != Symptom.STALLED) {
                lane.flow = new Flow(key, stamp, pulse, 1, null);
                var state = lane.experiment.start(stamp, recipe.definition(), pulse.power(), symptom, tick);
                return render(state, "awaiting_native_window", tick, 1);
            }
            int samples = flow.qualification() + 1;
            if (samples < 3) {
                lane.flow = new Flow(key, stamp, pulse, samples, null);
                return render(null, "awaiting_native_window", tick, samples);
            }
            var state = lane.experiment.start(stamp, recipe.definition(), Power.ON, Symptom.STALLED, tick);
            lane.flow = new Flow(key, stamp, pulse, samples, state);
            return render(state, "probe_requested", tick, samples);
        }
        if (flow.pending().state() != MachineStallExperiment.State.PROBING) {
            // Terminal historical findings are never returned on a later ordinary read. Requalify fresh.
            lane.flow = null;
            return render(null, "awaiting_native_window", tick, 0);
        }
        Probe requested = flow.pending().next() == Next.CHECK_INPUT ? Probe.INPUT_RECIPE : Probe.OUTPUT_CAPACITY;
        boolean advancing = pulse.readable() && flow.pulse().readable()
                && pulse.progress() != flow.pulse().progress();
        if (advancing) {
            lane.clearEpisode();
            return render(null, "awaiting_native_window", tick, 0);
        }
        if (tick - flow.stamp().tick() > 200 || !pulse.readable()) {
            lane.clearEpisode();
            return render(pulse.power() == Power.OFF ? waitingForPower() : null,
                    "awaiting_native_window", tick, 0);
        }
        var fact = probe(requested, key, body, tile, recipe);
        var state = lane.experiment.observe(new Observation(stamp, recipe.definition(), pulse.power(), requested,
                fact.finding()), tick);
        if (state.state() == MachineStallExperiment.State.REJECTED) {
            lane.clearEpisode();
            return withheld();
        }
        lane.flow = new Flow(key, flow.stamp(), pulse, flow.qualification(), state);
        if (state.state() == MachineStallExperiment.State.INPUT_MISMATCH
                || state.state() == MachineStallExperiment.State.OUTPUT_BLOCKED) {
            lane.blocked = new Blocked(key, stamp, pulse, requested, state, flow.qualification());
        }
        return renderFact(state, "probe_observed", tick, flow.qualification(), requested, fact);
    }

    static boolean tooFar(Pulse a, Pulse b) {
        return b.tick() <= a.tick() || a.required() != b.required() || b.tick() - a.tick() >= b.required();
    }

    private static ProductionDiagnosisReading recovery(Lane lane, Key key, String device, BlockEntity tile,
            NumenPlayer body, NativeRecipe recipe, Pulse pulse) throws ReflectiveOperationException {
        var old = lane.blocked;
        if (old == null || !old.key().equals(key) || old.stamp().recipeEpoch() != lane.epoch
                || !old.stamp().scope().instance().equals(device) || pulse.tick() <= old.pulse().tick()
                || pulse.tick() - old.pulse().tick() > RECOVERY_TICKS) return withheld();
        if (!pulse.readable() || pulse.required() != old.pulse().required() || pulse.progress() <= old.pulse().progress()) {
            return render(pulse.power() == Power.OFF ? waitingForPower() : null, "recovery_waiting",
                    pulse.tick(), old.qualification());
        }
        // Exact same live target, native recipe lookup for the actual current machine input,
        // and the former blocking probe is clear. Never infer a completion from stock totals.
        if (tile.getClass().getMethod("getRecipe", int.class).invoke(tile, 0) != recipe.recipe()) {
            return render(null, "recovery_waiting", pulse.tick(), old.qualification());
        }
        var recheck = probe(old.reason(), key, body, tile, recipe);
        if (recheck.finding() != Finding.CLEAR) {
            return renderFact(null, "recovery_waiting", pulse.tick(), old.qualification(), old.reason(), recheck);
        }
        lane.blocked = null;
        return renderFact(new Progress(MachineStallExperiment.State.NOT_STALLED, Next.OBSERVE_RUNNING,
                old.progress().probes(), old.progress().usedHint()), "recovery_progress_observed",
                pulse.tick(), old.qualification(), old.reason(), recheck);
    }

    private static NativeRecipe nativeRecipe(RecipeHolder<?> holder) throws ReflectiveOperationException {
        var recipe = holder.value();
        if (!recipe.getClass().getName().equals(BASICS)
                || !ResourceLocation.parse(OPERATION).equals(BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType()))) return null;
        var raw = recipe.getClass().getMethod("getOutputDefinition").invoke(recipe);
        if (!(raw instanceof List<?> outputs) || outputs.size() != 1 || !(outputs.getFirst() instanceof ItemStack result)
                || result.isEmpty() || result.getCount() < 1 || result.getCount() > result.getMaxStackSize()) return null;
        var input = recipe.getClass().getMethod("getInput").invoke(recipe);
        var found = input.getClass().getMethod("getRepresentations").invoke(input);
        if (!(found instanceof List<?> examples) || examples.isEmpty() || examples.size() > 64) return null;
        String first = null;
        int needed = 0;
        for (var entry : examples) {
            if (!(entry instanceof ItemStack stack) || stack.isEmpty() || stack.getCount() < 1) return null;
            var id = id(stack);
            if (first == null || id.compareTo(first) < 0) { first = id; needed = stack.getCount(); }
        }
        var out = id(result);
        if (!Policy.registryId(first) || !Policy.registryId(out) || first.equals(out)) return null;
        return new NativeRecipe(new Definition(holder.id().toString(), OPERATION, first, needed,
                out, result.getCount()), recipe, result.copy());
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, ProductionDiagnosisApi.class.getClassLoader());
    }

    private static Pulse pulse(BlockEntity tile, long tick) throws ReflectiveOperationException {
        var machine = tile.getClass();
        var energy = machine.getMethod("getEnergyContainer").invoke(tile);
        long stored = (long)type("mekanism.api.energy.IEnergyContainer").getMethod("getEnergy").invoke(energy);
        long perTick = (long)type("mekanism.common.capabilities.energy.MachineEnergyContainer")
                .getMethod("getEnergyPerTick").invoke(energy);
        var power = perTick <= 0 || stored < 0 ? Power.UNKNOWN : stored < perTick ? Power.OFF : Power.ON;
        return new Pulse(tick, (int)machine.getMethod("getOperatingTicks").invoke(tile),
                (int)machine.getMethod("getTicksRequired").invoke(tile), power);
    }

    private static Fact probe(Probe probe, Key key, NumenPlayer body, BlockEntity tile, NativeRecipe recipe)
            throws ReflectiveOperationException {
        var wanted = type(SLOT_ROOT + (probe == Probe.INPUT_RECIPE ? "InputInventorySlot" : "OutputInventorySlot"));
        var slots = tile.getClass().getMethod("getInventorySlots", Direction.class).invoke(tile, (Object)null);
        if (!(slots instanceof List<?> list) || list.size() != 3) return new Fact(Finding.UNKNOWN, "");
        Object selected = null;
        for (Object slot : list) {
            if (slot != null && slot.getClass() == wanted) {
                if (selected != null) return new Fact(Finding.UNKNOWN, "");
                selected = slot;
            }
        }
        if (selected == null) return new Fact(Finding.UNKNOWN, "");
        var contract = type(SLOT_IFACE);
        if (!(contract.getMethod("getStack").invoke(selected) instanceof ItemStack actual)) return new Fact(Finding.UNKNOWN, "");
        if (probe == Probe.OUTPUT_CAPACITY) {
            int permitted = (int)contract.getMethod("getLimit", ItemStack.class).invoke(selected, recipe.output());
            return new Fact(outputFit(actual, recipe.output(), permitted), "");
        }
        String feed = "MACHINE_INPUT";
        if (actual.isEmpty() && "held_if_empty".equals(key.feedSource())) {
            actual = body.getMainHandItem();
            feed = "COMPANION_HAND";
        }
        if (actual.isEmpty()) return new Fact(Finding.UNKNOWN, "");
        var nativeType = recipe.recipe().getClass();
        var inputSample = actual.copy();
        Object full = nativeType.getMethod("test", ItemStack.class).invoke(recipe.recipe(), inputSample);
        if (!(full instanceof Boolean match)) return new Fact(Finding.UNKNOWN, feed);
        if (match) return new Fact(Finding.CLEAR, feed);
        Object ingredient = nativeType.getMethod("getInput").invoke(recipe.recipe());
        Object itemType = ingredient.getClass().getMethod("testType", ItemStack.class).invoke(ingredient, inputSample);
        // A matching item with too few pieces is not evidence that the ingredient changed.
        return new Fact(itemType instanceof Boolean fits && !fits ? Finding.BLOCKING : Finding.UNKNOWN, feed);
    }

    static Finding outputFit(ItemStack existing, ItemStack produced, int limit) {
        if (existing == null || produced == null || produced.isEmpty() || limit <= 0) return Finding.UNKNOWN;
        if (!existing.isEmpty() && !ItemStack.isSameItemSameComponents(existing, produced)) return Finding.BLOCKING;
        return canFit(existing.isEmpty() ? 0 : existing.getCount(), produced.getCount(), limit);
    }

    static Finding canFit(int existing, int produced, int limit) {
        if (existing < 0 || produced <= 0 || limit <= 0) return Finding.UNKNOWN;
        return (long)existing + produced <= limit ? Finding.CLEAR : Finding.BLOCKING;
    }

    private static String id(ItemStack stack) { return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(); }
    private static Progress waitingForPower() {
        return new Progress(MachineStallExperiment.State.WAITING_FOR_POWER, Next.WAIT_FOR_POWER, 0, false);
    }
    private static ProductionDiagnosisReading withheld() { return render(null, "withheld", -1, 0); }
    private static ProductionDiagnosisReading render(Progress p, String evidence, long tick, int samples) {
        return render(p, evidence, tick, samples, "", "", "");
    }
    private static ProductionDiagnosisReading renderFact(Progress p, String evidence, long tick, int samples,
            Probe probe, Fact fact) {
        return render(p, evidence, tick, samples, probe.name(), fact.origin(), fact.finding().name());
    }
    private static ProductionDiagnosisReading render(Progress p, String evidence, long tick, int samples,
            String probe, String origin, String finding) {
        return new ProductionDiagnosisReading(p == null ? "NEEDS_FRESH_SITE" : p.state().name(),
                p == null ? "RECHECK_SITE" : p.next().name(), p == null ? 0 : p.probes(),
                p != null && p.usedHint(), evidence, tick, samples, probe, origin, finding);
    }
}
