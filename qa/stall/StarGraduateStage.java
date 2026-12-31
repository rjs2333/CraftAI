package ourscraft.trial;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import longlong.worksite.StarJournal.Tab;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.ToastComponent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import ourscraft.trial.StarAltarQaMaterials.Part;
import ourscraft.trial.StarAltarQaMaterials.Route;
import static longlong.worksite.StarJournal.text;
import static ourscraft.trial.StarAltarQaMaterials.*;
import static ourscraft.trial.StarGraduateProof.*;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** starsgraduate: one live MI batch, three accepted acts, one new place photograph and another invitation. */
public final class StarGraduateStage extends StarGraduateUi {
    private static final String MATERIAL_SHOT = "graduate-01-starlight";
    private static final String ALLOY_BLOCK = "allthemodium:unobtainium_vibranium_alloy_block";
    private static final String PATRICK = "allthetweaks:patrick_star";
    private StarGraduateFtb ftb;
    private StarGraduateScene scene;
    private StarGraduateProof proof;
    private StarAltarQaMachine machine;
    private StarAltarQaJournal journal;
    private List<Route> routes;
    private Route route;
    private List<ItemStack> ingredients, starter;
    private ItemStack held;
    private CompletableFuture<String> entrance;
    private int firstTick = -1, units, lastPulse = -1;
    private int visibleToasts = -1, queuedToasts = -1, quietSamples;
    private long supplied, paused, pickedUp, frameStart;
    private boolean aiming;

    @FunctionalInterface private interface Probe { boolean test(ServerPlayer p) throws ReflectiveOperationException; }

    private void probe(String label, Probe action) {
        server(label, p -> {
            try { return action.test(p); }
            catch (ReflectiveOperationException e) { throw new AssertionError(label, e); }
        });
    }

    @Override public boolean tick(ServerPlayer p, BlockPos site, Villager customer, int tick) throws Exception {
        // The full client can spend several hundred server ticks on the world-loading screen.
        // Wait before presetting anything; do not close an unfamiliar screen to force entry.
        if (firstTick < 0) {
            check(tick < 1200, "no playable full client; last screen in starsgraduate waiting log");
            if (entrance != null && !entrance.isDone()) return false;
            String state = entrance == null ? "starting" : entrance.join();
            if (!state.equals("playing")) {
                if (tick % 10 != 0) return false;
                if (tick % 100 == 0) log("starsgraduate waiting for client: " + state);
                var mc = Minecraft.getInstance();
                entrance = mc.submit(() -> mc.screen != null ? mc.screen.getClass().getSimpleName()
                        : mc.player != null && mc.getOverlay() == null ? "playing" : "loading");
                return false;
            }
            firstTick = tick;
        }
        if (machine != null) observeCycle(p);
        if (held != null) {
            check(p.level().dimension() == Level.OVERWORLD && p.getInventory().getItem(0) == held
                    && ItemStack.matches(held, route.output()) && p.getInventory().countItem(held.getItem()) == 1,
                    "lost, replaced or duplicated the extracted star at tick " + tick);
        }
        return super.tick(p, site, customer, tick - firstTick);
    }

    private void observeCycle(ServerPlayer p) throws ReflectiveOperationException {
        int hatch = machine.outputCount(route);
        if (held == null) proof.beforePickup(hatch == 1);
        if (aiming) {
            machine.aim();
            if (hatch == 0) proof.pending(IGNITE);
        }
        int tick = p.serverLevel().getServer().getTickCount();
        if (aiming && supplied == route.total() && hatch == 0 && machine.stored() == route.eu()) {
            lastPulse = tick;
            machine.checkProgress(route, supplied - route.eu(), "graduate-last-pulse");
            check(machine.producedStars() == 0, "MI credited production before the final pulse");
            ftb.sample("last-pulse", hatch, false);
        } else if (ftb.sample(null, hatch, held != null)) {
            long produced = machine.producedStars();
            log("starsgraduate MI OUTPUT tick=" + tick + " lastPulse=" + lastPulse + " ownerProduced=" + produced
                    + " input=" + machine.inputCount() + " hatch=" + hatch + " EU=" + machine.stored());
            check(aiming && tick == lastPulse + 1 && produced == 1 && machine.inputCount() == 0
                    && machine.stored() == 0 && supplied == route.total(), "FTB credit outside the real MI finish tick");
        }
    }

