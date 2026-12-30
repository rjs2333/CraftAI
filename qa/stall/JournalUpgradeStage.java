package ourscraft.trial;

import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import longlong.worksite.CampPage;
import longlong.worksite.JournalAccess;
import longlong.worksite.JournalBusiness;
import longlong.worksite.JournalItems;
import longlong.worksite.JournalSettings;
import longlong.worksite.LanternWalk;
import longlong.worksite.WorkshopFeatures.Choice;
import longlong.worksite.WorkshopFeatures.Feature;
import longlong.worksite.WorkshopFeatures.Layer;
import longlong.worksite.WorkshopFeatures.Profile;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;

import static ourscraft.trial.Trial.*;

/** Read the copied 0.4 night through 0.5's owner views and real journal controls. No setup or grants. */
final class JournalUpgradeStage implements Stage {
    // 20261229-185151-night / Trial1798541525662. The owner logged out beside the middle lamp.
    private static final UUID OWNER = UUID.fromString("07d0b3e1-3db7-50dd-b815-0a92a05af3ad");
    private static final Path SLOT = Path.of("saves", "TrialUpgrade").toAbsolutePath().normalize();
    private static final Path CONFIG = Path.of("config", "craftai-server.toml");
    private static final BlockPos GOODS = new BlockPos(-1, 248, -3), TILL = new BlockPos(-3, 248, -1);
    private static final BlockPos ROAD = new BlockPos(-1, 247, 1);
    private static final List<CampPage.Line> NIGHT = List.of(
            new CampPage.Line(1, 1, "lamp", Items.TORCH, 1, 0),
            new CampPage.Line(2, 1, "lamp", Items.TORCH, 1, 0),
            new CampPage.Line(3, 1, "lamp", Items.TORCH, 1, 0),
            new CampPage.Line(4, 1, "inspect", Items.TORCH, 3, 0));
    private static final String DESK = "ourscraft.desk.", SETTINGS = "craftai.journal.settings.";
    private static final String CFG = "longlong_worksite_observer.configuration.";

    private record Step(String label, Predicate<Minecraft> run) {}
    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    private final DeskDriver desk = new DeskDriver();
    private CompletableFuture<Boolean> input;
    private int since, next;
    private String originalConfig;

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws IOException {
        var server = player.serverLevel().getServer();
        check(OWNER.equals(player.getUUID()) && server.isSingleplayerOwner(player.getGameProfile())
                && !server.isPublished() && !server.isDedicatedServer() && player.serverLevel().dimension() == Level.OVERWORLD
                && player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL && !player.hasPermissions(2)
                && customer == null, "journalupgrade requires the private survival owner without a customer");
        if (tick == 0) {
            check(server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().equals(SLOT),
                    "journalupgrade must run in the TrialUpgrade copy");
            check(origin.equals(new BlockPos(1, 248, 4)) && origin.equals(player.blockPosition()),
                    "wrong logout position: " + origin);
            originalConfig = Files.readString(CONFIG);
            verify(player, "loaded");
            visit();
        }
        if (steps.isEmpty()) {
            verify(player, "after closing");
            log("PASS journalupgrade: J, ledger #1-4, LIGHTS #3 / inspection #4, inherited instance settings");
            return true;
        }
        var step = steps.getFirst();
        check(tick - since < 240, "journalupgrade stalled: " + step.label());
        if (input != null) {
            if (!input.isDone()) return false;
            boolean done = input.join();
            input = null;
            if (done) {
                log("upgrade @" + tick + ": " + steps.removeFirst().label());
                since = tick;
                return false;
            }
        }
        if (tick < next) return false;
        var mc = Minecraft.getInstance();
        input = mc.submit(() -> {
            check(mc.getSingleplayerServer() == server && mc.player != null && OWNER.equals(mc.player.getUUID())
                    && mc.level != null && mc.level.dimension() == Level.OVERWORLD, "upgrade session changed");
            check(!(mc.screen instanceof ChatScreen), "unexpected chat screen");
            return mc.getOverlay() == null && step.run().test(mc);
        });
        next = tick + 5;
        return false;
    }

