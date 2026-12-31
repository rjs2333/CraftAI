package ourscraft.trial;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import longlong.worksite.Shore;
import longlong.worksite.ShoreData;
import longlong.worksite.ShoreData.Memory;
import longlong.worksite.ShoreData.Scene;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.fml.ModList;
import static org.lwjgl.glfw.GLFW.*;
import static ourscraft.trial.StarGraduateProof.read;
import static ourscraft.trial.Trial.*;

/** No direct journal writes: play the live screen and compare its receipts with the integrated server. */
final class ShoreStage extends StarActions {
    private final ShorePictures pictures = new ShorePictures();
    private MinecraftServer departing;
    private boolean reopen;
    private String identity;
    private Memory hidden;
    private long favorite;
    private boolean old, atm;

    boolean reload() {
        boolean request = reopen;
        reopen = false;
        return request;
    }

    @Override protected void setup(ServerPlayer owner, BlockPos site) throws Exception {
        String scene = Files.readString(Path.of("scenario.txt")).strip();
        old = scene.equals("shoreold");
        atm = scene.equals("shoreatm");
        check(ModList.get().isLoaded("ftbquests") == atm, "unexpected runtime");
        if (old) new StarUpgradeStage().legacy(owner, false);
        client("world ready", mc -> mc.screen == null && mc.player != null);
        journal();
        shot("shore-entry");
        sample("StarScreen");
        if (old) {
            press("shore");
            albumButton("翻开相册");
            client("upgraded camera off by default", mc -> !album(mc.screen).automatic());
            albumButton("开启自动摄影");
            client("legacy opt in", mc -> album(mc.screen).automatic());
            albumButton("关闭自动摄影");
            client("legacy opt out", mc -> !album(mc.screen).automatic());
            albumButton("下一页");
            client("legacy pages have no invented photographs", mc -> album(mc.screen).prints().isEmpty()
                    && has(album(mc.screen).scene(), "lights"));
            shot("album-legacy");
            albumButton("封面");
            albumButton("换封面");
            albumButton("麦田村庄");
            client("village cover does not imply a visit", mc -> album(mc.screen).scene().theme().equals("village")
                    && !has(album(mc.screen).scene(), "village"));
            shot("album-wheat");
            albumButton("换封面");
            albumButton("海边留灯");
            client("original cover", mc -> album(mc.screen).scene().theme().equals("shore"));
            albumButton("看画境");
        } else open();
        visible("first view", s -> {
            identity = s.identity();
            check(!identity.isBlank() && s.favorites().isEmpty(), "new cover expected");
            if (old) {
                check(has(s, "lights") && !has(s, "sale") && !has(s, "emerald"), "old lamps without a sale");
            } else if (atm) {
                check(s.memories().stream().filter(m -> m.kind().equals("star")).map(Memory::id).toList()
                        .equals(List.of("first:star")) && has(s, "perfect") && has(s, "photo")
                        && byId(s, "first:star") != null && byId(s, "first:star_altar") != null
                        && byId(s, "first:steel") != null && byId(s, "first:infuser") != null
                        && byId(s, "first:star_craft") == null, "altar, pickup and homecoming are different facts");
            } else check(s.memories().isEmpty(), "fresh journal");
            return true;
        });
        shot("shore-" + (old ? "legacy" : atm ? "graduation" : "new"));
        if (!old && !atm) {
            firstSteps(site);
            firstEmerald();
            gallery();
        }
        sample("ShoreScreen");
        timeline();
        exerciseCover(owner.getUUID());
        if (!old && !atm) {
            visible("theme survived reload", s -> s.theme().equals("aurora"));
            changeTheme(7, 0);
            seasons();
            resize(960, 720, 3);
            changeTheme(0, 4);
            changeTheme(4, 0);
            resize(1280, 720, 2);
        }
        key(GLFW_KEY_END, "now");
        export();
        key(GLFW_KEY_ESCAPE, "back to stars");
        page("TONIGHT", v -> true);
        server("final receipts", p -> {
            if (old) new StarUpgradeStage().legacy(p, false);
            var s = serverScene(p);
            check(s.favorites().equals(List.of(favorite)) && hidden.equals(byId(s, hidden.id())),
                    "restored memory and favorite after leaving the screen");
            log("PASS " + scene + " clicks, replay, save/rejoin, restore and export");
            return true;
        });
        if (!old && !atm) {
            forgetEmerald();
            shortAnimation();
        }
        if (old) cameraDisabled();
    }