    @Override protected void setup(ServerPlayer p, BlockPos site) throws Exception {
        check(p.level().dimension() == Level.OVERWORLD, "expected the overworld");
        log("starsgraduate runtime loaded mod IDs=" + net.neoforged.fml.ModList.get().getMods().size());
        ftb = new StarGraduateFtb(p);
        routes = discover(p);
        route = routes.getFirst();
        check(route.output().getCount() == 1 && p.getInventory().countItem(route.output().getItem()) == 0,
                "requires a fresh star-free test player");
        proof = new StarGraduateProof(p);
        proof.gate(false);
        ftb.prepare(route.output());
        journal = new StarAltarQaJournal(p);
        journal.firsts("graduate-fresh", false, false, false);
        starter = p.getInventory().items.stream().filter(stack -> !stack.isEmpty()).toList();
        bag(p, List.of());
        verify(p, "graduate-empty", null, "");
        proof.gate(true);
        ftb.sample("empty-bag-and-journal", 0, false);
        machine = new StarAltarQaMachine(p, site, ftb::fixture);
        scene = new StarGraduateScene(p, machine.aim());
        ftb.sample("controller-and-scene", machine.outputCount(route), false);
        probe("form and upgrade original controller", player -> {
            if (!machine.formed()) return false;
            machine.verifyLinksAndUpgrade(route.eu());
            ftb.sample("formed-upgraded", machine.outputCount(route), false);
            return true;
        });

        if (java.nio.file.Files.readString(java.nio.file.Path.of("scenario.txt")).strip().equals("shoreatm")) {
            tracePickup("alltheores:steel_ingot", "steel");
            tracePickup("mekanism:metallurgic_infuser", "infuser");
            server("restore empty QA inventory", player -> { bag(player, List.of()); return true; });
        }
        accept(MATERIALS, MATERIAL_SHOT);
        probe("supply only live MI ingredients", player -> {
            proof.pending(MATERIALS);
            ingredients = samples(route);
            ftb.fixture("ingredient-samples", ingredients);
            bag(player, ingredients);
            ftb.sample("materials-in-bag", machine.outputCount(route), false);
            verify(player, "graduate-ready", route, "");
            ftb.sample("materials-assessed", machine.outputCount(route), false);
            return true;
        });
        server("materials receipt", player -> proof.finish(MATERIALS));

        accept(IGNITE, "");
        runAltar();
        probe("bring the actual star to the terrace", player -> {
            if (player.level().getGameTime() - pickedUp < 21) return false;
            ftb.sample("holding-star", machine.outputCount(route), true);
            journal.firsts("graduate-carry", true, true, true);
            check(journal.passed(), "missing acquisition or spurious personal crafting credit");
            proof.outputGate(true);
            scene.move(player, scene.home);
            return true;
        });
        accept(HOME, "graduate-04-home");
        homecoming();
        finalHistory();
        accept(NEXT, "");
        probe("new invitation after the finale", player -> {
            proof.pending(NEXT);
            history(proof.view(Tab.HISTORY), 3);
            ftb.sample("after-return", machine.outputCount(route), true);
            check(machine.inputCount() == 0 && machine.outputCount(route) == 0 && machine.stored() == 0,
                    "machine changed after the single batch");
            for (var stack : starter) if (!player.getInventory().add(stack)) player.drop(stack, false);
            player.inventoryMenu.broadcastChanges();
            reportShots();
            log("starsgraduate PASS cross.materials → cross.ignite → cross.home → " + NEXT
                    + " active; one witnessed star, overworld return, permanent H1, no reward claims");
            return true;
        });
    }

