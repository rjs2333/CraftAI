package ourscraft.trial;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import longlong.worksite.SouvenirDesign;
import longlong.worksite.SouvenirFiles;
import longlong.worksite.SouvenirPrint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import static ourscraft.trial.Trial.*;

/** Run alone, after Trial's day-one sale and restart. Never use an existing profile. */
final class SouvenirStage implements Stage {
    private final Path game = Minecraft.getInstance().gameDirectory.toPath();
    private final Path folder = game.resolve(SouvenirFiles.DIRECTORY);
    private int step, next;
    private volatile boolean pending;
    private volatile String failure;
    private SouvenirPrint opening;

    @Override public boolean tick(ServerPlayer p, BlockPos origin, Villager buyer, int tick) throws Exception {
        check(failure == null, "souvenir: " + failure);
        check(tick < 900, "souvenir timeout at " + step);
        if (pending || tick < next) return false;
        next = tick + 13;
        var level = p.serverLevel();
        var goods = origin.north(2);
        var road = origin.south(2).below();
        switch (step++) {
            case 0 -> {
                check(Files.notExists(folder), "fresh game export location");
                command(p, "shop first");
                check(attempt(p, "souvenir lamps") == 0, "no invented lamp ticket");
                command(p, "souvenir");
            }
            case 1 -> screen(s -> {
                button(s, "review");
                photo("souvenir-opening");
            });
            case 2 -> screen(s -> {
                click(s, "color");
                click(s, "name");
                click(s, "first");
                click(s, "finish_name");
                click(s, "note");
                click(s, "carve");
                click(s, "motif.heart");
                click(s, "grid");
            });
            case 3 -> photo("souvenir-seal");
            case 4 -> screen(s -> {
                click(s, "finish_carve");
                click(s, "review");
            });
            case 5 -> screen(s -> {
                click(s, "edit");
                click(s, "color");
                click(s, "review");
            });
            case 6 -> {
                check(Files.notExists(folder), "review and editing never write");
                photo("souvenir-proof");
            }
            case 7 -> screen(s -> click(s, "consent"));
            case 8 -> screen(s -> click(s, "close"));
            case 9 -> {
                var d = new SouvenirDesign(true);
                d.nextPalette();
                d.nextPalette();
                d.nextFirst();
                d.nextNote();
                d.carve(SouvenirDesign.Motif.HEART);
                d.toggle(5, 5);
                opening = new SouvenirPrint(new SouvenirDesign.Ticket(1, 4, 1), d);
                verify("ticket-0001.png", opening);
                command(p, "souvenir opening");
            }
            case 10 -> screen(s -> {
                click(s, "color");
                click(s, "discard");
            });
            case 11 -> {
                check(count() == 1, "discard wrote no second PNG");
                // Use the actual yard, feed three torches into the shop chest and authorize the route.
                var stock = (Container) level.getBlockEntity(goods);
                check(stock != null && stock.getItem(1).isEmpty(), "existing shop chest");
                stock.setItem(1, new ItemStack(Items.TORCH, 3));
                stock.setChanged();
                var held = p.getMainHandItem();
                p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT));
                aim(p, goods);
                command(p, "base goods 4 2");
                p.setItemInHand(InteractionHand.MAIN_HAND, held);
                var till = origin.west(2);
                level.setBlockAndUpdate(till, Blocks.CHEST.defaultBlockState());
                aim(p, till);
                command(p, "base till");
                aim(p, road);
                command(p, "base road");
                command(p, "base focus road");
                command(p, "base open 1");
                level.setDayTime(15000);
                next = tick + 145;
            }
            case 12 -> {
                var stock = (Container) level.getBlockEntity(goods);
                check(stock.countItem(Items.TORCH) == 0 && stock.countItem(Items.IRON_INGOT) == 2, "real stock");
                for (int i = 0; i <= 6; i += 3) {
                    check(level.getBlockState(road.south(i).above()).is(Blocks.TORCH), "placed torch " + i);
                }
                check(attempt(p, "souvenir lamps") == 0, "placement alone does not mean inspection");
                command(p, "base stop");
                p.teleportTo(origin.getX() + 2.5, origin.getY(), origin.getZ() + .5);
                aim(p, road.south(3).above());
                freshChat();
            }
            case 13 -> photo("souvenir-road");
            case 14 -> {
                command(p, "base inspect");
                var source = p.createCommandSourceStack();
                check(source.getServer().getCommands().getDispatcher().execute(
                        "ourscraft souvenir lamps", source) > 0, "ourscraft alias");
            }
            case 15 -> screen(s -> {
                click(s, "to_opening");
                click(s, "to_lamps");
            });
            case 16 -> photo("souvenir-lamps");
            case 17 -> screen(s -> click(s, "review"));
            case 18 -> screen(s -> click(s, "consent"));
            case 19 -> screen(s -> click(s, "close"));
            case 20 -> {
                check(count() == 2, "only the two confirmed PNGs");
                verify("ticket-0001.png", opening);
                verify("ticket-0002.png", new SouvenirPrint(new SouvenirDesign.Ticket(1, 3, 0),
                        new SouvenirDesign(false)));
                command(p, "shop first");
                command(p, "base revoke");
                command(p, "souvenir");
            }
            case 21 -> screen(s -> click(s, "album"));
            case 22 -> client("AlbumScreen", Screen::onClose);
            case 23 -> {
                check(count() == 2, "album did not export");
                log("PASS souvenir: opening + actual three-torch inspection, draft edits, consent, exact PNGs, album");
                return true;
            }
            default -> throw new AssertionError("unknown souvenir step");
        }
        return false;
    }

    private long count() throws Exception {
        try (var paths = Files.list(folder)) { return paths.count(); }
    }

    void verify(String file, SouvenirPrint expected) throws Exception {
        var png = ImageIO.read(folder.resolve(file).toFile());
        int scale = SouvenirPrint.SCALE;
        check(png.getWidth() == SouvenirPrint.WIDTH * scale && png.getHeight() == SouvenirPrint.HEIGHT * scale,
                "full PNG size");
        for (int y = 0; y < png.getHeight(); y++) {
            for (int x = 0; x < png.getWidth(); x++) {
                if (png.getRGB(x, y) != expected.argb(x / scale, y / scale))
                    throw new AssertionError(file + " differs at pixel " + x + "," + y);
            }
        }
        log("PASS all pixels " + file);
    }

    private void screen(Consumer<Screen> action) { client("SouvenirScreen", action); }

    private void client(String expected, Consumer<Screen> action) {
        pending = true;
        var mc = Minecraft.getInstance();
        mc.execute(() -> {
            try {
                check(mc.screen != null && mc.screen.getClass().getSimpleName().equals(expected), expected);
                action.accept(mc.screen);
            } catch (Throwable t) {
                failure = "step " + (step - 1) + ": " + t;
            } finally {
                pending = false;
            }
        });
    }

    private static AbstractButton button(Screen screen, String key) {
        return screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(b -> b.active && b.visible && b.getMessage().getContents() instanceof TranslatableContents t
                        && t.getKey().equals("craftai.command.souvenir." + key))
                .findFirst().orElseThrow(() -> new AssertionError("button " + key));
    }

    private static void click(Screen screen, String key) {
        var b = button(screen, key);
        check(screen.mouseClicked(b.getX() + b.getWidth() / 2., b.getY() + b.getHeight() / 2., 0), key);
    }
}