    private void cameraDisabled() {
        press("shore");
        albumButton("翻开相册");
        client("opt out persisted after reload", mc -> !album(mc.screen).automatic());
        server("drop birch on upgraded save with camera disabled", p -> {
            check(byId(serverScene(p), "first:log") == null, "unexpected earlier pickup");
            var drop = new ItemEntity(p.serverLevel(), p.getX(), p.getY(), p.getZ(),
                    new ItemStack(Items.BIRCH_LOG), 0, 0, 0);
            drop.setNoPickUpDelay();
            return p.serverLevel().addFreshEntity(drop);
        });
        server("pickup created a real first", p -> p.getInventory().countItem(Items.BIRCH_LOG) > 0
                && byId(serverScene(p), "first:log") != null);
        client("no location or negative while disabled", mc -> {
            var b = album(mc.screen);
            return !b.automatic() && byId(b.scene(), "first:log") != null && b.prints().isEmpty();
        });
        albumButton("开启自动摄影");
        client("enabling later cannot backfill", mc -> album(mc.screen).automatic()
                && album(mc.screen).prints().isEmpty());
        albumButton("关闭自动摄影");
        client("disabled again", mc -> !album(mc.screen).automatic());
        albumButton("封面");
        albumButton("最新一页");
        shot("album-opt-out");
        server("no delayed exposure", p -> {
            var b = longlong.worksite.TimeAlbum.open(p.serverLevel().getServer(), p.getUUID(),
                    p.level().dimension(), "", "", 0, "");
            check(!b.automatic() && b.prints().isEmpty(), "unexpected negative or coordinates");
            log("PASS disabled: birch log first, no photo or position, no backfill");
            return true;
        });
    }

    private void shortAnimation() {
        String recipe = """
                {"version":1,"name":"Blink","width":1,"height":1,"frames":[
                 {"name":"a"},{"name":"b"},{"name":"c","ops":[{"op":"pixel","color":"#FF0000"}]}]}
                """;
        server("third frame only, default duration", p -> {
            var status = Shore.illustrate(p.serverLevel().getServer(), p.getUUID(), p.level().dimension(),
                    identity, hidden, "Blink", "100 ms", recipe);
            check(status.equals("ok"), "save animation: " + status);
            return true;
        });
        verifyBlink("before restart");
        doNext("close before blink reload", mc -> mc.setScreen(null));
        server("restart after saving Blink", p -> {
            departing = p.serverLevel().getServer();
            reopen = true;
            return true;
        });
        server("new logical server", p -> p.serverLevel().getServer() != departing);
        client("back in world", mc -> mc.screen == null && mc.player != null);
        journal();
        open();
        verifyBlink("after restart");
    }

    private void verifyBlink(String when) {
        visible("Blink " + when, s -> {
            var m = byId(s, hidden.id());
            return m != null && m.art() != null && m.art().title().equals("Blink")
                    && m.art().animation().frames().stream().map(ShoreData.Frame::duration).toList()
                    .equals(List.of(100,100,100));
        });
        doNext("watch blink " + when, mc -> ShoreFrames.watchBlink(hidden.id()));
        client("two full cycles " + when, mc -> ShoreFrames.blinkComplete());
    }

    private static final List<String> THEMES = List.of("海边留灯", "绯红熔河", "静紫浮岛", "末地云城",
            "珊瑚浅海", "麦田村庄", "晶洞星河", "极光雪原");
    private Scene baseline;

    private void gallery() {
        visible("before theme change", s -> {
            baseline = s;
            return s.theme().equals("shore");
        });
        for (int i = 1; i < THEMES.size(); i++) changeTheme(i - 1, i);
    }

    private void changeTheme(int from, int to) {
        button(net.minecraft.network.chat.Component.literal("换景 · " + THEMES.get(from)), false);
        if (from == 0) shot("shore-gallery-" + to);
        button(net.minecraft.network.chat.Component.literal(THEMES.get(to)), false);
        var code = ShoreData.THEMES.get(to);
        visible("theme " + code, s -> {
            if (!s.theme().equals(code)) return false;
            if (s.day() == baseline.day() && s.favorites().isEmpty())
                check(s.memories().equals(baseline.memories()), "theme changed a fact");
            return true;
        });
        shot("shore-theme-" + from + "-" + code);
    }

