package ourscraft.trial;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import com.dwinovo.numen.entity.NumenPlayer;
import longlong.worksite.StarJournal;
import com.dwinovo.numen.mcp.server.McpMode;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;
import static ourscraft.trial.Trial.*;

class StarWorldStage extends StarActions {
    static Path mark(String action) { return Path.of("starsworld." + action); }

    void signal(String action) {
        server("send " + action, p -> {
            try { Files.createFile(mark(action)); }
            catch (IOException e) { throw new UncheckedIOException(e); }
            return true;
        });
    }

    void waitFor(String action) {
        server("receive " + action, p -> {
            check(!Files.exists(mark("failed")), "World failed before " + action);
            return Files.exists(mark(action));
        });
    }

    static boolean entry(StarJournal.View v, String title) {
        return v.rows().stream().anyMatch(r -> r.title().getString().contains(title));
    }

    void address(String from, String to) {
        page("NOTES", v -> v.callMe().equals(from));
        press("do.address");
        client("edit the name shared with this companion", mc -> {
            var box = mc.screen.children().stream().filter(EditBox.class::isInstance)
                    .map(EditBox.class::cast).findFirst().orElse(null);
            if (box == null) return false;
            check(box.getValue().equals(from), "pre-filled name");
            check(mc.screen.mouseClicked(box.getX() + 5, box.getY() + 6, 0), "focus name");
            box.setValue("");
            for (char c : to.toCharArray()) check(mc.screen.charTyped(c, 0), "type name");
            check(box.getValue().equals(to), "entered name");
            return true;
        });
        if (!to.isEmpty()) shot("studio-name");
        press("do.save_address");
        page("NOTES", v -> v.callMe().equals(to));
    }

    @Override protected void setup(ServerPlayer p, BlockPos site) throws Exception {
        var actor = p.serverLevel().getServer().getPlayerList().getPlayers().stream()
                .filter(NumenPlayer.class::isInstance).map(NumenPlayer.class::cast).findFirst().orElseThrow();
        var at = site.north(2);
        p.serverLevel().setBlockAndUpdate(at, Blocks.SMOKER.defaultBlockState());
        var kiln = (SmokerBlockEntity)p.serverLevel().getBlockEntity(at);
        check(kiln.isEmpty() && actor.resolveOwnerPlayer() == p, "empty smoker, local companion");
        actor.getInventory().setItem(0, new ItemStack(Items.POTATO, 2));
        actor.getInventory().setItem(1, new ItemStack(Items.COAL));
        aim(p, at);
        Files.writeString(mark("site"), at.getX() + "," + at.getY() + "," + at.getZ(), StandardOpenOption.CREATE_NEW);
        doNext("start isolated MineAI", mc -> CompanionSetup.enableLoopback());
        signal("ready");
        waitFor("paired");
        journal();
        press("tab.notes");
        address("", "哥哥");
        press("do.open");
        shot("studio-ask");
        press("do.open");
        page("NOTES", v -> v.rows().getFirst().actions().getFirst().code().equals("close"));
        signal("open");
        waitFor("fed");
        server("real debit and fresh output", player -> {
            check(!Files.exists(mark("failed")), "MCP failed while baking");
            if (!kiln.getItem(2).is(Items.BAKED_POTATO)) return false;
            check(kiln.getItem(0).isEmpty() && kiln.getItem(2).getCount() == 1
                    && actor.getInventory().countItem(Items.POTATO) == 1
                    && actor.getInventory().countItem(Items.COAL) == 0 && player.getInventory().countItem(Items.POTATO) == 0,
                    "actual smoker yield and companion's inventory");
            return true;
        });
        signal("baked");
        waitFor("first");
        page("NOTES", v -> entry(v, "烟囱下的早餐"));
        pick("烟囱下的早餐");
        shot("studio-skill");
        signal("read");
        waitFor("second");
        page("NOTES", v -> v.rows().stream().anyMatch(row -> row.title().getString().equals("早餐，换个方向再来")
                && row.lines().getFirst().getString().startsWith("哥哥")
                && row.lines().stream().noneMatch(line -> line.getString().contains("field.kitchen"))
                && row.method().getFirst().getString().contains("field.kitchen.prepare"))
                && !entry(v, "烟囱下的早餐"));
        shot("studio-revised");
        press("do.method");
        shot("studio-method");
        press("do.to_note");
        press("tab.tonight");
        page("TONIGHT", v -> entry(v, "启程时的小约定") && entry(v, "窗边的灯"));
        pick("启程时的小约定");
        press("do.begin");
        page("TONIGHT", v -> v.rows().getFirst().actions().stream().anyMatch(a -> a.code().equals("agreed")));
        signal("accepted");
        waitFor("written");
        page("TONIGHT", v -> entry(v, "启程时的小约定") && !entry(v, "已修订的开头"));
        shot("studio-chapter");
        press("do.agreed");
        press("do.agreed");
        page("TONIGHT", v -> entry(v, "海风吹过来") && entry(v, "去码头")
                && !entry(v, "如果风停了") && !entry(v, "已修订的开头"));
        pick("海风吹过来");
        shot("studio-branches");
        press("tab.notes");
        address("哥哥", "");
        signal("cleared");
        waitFor("checked");
        press("do.close");
        page("NOTES", v -> v.rows().getFirst().actions().getFirst().code().equals("open"));
        signal("closed");
        waitFor("done");
        doNext("close isolated MineAI", mc -> check(McpMode.instance().setEnabled(false), "close MineAI"));
        offlineSequel(kiln);
        server("studio complete", player -> {
            log("PASS same session: GUI enabled and revoked real paired Lua, own stock -> smoker -> receipt; "
                    + "open book picked up revised Skill, kept accepted scene and offered two edited branches");
            return true;
        });
    }

