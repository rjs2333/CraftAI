package ourscraft.trial;

import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import static ourscraft.trial.Trial.*;

/** Real dispatcher, stock snapshot, native screen and clicks in an isolated fresh save. */
final class PantryStage implements Stage {
    private static final String JOINT = "pantry chest plan minecraft:oak_sign 3 minecraft:oak_fence 3";
    private ChestBlockEntity counter, other;
    private int step, next;
    private long before;
    private String expected;
    private volatile boolean clientPending;
    private volatile String failure;

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        check(failure == null, "pantry: " + failure);
        check(tick < 620, "pantry stage timeout at " + step);
        if (clientPending || tick < next) return false;
        if (expected != null && occurrences(expected) <= before) {
            check(tick < next + 80, "missing pantry receipt: " + expected);
            return false;
        }
        expected = null;
        next = tick + 10;
        var level = player.serverLevel();
        switch (step++) {
            case 0 -> {
                var a = origin.west(2);
                var b = origin.south(2);
                check(level.isEmptyBlock(a) && level.isEmptyBlock(b), "free test sites");
                level.setBlockAndUpdate(a, Blocks.CHEST.defaultBlockState());
                level.setBlockAndUpdate(b, Blocks.CHEST.defaultBlockState());
                counter = (ChestBlockEntity)level.getBlockEntity(a);
                other = (ChestBlockEntity)level.getBlockEntity(b);
                for (var box : List.of(counter, other)) {
                    box.setItem(0, new ItemStack(Items.OAK_PLANKS, 10));
                    box.setItem(1, new ItemStack(Items.BIRCH_PLANKS, box == counter ? 2 : 1));
                    box.setItem(2, new ItemStack(Items.STICK, 3));
                }
                // Enough loose sticks in the bag to mask an incorrect chest fallback.
                player.getInventory().items.set(0, new ItemStack(Items.STICK, 4));
                aim(player, a);
                command(player, "shop open minecraft:stick 3");
                expect("本服配方样例");
                command(player, "pantry recipe minecraft:oak_sign");
            }
            case 1 -> {
                check(heard("minecraft:oak_planks | minecraft:oak_planks | minecraft:oak_planks")
                        && heard("· | minecraft:stick | ·"), "exact rows and blank positions");
                screen(s -> photo("pantry-recipe"));
            }
            case 2 -> {
                aim(player, counter.getBlockPos());
                expect("材料够做");
                var source = player.createCommandSourceStack();
                int result = level.getServer().getCommands().getDispatcher().execute("ourscraft " + JOINT, source);
                check(result > 0, "ourscraft alias");
            }
            case 3 -> {
                var stick = new ItemStack(Items.STICK).getHoverName().getString();
                var birch = new ItemStack(Items.BIRCH_PLANKS).getHoverName().getString();
                check(heard("预留 " + stick + " ×3") && heard("余下 " + stick + " ×1")
                        && heard("取用 " + birch + " ×2 / 2"), "substitution, shared batches and reserve");
                check(!suggestion("/craftai pantry recipe minecraft:stick").isEmpty(), "inspect live recipe source");
                unchanged(counter, 2);
                screen(s -> photo("pantry-joint"));
            }
            case 4 -> screen(s -> click(s, buttons(s).stream().filter(b -> b.getMessage().getString().equals(">"))
                    .findFirst().orElseThrow()));
            case 5 -> screen(s -> photo("pantry-sign"));
            case 6 -> {
                counter.setItem(1, new ItemStack(Items.BIRCH_PLANKS, 1));
                aim(player, counter.getBlockPos());
                expect("还不能确认够做");
                command(player, JOINT);
            }
            case 7 -> {
                unchanged(counter, 1);
                String plank = new ItemStack(Items.BIRCH_PLANKS).getHoverName().getString();
                String log = new ItemStack(Items.OAK_LOG).getHoverName().getString();
                check(heard("还差 " + plank + " ×1") && !heard("还差 " + log),
                        "the shortfall is one more birch plank, not an upstream log batch");
                screen(s -> photo("pantry-short"));
            }
            case 8 -> {
                aim(player, other.getBlockPos());
                expect("材料够做");
                command(player, JOINT);
            }
            case 9 -> {
                unchanged(other, 1);
                check(player.getInventory().items.get(0).getCount() == 4, "never borrow from bag");
                counter.setItem(1, new ItemStack(Items.BIRCH_PLANKS, 2));
                aim(player, counter.getBlockPos());
                expect("这 3 个点子");
                command(player, "pantry chest");
            }
            case 10 -> screen(s -> {
                check(ideas(s).size() == 3, "three real, independently affordable alternatives");
                photo("pantry-ideas");
            });
            case 11 -> screen(s -> click(s, ideas(s).getFirst()));
            case 12 -> screen(s -> {
                check(ideas(s).isEmpty() && buttons(s).stream().anyMatch(b -> b.getMessage().getString()
                        .equals(Component.translatable("craftai.command.pantry.back").getString())), "material details");
                photo("pantry-cost");
            });
            case 13 -> screen(s -> {
                click(s, buttons(s).stream().filter(b -> b.getMessage().getString().equals(
                        Component.translatable("craftai.command.pantry.back").getString())).findFirst().orElseThrow());
                check(ideas(s).size() == 3, "back to ideas");
                s.onClose();
            });
            case 14 -> {
                unchanged(counter, 2);
                level.setBlockAndUpdate(counter.getBlockPos().above(), Blocks.STONE.defaultBlockState());
                aim(player, counter.getBlockPos());
                check(attempt(player, "pantry chest") == 0, "blocked chest is denied, not empty");
                player.getInventory().items.set(1, new ItemStack(Items.OAK_PLANKS, 3));
                expect("材料够做");
                command(player, "pantry plan minecraft:oak_slab 1");
            }
            case 15 -> {
                check(player.getInventory().items.get(1).getCount() == 3, "bag unchanged");
                unchanged(counter, 2);
                unchanged(other, 1);
                screen(Screen::onClose);
            }
            case 16 -> {
                player.getInventory().items.set(2, new ItemStack(Items.COAL_BLOCK));
                expect("还不能确认够做");
                command(player, "pantry plan minecraft:coal_block 1");
            }
            case 17 -> {
                check(heard("还差 " + new ItemStack(Items.COAL).getHoverName().getString() + " ×9"),
                        "repacking a starting coal block cannot count as a newly made block");
                check(player.getInventory().items.get(2).is(Items.COAL_BLOCK), "coal block preserved");
                screen(s -> photo("pantry-net"));
            }
            case 18 -> {
                for (int i = 3; i <= 5; i++) player.getInventory().items.set(i, new ItemStack(Items.MILK_BUCKET));
                player.getInventory().items.set(6, new ItemStack(Items.WHEAT, 3));
                player.getInventory().items.set(7, new ItemStack(Items.SUGAR, 2));
                player.getInventory().items.set(8, new ItemStack(Items.EGG));
                expect("材料够做");
                command(player, "pantry plan minecraft:bucket 3 minecraft:cake 1");
            }
            case 19 -> {
                check(heard("本步返还 " + new ItemStack(Items.BUCKET).getHoverName().getString() + " ×3"),
                        "cake returns fulfill the earlier bucket target");
                for (int i = 3; i <= 5; i++) check(player.getInventory().items.get(i).is(Items.MILK_BUCKET),
                        "the plan never empties a milk bucket");
                screen(s -> photo("pantry-return"));
            }
            case 20 -> screen(Screen::onClose);
            case 21 -> {
                log("PASS pantry: native recipe + joint sticks + shortfall + adjacent chest + ideas + readonly");
                return true;
            }
            default -> throw new AssertionError("unexpected pantry stage");
        }
        return false;
    }

    private static void unchanged(ChestBlockEntity box, int birch) {
        check(box.getItem(0).is(Items.OAK_PLANKS) && box.getItem(0).getCount() == 10
                && box.getItem(1).is(Items.BIRCH_PLANKS) && box.getItem(1).getCount() == birch
                && box.getItem(2).is(Items.STICK) && box.getItem(2).getCount() == 3, "original stacks unchanged");
        for (int i = 3; i < box.getContainerSize(); i++) check(box.getItem(i).isEmpty(), "no deposits");
    }

    private void expect(String message) {
        expected = message;
        before = occurrences(message);
    }

    private void screen(Consumer<Screen> action) {
        clientPending = true;
        var mc = Minecraft.getInstance();
        mc.execute(() -> {
            try {
                check(mc.screen != null && mc.screen.getClass().getSimpleName().equals("PantryScreen"),
                        "native pantry screen");
                action.accept(mc.screen);
            } catch (Throwable error) {
                failure = error.toString();
            } finally {
                clientPending = false;
            }
        });
    }

    private static List<AbstractButton> buttons(Screen screen) {
        return screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(b -> b.visible && b.active).toList();
    }

    private static List<AbstractButton> ideas(Screen screen) {
        return buttons(screen).stream().filter(b -> b.getMessage().getContents() instanceof TranslatableContents msg
                && msg.getKey().startsWith("craftai.command.pantry.theme.")).toList();
    }

    private static void click(Screen screen, AbstractButton button) {
        check(screen.mouseClicked(button.getX() + button.getWidth() / 2., button.getY() + button.getHeight() / 2., 0),
                "pantry click: " + button.getMessage().getString());
    }
}
