package ourscraft.trial;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import longlong.worksite.Album;
import longlong.worksite.Shore;
import longlong.worksite.ShoreArt.Hit;
import longlong.worksite.ShoreData.Memory;
import longlong.worksite.ShoreData.Scene;
import longlong.worksite.StarJournal;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.IOUtilities;
import static longlong.worksite.StarJournal.text;
import static ourscraft.trial.Trial.*;

/** One private survival save. Terrain, empty frame, raw supplies and the clock are fixtures. */
final class StarDreamStage extends StarActions {
    private static final String NAME = "听潮小屋";
    private BlockPos home;
    private MinecraftServer departing;
    private boolean reopen;
    private JsonObject promise;
    private String cover;
    private Memory cottage;
    private String invitation;
    private int keepsake;

    boolean reload() {
        boolean requested = reopen;
        reopen = false;
        return requested;
    }

    @Override protected void setup(ServerPlayer player, BlockPos origin) {
        var owner = player.getUUID();
        check(player.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                && player.getInventory().countItem(Items.EMERALD) == 0, "fresh survival inventory");
        // An ocean biome qualifies without the water count. Test the other branch on Trial's dry platform.
        for (var pos : BlockPos.spiralAround(origin, 6, Direction.EAST, Direction.SOUTH)) {
            if (!player.serverLevel().getBiome(pos).is(BiomeTags.IS_OCEAN)) {
                home = pos.immutable();
                break;
            }
        }
        check(home != null, "need a non-ocean shore on the trial platform");
        if (!home.equals(origin)) stand(player, home);
        openDream();
        blank("new", "offer");
        server("drop the first emerald after inventory sampling", p -> {
            var drop = new ItemEntity(p.serverLevel(), p.getX(), p.getY() + .1, p.getZ(),
                    new ItemStack(Items.EMERALD), 0, 0, 0);
            drop.setNoPickUpDelay();
            check(p.serverLevel().addFreshEntity(drop), "emerald drop");
            return true;
        });
        server("picked up one emerald", p -> p.getInventory().countItem(Items.EMERALD) == 1);
        // No 'offer' click: the already open page has to change by itself.
        sea("ask", "yes");
        server("only the emerald preceded the invitation", p -> {
            var data = journalData(p, true);
            var firsts = data.getAsJsonObject("firsts");
            check(firsts.size() == 1 && firsts.getAsJsonObject("emerald").get("item").getAsString().equals("minecraft:emerald")
                    && data.getAsJsonArray("history").isEmpty(), "unexpected first experience");
            var d = data.getAsJsonObject("dream");
            check(state(d, "offer", 0) && d.get("introduced").getAsLong() > 0 && !d.has("site"), "automatic sea offer");
            references(p, true, true);
            return true;
        });
        shot("starsdream-invitation");
        press("do.yes");
        sea("step.0", "site");
        shore();
        press("do.later");
        sea("deferred", "yes");
        shot("starsdream-later");
        closeBook();
        server("save the deferred shore and reopen this world", p -> {
            promise = journalData(p, true).getAsJsonObject("dream");
            check(state(promise, "later", 1) && atHome(promise), "lost site on deferral");
            references(p, false, false);
            departing = p.serverLevel().getServer();
            reopen = true;
            return true;
        });
        server("new server, same owner, old emerald and same deferred promise on disk", p -> {
            check(p.serverLevel().getServer() != departing, "wire StarDreamStage.reload() in Trial.extra");
            departing = null;
            check(owner.equals(p.getUUID()) && !p.hasPermissions(2)
                    && p.gameMode.getGameModeForPlayer() == GameType.SURVIVAL
                    && p.getInventory().countItem(Items.EMERALD) == 1, "wrong survival save");
            check(promise.equals(journalData(p, false).getAsJsonObject("dream")), "deferred dream changed on disk");
            references(p, false, false);
            return true;
        });
        openDream();
        sea("deferred", "yes");
        shot("starsdream-rejoined");
        press("do.yes");
        sea("step.1", "check");
        server("resume at the same dry site", p -> {
            if (!shoreReady(p, 9)) return false;
            references(p, true, true);
            return true;
        });
        missing("bed");
        shot("starsdream-needs-bed");
        closeBook();
        buildHome();
        beforeNaming();
        nameAndKeep();
        privacy();
        decline();
    }