    private void resize(int width, int height, int scale) {
        doNext("set GUI scale and window", mc -> {
            mc.getWindow().setWindowed(width, height);
            mc.options.guiScale().set(scale);
            mc.resizeDisplay();
        });
        client("window resized", mc -> {
            var w = mc.getWindow();
            if (w.getWidth() != width || w.getHeight() != height || w.getGuiScale() != scale) return false;
            check(mc.screen.width == width / scale && mc.screen.height == height / scale, "logical layout");
            return true;
        });
        shot("shore-" + width + "-gui" + scale);
        sample("ShoreScreen");
    }

    private void forgetEmerald() {
        press("tab.history");
        page("HISTORY", v -> v.rows().stream().anyMatch(r -> r.id().equals("first:emerald")));
        page("HISTORY", v -> v.rows().stream().map(longlong.worksite.StarJournal.Row::id)
                .filter(id -> id.startsWith("first:")).toList()
                .equals(List.of("first:emerald", "first:log", "first:village")));
        shot("step-journal");
        press("first.emerald");
        press("do.delete");
        button(longlong.worksite.StarJournal.text("do.delete"), false);
        page("HISTORY", v -> v.rows().stream().noneMatch(r -> r.id().equals("first:emerald")));
        open();
        visible("forgotten emerald", s -> !has(s, "emerald") && has(s, "dream"));
        shot("shore-deleted");
        server("repick after forgetting", p -> {
            var drop = new ItemEntity(p.serverLevel(), p.getX(), p.getY(), p.getZ(), new ItemStack(Items.EMERALD));
            drop.setNoPickUpDelay();
            check(p.serverLevel().addFreshEntity(drop), "second emerald");
            return true;
        });
        server("two emeralds", p -> p.getInventory().countItem(Items.EMERALD) == 2);
        doNext("allow sample", mc -> {});
        visible("repick never recreates a first", s -> !has(s, "emerald"));
        server("retired first", p -> {
            check(!has(serverScene(p), "emerald"), "deleted first returned");
            return true;
        });
    }

    private static Scene serverScene(ServerPlayer p) {
        return Shore.request(p.serverLevel().getServer(), p.getUUID(), p.level().dimension(), "", "", 0, "");
    }

    private static Memory byId(Scene scene, String id) {
        return scene.memories().stream().filter(m -> m.id().equals(id)).findFirst().orElse(null);
    }

    private static boolean has(Scene scene, String kind) {
        return scene.memories().stream().anyMatch(m -> m.kind().equals(kind));
    }

    private void sample(String name) {
        doNext("start " + name + " frame sample", mc -> ShoreFrames.begin(name));
        client(name + " frame intervals", ShoreFrames::report);
    }

    private void visible(String label, Predicate<Scene> test) {
        client(label, mc -> {
            Screen screen = mc.screen;
            if (screen == null || !screen.getClass().getSimpleName().equals("ShoreScreen")) return false;
            var s = (Scene)read(screen, "scene");
            if (s == null || read(screen, "image") == null || !test.test(s)) return false;
            check(s.version() == 1 && identity.equals(s.identity()) && s.day() > 0
                    && s.time() >= 0 && s.time() < 24000 && s.moon() >= 0 && s.moon() < 8, "scene contract");
            var ids = new HashSet<String>();
            long last = 0;
            for (var m : s.memories()) {
                check(ids.add(m.id()) && m.day() >= last && !m.title().isBlank() && !m.story().isBlank(),
                        "duplicate, out-of-order or empty memory " + m.id());
                last = m.day();
            }
            log("shore " + label + " day=" + s.day() + " time=" + s.time() + " moon=" + s.moon()
                    + " season=" + s.season() + " weather=" + s.weather()
                    + " events=" + s.memories().stream().map(m -> m.day() + ":" + m.kind()).toList());
            ShorePictures.image(screen);
            return true;
        });
    }

    private void open() {
        press("shore");
        button(net.minecraft.network.chat.Component.literal("看画境"), false);
        client("live shore loaded", mc -> mc.screen != null
                && mc.screen.getClass().getSimpleName().equals("ShoreScreen") && read(mc.screen, "image") != null);
    }

    private void key(int key, String label) {
        doNext(label, mc -> {
            DeskDriver.expect(mc.screen, "ShoreScreen");
            check(mc.screen.keyPressed(key, 0, 0), "unhandled " + label);
        });
    }