    private void tracePickup(String itemId, String key) {
        probe("drop " + itemId, player -> {
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                    net.minecraft.resources.ResourceLocation.parse(itemId));
            var stack = new ItemStack(item);
            check(!stack.isEmpty(), "missing live item " + itemId);
            ftb.fixture("drop-" + key, List.of(stack));
            var drop = new net.minecraft.world.entity.item.ItemEntity(player.serverLevel(), player.getX(),
                    player.getY(), player.getZ(), stack, 0, 0, 0);
            drop.setNoPickUpDelay();
            return player.serverLevel().addFreshEntity(drop);
        });
        server("observe " + key, player -> {
            var scene = longlong.worksite.Shore.request(player.serverLevel().getServer(), player.getUUID(),
                    player.level().dimension(), "", "", 0, "");
            var ids = scene.memories().stream().map(longlong.worksite.ShoreData.Memory::id).toList();
            if (!ids.contains("first:" + key)) return false;
            check(!ids.contains("first:star") && ids.contains("first:steel")
                    && ids.contains("first:infuser") == key.equals("infuser"), "future memory " + ids);
            log("PASS ATM pickup " + itemId + " memories " + ids);
            return true;
        });
    }

    private void accept(String id, String shotName) {
        begin(id, shotName);
        server("accepted " + id, p -> { proof.accepted(id, ftb.teamId); return true; });
        closePage();
    }

    @Override void shot(String name) {
        if (!name.equals(MATERIAL_SHOT)) {
            super.shot(name);
            return;
        }
        client("wait for opening toasts to finish", this::clearForPhoto);
        client("compare the two displayed lists with MI samples", mc -> {
            if (!ready(mc.screen)) return false;
            checkMaterialNames(mc.screen);
            return true;
        });
        super.shot(name);
        client("scroll to the alloy recipe", mc -> {
            if (!ready(mc.screen)) return false;
            scrollToAlloy(mc.screen);
            return true;
        });
        super.shot("graduate-01b-alloy");
    }

    // Toast Control replaces the instance, not the owner of the two collections. getToast filters by token.
    private static int toastCount(ToastComponent toasts, String name) {
        try {
            var field = ToastComponent.class.getDeclaredField(name);
            if (!field.canAccess(toasts)) field.setAccessible(true); // Public in Toast Control, private in vanilla.
            return ((Collection<?>) field.get(toasts)).size();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("ToastComponent." + name + " on " + toasts.getClass().getName(), e);
        }
    }

    private boolean clearForPhoto(Minecraft mc) {
        var toasts = mc.getToasts();
        int visible = toastCount(toasts, "visible");
        int queued = toastCount(toasts, "queued");
        if (visible != visibleToasts || queued != queuedToasts) {
            log("starsgraduate TOASTS " + toasts.getClass().getSimpleName() + " visible=" + visible + " queued=" + queued);
            visibleToasts = visible;
            queuedToasts = queued;
        }
        // StarActions polls on the client thread, four server ticks apart, with a 600-tick deadline.
        quietSamples = ready(mc.screen) && visible == 0 && queued == 0 ? quietSamples + 1 : 0;
        return quietSamples >= 2;
    }

    /** The bag is empty. Compare the actual translated rows, not just a copy of the production manifest. */
    private void checkMaterialNames(Screen screen) {
        check(MATERIALS.equals(read(screen, "selected")), "wrong card for material screenshot");
        var card = view(screen).rows().stream().filter(r -> r.id().equals(MATERIALS)).findFirst().orElseThrow();
        var shown = card.lines().stream().filter(c -> c.getContents() instanceof TranslatableContents t
                && t.getKey().equals("ourscraft.star.altar_missing")).map(Component::getString).toList();
        var expected = new ArrayList<String>();
        var fragments = new HashSet<String>();
        var named = new ArrayList<String>();
        for (var r : routes.stream().sorted(Comparator.comparingInt((Route a) -> a.parts().size())
                .thenComparing(Route::id)).toList()) {
            for (var part : r.parts()) {
                var stack = part.sample();
                var custom = stack.get(DataComponents.CUSTOM_NAME);
                String label = stack.getItem().getDescription().getString();
                if (custom != null) {
                    check(!custom.getString().isBlank() && !label.equals(custom.getString()), "indistinct " + part.item());
                    label = custom.getString();
                    named.add(label);
                }
                if (part.item().startsWith("kubejs:atm_star_shard_")) {
                    label = stack.getHoverName().getString() + " #" + part.item().substring(part.item().lastIndexOf('_') + 1);
                    fragments.add(label);
                }
                expected.add(text("altar_missing", Component.literal(label), 0, part.amount(), part.amount()).getString());
            }
        }
        log("starsgraduate MATERIAL NAMES fragments=" + fragments + " named=" + named + " rows=" + shown.size());
        check(fragments.size() == 5 && route.part(ALLOY_BLOCK).sample().has(DataComponents.CUSTOM_NAME)
                && !route.part(PATRICK).sample().has(DataComponents.CUSTOM_NAME)
                && routes.getLast().part(PATRICK).sample().has(DataComponents.CUSTOM_NAME) && shown.equals(expected),
                "material names or amounts differ from the live components; expected=" + expected + " shown=" + shown);
    }

    private void scrollToAlloy(Screen screen) {
        // Inspect the glyphs drawString receives, including wrapped lines outside the viewport.
        var lines = ((List<?>) read(screen, "lines")).stream().map(line -> {
            var words = new StringBuilder();
            var colors = new HashSet<TextColor>();
            ((FormattedCharSequence) line).accept((i, style, c) -> {
                words.appendCodePoint(c);
                if (style.getColor() != null) colors.add(style.getColor());
                return true;
            });
            check(colors.isEmpty(), "material ink overridden by " + colors + " in: " + words);
            return words.toString();
        }).toList();
        var header = text("altar_route", route.parts().stream().mapToLong(Part::amount).sum(),
                route.parts().size()).getString();
        int goal = lines.indexOf(header);
        check(goal > 0, "no long recipe header " + header);
        int limit = (int) read(screen, "lineLimit");
        int scroll = (int) read(screen, "scroll");
        while (scroll + limit < lines.size() && scroll + 2 <= goal) {
            int previous = scroll;
            check(screen.mouseScrolled(screen.width * .7, screen.height * .5, 0, -1), "material list wheel");
            scroll = (int) read(screen, "scroll");
            check(scroll > previous, "material list did not scroll");
        }
        var visible = String.join("", lines.subList(scroll, Math.min(lines.size(), scroll + limit)));
        var awakened = route.part(ALLOY_BLOCK).sample().get(DataComponents.CUSTOM_NAME).getString();
        check(visible.contains(header) && visible.replace(" ", "").contains(awakened.replace(" ", "")),
                "awakened ingredient outside the long recipe frame: " + visible);
        log("starsgraduate MATERIAL INK lines=" + lines.size() + " colored=0");
    }

    private void live(ServerPlayer p) throws ReflectiveOperationException {
        check(machine.formed() && p.serverLevel().getRecipeManager().byKey(route.holder().id()).orElseThrow().value()
                == route.holder().value(), "lost controller shape or original recipe " + route.id());
    }

    private void runAltar() {
        probe("bag → input hatch", p -> {
            live(p);
            proof.pending(IGNITE);
            verify(p, "graduate-before-feed", route, "");
            ftb.sample("before-feed", machine.outputCount(route), false);
            machine.transfer(route, ingredients);
            units = route.parts().stream().mapToInt(Part::amount).sum();
            check(machine.inputCount() == units, "ingredient unit count");
            ftb.sample("after-feed-unpowered", machine.outputCount(route), false);
            return true;
        });
        probe("limited energy for wide view", p -> {
            live(p);
            check(machine.inputCount() == units && machine.outputCount(route) == 0 && machine.stored() == 0,
                    "unexpected unpowered transfer");
            long partial = route.total() / route.eu() / 2 * route.eu();
            supplied = machine.charge(partial);
            check(supplied == partial && supplied > 0 && supplied < route.total(), "partial power refused");
            scene.move(p, scene.home);
            return true;
        });
        probe("MI consumes ingredients before the picture", p -> {
            live(p);
            frameStart = machine.stored();
            if (frameStart == supplied || !p.onGround()) return false;
            check(frameStart > 0 && machine.inputCount() == 0 && machine.outputCount(route) == 0,
                    "running altar expected before photo");
            check(machine.producedStars() == 0, "MI simulation must not increment production");
            ftb.sample("inputs-consumed", machine.outputCount(route), false);
            return true;
        });
        litAltar(scene.home);
        probe("power fell across the photographed running cycle", p -> {
            live(p);
            long now = machine.stored();
            check(now > 0 && now < frameStart && machine.inputCount() == 0 && machine.outputCount(route) == 0,
                    "altar stopped during screenshot");
            log("starsgraduate ACTIVE FRAME id=" + route.id() + " hatchEU=" + frameStart + "→" + now
                    + " " + machine.status());
            return true;
        });
        probe("return to front before starting watch", p -> {
            if (machine.stored() != 0) return false;
            scene.move(p, scene.front);
            aiming = true;
            return true;
        });
        probe("partial cycle on the controller", p -> {
            live(p);
            proof.pending(IGNITE);
            check(machine.inputCount() == 0 && machine.outputCount(route) == 0, "unexpected partial-cycle stock");
            machine.checkProgress(route, supplied, "graduate-paused");
            ftb.sample("power-cut", machine.outputCount(route), false);
            return true;
        });
        watch(scene.controller);
        probe("watch registered before power resumes", p -> {
            live(p);
            machine.checkProgress(route, supplied, "graduate-watched");
            journal.state(machine.aim(), "power", true);
            journal.firsts("graduate-before-resume", false, false, false);
            ftb.sample("watch-started", machine.outputCount(route), false);
            check(journal.passed() && machine.stored() == 0 && machine.outputCount(route) == 0, "late or missing watch");
            paused = supplied;
            supplied += machine.charge(route.total() - supplied);
            check(supplied == route.total(), "hatch refused the exact remaining EU");
            return true;
        });
        probe("running witness", p -> {
            long spent = supplied - machine.stored();
            machine.checkProgress(route, spent, "graduate-resumed");
            check(spent > paused && spent < supplied && machine.outputCount(route) == 0, "MI did not resume");
            journal.state(machine.aim(), "running", true);
            ftb.sample("resumed", machine.outputCount(route), false);
            proof.pending(IGNITE);
            return true;
        });
        page("WORK", v -> v.busy() && v.rows().getFirst().lines().contains(longlong.worksite.StarJournal.text("lab.running")));
        shot("graduate-03-watch");
        closePage();
        probe("real hatch output", p -> {
            live(p);
            int output = machine.outputCount(route);
            if (output == 0) return false;
            check(output == 1 && machine.inputCount() == 0 && machine.stored() == 0 && supplied == route.total(),
                    "material / EU / output imbalance");
            machine.compareAim("graduate-output", true, "", 0, 0, output);
            return true;
        });
        probe("ignition receipt before extraction", p -> {
            live(p);
            check(machine.outputCount(route) == 1 && p.getInventory().items.stream().allMatch(ItemStack::isEmpty),
                    "output left the hatch too soon");
            if (!proof.finish(IGNITE)) return false;
            journal.state(machine.aim(), "done", false);
            journal.firsts("graduate-before-take", false, true, true);
            check(journal.passed() && machine.observationsOk(), "missing real pre-pickup witness");
            ftb.sample("before-pickup", machine.outputCount(route), false);
            proof.outputGate(false);
            held = machine.take(route);
            p.getInventory().setItem(0, held);
            ftb.sample("after-pickup", machine.outputCount(route), true);
            pickedUp = p.level().getGameTime();
            machine.compareAim("graduate-collected", true, "", 0, 0, 0);
            check(machine.observationsOk(), "extraction not reflected by controller");
            aiming = false;
            log("starsgraduate BATCH PASS id=" + route.id() + " consumed=" + units + " EU=" + supplied
                    + " extracted=" + held.getCount() + " watch=done before pickup");
            return true;
        });
    }

    private void homecoming() {
        server("depart with the same star", p -> {
            proof.pending(HOME);
            check(p.blockPosition().equals(scene.home) && p.onGround(), "home departure point");
            scene.move(p, scene.far);
            return true;
        });
        server("over 32 blocks away", p -> p.onGround() && proof.journey(0, true));
        server("return with the same star", p -> {
            scene.move(p, scene.home);
            return true;
        });
        server("return within 6", p -> proof.journey(1, true));
        server("carry_star accepted; photo still due", p -> p.onGround() && proof.journey(2, false));
        keepsake();
        server("overworld album and finale receipt", p -> {
            proof.album(scene.home);
            return proof.finish(HOME);
        });
    }
}