    /** Two branches, nine played acts. Finish the added chapters after both tool channels close. */
    private void offlineSequel(SmokerBlockEntity kiln) {
        press("tab.tonight");
        begin(2, "海风吹过来");
        agree();
        begin(3, "还热着呢");
        shot("studio-breakfast");
        server("take the companion's actual breakfast out of the smoker", p -> {
            var breakfast = kiln.removeItem(2, 1);
            check(breakfast.is(Items.BAKED_POTATO) && p.getInventory().add(breakfast)
                    && kiln.getItem(2).isEmpty(), "the one potato changed hands");
            return true;
        });
        begin(4, "等一等晚霞");
        server("dusk", p -> { p.serverLevel().setDayTime(12400); return true; });
        begin(5, "把影子留在岸边");
        server("board a boat", p -> {
            var boat = new Boat(p.serverLevel(), p.getX(), p.getY(), p.getZ());
            check(p.serverLevel().addFreshEntity(boat) && p.startRiding(boat), "boat");
            return true;
        });
        page("TONIGHT", v -> entry(v, "回望炊烟"));
        server("step ashore", p -> { p.stopRiding(); return true; });
        begin(6, "回望炊烟");
        BlockPos[] home = new BlockPos[1];
        long[] at = new long[1];
        server("leave the departure point", p -> {
            home[0] = p.blockPosition();
            var out = home[0].east(36);
            p.serverLevel().setBlockAndUpdate(out.below(), Blocks.STONE.defaultBlockState());
            p.teleportTo(out.getX()+.5, out.getY(), out.getZ()+.5);
            at[0] = p.level().getGameTime();
            return true;
        });
        server("come back with the potato", p -> {
            if (p.level().getGameTime() - at[0] < 23) return false;
            check(!home[0].closerThan(p.blockPosition(), 32), "travelled away");
            p.teleportTo(home[0].getX()+.5, home[0].getY(), home[0].getZ()+.5);
            return true;
        });
        begin(7, "日出那一边");
        server("next dawn", p -> { p.serverLevel().setDayTime(24300); return true; });
        begin(8, "船票背面");
        shot("studio-eighth");
        agree();
        begin(9, "明天吃什么");
        agree();
        page("TONIGHT", v -> v.heading().getString().equals(StarJournal.text("number", 10).getString())
                && !entry(v, "去码头") && !entry(v, "明天吃什么"));
        press("tab.history");
        page("HISTORY", v -> v.rows().stream().filter(row -> row.id().startsWith("act:")).count() == 9
                && entry(v, "明天吃什么") && entry(v, "启程时的小约定") && !entry(v, "去码头"));
        shot("studio-finale");
        server("nine acts, one branch", p -> {
            check(p.getInventory().countItem(Items.BAKED_POTATO) == 1, "one breakfast, no duplication");
            log("PASS story: nine played acts, unchosen branch gone; acts 2-9 played with MCP and studio off");
            return true;
        });
    }

    private void begin(int number, String title) {
        page("TONIGHT", v -> v.heading().getString().equals(StarJournal.text("number", number).getString())
                && entry(v, title) && (number == 2 || !entry(v, "去码头")));
        pick(title);
        press("do.begin");
        page("TONIGHT", v -> v.rows().getFirst().title().getString().contains(title)
                && v.rows().getFirst().actions().stream().anyMatch(a -> a.code().equals("shelve")));
    }

    private void agree() {
        press("do.agreed");
        press("do.agreed");
    }
}
