package ourscraft.trial;

import com.dwinovo.numen.mcp.server.McpMode;
import com.mojang.blaze3d.platform.InputConstants;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import longlong.gamechat.TogetherSession;
import longlong.worksite.client.GameChatClientConfig;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

import static ourscraft.trial.Trial.*;

/** Run only in the isolated "together" scenario with scripts/check-together.mjs.
 * Uses real key mappings, screen clicks and GL readback; never opens an audio input. */
final class TogetherStage implements Stage {
    private int phase, next;
    private volatile boolean pending, stopped;
    private volatile String failure;
    private volatile int returnTicks;
    private volatile boolean focusStopped;
    private final Consumer<ClientTickEvent.Post> afterInventory = this::observeReturn;
    private final Consumer<ClientTickEvent.Pre> beforeLoss = this::loseFocus;
    private final Consumer<ClientTickEvent.Post> afterLoss = this::observeLoss;
    // Client-thread only. Keep the actual grant to check that closing revokes it, not just the HUD.
    private Object controller;
    private TogetherSession grant;
    private long liveAt;

    @Override public boolean tick(ServerPlayer owner, BlockPos site, Villager customer, int tick) throws Exception {
        check(failure == null, "together client " + phase + ": " + failure);
        check(!marked("failed"), "World check failed at together phase " + phase);
        check(tick < 2200, "together timeout phase " + phase);
        if (pending || tick < next) return false;
        next = tick + 10;
        switch (phase) {
            case 0 -> {
                if (!marked("port")) return false;
                String port = Files.readString(file("port"));
                check(port.equals(System.getenv("CRAFTAI_GAME_CHAT_PORT")) && Integer.parseInt(port) > 1024
                        && !port.equals("17894"), "private HTTP port not isolated");
                var target = site.south(4).above();
                // A gold tile bordered by saturated red and blue tiles. The crop
                // can be verified without a desktop screenshot or a vision model.
                for (int x=-3; x<=3; x++) for (int y=-1; y<=2; y++) {
                    var tile = x == 0 && y == 0 ? Blocks.GOLD_BLOCK :
                            x < 0 ? Blocks.RED_CONCRETE : Blocks.BLUE_CONCRETE;
                    owner.serverLevel().setBlockAndUpdate(target.offset(x,y,0),tile.defaultBlockState());
                }
                owner.teleportTo(site.getX()+.5,site.getY(),site.getZ()+.5);
                aim(owner,target);
                freshChat();
                next = tick + 25;
            }
            case 1 -> client(mc -> {
                check(mc.screen == null, "gameplay before F8");
                key(InputConstants.KEY_F8);
            });
            case 2 -> client(mc -> {
                check(screen(mc,"GameChatScreen"), "F8 opened game chat");
                if (GameChatClientConfig.enabled()) click(mc.screen,"speech.on");
                check(!GameChatClientConfig.enabled(), "trial audio output disabled");
                click(mc.screen,"together.open");
            });
            case 3 -> client(mc -> {
                check(screen(mc,"TogetherScreen"), "native sharing screen");
                check(!button(mc.screen,"together.start").active && !button(mc.screen,"together.region.center").active
                        && !button(mc.screen,"together.select_input").active,"unpaired controls must be inactive");
                photo("together-unpaired");
                log("PASS F8 sharing screen: unpaired, both channels off");
            });
            case 4 -> client(mc -> {
                mc.setScreen(null);
                CompanionSetup.enableLoopback();
            });
            case 5 -> Files.createFile(file("ready"));
            case 6 -> {
                if (!marked("paired")) return false;
                aim(owner,site.south(4).above());
                client(mc -> key(InputConstants.KEY_F8));
                next = tick + 22;
            }
            case 7 -> client(mc -> click(mc.screen,"together.open"));
            case 8 -> client(mc -> {
                check(!button(mc.screen,"together.start").active,"no implicit capture grant");
                click(mc.screen,"together.region.center");
            });
            case 9 -> client(mc -> {
                check(button(mc.screen,"together.once").active && !button(mc.screen,"together.start").active,
                        "block preview before consent");
                photo("together-blocks");
            });
            case 10 -> client(mc -> {
                click(mc.screen,"together.continuous");
                check(button(mc.screen,"together.start").active,"continuous block sharing selected");
                key(InputConstants.KEY_END);
            });
            case 11 -> client(mc -> {
                checkCleared(mc);
                picture(mc);
            });
            case 12 -> client(mc -> {
                check(button(mc.screen,"together.once").active && !button(mc.screen,"together.start").active,
                        "real rendered preview before consent");
                photo("together-preview");
            });
            case 13 -> client(mc -> {
                click(mc.screen,"together.continuous");
                check(button(mc.screen,"together.start").active,"continuous image sharing selected");
            });
            case 14 -> photo("together-selected");
            case 15 -> client(mc -> {
                // Exercise the focused GUI path too, without relying on a gameplay key click.
                check(mc.screen.keyPressed(InputConstants.KEY_END,0,0),"picker accepts End");
                checkCleared(mc);
            });
            case 16 -> client(mc -> {
                checkCleared(mc);
                photo("together-cleared");
                log("PASS picker End: block and image choices cleared; disabled confirmation stayed in picker");
            });
            case 17 -> client(TogetherStage::picture);
            case 18 -> Files.createFile(file("preview"));
            case 19 -> {
                if (!marked("confirm")) return false;
                client(mc -> {
                    check(button(mc.screen,"together.once").active && !button(mc.screen,"together.start").active,
                            "fresh preview requires fresh consent after End");
                    start(mc,"once");
                });
            }
            case 20 -> {
                if (!marked("sent")) return false;
                verifyPicture(1);
                next = tick + 36;
            }
            case 21 -> client(mc -> key(InputConstants.KEY_F8));
            case 22 -> client(mc -> {
                check(screen(mc,"GameChatScreen"),"returned to private conversation");
                photo("together-receipt");
            });
            case 23 -> client(mc -> click(mc.screen,"together.open"));
            case 24 -> client(TogetherStage::picture);
            case 25 -> client(mc -> start(mc,"continuous"));
            case 26 -> {
                if (!marked("live")) return false;
                verifyPicture(2);
                client(mc -> {
                    check(mc.screen == null,"live gameplay");
                    photo("together-live");
                });
            }
            case 27 -> {
                // Keep the exact same grant. The next crop must wait for the
                // real interval, then show the new centre without reopening F8.
                owner.serverLevel().setBlockAndUpdate(site.south(4).above(),Blocks.DIAMOND_BLOCK.defaultBlockState());
            }
            case 28 -> {
                if (!marked("changed")) return false;
                verifyPicture(3);
                photo("together-changed");
            }
            case 29 -> client(mc -> key(InputConstants.KEY_END));
            case 30 -> {
                if (!marked("end-verified")) return false;
                client(mc -> photo("together-stopped"));
            }
            case 31 -> client(mc -> key(InputConstants.KEY_F8));
            case 32 -> client(this::limitViews);
            case 33 -> client(mc -> photo("together-limit"));
            case 34 -> client(mc -> {
                mediaClick(mc.screen, media("save"));
                check(screen(mc,"GameChatScreen"), "save returns to F8");
                mediaClick(mc.screen, media("open"));
                check(screen(mc,"JournalMediaScreen") && mediaButton(mc.screen, decreaseViews(2)).active,
                        "reopened media settings must still show a two-view limit");
                mediaClick(mc.screen, media("cancel"));
                check(screen(mc,"GameChatScreen") && !GameChatClientConfig.enabled(), "speech remains off");
                log("PASS media limit: F8 settings 6 -> 2, saved and reopened");
                click(mc.screen,"together.open");
            });
            case 35, 43 -> client(mc -> {
                check(screen(mc,"TogetherScreen") && !button(mc.screen,"together.start").active
                        && !button(mc.screen,"together.voice_off").active
                        && !button(mc.screen,"together.select_input").active, "fresh picker, no voice or previous grant");
                click(mc.screen,"together.region.center");
            });
            case 36, 44 -> client(mc -> {
                check(button(mc.screen,"together.continuous").active && !button(mc.screen,"together.start").active,
                        "block preview alone cannot start a new share");
                start(mc,"continuous");
            });
            case 37, 45 -> {
                String round = phase == 37 ? "inventory" : "focus";
                if (!marked(round + "-live")) return false;
                client(mc -> {
                    requireLive(mc, true);
                    photo("together-" + round + "-live");
                    log("PASS " + round + ": fresh continuous block grant, first view sent, remaining="
                            + grant.views() + ", voice=off");
                });
            }
            case 38 -> client(mc -> {
                requireLive(mc, false);
                mc.setScreen(new InventoryScreen(mc.player));
                check(inventory(mc), "native inventory opened");
                requireInterrupted();
                log("PASS inventory: live grant revoked synchronously by screen opening");
            });
            case 39 -> {
                if (!marked("inventory-closed")) return false;
                client(mc -> {
                    check(inventory(mc), "inventory still open when World confirmed closure");
                    requireInterrupted();
                    photo("together-inventory");
                });
            }
            case 40 -> client(mc -> {
                check(inventory(mc), "return from inventory");
                mc.screen.onClose();
                check(mc.screen == null, "back in gameplay");
                requireInterrupted();
                NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ClientTickEvent.Post.class, afterInventory);
            });
            case 41 -> {
                if (returnTicks < 20) return false;
                client(mc -> {
                    requireInterrupted();
                    log("PASS inventory: no automatic resume over 20 consecutive gameplay ticks");
                    key(InputConstants.KEY_F8);
                });
            }
            case 42 -> client(mc -> {
                check(screen(mc,"GameChatScreen"), "reopen F8 for a separate focus-loss grant");
                click(mc.screen,"together.open");
            });
            case 46 -> client(mc -> {
                requireLive(mc, false);
                check(!mc.options.pauseOnLostFocus, "expected isolated launcher focus policy");
                NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ClientTickEvent.Pre.class, beforeLoss);
            });
            case 47 -> {
                if (!focusStopped || !marked("done")) return false;
                dispatch(mc -> {
                    check(!mc.isWindowActive(), "focus callback must remain in effect through cleanup");
                    requireInterrupted();
                    check(McpMode.instance().setEnabled(false),"disable isolated MCP");
                    stopped = true;
                });
            }
            case 48 -> {
                check(stopped,"clean trial shutdown");
                command(owner,"disconnect");
                log("PASS native preview, single + continuous crop, End and late-reply refusal");
                return true;
            }
            default -> throw new AssertionError("unexpected together step");
        }
        phase++;
        return false;
    }

    private static Component media(String key, Object... args) {
        return Component.translatable("craftai.journal.media05." + key, args);
    }

    private static Component decreaseViews(int value) {
        return media("decrease", media("views"), media("frames", value));
    }

    private static AbstractButton mediaButton(Screen screen, Component expected) {
        return screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(b -> b.visible && b.getMessage().equals(expected)).findFirst()
                .orElseThrow(() -> new AssertionError("missing media control: " + expected.getString()));
    }

    private static void mediaClick(Screen screen, Component expected) {
        var b = mediaButton(screen, expected);
        check(b.active && screen.mouseClicked(b.getX()+b.getWidth()/2.,b.getY()+b.getHeight()/2.,0),
                "inactive media control: " + expected.getString());
    }

    private void limitViews(Minecraft mc) {
        check(screen(mc,"GameChatScreen"), "F8 after End");
        controller = read(read(mc.screen,"runtime"),"together");
        check(read(controller,"current") == null, "End left no active share");
        mediaClick(mc.screen, media("open"));
        check(screen(mc,"JournalMediaScreen"), "F8 opens native media preferences");
        // Match the row and value, not just the first minus button on the page.
        for (int value=6; value>2; value--) mediaClick(mc.screen, decreaseViews(value));
        check(mediaButton(mc.screen, decreaseViews(2)).active, "two views in the draft");
    }

    private static boolean inventory(Minecraft mc) {
        return mc.screen instanceof InventoryScreen || mc.screen instanceof CreativeModeInventoryScreen;
    }

    // Read-only observations of this client's real controller. Never set a grant, call stop or tick the product.
    private static Object read(Object owner, String name) {
        try {
            var field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("cannot read sharing state: " + name, failure);
        }
    }

    private void requireLive(Minecraft mc, boolean fresh) {
        check(mc.isWindowActive() && mc.screen == null && !mc.isPaused() && mc.getOverlay() == null,
                "focused gameplay before interruption");
        Object play = read(controller,"current");
        check(play != null && Boolean.FALSE.equals(read(play,"pixels")) && read(play,"input") == null
                && read(play,"mic") == null, "live block-only share without an input device");
        var limits = (TogetherSession.Limits)read(play,"limits");
        check(limits.views() == 2 && limits.intervalSeconds() == 31, "two-view limit and original interval");
        var current = (TogetherSession)read(play,"grant");
        liveAt = System.nanoTime() / 1_000_000;
        check(current != null && (fresh ? current != grant : current == grant) && current.live(liveAt)
                && current.stage() == TogetherSession.Stage.WAITING && current.views() == 1
                && current.voices() == 0 && current.attempts() == 0, "one view left on the expected live grant");
        grant = current;
    }

    private void requireInterrupted() {
        // Re-use the last live timestamp: a missed heartbeat or natural timeout cannot satisfy revocation.
        check(read(controller,"current") == null && !grant.live(liveAt)
                && Component.translatable("craftai.gamechat.together.interrupted").equals(read(controller,"notice")),
                "share interrupted, controller empty and original grant revoked");
    }

    private void observeReturn(ClientTickEvent.Post event) {
        observe(() -> {
            var mc = Minecraft.getInstance();
            check(mc.isWindowActive() && mc.screen == null && !mc.isPaused(), "uninterrupted return to gameplay");
            requireInterrupted();
            if (++returnTicks == 20) NeoForge.EVENT_BUS.unregister(afterInventory);
        });
    }

    private void loseFocus(ClientTickEvent.Pre event) {
        NeoForge.EVENT_BUS.unregister(beforeLoss);
        observe(() -> {
            var mc = Minecraft.getInstance();
            requireLive(mc, false);
            // Replay only Minecraft's focus callback. No desktop focus request, forced regain or direct stop.
            mc.setWindowActive(false);
            check(!mc.isWindowActive() && grant.live(liveAt), "focus flag changed before normal client processing");
            NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, ClientTickEvent.Post.class, afterLoss);
        });
    }

    private void observeLoss(ClientTickEvent.Post event) {
        NeoForge.EVENT_BUS.unregister(afterLoss);
        observe(() -> {
            var mc = Minecraft.getInstance();
            check(!mc.isWindowActive() && mc.screen == null && !mc.isPaused(), "focus loss without a menu or pause");
            requireInterrupted();
            log("PASS focus callback replay: setWindowActive(false) at Pre, grant revoked by same tick Post");
            focusStopped = true;
        });
    }

    private void client(Consumer<Minecraft> action) {
        dispatch(mc -> {
            check(mc.isWindowActive(), "keep the isolated trial window in focus");
            action.accept(mc);
        });
    }

    private void dispatch(Consumer<Minecraft> action) {
        pending = true;
        var mc = Minecraft.getInstance();
        mc.execute(() -> {
            try { observe(() -> action.accept(mc)); }
            finally { pending = false; }
        });
    }

    private void observe(Runnable action) {
        try {
            action.run();
        } catch (Throwable error) {
            failure = error instanceof AssertionError ? error.getMessage() : error.getClass().getSimpleName();
        }
    }

    private static Path file(String key) { return Path.of("together." + key); }
    private static boolean marked(String key) { return Files.isRegularFile(file(key)); }
    private static void key(int value) { KeyMapping.click(InputConstants.Type.KEYSYM.getOrCreate(value)); }
    private static boolean screen(Minecraft mc, String name) {
        return mc.screen != null && mc.screen.getClass().getSimpleName().equals(name);
    }

    private static AbstractButton button(Screen screen, String key) {
        return screen.children().stream().filter(AbstractButton.class::isInstance).map(AbstractButton.class::cast)
                .filter(b -> b.visible && b.getMessage().getContents() instanceof TranslatableContents text
                        && text.getKey().equals("craftai.gamechat." + key))
                .findFirst().orElseThrow(() -> new AssertionError("missing button " + key));
    }
    private static void click(Screen screen, String key) {
        var b = button(screen, key);
        check(b.active && screen.mouseClicked(b.getX()+b.getWidth()/2.,b.getY()+b.getHeight()/2.,0),
                "button inactive: " + key);
    }
    private static void checkCleared(Minecraft mc) {
        check(screen(mc,"TogetherScreen"),"End keeps the picker open");
        var picker = mc.screen;
        var confirm = button(picker,"together.start");
        check(!confirm.active && !button(picker,"together.once").active
                && !button(picker,"together.continuous").active && !button(picker,"together.voice_off").active
                && button(picker,"together.region.center").active && button(picker,"together.picture").active,
                "End removed the preview and both grants; image and region can be selected again");
        picker.mouseClicked(confirm.getX()+confirm.getWidth()/2.,confirm.getY()+confirm.getHeight()/2.,0);
        check(mc.screen == picker && !confirm.active,"disabled confirmation cannot start a share");
    }
    private static void picture(Minecraft mc) {
        click(mc.screen,"together.picture");
        click(mc.screen,"together.region.center");
        check(!button(mc.screen,"together.start").active,"new crop invalidates earlier consent");
    }
    private static void start(Minecraft mc, String mode) {
        click(mc.screen,"together."+mode);
        click(mc.screen,"together.start");
        check(mc.screen==null,"returned to gameplay");
    }
    private static void verifyPicture(int n) throws Exception {
        var image = ImageIO.read(Path.of("together-crop-"+n+".png").toFile());
        check(image != null && image.getWidth()<=320 && image.getHeight()<=180,"bounded RGB crop");
        int warm=0, cool=0, gold=0, diamond=0;
        for (int y=0; y<image.getHeight(); y++) for (int x=0; x<image.getWidth(); x++) {
            int rgb=image.getRGB(x,y), r=rgb>>16&255,g=rgb>>8&255,b=rgb&255;
            if (r>g*2 && r>b*2) warm++;
            if (b>r*1.6 && b>g*1.5) cool++;
            if (r>90 && g>75 && g>b*1.5 && r>b*1.5) gold++;
            if (g>75 && b>75 && g>r*1.3 && b>r*1.3) diamond++;
        }
        int threshold=image.getWidth()*image.getHeight()/100;
        log("crop "+n+" red="+warm+" blue="+cool+" gold="+gold+" diamond="+diamond);
        check(warm>threshold && cool>threshold && (n==3 ? diamond>threshold && gold<threshold : gold>threshold),
                "actual three-colour wall in GL crop");
    }
}
