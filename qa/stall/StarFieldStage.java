package ourscraft.trial;

import com.dwinovo.numen.core.act.MenuOrigin;
import com.dwinovo.numen.entity.NumenPlayer;
import com.dwinovo.numen.mcp.server.McpMode;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import static ourscraft.trial.Trial.*;

/** An ATM10 machine unknown to the station readers. Only the two empty blocks and stock are staged here. */
final class StarFieldStage extends StarWorldStage {
    private int phase;
    private NumenPlayer actor;
    private boolean reopen;

    boolean reload() {
        boolean pending = reopen;
        reopen = false;
        return pending;
    }

    @Override protected void setup(ServerPlayer p, BlockPos site) throws Exception {
        actor = p.getServer().getPlayerList().getPlayers().stream().filter(NumenPlayer.class::isInstance)
                .map(NumenPlayer.class::cast).findFirst().orElseThrow();
        check(actor.resolveOwnerPlayer() == p, "actual summoned companion");
        var here = site.west(2);
        var one = place(p, here.north(2), Direction.SOUTH, 1);
        var two = place(p, here.south(2), Direction.WEST, 2);
        actor.getInventory().setItem(9, new ItemStack(Items.COBBLESTONE, 2));
        actor.getInventory().setItem(10, new ItemStack(Items.COAL, 2));
        aim(p, one.getBlockPos());
        doNext("start isolated MineAI", mc -> CompanionSetup.enableLoopback());
        signal("ready");
        waitFor("paired");
        journal();
        press("tab.notes");
        press("do.open");
        press("do.open");
        page("NOTES", v -> v.rows().getFirst().actions().getFirst().code().equals("close"));
        signal("open");
        BlockPos a = one.getBlockPos(), b = two.getBlockPos();
        var identity = actor.getUUID();
        run(a, 1);
        waitFor("paused");
        doNext("disconnect the first loopback", mc -> {
            mc.setScreen(null);
            check(McpMode.instance().setEnabled(false), "disable the first isolated MCP");
        });
        server("leave the world with one batch still in the pack", pl -> {
            reopen = true;
            return true;
        });
        server("restore the same MineAI companion and original stock", pl -> {
            check(p.getServer() != pl.getServer(), "expected another integrated server");
            if (!(pl.getServer().getPlayerList().getPlayer(identity) instanceof NumenPlayer returning)) return false;
            check(returning != actor && returning.resolveOwnerPlayer() == pl, "restored partner");
            actor = returning;
            check(actor.getInventory().countItem(Items.COBBLESTONE) == 1 && actor.getInventory().countItem(Items.COAL) == 1,
                    "one actual set of ingredients, no replenishment");
            check(((Container)pl.serverLevel().getBlockEntity(a)).countItem(Items.STONE) == 1
                    && ((Container)pl.serverLevel().getBlockEntity(b)).isEmpty(), "same two machines");
            try { CompanionSetup.connect(pl, actor); } catch (Exception e) { throw new AssertionError(e); }
            aim(pl, b);
            return true;
        });
        doNext("new loopback for a new visit", mc -> CompanionSetup.enableLoopback());
        signal("rejoined");
        waitFor("paired2");
        journal();
        press("tab.notes");
        page("NOTES", v -> entry(v, "铁炉边的笔记") && v.rows().getFirst().actions().getFirst().code().equals("open"));
        pick("铁炉边的笔记");
        shot("field-returned");
        pick("一起动手");
        press("do.open");
        press("do.open");
        page("NOTES", v -> v.rows().getFirst().actions().getFirst().code().equals("close"));
        signal("reopened");
        run(b, 2);
        press("do.close");
        page("NOTES", v -> v.rows().getFirst().actions().getFirst().code().equals("open"));
        signal("closed");
        waitFor("done");
        doNext("close isolated MineAI", mc -> check(McpMode.instance().setEnabled(false), "close MineAI"));
        server("two fresh outputs", pl -> {
            for (var pos : java.util.List.of(a, b))
                check(((Container)pl.serverLevel().getBlockEntity(pos)).countItem(Items.STONE) == 1,
                        "both machines retain their own stone");
            log("PASS field: same companion and two real unlisted iron furnaces across a save/rejoin; "
                    + "two cobblestone + two coal spent, two stones, rotated evidence, one reusable module and Skill");
            return true;
        });
    }

