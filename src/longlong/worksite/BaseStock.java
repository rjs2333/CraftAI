package longlong.worksite;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Simulate a whole exchange before touching either dedicated vanilla container. */
final class BaseStock {
    private final Container box;
    private final List<ItemStack> original = new ArrayList<>();
    private final List<ItemStack> after = new ArrayList<>();

    BaseStock(Container box) {
        this.box = box;
        for (int i = 0; i < box.getContainerSize(); i++) {
            original.add(box.getItem(i).copy());
            after.add(box.getItem(i).copy());
        }
    }

    static boolean plain(ItemStack stack, Item item) {
        return !stack.isEmpty() && stack.is(item) && stack.getComponentsPatch().isEmpty();
    }

    static int count(Container box, Item item) {
        int n = 0;
        for (int i = 0; i < box.getContainerSize(); i++) {
            ItemStack stack = box.getItem(i);
            if (plain(stack, item)) n += stack.getCount();
        }
        return n;
    }

    int remaining(Item item) {
        int n = 0;
        for (ItemStack stack : after) if (plain(stack, item)) n += stack.getCount();
        return n;
    }

    boolean take(Item item, int amount, int reserve) {
        if (amount <= 0 || remaining(item) - reserve < amount) return false;
        for (ItemStack stack : after) {
            if (!plain(stack, item)) continue;
            int move = Math.min(stack.getCount(), amount);
            stack.shrink(move);
            amount -= move;
            if (amount == 0) return true;
        }
        return false;
    }

    boolean put(ItemStack output) {
        int left = output.getCount();
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < after.size(); i++) {
                ItemStack old = after.get(i);
                if (old.isEmpty() != (pass == 1) || !box.canPlaceItem(i, output)) continue;
                if (!old.isEmpty() && !ItemStack.isSameItemSameComponents(old, output)) continue;
                int add = Math.min(left, box.getMaxStackSize(output) - old.getCount());
                if (add <= 0) continue;
                after.set(i, output.copyWithCount(old.getCount() + add));
                left -= add;
                if (left == 0) return true;
            }
        }
        return false;
    }

    private boolean matches(List<ItemStack> expected) {
        for (int i = 0; i < expected.size(); i++)
            if (!ItemStack.matches(box.getItem(i), expected.get(i))) return false;
        return true;
    }

    static boolean commit(BaseStock... plans) {
        for (BaseStock plan : plans) if (!plan.matches(plan.original)) return false;
        for (BaseStock plan : plans) {
            for (int i = 0; i < plan.after.size(); i++) {
                if (!ItemStack.matches(plan.original.get(i), plan.after.get(i)))
                    plan.box.setItem(i, plan.after.get(i).copy());
            }
            plan.box.setChanged();
        }
        for (BaseStock plan : plans) if (!plan.matches(plan.after)) return false;
        return true;
    }
}