    private void timeline() {
        key(GLFW_KEY_HOME, "before");
        client("day zero", mc -> (long)read(mc.screen, "day") == 0);
        shot("shore-before");
        key(GLFW_KEY_RIGHT, "next day");
        client("day one", mc -> (long)read(mc.screen, "day") == 1);
        key(GLFW_KEY_LEFT, "previous day");
        client("day zero again", mc -> (long)read(mc.screen, "day") == 0);
        key(GLFW_KEY_SPACE, "play");
        client("replaying", mc -> (boolean)read(mc.screen, "playing"));
        client("reached today", mc -> !(boolean)read(mc.screen, "playing") && (boolean)read(mc.screen, "live"));
        doNext("drag from today to the beginning", mc -> {
            var s = mc.screen;
            int right = s.width - 12, y = s.height - 31;
            check(s.mouseClicked(right, y, 0) && s.mouseDragged(12, y, 0, 12 - right, 0), "timeline drag");
            s.mouseReleased(12, y, 0);
            check((long)read(s, "day") == 0, "timeline target");
        });
        key(GLFW_KEY_END, "today");
        doNext("click visible landmark", mc -> {
            var s = (Scene)read(mc.screen, "scene");
            String id = old ? s.memories().stream().filter(m -> m.kind().equals("lights")).findFirst().orElseThrow().id()
                    : atm ? "first:star" : "first:emerald";
            ShorePictures.clickMemory(mc.screen, id, false);
        });
        shot("shore-landmark");
        key(GLFW_KEY_ESCAPE, "close detail");
    }

