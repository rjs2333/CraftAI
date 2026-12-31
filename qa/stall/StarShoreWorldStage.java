package ourscraft.trial;

import com.dwinovo.numen.entity.Companions;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.mcp.server.McpMode;
import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import longlong.worksite.ShoreArt;
import longlong.worksite.ShoreData.Memory;
import longlong.worksite.ShoreData.Scene;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import static org.lwjgl.glfw.GLFW.*;
import static ourscraft.trial.StarGraduateProof.read;
import static ourscraft.trial.Trial.*;

/** A real World instance and two MineAI bodies. Only the game clock and dimension landings are staged. */
final class StarShoreWorldStage extends StarWorldStage {
    private NumenPlayer first, second;
    private Screen live;
    private String coverA, coverB;
    private Scene expected;

    @Override protected void setup(ServerPlayer owner, BlockPos site) {
        var level = owner.serverLevel();
        // Compare the entire JSON, including time, across distinct MCP requests and the GUI's next poll.
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, level.getServer());
        first = level.getServer().getPlayerList().getPlayers().stream().filter(NumenPlayer.class::isInstance)
                .map(NumenPlayer.class::cast).findFirst().orElseThrow();
        check(first.resolveOwnerPlayer() == owner, "primary companion");
        doNext("guarded MineAI on loopback", mc -> CompanionSetup.enableLoopback());
        server("paired village", ShoreStage::arrive);
        server("return after village", p -> {
            var view = longlong.worksite.Shore.request(level.getServer(), p.getUUID(), level.dimension(), "", "", 0, "");
            if (view.memories().stream().noneMatch(m -> m.id().equals("first:village"))) return false;
            p.teleportTo(site.getX() + .5, site.getY(), site.getZ() + .5);
            var drop = new net.minecraft.world.entity.item.ItemEntity(level, p.getX(), p.getY(), p.getZ(),
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_LOG), 0, 0, 0);
            drop.setNoPickUpDelay();
            return level.addFreshEntity(drop);
        });
        server("oak actually picked up", p -> p.getInventory().countItem(net.minecraft.world.item.Items.OAK_LOG) == 1);
        signal("ready");
        waitFor("paired");
        journal();
        press("tab.notes");
        openStudio("open-a");
        compare("blank", false);
        doNext("read the original", mc -> ShorePictures.clickMemory(mc.screen, "meet", false));
        compare("flag", true);
        compare("star", true);
        compare("fish", true);
        doNext("click both after painting", mc -> {
            for (boolean art : new boolean[]{false, true}) {
                check(mc.screen.keyPressed(GLFW_KEY_ESCAPE, 0, 0), "close detail before click");
                ShorePictures.clickMemory(mc.screen, "meet", art);
                check(meetArt(mc.screen), "new ink missing on original memory");
            }
        });
        shot("shore-world-both");
        server("summon and select a different body", p -> {
            var point = Vec3.atBottomCenterOf(site.east(2));
            second = Companions.summon(level.getServer(), p.getUUID(), "Reed", level, point);
            check(second != null && second.resolveOwnerPlayer() == p && second != first, "second trial companion");
            second.teleportTo(point.x, point.y, point.z);
            Companions.syncRosterToOwner(level.getServer(), p);
            connect(p, second);
            return true;
        });
        signal("switch");
        client("the still-open page drops A's selection and paint", mc -> {
            check(mc.screen == live, "changed screens on companion switch");
            var scene = (Scene)read(live, "scene");
            if (scene.identity().equals(coverA)) return false;
            coverB = scene.identity();
            check(read(live, "selected") == null && scene.memories().stream().allMatch(m -> m.art() == null && m.note() == null)
                    && scene.memories().stream().anyMatch(m -> m.kind().equals("meet")), "A leaked into B");
            return true;
        });
        shot("shore-world-switched");
        waitFor("paired-b");
        back();
        openStudio("open-b");
        compare("blank-b", false);
        compare("boat", false);
        travel(Level.NETHER, new BlockPos(8, 180, 8));
        signal("nether");
        waitFor("away");
        journal();
        press("shore");
        button(net.minecraft.network.chat.Component.literal("看画境"), false);
        client("the other dimension cannot read either paired cover", mc -> {
            if (mc.screen == null || !mc.screen.getClass().getSimpleName().equals("ShoreScreen")) return false;
            var scene = (Scene)read(mc.screen, "scene");
            if (scene == null) return false;
            check(!scene.identity().equals(coverA) && !scene.identity().equals(coverB)
                    && scene.memories().stream().noneMatch(m -> m.kind().equals("meet") || m.art() != null || m.note() != null),
                    "cross-dimension companion leak");
            return scene.memories().stream().anyMatch(m -> m.kind().equals("nether"));
        });
        shot("shore-world-nether");
        travel(Level.OVERWORLD, site);
        server("reselect original body", p -> {
            check(first.serverLevel() == p.serverLevel(), "original companion not in overworld");
            var point = Vec3.atBottomCenterOf(site.west(2));
            first.teleportTo(point.x, point.y, point.z);
            connect(p, first);
            return true;
        });
        signal("back");
        waitFor("paired-again");
        journal();
        press("tab.notes");
        openStudio("open-again");
        compare("return", false);
        back();
        press("shore");
        button(net.minecraft.network.chat.Component.literal("翻开相册"), false);
        button(net.minecraft.network.chat.Component.literal("下一页"), false);
        client("standalone note and artwork on the same game page", mc -> {
            var scene = (Scene)read(mc.screen, "scene");
            var memory = scene.memories().get((int)read(mc.screen, "page"));
            return memory.id().equals("meet") && memory.art() != null && memory.note() != null
                    && memory.note().startsWith("联测手记");
        });
        shot("album-noted");
        back();
        press("do.close");
        page("NOTES", v -> v.rows().getFirst().actions().getFirst().code().equals("open"));
        signal("closed");
        waitFor("done");
        doNext("close MineAI", mc -> check(McpMode.instance().setEnabled(false), "close MineAI"));
        server("live receipts", p -> {
            log("PASS World panel + tools + MineAI Lua: two revisions on one screen, two companions, Nether, return and revoke");
            return true;
        });
    }

    private boolean meetArt(Screen screen) {
        var entry = (Memory)read(screen, "selected");
        return entry.art() != null && entry.art().title().equals("逆潮的小鱼");
    }

    private static void connect(ServerPlayer p, NumenPlayer body) {
        try { CompanionSetup.connect(p, body); }
        catch (Exception error) { throw new AssertionError(error); }
    }

    private void travel(ResourceKey<Level> dimension, BlockPos pos) {
        server("QA landing and dimension transfer " + dimension.location(), p -> {
            var level = p.serverLevel().getServer().getLevel(dimension);
            check(level != null && level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above()), "safe landing");
            if (dimension == Level.NETHER) level.setBlockAndUpdate(pos.below(), Blocks.OBSIDIAN.defaultBlockState());
            p.teleportTo(level, pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
            return true;
        });
        client("old screen retired", mc -> mc.level != null && mc.level.dimension() == dimension
                && mc.player != null && mc.screen == null && mc.player.blockPosition().equals(pos));
    }

    private void openStudio(String label) {
        page("NOTES", v -> v.rows().getFirst().actions().getFirst().code().equals("open"));
        press("do.open");
        press("do.open");
        page("NOTES", v -> v.rows().getFirst().actions().getFirst().code().equals("close"));
        press("shore");
        if (label.equals("open-a")) {
            button(net.minecraft.network.chat.Component.literal("翻开相册"), false);
            client("dated first meeting in the album", mc -> {
                var scene = (Scene)read(mc.screen, "scene");
                return scene != null && scene.memories().stream()
                        .anyMatch(m -> m.kind().equals("meet") && m.day() > 0);
            });
            shot("album-together");
            button(net.minecraft.network.chat.Component.literal("封面"), false);
        }
        button(net.minecraft.network.chat.Component.literal("看画境"), false);
        if (label.equals("open-b")) {
            button(net.minecraft.network.chat.Component.literal("换景 · 海边留灯"), false);
            button(net.minecraft.network.chat.Component.literal("珊瑚浅海"), false);
            client("companion B chose reef", mc -> mc.screen != null
                    && mc.screen.getClass().getSimpleName().equals("ShoreScreen")
                    && read(mc.screen, "scene") instanceof Scene s && s.theme().equals("reef"));
        }
        client("keep the live screen", mc -> {
            if (mc.screen == null || !mc.screen.getClass().getSimpleName().equals("ShoreScreen")
                    || read(mc.screen, "image") == null) return false;
            live = mc.screen;
            return true;
        });
        signal(label);
    }

    private void back() {
        doNext("back to journal", mc -> check(mc.screen.keyPressed(GLFW_KEY_ESCAPE, 0, 0), "ESC"));
        page("NOTES", v -> true);
    }

    private void compare(String label, boolean reading) {
        waitFor(label);
        server("read isolated plugin receipt " + label, p -> {
            try { expected = new Gson().fromJson(Files.readString(mark(label + ".json")), Scene.class); }
            catch (IOException error) { throw new AssertionError(error); }
            if (label.equals("blank")) coverA = expected.identity();
            check(expected.identity().equals(label.equals("boat") || label.equals("blank-b") ? coverB : coverA),
                    "receipt identity " + label);
            return true;
        });
        client("same live screen, entire JSON and rendered swatches " + label, mc -> {
            check(mc.screen == live, "screen reopened");
            if (!expected.equals(read(live, "scene"))) return false;
            var meet = expected.memories().stream().filter(m -> m.kind().equals("meet")).findFirst().orElseThrow();
            if (reading) check(meet.equals(read(live, "selected")), "stale selected story");
            if (meet.art() == null) return true;
            var image = ShorePictures.image(live);
            var hit = ((List<?>)read(live, "hits")).stream().map(ShoreArt.Hit.class::cast)
                    .filter(h -> h.illustration() && h.id().equals(meet.id())).findFirst().orElseThrow();
            for (var color : meet.art().colors()) {
                int wanted = Integer.parseInt(color.substring(1), 16);
                boolean found = false;
                for (int y = hit.y(); y < hit.y() + hit.h(); y++)
                    for (int x = hit.x(); x < hit.x() + hit.w(); x++)
                        if ((image.getRGB(x,y) & 0xffffff) == wanted) found = true;
                if (!found) return false;
            }
            return true;
        });
        shot("shore-world-" + label);
        signal(label + "-seen");
    }
}
