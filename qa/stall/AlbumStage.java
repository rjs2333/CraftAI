package ourscraft.trial;

import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.storage.LevelResource;

import static ourscraft.trial.Trial.*;

/** Fresh creative trial after the ordinary opening sale and reload. Exercises actual widgets, commands and save data. */
final class AlbumStage implements Stage {
    private int step, next;
    private volatile boolean pending;
    private volatile String failure;

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        check(failure == null, "album: " + failure);
        check(tick < 1100, "album stalled at " + step);
        if (pending || tick < next) return false;
        next = tick + 12;
        switch (step++) {
            case 0 -> {
                command(player, "shop first");
                command(player, "album");
            }
            case 1 -> screen(s -> click(s, "here"));
            case 2 -> screen(s -> name(s, "不保存这页", "cancel"));
            case 3 -> {
                check(attempt(player, "album source 1") == 0, "cancelled draft has no page");
                screen(s -> click(s, "pick"));
            }
            case 4 -> screen(s -> {
                citation(s, "S1");
                photo("album-opening");
            });
            case 5 -> screen(s -> click(s, "collect"));
            case 6 -> screen(s -> name(s, "第一颗绿宝石", "save"));
            case 7 -> screen(s -> click(s, "cite"));
            case 8 -> screen(s -> click(s, "check"));
            case 9 -> screen(s -> photo("album-source"));
            case 10 -> screen(s -> click(s, "back"));
            case 11 -> screen(s -> click(s, "rename"));
            case 12 -> screen(s -> {
                check(box(s).getValue().equals("第一颗绿宝石"), "name survived recheck");
                name(s, "开门那天", "save");
            });
            case 13 -> screen(s -> click(s, "here"));
            case 14 -> screen(s -> {
                box(s).setValue("河畔小站");
                click(s, "keep");
                click(s, "take");
            });
            case 15 -> screen(s -> {
                button(s, "remove_photo");
                button(s, "week");
                check(box(s).getValue().equals("河畔小站"), "caption survives preview");
                photo("album-place-preview");
            });
            case 16 -> screen(s -> click(s, "save"));
            case 17 -> {
                var pages = pages(player);
                check(pages.size() == 2 && pages.getCompound(0).getString("title").equals("开门那天")
                        && pages.getCompound(0).getString("source").equals("S1"), "first sale saved and renamed");
                var place = pages.getCompound(1);
                check(place.getString("title").equals("河畔小站") && place.getLong("place") == player.blockPosition().asLong()
                        && place.getLong("until") - place.getLong("tick") == 7L * 24000, "place and lifetime");
                var rgb = place.getByteArray("rgb");
                check(rgb.length == 112 * 72 * 3, "one photograph");
                boolean varied = false;
                for (int i = 3; i < rgb.length; i++) if (rgb[i] != rgb[i % 3]) varied = true;
                check(varied, "photo is not a blank frame");
                screen(s -> {
                    citation(s, "H2");
                    click(s, ">");
                });
            }
            case 18 -> screen(s -> {
                citation(s, "S1");
                s.onClose();
            });
            case 19 -> command(player, "album source 2");
            case 20 -> screen(s -> {
                button(s, "check");
                photo("album-place-source");
            });
            case 21 -> screen(s -> click(s, "back"));
            case 22 -> screen(s -> click(s, "delete"));
            case 23 -> screen(s -> click(s, "cancel"));
            case 24 -> screen(s -> {
                citation(s, "H2");
                click(s, "delete");
            });
            case 25 -> screen(s -> click(s, "erase"));
            case 26 -> {
                check(attempt(player, "album source 2") == 0 && pages(player).size() == 1, "photo deleted");
                screen(s -> {
                    citation(s, "S1");
                    s.onClose();
                });
            }
            case 27 -> {
                command(player, "journey remember 风从小站吹来");
                command(player, "journey confirm");
                command(player, "album");
            }
            case 28 -> screen(s -> click(s, "pick"));
            case 29 -> screen(s -> {
                citation(s, "R1");
                click(s, "collect");
            });
            case 30 -> screen(s -> name(s, "那阵风", "save"));
            case 31 -> {
                check(pages(player).size() == 2, "report present");
                command(player, "journey forget 1 confirm");
                next = tick + 45;
            }
            case 32 -> screen(s -> citation(s, "S1"));
            case 33 -> {
                check(attempt(player, "album source 3") == 0 && pages(player).size() == 1, "forgotten source retired");
                screen(s -> click(s, "delete"));
            }
            case 34 -> screen(s -> click(s, "erase"));
            case 35 -> {
                check(pages(player).isEmpty() && attempt(player, "album source 1") == 0, "album now empty");
                command(player, "shop first");
                screen(Screen::onClose);
            }
            case 36 -> {
                log("PASS album: first sale, draft, citation, rename, live photo, page turn, withdrawal and deletion");
                return true;
            }
            default -> throw new AssertionError("unknown album step");
        }
        return false;
    }

    private static ListTag pages(ServerPlayer player) throws Exception {
        var server = player.serverLevel().getServer();
        server.saveEverything(false, true, true);
        var file = server.getWorldPath(LevelResource.ROOT).resolve("data/ourscraft_album_" + player.getUUID() + ".dat");
        var data = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data");
        check(data.getUUID("owner").equals(player.getUUID()) && data.getString("dimension").equals("minecraft:overworld"),
                "album owner and dimension");
        return data.getList("pages", Tag.TAG_COMPOUND);
    }

    private void screen(Consumer<Screen> action) {
        pending = true;
        var mc = Minecraft.getInstance();
        mc.execute(() -> {
            try {
                check(mc.screen != null && mc.screen.getClass().getSimpleName().equals("AlbumScreen"), "album open");
                action.accept(mc.screen);
            } catch (Throwable problem) {
                failure = "step " + (step - 1) + ": " + problem;
            } finally {
                pending = false;
            }
        });
    }

    private static EditBox box(Screen screen) {
        return screen.children().stream().filter(EditBox.class::isInstance).map(EditBox.class::cast).findFirst().orElseThrow();
    }

    private static void name(Screen s, String caption, String key) {
        var input = box(s);
        check(s.mouseClicked(input.getX() + 4, input.getY() + 5, 0) && s.getFocused() == input, "caption focused");
        input.setValue("");
        for (char c : caption.toCharArray()) check(s.charTyped(c, 0), "caption character accepted");
        check(input.getValue().equals(caption), "caption typed");
        click(s, key);
    }

    private static void citation(Screen s, String code) {
        var contents = (TranslatableContents) button(s, "cite").getMessage().getContents();
        check(contents.getArgs()[0].equals(code), "expected source " + code);
    }

    private static AbstractButton button(Screen s, String key) {
        return s.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(b -> b.visible && b.active && (b.getMessage().getString().equals(key)
                        || b.getMessage().getContents() instanceof TranslatableContents c
                        && c.getKey().equals("craftai.command.album." + key)))
                .findFirst().orElseThrow(() -> new AssertionError("missing button " + key));
    }

    private static void click(Screen s, String key) {
        var b = button(s, key);
        check(s.mouseClicked(b.getX() + b.getWidth() / 2., b.getY() + b.getHeight() / 2., 0), "click " + key);
    }
}