    private void verify(ServerPlayer player, String when) throws IOException {
        var level = player.serverLevel();
        var server = level.getServer();
        var read = JournalSettings.read(server, OWNER, level.dimension());
        var state = read.snapshot();
        check(read.result() == JournalSettings.Result.READY && state != null
                && state.source() == JournalSettings.Source.INSTANCE && state.world().equals(Layer.INHERIT)
                && state.config().profile() == Profile.COMPANION, "old instance profile and no world overrides");
        for (var feature : Feature.values())
            check(state.config().choices().get(feature) == Choice.PRESET
                    && state.world().enabled(feature, state.config()), "old preset: " + feature);
        check(Files.readString(CONFIG).equals(originalConfig)
                && Files.notExists(SLOT.resolve("serverconfig/craftai-server.toml"))
                && Files.notExists(SLOT.resolve("data/craftai_journal_settings.dat")), "unexpected settings write");

        var page = CampPage.current(server, OWNER);
        check(page != null && OWNER.equals(page.owner()) && page.configured() && page.till() && !page.bench()
                && !page.working() && !page.remote() && page.product() == Items.STICK && page.price() == 32
                && page.keep() == 3 && page.limit() == 1 && page.priority().equals("balance"), "old counter terms");
        check(page.sales() == 0 && page.shiftSales() == 0 && page.earned() == 0 && page.crafted() == 0
                && page.requested() == 0 && page.made() == 0 && !page.cancelled(), "no customer, income or orders");
        check(page.path() && page.lit() == 3 && page.inspected() && page.receipts().equals(NIGHT),
                "expected three lamps then inspection, got " + page.receipts());
        var access = JournalAccess.read(server, OWNER, level.dimension());
        check(access != null && access.stall() == null && access.station() != null
                && access.station().preferences().equals(new JournalBusiness.Preferences(true, true, "auto")),
                "closed manual stall and original business defaults");
        var shop = access.station().shop();
        check(GOODS.equals(shop.goods()) && TILL.equals(shop.till()) && shop.product().reserve() == 3
                && !shop.departing() && new JournalBusiness.Road(ROAD, ROAD.south(6), 3, 0, true).equals(shop.road()),
                "old goods, till and inspected seven-block road");
        for (var pos : List.of(GOODS, TILL)) {
            var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            check(chunk != null && chunk.getBlockState(pos).is(pos.equals(GOODS) ? Blocks.CHEST : Blocks.BARREL)
                    && chunk.getBlockEntity(pos) instanceof Container box && box.isEmpty(), "old empty container " + pos);
        }
        var roadChunk = level.getChunkSource().getChunkNow(ROAD.getX() >> 4, ROAD.getZ() >> 4);
        for (int i = 0; i <= 6; i += 3) {
            var lamp = ROAD.south(i).above();
            check(roadChunk != null && roadChunk.getBlockState(lamp).is(Blocks.TORCH), "missing old lamp " + lamp);
        }
        // PRINT alone also occurs without a story. Resolve both references without issuing a letter.
        var letter = JournalItems.preview(player, JournalItems.Kind.STORY);
        check(page.walk().step() == LanternWalk.Step.PRINT && !page.walk().inProgress() && letter.ok()
                && letter.lines().contains(Component.translatable("craftai.journal.journalitem.lamp", 3L))
                && letter.lines().contains(Component.translatable("craftai.journal.journalitem.accepted", 4L)),
                "old finished story must still reference lamp #3 and inspection #4");
        log("upgrade " + when + ": closed, stick 32/3 limit 1; 0 sales, 0 emeralds; 3 lamps, 4 receipts; "
                + "story #3/#4; INSTANCE COMPANION, five PRESET, world inherits");
    }

