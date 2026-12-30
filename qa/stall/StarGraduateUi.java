package ourscraft.trial;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import longlong.worksite.Album;
import longlong.worksite.StarJournal.Row;
import longlong.worksite.client.AlbumScreen;
import longlong.worksite.client.JournalController;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import static longlong.worksite.StarJournal.text;
import static ourscraft.trial.StarGraduateProof.*;
import static ourscraft.trial.Trial.check;
import static ourscraft.trial.Trial.log;

/** Use the real journal destination, then only rendered buttons, including the album shutter. */
abstract class StarGraduateUi extends StarActions {
    private final List<String> shots = new ArrayList<>();
    private boolean oldHud;

    @Override void shot(String name) {
        shots.add(name);
        super.shot(name);
    }

    void reportShots() {
        var missing = shots.stream().filter(name -> !Files.isRegularFile(Path.of("screenshots", name + ".png"))).toList();
        log("starsgraduate SCREENSHOTS requested=" + shots.size() + " missingAtCheck=" + missing);
    }

    void openStars() {
        client("open 星灯", mc -> {
            if (mc.player == null || mc.screen != null) return false;
            JournalController.visit(null, "@stars");
            return true;
        });
        page("TONIGHT", v -> true);
    }

    void closePage() {
        doNext("back to the world", mc -> {
            check(ready(mc.screen) || mc.screen instanceof AlbumScreen, "unexpected journal destination");
            mc.setScreen(null);
        });
    }

    private static boolean action(Row row, String code) {
        return row.actions().stream().anyMatch(a -> a.code().equals(code));
    }

    private void active(String id, String destination) {
        page("TONIGHT", v -> {
            var current = v.rows().stream().filter(r -> r.id().equals(id)).findFirst().orElse(null);
            check(current != null && current.title().equals(text("current", text("card." + id + ".title")))
                    && action(current, "shelve") && (destination.isEmpty() || action(current, destination)),
                    "expected accepted " + id + " → " + destination + ", got " + current);
            return true;
        });
    }

    void begin(String id, String shotName) {
        if (MATERIALS.equals(id)) journal("graduate-00-bag");
        else openStars();
        press("tab.themes");
        page("THEMES", v -> v.theme().equals("shop"));
        for (var name : id.equals(NEXT) ? new String[]{"ink", "cross", "factory", "trip"} : new String[]{"ink", "cross"}) {
            press("do.back_theme");
            page("THEMES", v -> v.theme().equals(name));
        }
        page("THEMES", v -> {
            log("starsgraduate offer " + id + " revision=" + v.revision() + " " + v.rows().stream().map(Row::id).toList());
            check(v.rows().stream().anyMatch(r -> r.id().equals(id) && action(r, "begin")), "no begin for " + id);
            if (id.equals(IGNITE)) check(!has(v, MATERIALS) && !has(v, HOME), "stale material or early home card");
            return true;
        });
        client("select " + id, mc -> {
            if (!ready(mc.screen)) return false;
            var card = BookControls.find(mc.screen, text("card." + id + ".title"));
            if (card == null) {
                BookControls.click(mc.screen, Component.literal("›"));
                return false;
            }
            BookControls.click(mc.screen, card);
            return true;
        });
        if (!shotName.isEmpty()) shot(shotName);
        press("do.begin");
        client("check begin response " + id, mc -> {
            if (!ready(mc.screen)) return false;
            var v = view(mc.screen);
            // A new dream can update the revision while a card is being photographed.
            if (v.notice().equals(text("notice.stale")) && v.rows().stream()
                    .anyMatch(r -> r.id().equals(id) && action(r, "begin"))) {
                log("starsgraduate refreshed after stale invitation " + id);
                BookControls.click(mc.screen, text("do.begin"));
            }
            return true;
        });
        press("tab.tonight");
        active(id, id.equals(IGNITE) ? "#work" : "");
    }

    void watch(BlockPos controller) {
        openStars();
        active(IGNITE, "#work");
        press("do.go");
        String key = "view:" + controller.asLong() + "/" + StarAltarQaMaterials.ALTAR;
        page("WORK", v -> {
            var row = v.rows().getFirst();
            check(!v.busy() && row.id().equals(key) && action(row, "watch"), "missing watch button for " + key + ": " + row);
            return true;
        });
        press("do.watch");
        page("WORK", v -> {
            var row = v.rows().getFirst();
            check(v.busy() && row.id().equals(key) && action(row, "stop"),
                    "altar watch refused: " + v.notice().getString() + " " + row);
            return true;
        });
    }

    void litAltar(BlockPos deck) {
        client("frame the running altar", mc -> {
            if (mc.screen != null || mc.player == null || !mc.player.blockPosition().equals(deck)) return false;
            oldHud = mc.options.hideGui;
            mc.options.hideGui = true;
            return true;
        });
        shot("graduate-02-altar");
        doNext("restore HUD", mc -> mc.options.hideGui = oldHud);
    }

    void keepsake() {
        openStars();
        active(HOME, "album");
        shot("graduate-05-return");
        press("do.go");
        client("open album at this place", mc -> {
            if (!(mc.screen instanceof AlbumScreen)) return false;
            var here = BookControls.find(mc.screen, Album.text("here"));
            if (here == null || !here.active) return false;
            BookControls.click(mc.screen, here);
            return true;
        });
        client("type caption and take photo", mc -> {
            var s = mc.screen;
            if (!(s instanceof AlbumScreen) || BookControls.find(s, Album.text("take")) == null) return false;
            var input = s.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                    .findFirst().orElseThrow();
            check(s.mouseClicked(input.getX() + 4, input.getY() + 5, 0) && s.getFocused() == input, "caption focus");
            input.setValue("");
            for (char c : CAPTION.toCharArray()) check(s.charTyped(c, 0), "caption character");
            check(input.getValue().equals(CAPTION) && BookControls.find(s, Album.text("keep")) != null,
                    "permanent album caption");
            BookControls.click(s, Album.text("take"));
            return true;
        });
        client("save real world frame", mc -> {
            if (!(mc.screen instanceof AlbumScreen) || BookControls.find(mc.screen, Album.text("remove_photo")) == null)
                return false;
            BookControls.click(mc.screen, Album.text("save"));
            return true;
        });
        client("album receipt H1", mc -> {
            if (!(mc.screen instanceof AlbumScreen) || BookControls.find(mc.screen, Album.text("rename")) == null)
                return false;
            var page = (Album.Page) read(mc.screen, "page");
            check(page != null && page.saved() && page.place() && page.code().equals("H1") && page.until() == 0
                    && page.title().equals(CAPTION) && page.photo() != null, "saved album page H1");
            return true;
        });
        shot("graduate-06-keepsake");
        closePage();
    }

    void finalHistory() {
        openStars();
        press("tab.history");
        page("HISTORY", v -> {
            history(v, 3);
            check(has(v, "first:star_altar") && has(v, "first:star") && !has(v, "first:star_craft"),
                    "final acquisition and altar firsts");
            return true;
        });
        shot("graduate-07-finale");
        closePage();
    }
}