    private BlockEntity place(ServerPlayer p, BlockPos pos, Direction direction, int n) throws Exception {
        var id = ResourceLocation.parse("ironfurnaces:iron_furnace");
        var state = BuiltInRegistries.BLOCK.getOptional(id).orElseThrow().defaultBlockState();
        if (state.hasProperty(BlockStateProperties.HORIZONTAL_FACING))
            state = state.setValue(BlockStateProperties.HORIZONTAL_FACING, direction);
        else state = state.setValue(BlockStateProperties.FACING, direction);
        var level = p.serverLevel();
        check(level.isEmptyBlock(pos) && level.setBlockAndUpdate(pos, state), "machine site");
        var tile = level.getBlockEntity(pos);
        check(tile instanceof Container bin && bin.countItem(Items.COBBLESTONE) == 0 && bin.countItem(Items.STONE) == 0
                && bin.countItem(Items.COAL) == 0, "real empty machine");
        Files.writeString(mark("site" + n), pos.getX() + "," + pos.getY() + "," + pos.getZ(), StandardOpenOption.CREATE_NEW);
        log("field " + n + " " + state);
        return tile;
    }

    private void run(BlockPos at, int order) {
        server("observe unlisted machine " + order, player -> {
            check(!Files.exists(mark("failed")), "world field test interrupted");
            var tile = player.serverLevel().getBlockEntity(at);
            var bin = (Container)tile;
            var tag = tile.saveWithoutMetadata(player.registryAccess());
            int progress = tag.getInt("CookTime");
            if (actor.containerMenu != actor.inventoryMenu && MenuOrigin.known(actor) && at.equals(MenuOrigin.block(actor))
                    && phase == 0) {
                phase = 1;
                log("field " + order + ": body at its own native machine window");
                for (var s : actor.containerMenu.slots) if (s.hasItem())
                    log("before: #" + s.index + " " + s.getClass().getSimpleName() + " " + s.getItem()
                            + (s instanceof net.neoforged.neoforge.items.SlotItemHandler h
                            ? " " + h.getItemHandler().getClass().getSimpleName() : ""));
            }
            if (progress > 0 && phase == 1) {
                phase = 2;
                log("field " + order + ": material present, fired " + progress + "/" + tag.getInt("CookTimeTotal"));
            }
            if (bin.countItem(Items.STONE) == 0) return false;
            check(phase == 2 && bin.countItem(Items.STONE) == 1 && bin.countItem(Items.COBBLESTONE) == 0
                    && bin.countItem(Items.COAL) == 0 && actor.getInventory().countItem(Items.COBBLESTONE) == 2-order
                    && actor.getInventory().countItem(Items.COAL) == 2-order && tag.getInt("CookTime") == 0,
                    "native completion with companion materials");
            check(tag.getCompound("RecipesUsed").getInt("minecraft:stone") == 1, "recipe ledger counted actual smelt");
            check(player.getInventory().countItem(Items.STONE) == 0 && player.getInventory().countItem(Items.COAL) == 0,
                    "owner not substituted for companion");
            phase = 0;
            return true;
        });
        signal("done" + order);
        waitFor("graded" + order);
        page("NOTES", v -> entry(v, "铁炉边的笔记") && v.rows().stream().anyMatch(r -> r.id().startsWith("lesson:ironfurnaces:")));
        pick("做过 · 石头");
        shot("field-verified-" + order);
        pick("铁炉边的笔记");
        if (order == 2) shot("field-notes");
        pick("一起动手");
        signal("continue" + order);
    }
}