    private void openDream() {
        client("J", mc -> {
            if (mc.screen != null || !mc.isWindowActive()) return false;
            KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(InputConstants.KEY_J));
            return true;
        });
        button(text("short"), false);
        page("TONIGHT", v -> true);
        press("tab.dream");
    }

    private void closeBook() {
        button(Component.literal("×"), true);
        button(Component.literal("×"), false);
        client("back in world", mc -> mc.screen == null);
    }

    private static boolean action(StarJournal.Row r, String code) {
        return r.actions().stream().anyMatch(a -> a.code().equals(code));
    }

    private void blank(String line, String button) {
        page("DREAM", v -> v.rows().size() == 1 && v.rows().getFirst().title().equals(text("tab.dream"))
                && v.rows().getFirst().lines().equals(List.of(text("dream." + line)))
                && v.rows().getFirst().actions().size() == 1 && action(v.rows().getFirst(), button));
    }

    private void sea(String line, String button) {
        page("DREAM", v -> {
            var r = v.rows().getFirst();
            return r.title().equals(text("dream.sea")) && r.lines().contains(text("dream." + line))
                    && action(r, button) && (button.equals("site") || line.equals("ask")
                    || r.lines().contains(text("where", text("dimension.overworld"), home.getX(), home.getY(), home.getZ())));
        });
    }

    // The footer outlives view.notice() after a passive refresh. Check what is still on screen.
    private void notice(String code) {
        client("footer " + code, mc -> {
            var s = mc.screen;
            if (!ready(s)) return false;
            var footer = (Component) read(s, "notice");
            check((int) read(s, "until") > (int) read(s, "tick") && text("notice." + code).equals(footer),
                    "expected " + code + ", saw " + footer.getString());
            return true;
        });
    }

    private void shore() {
        var pond = home.north(5);
        var shade = pond.north().above(3);
        server("nine water sources, one shaded", p -> {
            // The surface sits just below the future sill, in sight of the window.
            for (int i = -1; i <= 1; i++) {
                block(p, pond.offset(i, 0, -2), Blocks.SANDSTONE);
                block(p, pond.offset(i, 0, 2), Blocks.SANDSTONE);
                block(p, pond.offset(-2, 0, i), Blocks.SANDSTONE);
                block(p, pond.offset(2, 0, i), Blocks.SANDSTONE);
            }
            for (var pos : BlockPos.betweenClosed(pond.offset(-1, 0, -1), pond.offset(1, 0, 1))) {
                // The north edge is six blocks from the house. Light it below the waterline so
                // a cold biome cannot freeze a source during re-entry or count as the house lamp.
                block(p, pos.below(), pos.getZ() == home.getZ() - 6 ? Blocks.SEA_LANTERN : Blocks.PRISMARINE_BRICKS);
                block(p, pos, Blocks.WATER);
            }
            block(p, shade, Blocks.SPRUCE_PLANKS);
            return true;
        });
        server("dry, only eight under open sky", p -> shoreReady(p, 8));
        press("do.site");
        notice("need_sea");
        sea("step.0", "site");
        shot("starsdream-shade");
        press("tab.dream"); // Clear the old footer before testing the same warning for wet feet.
        sea("step.0", "site");
        server("uncover the ninth block and step into water", p -> {
            block(p, shade, Blocks.AIR);
            stand(p, pond);
            return true;
        });
        server("standing in water", p -> p.isInWater() && p.onGround());
        press("do.site");
        notice("need_sea");
        sea("step.0", "site");
        server("return to dry land", p -> { stand(p, home); return true; });
        server("dry with nine open water blocks", p -> shoreReady(p, 9));
        press("do.site");
        notice("dream_site");
        sea("step.1", "check");
        shot("starsdream-shore");
    }

    private boolean shoreReady(ServerPlayer p, int exposed) {
        var level = p.serverLevel();
        var pond = home.north(5);
        for (var pos : BlockPos.betweenClosed(pond.offset(-1, 0, -1), pond.offset(1, 0, 1)))
            check(!level.getBlockState(pos).is(Blocks.ICE), "the shore froze at " + pos.toShortString());
        return p.onGround() && !p.isInWater() && home.equals(p.blockPosition())
                && BlockPos.betweenClosedStream(pond.offset(-1, 0, -1), pond.offset(1, 0, 1))
                .filter(pos -> level.getBlockState(pos).is(Blocks.WATER) && level.canSeeSky(pos.above())).count() == exposed;
    }

    private static void stand(ServerPlayer p, BlockPos pos) {
        p.teleportTo(pos.getX() + .5, pos.getY(), pos.getZ() + .5);
    }

    private static void block(ServerPlayer p, BlockPos pos, Block block) {
        p.serverLevel().setBlockAndUpdate(pos, block.defaultBlockState());
    }

    private void missing(String thing) {
        press("do.check");
        notice(thing);
        sea("step.1", "check");
    }

    private void buildHome() {
        var bed = home.west();
        var door = home.north(3).east(2);
        var window = home.north(3).above();
        var lamp = home.north(2).west().above();
        server("empty timber frame and one of each furnishing", p -> {
            for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
                var pos = home.offset(x, 0, z);
                block(p, pos.below(), Blocks.SPRUCE_PLANKS);
                block(p, pos.above(3), Blocks.DARK_OAK_PLANKS);
                if (Math.abs(x) == 3 || Math.abs(z) == 3) for (int y = 0; y < 3; y++) {
                    if ((pos.equals(door) && y < 2) || (pos.equals(window.below()) && y == 1)) continue;
                    block(p, pos.above(y), Math.abs(x) == 3 && Math.abs(z) == 3 ? Blocks.SPRUCE_LOG : Blocks.BIRCH_PLANKS);
                }
            }
            block(p, lamp.below(), Blocks.STRIPPED_SPRUCE_LOG);
            var supplies = List.of(Items.BLUE_BED, Items.OAK_DOOR, Items.GLASS, Items.LANTERN);
            for (int i = 0; i < supplies.size(); i++) {
                check(p.getInventory().getItem(i + 1).isEmpty(), "free hotbar slot");
                p.getInventory().setItem(i + 1, new ItemStack(supplies.get(i)));
            }
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        place(1, bed, Blocks.BLUE_BED);
        missing("door");
        closeBook();
        place(2, door, Blocks.OAK_DOOR);
        missing("window");
        closeBook();
        place(3, window, Blocks.GLASS);
        missing("light");
        shot("starsdream-needs-light");
        closeBook();
        place(4, lamp, Blocks.LANTERN);
        server("bed, door, window and lit lantern together at the promised site", p -> {
            var level = p.serverLevel();
            check(level.getBlockState(bed).is(Blocks.BLUE_BED) && level.getBlockState(bed.west()).is(Blocks.BLUE_BED)
                    && level.getBlockState(door).is(Blocks.OAK_DOOR) && level.getBlockState(door.above()).is(Blocks.OAK_DOOR)
                    && level.getBlockState(window).is(Blocks.GLASS) && level.getBlockState(lamp).getLightEmission() >= 10,
                    "incomplete house");
            return true;
        });
        press("do.check");
        sea("step.2", "name");
    }

    private void place(int slot, BlockPos target, Block block) {
        doNext("select " + block, mc -> KeyMapping.click(mc.options.keyHotbarSlots[slot].getDefaultKey()));
        server("aim at support " + target.below().toShortString(), p -> {
            if (!p.getMainHandItem().is(block.asItem())) return false;
            check(p.getMainHandItem().getCount() == 1 && p.serverLevel().isEmptyBlock(target), "one paid placement");
            p.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atBottomCenterOf(target));
            return true;
        });
        client("use " + block, mc -> {
            if (mc.screen != null || !mc.isWindowActive() || !(mc.hitResult instanceof BlockHitResult hit)
                    || hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != Direction.UP
                    || !hit.getBlockPos().equals(target.below())) return false;
            KeyMapping.click(mc.options.keyUse.getDefaultKey());
            return true;
        });
        server("spent one and placed " + block, p -> p.getInventory().countItem(block.asItem()) == 0
                && p.serverLevel().getBlockState(target).is(block));
        if (block == Blocks.LANTERN) {
            server("look back from inside the cottage", p -> {
                stand(p, home.south(2));
                aim(p, home.north(2).above());
                return true;
            });
            shot("starsdream-cottage");
        }
        openDream();
        sea("step.1", "check");
    }

    private long invitationDay() {
        return promise.get("introduced").getAsLong();
    }

    private void scrollKey(int key, String label) {
        doNext(label, mc -> {
            DeskDriver.expect(mc.screen, "ShoreScreen");
            check(mc.screen.keyPressed(key, 0, 0), "unhandled " + label);
        });
    }

    private static List<Hit> landmarks(Screen screen) {
        return ((List<?>)read(screen, "hits")).stream().map(Hit.class::cast)
                .filter(h -> !h.illustration()).toList();
    }

    private void openScroll(boolean done) {
        press("shore");
        button(net.minecraft.network.chat.Component.literal("看画境"), false);
        client("painted sea dream, completed=" + done, mc -> {
            var screen = mc.screen;
            if (screen == null || !screen.getClass().getSimpleName().equals("ShoreScreen")
                    || read(screen, "image") == null) return false;
            ShorePictures.image(screen);
            var scene = (Scene)read(screen, "scene");
            if (!done) cover = scene.identity();
            check(!cover.isBlank() && cover.equals(scene.identity()) && scene.theme().equals("shore")
                    && scene.day() == invitationDay() + (done ? 1 : 0) && (boolean)read(screen, "live"),
                    "wrong cover or day");
            var dreams = scene.memories().stream().filter(m -> m.kind().equals("dream")).toList();
            var homes = scene.memories().stream().filter(m -> m.kind().equals("home")).toList();
            check(dreams.size() == 1 && dreams.getFirst().id().equals("dream:sea:" + invitationDay())
                    && dreams.getFirst().day() == invitationDay(), "missing original sea dream");
            check(homes.equals(done ? List.of(cottage) : List.of()), "unexpected homes " + homes);
            var hits = landmarks(screen);
            check(hits.stream().anyMatch(h -> h.id().equals(dreams.getFirst().id()))
                    && hits.stream().anyMatch(h -> h.id().startsWith("home:")) == done,
                    "wrong dream or cottage landmark");
            log("starsdream scroll day=" + scene.day() + " time=" + scene.time() + " homes=" + homes);
            return true;
        });
    }

    private void beforeNaming() {
        // The house passed inspection, but neither a furnished shell nor a site is a fulfilled dream.
        openScroll(false);
        shot("starsdream-scroll-before");
        scrollKey(InputConstants.KEY_ESCAPE, "return to inspected house");
        sea("step.2", "name");
        server("QA clock: next noon before naming; leave both event dates to the journal", p -> {
            p.serverLevel().setDayTime(invitationDay() * 24000L + 6000);
            return true;
        });
    }

    private void nameAndKeep() {
        press("do.name");
        client("type the name into the journal", mc -> {
            var s = mc.screen;
            var box = s.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                    .findFirst().orElseThrow();
            check(s.mouseClicked(box.getX() + 4, box.getY() + 5, 0) && s.getFocused() == box, "focus name");
            for (char c : NAME.toCharArray()) check(s.charTyped(c, 0), "type home name");
            check(box.getValue().equals(NAME), "home name input");
            return true;
        });
        shot("starsdream-name");
        press("do.name");
        named("keep");
        server("named home exists before the first album page", p -> {
            var d = journalData(p, true).getAsJsonObject("dream");
            check(state(d, "done", 3) && atHome(d) && d.get("page").getAsInt() == 0
                    && d.get("fulfilled").getAsLong() == invitationDay() + 1, "wrong completion date or source");
            var scene = Shore.request(p.serverLevel().getServer(), p.getUUID(), p.level().dimension(), "", "", 0, "");
            var homes = scene.memories().stream().filter(m -> m.kind().equals("home")).toList();
            check(homes.size() == 1 && cover.equals(scene.identity()), "expected one home before keep");
            cottage = homes.getFirst();
            check(cottage.id().startsWith("home:") && cottage.day() == d.get("fulfilled").getAsLong()
                    && cottage.title().equals(NAME) && cottage.story().equals(text("dream.home.sea").getString()),
                    "wrong home fact " + cottage);
            log("starsdream before keep: " + cottage);
            return true;
        });
        press("do.keep");
        named("album");
        server("one named page at the original site, not today's standing position", p -> {
            var d = journalData(p, true).getAsJsonObject("dream");
            check(state(d, "done", 3) && atHome(d) && !p.blockPosition().equals(home)
                    && d.get("name").getAsString().equals(NAME)
                    && d.get("fulfilled").getAsLong() >= d.get("introduced").getAsLong(), "named dream");
            keepsake = d.get("page").getAsInt();
            verifyAlbum(p);
            references(p, true, false);
            return true;
        });
        shot("starsdream-kept");
        press("do.album");
        client("open the actual album page", mc -> {
            if (mc.screen == null || !mc.screen.getClass().getSimpleName().equals("AlbumScreen")) return false;
            var page = (Album.Page) read(mc.screen, "page");
            check(page != null && page.place() && page.id() == keepsake && page.title().equals(NAME), "wrong keepsake");
            var cite = DeskDriver.control(mc.screen, "craftai.command.album.cite");
            check(cite != null && cite.getMessage().getContents() instanceof TranslatableContents caption
                    && caption.getArgs()[0].equals(page.code()), "wrong citation on album button");
            return true;
        });
        shot("starsdream-album");
        button(Album.text("delete"), false);
        button(Album.text("erase"), false);
        client("deleted citation is gone from the album", mc -> read(mc.screen, "page") == null
                && ((Album.View) read(mc.screen, "view")).pages().isEmpty());
        button(Component.literal("×"), false);
        openDream();
        named("keep");
        server("deleted page no longer on disk", p -> {
            check(saved(p, "album", true).getList("pages", Tag.TAG_COMPOUND).isEmpty(), "album deletion");
            return true;
        });
        shot("starsdream-unlinked");
        press("do.keep");
        named("album");
        server("only a new explicit keepsake restores a link", p -> {
            var next = journalData(p, true).getAsJsonObject("dream").get("page").getAsInt();
            check(next > keepsake, "reused deleted page ID");
            keepsake = next;
            verifyAlbum(p);
            return true;
        });
    }

    private void named(String code) {
        page("DREAM", v -> {
            var row = v.rows().getFirst();
            return action(row, code) && !action(row, code.equals("keep") ? "album" : "keep")
                    && row.lines().stream().anyMatch(c -> c.getString().contains(NAME));
        });
    }

    private void privacy() {
        press("do.hide");
        blank("hidden", "show");
        server("folded: retained privately, unavailable to story and suggestions", p -> {
            var d = journalData(p, true).getAsJsonObject("dream");
            check(d.get("hidden").getAsBoolean() && atHome(d) && d.get("page").getAsInt() == keepsake, "folded page");
            references(p, false, false);
            return true;
        });
        shot("starsdream-hidden");
        press("do.show");
        named("album");
        server("unfolded: same album page available", p -> {
            references(p, true, false);
            verifyAlbum(p);
            return true;
        });
        inspectScroll();
        confirm("forget");
        retired("gone");
        server("the separately saved album keeps its own page", p -> { verifyAlbum(p); return true; });
        shot("starsdream-forgotten");
    }

    private void inspectScroll() {
        // Last chance before Forget removes both facts. Compare dates under identical daylight.
        openScroll(true);
        scrollKey(InputConstants.KEY_LEFT, "rewind to invitation");
        client("dream still visible, no future home", mc -> {
            var s = mc.screen;
            var hits = landmarks(s);
            return (long)read(s, "day") == invitationDay() && !(boolean)read(s, "live")
                    && hits.stream().anyMatch(h -> h.id().equals("dream:sea:" + invitationDay()))
                    && hits.stream().noneMatch(h -> h.id().equals(cottage.id()));
        });
        shot("starsdream-timeline-before");
        scrollKey(InputConstants.KEY_RIGHT, "advance to naming");
        client("home appears on completion day", mc -> (long)read(mc.screen, "day") == cottage.day()
                && (boolean)read(mc.screen, "live") && landmarks(mc.screen).stream().anyMatch(h -> h.id().equals(cottage.id())));
        shot("starsdream-timeline-home");
        scrollKey(InputConstants.KEY_F1, "full canvas");
        fullCanvas(false);
        server("QA clock: sunset on the day the home was named", p -> {
            p.serverLevel().setDayTime((cottage.day() - 1) * 24000L + 11900);
            return true;
        });
        client("sunset on the same home", mc -> {
            var scene = (Scene)read(mc.screen, "scene");
            return scene.time() >= 11900 && scene.memories().contains(cottage);
        });
        shot("starsdream-scroll-sunset");
        server("QA clock: same evening, no new journal event", p -> {
            p.serverLevel().setDayTime((cottage.day() - 1) * 24000L + 18000);
            return true;
        });
        fullCanvas(true);
        server("QA summon MineAI on the dry platform and select by line of sight", p -> {
            try {
                var actor = CompanionSetup.prepare(p, p.blockPosition(), false);
                CompanionSetup.connect(p, actor);
                return true;
            } catch (Exception e) { throw new AssertionError("select local companion", e); }
        });
        client("two companions can sit at the real home", mc -> {
            var scene = (Scene)read(mc.screen, "scene");
            if (scene.identity().equals(cover)) return false;
            check(scene.memories().contains(cottage) && scene.memories().stream().anyMatch(m -> m.kind().equals("meet"))
                    && scene.memories().stream().noneMatch(m -> m.kind().equals("travel")), "home + new companion, no trip");
            return landmarks(mc.screen).stream().anyMatch(h -> h.id().equals("meet"));
        });
        shot("starsdream-scroll-together");
        var print = new ShorePictures();
        doNext("export our new home", mc -> {
            check(mc.screen.keyPressed(InputConstants.KEY_E, 0, 0), "save the wall print");
            print.snapshot(mc.screen);
        });
        client("finish the home print", mc -> read(mc.screen, "writing") == null);
        server("the two of us on the jetty at 4K", p -> { print.verify(); return true; });
        client("print saved", mc -> (int)read(mc.screen, "ticks") >= (int)read(mc.screen, "until"));
        doNext("record the companion and home scene for a desktop render check", mc -> {
            try {
                java.nio.file.Files.writeString(java.nio.file.Path.of("home-scene.json"),
                        new com.google.gson.Gson().toJson(read(mc.screen, "scene")),
                        java.nio.file.StandardOpenOption.CREATE_NEW);
            } catch (IOException error) { throw new AssertionError(error); }
        });
        scrollKey(InputConstants.KEY_F1, "restore controls");
        doNext("click the cottage itself", mc -> {
            ShorePictures.clickMemory(mc.screen, cottage.id(), false);
            check(cottage.equals(read(mc.screen, "selected")), "wrong cottage story");
        });
        shot("starsdream-scroll-home");
        scrollKey(InputConstants.KEY_ESCAPE, "close cottage story");
        scrollKey(InputConstants.KEY_ESCAPE, "back to the unfolded dream");
        named("album");
    }

    private void fullCanvas(boolean night) {
        client(night ? "warm windows at night" : "daylight canvas", mc -> {
            var s = mc.screen;
            var scene = (Scene)read(s, "scene");
            if ((int)read(s, "ticks") < (int)read(s, "until") || scene.time() < (night ? 18000 : 6000)) return false;
            check((boolean)read(s, "clean") && s.children().isEmpty() && scene.weather().equals("clear")
                    && scene.time() < (night ? 22000 : 11000) && scene.day() == cottage.day()
                    && scene.memories().contains(cottage), "wrong light or home on clean canvas");
            var image = ShorePictures.image(s);
            // A clock refresh can reach the screen before the next painted frame. Sample the
            // open sky across the canvas so a single twinkling star cannot pass as daylight.
            int skyBlue = 0;
            // Right half is forest canopy or roof; measure only the open western sky.
            for (int x = 0; x < 130; x++) skyBlue += image.getRGB(x, 2) & 255;
            skyBlue /= 130;
            if (night ? skyBlue > 100 : skyBlue < 140) return false;
            var house = landmarks(s).stream().filter(h -> h.id().equals(cottage.id())).findFirst().orElseThrow();
            int warm = 0;
            for (int y = house.y() + house.h() / 2; y < house.y() + house.h(); y++)
                for (int x = house.x(); x < house.x() + house.w(); x++) {
                    int rgb = image.getRGB(x, y);
                    if ((rgb >> 16 & 255) >= 240 && (rgb >> 8 & 255) >= 160 && (rgb & 255) < 200) warm++;
                }
            log("starsdream clean day=" + scene.day() + " time=" + scene.time()
                    + " sky blue=" + skyBlue + " warm pixels=" + warm);
            check(!night || warm >= 12, "no warm light in the cottage");
            return true;
        });
        shot(night ? "starsdream-scroll-night" : "starsdream-scroll-day");
    }

    private void confirm(String action) {
        press("do." + action);
        client("confirm " + action, mc -> {
            var s = mc.screen;
            var back = BookControls.button(s, text("back"));
            // 'Forget' also stays in the toolbar. Click its confirmation beside Back.
            var yes = s.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                    .filter(b -> b.visible && b.getY() == back.getY() && b.getMessage().equals(text("do." + action)))
                    .findFirst().orElseThrow();
            BookControls.click(s, yes);
            return true;
        });
    }

    private void decline() {
        // Only an explicit request can start over. Decline a different dream, then earn a new first.
        press("do.offer");
        sea("ask", "yes");
        press("do.change");
        page("DREAM", v -> v.rows().getFirst().title().equals(text("dream.garden")));
        confirm("decline");
        blank("declined", "offer");
        closeBook();
        server("four planks for a fresh experience", p -> {
            check(p.getInventory().getItem(8).isEmpty() && p.getInventory().countItem(Items.CRAFTING_TABLE) == 0,
                    "fresh crafting supplies");
            p.getInventory().setItem(8, new ItemStack(Items.OAK_PLANKS, 4));
            p.inventoryMenu.broadcastChanges();
            return true;
        });
        doNext("inventory", mc -> KeyMapping.click(mc.options.keyInventory.getDefaultKey()));
        client("arrange four planks in the actual inventory grid", mc -> {
            if (!(mc.screen instanceof InventoryScreen)) return false;
            var menu = mc.player.inventoryMenu;
            if (!menu.getSlot(44).getItem().is(Items.OAK_PLANKS)) return false;
            mc.gameMode.handleInventoryMouseClick(menu.containerId, 44, 0, ClickType.PICKUP, mc.player);
            for (int i = 1; i <= 4; i++)
                mc.gameMode.handleInventoryMouseClick(menu.containerId, i, 1, ClickType.PICKUP, mc.player);
            return true;
        });
        client("take the crafted workbench", mc -> {
            var menu = mc.player.inventoryMenu;
            if (!menu.getSlot(0).getItem().is(Items.CRAFTING_TABLE)) return false;
            mc.gameMode.handleInventoryMouseClick(menu.containerId, 0, 0, ClickType.QUICK_MOVE, mc.player);
            return true;
        });
        server("4 planks -> 1 crafting table", p -> p.getInventory().countItem(Items.OAK_PLANKS) == 0
                && p.getInventory().countItem(Items.CRAFTING_TABLE) == 1);
        doNext("leave inventory", mc -> mc.screen.keyPressed(InputConstants.KEY_ESCAPE, 0, 0));
        openDream();
        retired("declined");
        shot("starsdream-declined");
        press("tab.history");
        page("HISTORY", v -> v.rows().stream().anyMatch(r -> r.id().equals("first:table"))
                && v.rows().stream().anyMatch(r -> r.id().equals("first:emerald")));
        shot("starsdream-firsts");
    }

    private void retired(String status) {
        blank(status, "offer");
        // Consideration runs every 60 server ticks. Existing firsts remain eligible as experiences.
        server("wait two invitation cycles after " + status, new java.util.function.Predicate<ServerPlayer>() {
            private int until;
            @Override public boolean test(ServerPlayer p) {
                int now = p.serverLevel().getServer().getTickCount();
                if (until == 0) until = now + 120;
                return now >= until;
            }
        });
        server(status + ": no site, title, reference or fresh invitation", p -> {
            var data = journalData(p, true);
            var d = data.getAsJsonObject("dream");
            check(d.get("state").getAsString().equals(status) && d.get("idea").getAsString().isEmpty()
                    && d.get("name").getAsString().isEmpty() && !d.has("site") && d.get("page").getAsInt() == 0
                    && d.get("stage").getAsInt() == 0, "retired dream retained a reference");
            var firsts = data.getAsJsonObject("firsts");
            check(firsts.has("emerald") && (status.equals("gone") || firsts.has("table")), "missing firsts");
            references(p, false, false);
            return true;
        });
        blank(status, "offer");
    }

    // Read the same mention gate used by StarStudio.context and the recommendation used by Playbook.
    // No companion session or artificial studio permission is needed.
    private void references(ServerPlayer p, boolean mention, boolean suggest) {
        try {
            var get = Class.forName("longlong.worksite.StarBook").getDeclaredMethod("get", ServerPlayer.class, boolean.class);
            get.setAccessible(true);
            var d = read(read(get.invoke(null, p, false), "data"), "dream");
            var gate = Class.forName("longlong.worksite.StarDreams").getDeclaredMethod("mayMention", ServerPlayer.class, d.getClass());
            gate.setAccessible(true);
            var tonight = StarJournal.class.getDeclaredMethod("tonight", ServerPlayer.class);
            tonight.setAccessible(true);
            String line = (String) tonight.invoke(null, p);
            if (invitation == null) {
                check(suggest && !line.isBlank(), "no initial suggestion");
                invitation = line;
            }
            check((boolean) gate.invoke(null, p, d) == mention && invitation.equals(line) == suggest
                    && !line.contains(NAME), "wrong mention or suggestion policy");
            log("starsdream: mayMention=" + mention + ", tonight invitation=" + suggest);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static Object read(Object object, String name) {
        try {
            var field = object.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(object);
        } catch (ReflectiveOperationException e) { throw new AssertionError(name, e); }
    }

    private static boolean state(JsonObject d, String state, int stage) {
        return d.get("state").getAsString().equals(state) && d.get("stage").getAsInt() == stage
                && d.get("idea").getAsString().equals("sea");
    }

    private boolean atHome(JsonObject d) {
        var site = d.getAsJsonObject("site");
        return site != null && site.get("world").getAsString().equals("minecraft:overworld")
                && site.get("pos").getAsLong() == home.asLong();
    }

    private static CompoundTag saved(ServerPlayer p, String book, boolean flush) {
        // NeoForge queues SavedData writes. Wait for the new bytes, not just a pre-existing file.
        // On re-entry, read the previous server's save before requesting any new write.
        if (flush) p.serverLevel().getDataStorage().save();
        IOUtilities.waitUntilIOWorkerComplete();
        var file = p.serverLevel().getServer().getWorldPath(LevelResource.ROOT)
                .resolve("data/ourscraft_" + book + "_" + p.getUUID() + ".dat");
        try {
            return NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data");
        } catch (IOException e) { throw new AssertionError("read trial " + book, e); }
    }

    private static JsonObject journalData(ServerPlayer p, boolean flush) {
        var stars = saved(p, "stars", flush);
        check(stars.getInt("format") == 1, "star journal format");
        var data = JsonParser.parseString(new String(stars.getByteArray("journal"), StandardCharsets.UTF_8)).getAsJsonObject();
        log("starsdream disk: " + data.get("dream") + ", firsts=" + data.getAsJsonObject("firsts").keySet());
        return data;
    }

    private void verifyAlbum(ServerPlayer p) {
        var album = saved(p, "album", true);
        var pages = album.getList("pages", Tag.TAG_COMPOUND);
        check(album.getUUID("owner").equals(p.getUUID()) && album.getString("dimension").equals("minecraft:overworld")
                && pages.size() == 1, "one keepsake in the owner's album");
        var row = pages.getCompound(0);
        check(keepsake > 0 && row.getInt("id") == keepsake && row.getString("source").equals("H")
                && row.getString("title").equals(NAME) && row.getLong("place") == home.asLong()
                && row.getLong("day") > 0 && row.getLong("until") == 0, "wrong album source");
        log("starsdream album H" + keepsake + " " + NAME + " at " + home.toShortString());
    }
}