    private void visit() {
        waitFor("press J", mc -> {
            if (mc.screen != null || !mc.isWindowActive()) return false;
            mc.getToasts().clear();
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J));
            return true;
        });
        waitFor("journal opened", mc -> DeskDriver.deskReady(mc.screen));
        press(DESK + "shop");
        capture("shop");
        press(DESK + "receipts");
        capture("receipts");
        press(DESK + "do.history");
        waitFor("four dated rows in the live ledger", mc -> {
            if (!desk.result(mc.screen, "base ledger", false)) return false;
            desk.requireLine("base.journal");
            for (String event : List.of("lamp", "inspect")) {
                String key = "craftai.command.base.receipt." + event;
                var expected = NIGHT.stream().filter(r -> r.event().equals(event)).map(r ->
                        Component.translatableEscape(key, r.id(), r.day(), r.item().getDescription(), r.quantity())).toList();
                check(BookControls.lines(mc.screen, key).equals(expected), "wrong journal rows for " + event);
            }
            return true;
        });
        capture("ledger");
        back();
        press(DESK + "night");
        press(DESK + "do.story");
        waitFor("finished lights story", mc -> {
            if (!desk.result(mc.screen, "story", false)) return false;
            desk.requireLine("story.end.lights", "3");
            desk.requireLine("story.done", "4");
            return true;
        });
        capture("story");
        back();
        press("craftai.journal.do.settings");
        waitFor("gear loaded the instance", mc -> {
            DeskDriver.expect(mc.screen, "JournalSettingsScreen");
            var world = DeskDriver.control(mc.screen, SETTINGS + "world");
            if (world == null || !world.active) return false;
            String name = DeskDriver.control(mc.screen, SETTINGS + "instance") == null ? "shared" : "instance";
            DeskDriver.press(mc.screen, SETTINGS + name);
            return true;
        });
        settings(false);
        press(SETTINGS + "world");
        settings(true);
        press(SETTINGS + "back");
        act("close journal", screen -> {
            DeskDriver.expect(screen, "CampScreen");
            BookControls.click(screen, Component.literal("×"));
        });
        waitFor("returned to world", mc -> mc.screen == null);
    }

    private void settings(boolean world) {
        String name = world ? "world" : "instance";
        act("six " + name + " rows and no pending edits", screen -> {
            DeskDriver.expect(screen, "JournalSettingsScreen");
            check(DeskDriver.control(screen, SETTINGS + (world ? "clear" : "restore")) != null
                    && !BookControls.button(screen, Component.translatable(SETTINGS + "save")).active
                    && !BookControls.button(screen, Component.translatable(SETTINGS + "cancel")).active,
                    "wrong settings layer or dirty editor");
            String profile = CFG + "profile.COMPANION";
            row(screen, CFG + "profile", world ? SETTINGS + "inherit" : profile, profile);
            for (var feature : Feature.values())
                row(screen, SETTINGS + "feature." + feature.name().toLowerCase(Locale.ROOT),
                        world ? SETTINGS + "inherit" : CFG + "choice.PRESET", CFG + "choice.ON");
        });
        capture(name);
    }

    private static void row(Screen screen, String field, String choice, String effective) {
        var label = Component.translatable(SETTINGS + "row", Component.translatable(field),
                Component.translatable(choice), Component.translatable(effective));
        var row = BookControls.button(screen, label);
        check(row.active && row.getMessage().equals(label), "wrong setting or effective value: " + field);
    }

    private void waitFor(String label, Predicate<Minecraft> run) { steps.add(new Step(label, run)); }
    private void act(String label, Consumer<Screen> run) {
        waitFor(label, mc -> { run.accept(mc.screen); return true; });
    }
    private void press(String key) { act(key, screen -> DeskDriver.press(screen, key)); }
    private void capture(String name) { act("upgrade-" + name, screen -> photo("upgrade-" + name)); }
    private void back() {
        waitFor("read to end and return", mc -> {
            if (DeskDriver.readMore(mc.screen)) return false;
            DeskDriver.press(mc.screen, "craftai.journal.ui.back");
            return true;
        });
    }
}