    static boolean arrive(ServerPlayer p) {
        var level = p.serverLevel();
        var tags = net.minecraft.tags.StructureTags.VILLAGE;
        var pos = level.findNearestMapStructure(tags, new BlockPos(7, 79, -6), 60, false);
        check(pos != null, "expected village");
        for (var ground : BlockPos.spiralAround(pos, 32, net.minecraft.core.Direction.EAST,
                net.minecraft.core.Direction.SOUTH)) {
            level.getChunkAt(ground);
            var step = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ground);
            if ((!level.structureManager().getStructureWithPieceAt(step, tags).isValid()
                    && !level.structureManager().getStructureWithPieceAt(step.below(), tags).isValid())
                    || !level.getBlockState(step).getCollisionShape(level, step).isEmpty()) continue;
            log("survival village arrival " + step.toShortString());
            p.teleportTo(step.getX() + .5, step.getY(), step.getZ() + .5);
            return true;
        }
        throw new AssertionError("no walkable village piece at " + pos);
    }

    private byte[] villagePhoto;

    private void albumButton(String name) {
        button(net.minecraft.network.chat.Component.literal(name), false);
    }

    private static longlong.worksite.TimeAlbum.Book album(Screen screen) {
        return (longlong.worksite.TimeAlbum.Book)read(screen, "book");
    }

    private void firstSteps(BlockPos start) {
        key(GLFW_KEY_ESCAPE, "back to stars before arrival");
        press("shore");
        client("blank album", mc -> album(mc.screen) != null && album(mc.screen).scene().memories().isEmpty());
        shot("album-cover");
        albumButton("翻开相册");
        shot("album-title");
        client("fresh camera off by default", mc -> !album(mc.screen).automatic());
        albumButton("开启自动摄影");
        client("camera enabled", mc -> album(mc.screen).automatic());
        doNext("return to first person", mc -> mc.setScreen(null));
        server("enter generated snow village", ShoreStage::arrive);
        server("village photo developed", p -> {
            var book = longlong.worksite.TimeAlbum.open(p.serverLevel().getServer(), p.getUUID(),
                    p.level().dimension(), "", "", 0, "");
            var print = book.prints().get("first:village");
            if (print == null || print.png().length == 0) return false;
            try {
                var image = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(print.png()));
                check(image.getWidth() == 960 && image.getHeight() == 540, "print size");
                var palette = new HashSet<Integer>();
                for (int x = 0; x < 960; x+=8)
                    for (int y = 0; y < 540; y+=8) palette.add(image.getRGB(x,y));
                check(palette.size() > 150, "empty landscape");
            } catch (java.io.IOException failed) { throw new AssertionError(failed); }
            villagePhoto = print.png().clone();
            log("village " + print.place() + " PNG bytes " + villagePhoto.length);
            return true;
        });
        client("camera untouched", mc -> mc.getCameraEntity() == mc.player && mc.options.getCameraType().isFirstPerson());
        shot("album-player");
        journal();
        press("shore");
        albumButton("翻开相册");
        albumButton("下一页");
        client("on photo page", mc -> read(mc.screen, "picture") != null && (int)read(mc.screen,"page") == 0);
        shot("album-first");
        doNext("zoom", mc -> check(mc.screen.mouseClicked(mc.screen.width*.3,mc.screen.height*.5,0),"photo"));
        shot("album-zoom");
        doNext("close zoom", mc -> mc.screen.keyPressed(GLFW_KEY_ESCAPE,0,0));
        albumButton("夹书签");
        albumButton("取下书签");
        albumButton("封面");
        albumButton("看画境");
        visible("first village, no log", s -> byId(s, "first:village") != null && !has(s, "log"));
        shot("step-village");
        doNext("read the sign", mc -> ShorePictures.clickMemory(mc.screen, "first:village", false));
        key(GLFW_KEY_ESCAPE, "close village");
        server("day two: return and drop birch log", p -> {
            p.teleportTo(start.getX() + .5, start.getY(), start.getZ() + .5);
            p.serverLevel().setDayTime(30000);
            var drop = new ItemEntity(p.serverLevel(), p.getX(), p.getY(), p.getZ(),
                    new ItemStack(Items.BIRCH_LOG), 0, 0, 0);
            drop.setNoPickUpDelay();
            return p.serverLevel().addFreshEntity(drop);
        });
        server("birch in bag", p -> p.getInventory().countItem(Items.BIRCH_LOG) == 1);
        visible("log and village", s -> byId(s, "first:log") != null && byId(s,"first:log").day() == 2
                && byId(s, "first:village").day() == 1 && !has(s, "steel") && !has(s, "machine") && !has(s, "star"));
        server("log photo developed separately", p -> {
            var book = longlong.worksite.TimeAlbum.open(p.serverLevel().getServer(), p.getUUID(),
                    p.level().dimension(), "", "", 0, "");
            var print = book.prints().get("first:log");
            if (print == null || print.png().length == 0) return false;
            check(!java.util.Arrays.equals(print.png(), villagePhoto), "duplicate plates");
            return true;
        });
        key(GLFW_KEY_ESCAPE, "leave landscape for log print");
        press("shore");
        albumButton("最新一页");
        client("latest page is the birch log", mc -> {
            var b = album(mc.screen);
            return b.scene().memories().get((int)read(mc.screen,"page")).id().equals("first:log")
                    && read(mc.screen,"picture") != null;
        });
        shot("album-log");
        albumButton("封面");
        albumButton("看画境");
        visible("landscape after log print", s -> has(s, "log"));
        shot("step-log");
        doNext("read the log", mc -> ShorePictures.clickMemory(mc.screen, "first:log", false));
        key(GLFW_KEY_ESCAPE, "close log");
        key(GLFW_KEY_HOME, "before arrival");
        client("no day zero hotspots", mc -> ((List<?>)read(mc.screen, "hits")).isEmpty());
        key(GLFW_KEY_RIGHT, "arrival");
        client("before birch", mc -> {
            var hits = ((List<?>)read(mc.screen, "hits")).stream().map(longlong.worksite.ShoreArt.Hit.class::cast)
                    .map(longlong.worksite.ShoreArt.Hit::id).toList();
            return hits.contains("first:village") && !hits.contains("first:log");
        });
        key(GLFW_KEY_END, "return");
    }

    private void firstEmerald() {
        server("fixture day three, drop one emerald", p -> {
            check(p.getInventory().countItem(Items.EMERALD) == 0, "new bag");
            p.serverLevel().setDayTime(48000 + 11900);
            var drop = new ItemEntity(p.serverLevel(), p.getX(), p.getY() + .1, p.getZ(),
                    new ItemStack(Items.EMERALD), 0, 0, 0);
            drop.setNoPickUpDelay();
            check(p.serverLevel().addFreshEntity(drop), "emerald drop");
            return true;
        });
        server("pickup, not a sale", p -> p.getInventory().countItem(Items.EMERALD) == 1);
        visible("live pickup and spontaneous dream", s -> {
            var m = byId(s, "first:emerald");
            return m != null && m.day() == 3 && s.day() == 3 && has(s, "dream") && !has(s, "sale");
        });
        shot("shore-sunset");
    }

    private void exerciseCover(UUID owner) {
        doNext("bookmark today", mc -> favorite = (long)read(mc.screen, "day"));
        key(GLFW_KEY_F, "favorite");
        visible("favorite saved", s -> s.favorites().equals(List.of(favorite)));
        key(GLFW_KEY_HOME, "jump away");
        button(net.minecraft.network.chat.Component.literal("看收藏"), false);
        client("favorite jump", mc -> (long)read(mc.screen, "day") == favorite);
        if (!old && !atm)
            doNext("select log for decoration and persistence", mc -> ShorePictures.clickMemory(mc.screen, "first:log", false));
        else key(GLFW_KEY_TAB, "read latest");
        doNext("record selected memory", mc -> {
            hidden = (Memory)read(mc.screen, "selected");
            check(hidden != null, "no selected memory");
        });
        if (!old && !atm) {
            server("fixture: local paint validator, no paired studio", p -> {
                check(!paint(p, identity + "-wrong", List.of("0")).equals("ok"), "wrong cover");
                check(!paint(p, identity, List.of("0", "00")).equals("ok"), "ragged pixels");
                check(paint(p, identity, List.of("..0..", ".010.", "01110", ".010.", "..0..")).equals("ok"),
                        "visible memory decoration");
                return true;
            });
            visible("local art reached the open screen", s -> {
                var m = byId(s, hidden.id());
                if (m == null || m.art() == null) return false;
                check(m.story().equals(hidden.story()) && m.art().title().equals("窗前的星"), "art replaced source");
                hidden = m;
                return true;
            });
            shot("shore-illustrated");
            button(net.minecraft.network.chat.Component.literal("配画"), false);
            button(net.minecraft.network.chat.Component.literal("试画灯塔"), false);
            shot("pixelbolt-preview");
            button(net.minecraft.network.chat.Component.literal("保存配画"), false);
            button(net.minecraft.network.chat.Component.literal("保存配画"), false);
            visible("Pixelbolt sample persisted", s -> {
                var m = byId(s, hidden.id());
                if (m == null || m.art() == null || m.art().animation() == null) return false;
                check(m.story().equals(hidden.story()) && m.art().animation().frames().size() == 4
                        && m.art().recipe().contains("Moonwick"), "wrong Pixelbolt project");
                hidden = m;
                return true;
            });
            for (int frame = 0; frame < 4; frame++) {
                int index = frame;
                client("Pixelbolt lit window " + index, mc -> {
                    long t = (long)read(mc.screen, "frame");
                    if (t < 0 || t * 50 % 2000 / 500 != index) return false;
                    var hit = ((List<?>)read(mc.screen, "hits")).stream().map(longlong.worksite.ShoreArt.Hit.class::cast)
                            .filter(h -> h.illustration() && h.id().equals(hidden.id())).findFirst().orElseThrow();
                    var image = ShorePictures.image(mc.screen);
                    var art = hidden.art();
                    var rows = art.at(t * 50);
                    for (int y = 0; y < rows.size(); y++) for (int x = 0; x < rows.get(y).length(); x++) {
                        int c = ShoreData.DIGITS.indexOf(rows.get(y).charAt(x));
                        if (c >= 0) check((image.getRGB(hit.x()+x, hit.y()+y) & 0xffffff)
                                == Integer.decode(art.palette().get(c)), "live frame differs from baked pixels");
                    }
                    return true;
                });
                shot("pixelbolt-frame-" + index);
            }
            doNext("open original after painting", mc -> ShorePictures.clickMemory(mc.screen, hidden.id(), false));
            key(GLFW_KEY_ESCAPE, "close original");
            doNext("open attached animation", mc -> ShorePictures.clickMemory(mc.screen, hidden.id(), true));
        }
        key(GLFW_KEY_H, "hide selected");
        visible("hidden", s -> byId(s, hidden.id()) == null);
        shot("shore-hidden");
        server("save with hidden memory", p -> {
            check(byId(serverScene(p), hidden.id()) == null, "hide on server");
            if (!old && !atm) check(!paint(p, identity, List.of("0")).equals("ok"), "hidden write accepted");
            departing = p.serverLevel().getServer();
            reopen = true;
            return true;
        });
        server("fresh server, same owner", p -> {
            check(departing != p.serverLevel().getServer() && owner.equals(p.getUUID()), "restart");
            departing = null;
            var s = serverScene(p);
            check(identity.equals(s.identity()) && s.favorites().equals(List.of(favorite))
                    && byId(s, hidden.id()) == null, "cover state lost");
            return true;
        });
        // JEI rebuilds the entire ingredient index on the render thread after the server is live.
        client("returned to world", atm ? 2400 : 600, mc -> mc.screen == null && mc.player != null);
        journal();
        open();
        visible("rejoined", s -> byId(s, hidden.id()) == null && s.favorites().equals(List.of(favorite)));
        if (!old && !atm) {
            key(GLFW_KEY_ESCAPE, "stars after rejoin");
            press("shore");
            albumButton("翻开相册");
            albumButton("下一页");
            client("saved village and hidden log", mc -> {
                var b = album(mc.screen);
                return b.automatic() && read(mc.screen,"picture") != null && b.scene().theme().equals("aurora")
                        && !b.prints().containsKey("first:log")
                        && java.util.Arrays.equals(villagePhoto, b.prints().get("first:village").png());
            });
            shot("album-return");
            albumButton("找书签");
            client("bookmarked day", mc -> album(mc.screen).scene().memories()
                    .get((int)read(mc.screen,"page")).day() == favorite);
            shot("album-bookmark");
            albumButton("封面");
            albumButton("看画境");
            visible("back after album", s -> s.favorites().equals(List.of(favorite)));
        }
        shot("shore-rejoined");
        key(GLFW_KEY_U, "restore hidden");
        visible("original restored", s -> hidden.equals(byId(s, hidden.id())));
        shot("shore-restored");
    }

    // Calls the same save-side validator as StarStudio. Does not simulate a companion or grant studio access.
    private String paint(ServerPlayer p, String cover, List<String> rows) {
        var payload = new Gson().toJson(Map.of("identity", cover, "id", hidden.id(), "title", "窗前的星",
                "story", "把亮着的那扇窗，画进今晚的海风里。", "rows", rows, "colors", List.of("#FEA838", "#FFF5BB")));
        try {
            var method = Shore.class.getDeclaredMethod("paint", ServerPlayer.class, UUID.class, String.class);
            method.setAccessible(true);
            String result = (String)method.invoke(null, p, null, payload);
            log("shore solo validator: " + result);
            return result;
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private void seasons() {
        weather(25, 6000, "summer", "rain");
        weather(51, 11500, "autumn", "thunder");
        weather(77, 17500, "winter", "snow");
        weather(81, 17700, "winter", "clear");
    }

    private void weather(int day, int time, String season, String weather) {
        server("fixture calendar, precipitation and biome for " + weather, p -> {
            var level = p.serverLevel();
            boolean clear = weather.equals("clear");
            if (weather.equals("snow") || weather.equals("rain")) {
                var server = level.getServer();
                String biome = weather.equals("snow") ? "snowy_plains" : "plains";
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack()
                                .withPosition(p.position()).withSuppressedOutput(),
                        "fillbiome ~-8 ~-8 ~-8 ~8 ~8 ~8 minecraft:" + biome);
            }
            level.setDayTime((day - 1) * 24000L + time);
            level.setWeatherParameters(clear ? 3000 : 0, clear ? 0 : 3000, !clear, weather.equals("thunder"));
            return true;
        });
        visible("live " + weather, s -> s.day() == day && s.weather().equals(weather)
                && s.season().equals(season) && s.moon() == (day - 1) % 8 && s.time() >= time);
        shot("shore-" + season + "-" + weather);
    }

    private void export() {
        key(GLFW_KEY_F1, "clean canvas");
        client("clean, hint expired", mc -> (boolean)read(mc.screen, "clean")
                && mc.screen.children().isEmpty() && (int)read(mc.screen, "ticks") >= (int)read(mc.screen, "until"));
        shot("shore-clean");
        doNext("export clean wall", mc -> {
            check(mc.screen.keyPressed(GLFW_KEY_E, 0, 0), "export");
            pictures.snapshot(mc.screen);
        });
        client("wallpaper written", mc -> read(mc.screen, "writing") == null);
        server("compare PNG to frozen frame", p -> { pictures.verify(); return true; });
        key(GLFW_KEY_F1, "leave clean view");
        shot("shore-export");
    }
}
