package longlong.worksite;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import static longlong.worksite.StarMachine.Plan;

/** The first offline line moves actual single-item lots. Machines keep their items if a shift stops. */
final class StarLine {
    private final AbstractFurnaceBlockEntity first;
    private AbstractFurnaceBlockEntity second;
    private ChestBlockEntity bin;
    private Plan raw, middle;
    private StarProof proof;
    private boolean blocked;
    private int delivered;
    private enum Phase { PLAN, LOAD, FIRST, MOVE, SECOND, SEND, END }
    private Phase phase = Phase.PLAN;

    private StarLine(AbstractFurnaceBlockEntity first) { this.first = first; }
    int delivered() { return delivered; }
    boolean running() { return phase != Phase.PLAN && phase != Phase.END; }
    boolean ready() { return bin != null && phase == Phase.PLAN; }
    String next() { return second == null ? "second" : bin == null ? "bin" : ready() ? "start" : ""; }
    Plan input() { return raw; }
    Plan output() { return middle; }

    static String mark(ServerPlayer p, BlockPos pos, String action) {
        if (!StarLab.enabled(p) || !StarLab.reachable(p, pos)) return "aim";
        var s = StarLab.session(p);
        if (s.busy()) return "busy";
        var tile = StarCook.kiln(p, pos);
        if (action.equals("first")) {
            if (tile == null) return "aim_kiln";
            s.line = new StarLine(tile);
            return s.state = "first";
        }
        var line = s.line;
        if (line == null || line.phase != Phase.PLAN || !live(p, line.first)) return "changed";
        if (action.equals("second")) {
            if (tile == null || tile == line.first) return "different";
            for (var plan : StarCook.recipes(p, line.first, p)) {
                if (plan.output().getCount() != 1) continue;
                var more = StarCook.plan(p, tile, plan.output());
                if (more == null || more.output().getCount() != 1) continue;
                line.second = tile;
                line.bin = null;
                line.raw = plan;
                line.middle = more;
                return s.state = "second";
            }
            return "chain";
        }
        if (!action.equals("bin") || line.second == null || !live(p, line.second)) return "changed";
        if (!(OrdinaryDeliveryApi.chestAt(p.serverLevel(), pos) instanceof ChestBlockEntity chest)
                || !usable(p, chest)) return "aim_bin";
        line.bin = chest;
        return s.state = "ready";
    }

    private static boolean live(ServerPlayer p, AbstractFurnaceBlockEntity tile) {
        return !tile.isRemoved() && StarCook.kiln(p, tile.getBlockPos()) == tile;
    }

    private static boolean usable(ServerPlayer p, ChestBlockEntity chest) {
        var level = p.serverLevel();
        var pos = chest.getBlockPos();
        return StarLab.reachable(p, pos) && !chest.isRemoved() && OrdinaryDeliveryApi.chestAt(level, pos) == chest
                && Observer.LockMetadata.unlocked(chest) && !ChestBlock.isChestBlockedAt(level, pos);
    }

    private boolean unchanged(ServerPlayer p) {
        var recipes = p.serverLevel().getRecipeManager();
        return live(p, first) && live(p, second) && usable(p, bin)
                && recipes.byKey(raw.recipe().id()).orElse(null) == raw.recipe()
                && recipes.byKey(middle.recipe().id()).orElse(null) == middle.recipe();
    }

    String start(ServerPlayer p) {
        if (!ready() || !unchanged(p)) return "changed";
        if (!clear(first) || !clear(second)) return "full";
        if (!enough(p, raw.input(), 2)) return "raw";
        if (!fueled(p, first, raw) || !fueled(p, second, middle)) return "prefuel";
        phase = Phase.LOAD;
        return StarLab.session(p).state = "loading";
    }

    private static boolean enough(ServerPlayer p, ItemStack raw, int n) {
        for (var stack : p.getInventory().items) {
            if (ItemStack.isSameItemSameComponents(raw, stack)) n -= stack.getCount();
            if (n <= 0) return true;
        }
        return false;
    }

    private static boolean fueled(ServerPlayer p, AbstractFurnaceBlockEntity tile, Plan plan) {
        return !StarLab.needsFuel(p, tile, plan);
    }

    private static boolean clear(AbstractFurnaceBlockEntity tile) {
        return tile.getItem(0).isEmpty() && tile.getItem(2).isEmpty();
    }

    private String stop() {
        phase = Phase.END;
        return "changed";
    }

    private String follow(ServerPlayer p, boolean upstream) {
        String state = proof.tick(p);
        if (state.equals("changed")) return stop();
        if (!state.equals("done")) return state;
        StarLab.credit(p, proof);
        phase = upstream ? Phase.MOVE : Phase.SEND;
        return upstream ? "moving" : "sending";
    }

    String tick(ServerPlayer p) {
        if (!unchanged(p)) return stop();
        switch (phase) {
            case LOAD -> {
                if (!clear(first) || !clear(second)) return stop();
                ItemStack stack = StarCook.stack(p, raw.input());
                if (stack.isEmpty()) return "raw";
                if (!fueled(p, first, raw) || !fueled(p, second, middle)) return "prefuel";
                if (!StarCook.insert(first, stack, Direction.UP)) return stop();
                proof = new StarProof(first, "line");
                phase = Phase.FIRST;
                return follow(p, true);
            }
            case FIRST -> { return follow(p, true); }
            case MOVE -> {
                if (!clear(second) || !clearInput(first) || !ItemStack.matches(first.getItem(2), raw.output())) return stop();
                if (!StarCook.insert(second, first.getItem(2), Direction.UP)) return stop();
                first.setChanged();
                proof = new StarProof(second, "line");
                phase = Phase.SECOND;
                return follow(p, false);
            }
            case SECOND -> { return follow(p, false); }
            case SEND -> {
                var item = second.getItem(2);
                if (!clear(first) || !clearInput(second) || !ItemStack.matches(item, middle.output())) return stop();
                int before = count(bin, item);
                if (!HopperBlockEntity.addItem(null, bin, item.copy(), null).isEmpty()) {
                    if (!blocked) StarEvents.emit(p, "blocked", "", 1);
                    blocked = true;
                    return "blocked";
                }
                second.removeItem(2, 1);
                second.setChanged();
                bin.setChanged();
                if (count(bin, middle.output()) != before + 1 || !second.getItem(2).isEmpty()) return stop();
                if (++delivered == 2) {
                    phase = Phase.END;
                    StarEvents.emit(p, "line", "", 1);
                    StarEvents.first(p, "line", StarEvents.item(middle.output()));
                    return "delivered";
                }
                phase = Phase.LOAD;
                return "loading";
            }
            default -> throw new IllegalStateException("idle line");
        }
    }

    private static boolean clearInput(AbstractFurnaceBlockEntity kiln) { return kiln.getItem(0).isEmpty(); }

    private static int count(ChestBlockEntity chest, ItemStack stack) {
        int n = 0;
        for (int i = 0; i < chest.getContainerSize(); i++)
            if (ItemStack.isSameItemSameComponents(stack, chest.getItem(i))) n += chest.getItem(i).getCount();
        return n;
    }
}
