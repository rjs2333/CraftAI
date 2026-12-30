package ourscraft.trial;

import longlong.worksite.JournalSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.neoforged.neoforge.client.gui.ModListScreen;
import net.neoforged.neoforge.client.gui.widget.ModListWidget;
import org.lwjgl.glfw.GLFW;

import static ourscraft.trial.DeskDriver.*;
import static ourscraft.trial.Trial.*;

/** Real title menu, mod search and NeoForge extension entry, before any save has been opened. */
final class JournalTitleStage {
    private static final String S = "craftai.journal.settings.";
    private enum ClientPage {
        DISPLAY("journal", "设置中心显示", "Settings display", "title-native-display"),
        VOICE("chat", "语音与陪看", "Voice and shared views", "title-native-voice");

        final String titleKey, chinese, english, photo;

        ClientPage(String file, String chinese, String english, String photo) {
            this.titleKey = JournalSettings.MOD_ID + ".configuration.section.craftai.client." + file + ".toml.title";
            this.chinese = chinese;
            this.english = english;
            this.photo = photo;
        }

        String name(Minecraft mc) {
            return mc.getLanguageManager().getSelected().equals("zh_cn") ? chinese : english;
        }
    }

    private int step, after;
    private Screen settings, mods, nativeMenu;
    private String modName;

    boolean tick(Minecraft mc, int tick) {
        check(tick < 1600, "title menu stalled at " + step);
        if (mc.getOverlay() != null || tick < after) return false;
        var screen = mc.screen;
        if (step == 0 && !(screen instanceof TitleScreen)) return false;
        check(mc.level == null && mc.player == null && mc.getSingleplayerServer() == null, "unexpected world");
        log("title " + step + " " + screen.getClass().getSimpleName());
        switch (step) {
            case 0 -> { /* Let the title fade in before clicking. */ }
            case 1 -> press(screen, "fml.menu.mods");
            case 2 -> {
                check(screen instanceof ModListScreen, "expected NeoForge mod list");
                mods = screen;
                var input = screen.children().stream().filter(EditBox.class::isInstance)
                        .map(EditBox.class::cast).findFirst().orElseThrow();
                check(screen.mouseClicked(input.getX()+5, input.getY()+6, 0), "focus mod search");
                for (char ch : "ourscraft".toCharArray()) check(screen.charTyped(ch, 0), "search by display name");
            }
            case 3 -> {
                var list = screen.children().stream().filter(ModListWidget.class::isInstance)
                        .map(ModListWidget.class::cast).findFirst().orElseThrow();
                check(list.children().size() == 1 && list.children().getFirst().getInfo().getModId()
                        .equals(JournalSettings.MOD_ID), "unique mod row");
                modName = list.children().getFirst().getInfo().getDisplayName();
                // NeoForge entries update selection without consuming the mouse event.
                screen.mouseClicked(list.getRowLeft()+12, list.getY()+12, 0);
                check(list.getSelected() == list.children().getFirst(), "select the actual ourscraft row");
            }
            case 4 -> {
                check(control(screen,"fml.menu.mods.config").active, "configuration enabled");
                capture(mc,"title-selected");
            }
            case 5 -> press(screen, "fml.menu.mods.config");
            case 6 -> {
                expect(screen, "JournalSettingsScreen");
                settings = screen;
                for (String key : new String[]{"world","base","tab.companion","tab.business","tab.memory",
                        "tab.workshop","tab.connect","tab.permissions"})
                    check(!control(screen,S+key).active, "game-only control at title: " + key);
                for (String key : new String[]{"display","tab.media","tab.compat","tab.advanced","native","help"})
                    check(control(screen,S+key).active, "missing local control: " + key);
                capture(mc, "title-settings");
            }
            case 7 -> press(screen, S + "display");
            case 8 -> {
                check(!control(screen,S+"save").active, "display had no changes");
                capture(mc, "title-display");
            }
            case 9 -> press(screen, S + "help");
            case 10 -> {
                expect(screen, "JournalGuideHelp");
                capture(mc, "title-help");
            }
            case 11 -> press(screen,"craftai.journal.guide.back");
            case 12 -> {
                check(screen == settings, "help forgot parent");
                press(screen, S+"native");
            }
            case 13 -> {
                expect(screen,"ConfigurationScreen");
                nativeMenu = screen;
                var display = clientButton(mc, ClientPage.DISPLAY);
                var voice = clientButton(mc, ClientPage.VOICE);
                if (display == null || voice == null) return false;
                String displayName = display.getMessage().getString(), voiceName = voice.getMessage().getString();
                check(!displayName.equals(voiceName), "duplicate native client labels: " + displayName);
                log("native client buttons: " + displayName + " / " + voiceName);
                capture(mc, "title-native");
            }
            case 14, 17 -> {
                var page = step == 14 ? ClientPage.DISPLAY : ClientPage.VOICE;
                var button = clientButton(mc, page);
                if (button == null) return false;
                check(screen.mouseClicked(button.getX() + button.getWidth() * .5,
                        button.getY() + button.getHeight() * .5, 0), "click native " + page);
            }
            case 15, 18 -> {
                var page = step == 15 ? ClientPage.DISPLAY : ClientPage.VOICE;
                expect(screen, "ConfigurationSectionScreen");
                var title = screen.getTitle();
                String actual = title.getString();
                log("native " + page + " title: " + actual);
                check(title.getContents() instanceof TranslatableContents text && text.getKey().equals(page.titleKey),
                        "wrong native section for " + page + ": " + actual);
                check(actual.equals(modName + " · " + page.name(mc)), "unexpected " + page + " title: " + actual);
                capture(mc, page.photo);
            }
            case 16, 19 -> {
                expect(screen, "ConfigurationSectionScreen");
                check(screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0), "leave native section without editing");
            }
            case 20 -> {
                check(screen == nativeMenu, "voice section forgot native menu");
                check(screen.keyPressed(GLFW.GLFW_KEY_ESCAPE,0,0), "return from NeoForge");
            }
            case 21 -> {
                check(screen == settings, "native screen forgot parent");
                press(screen, S+"back");
            }
            case 22 -> {
                check(screen == mods, "mod list did not resume");
                press(screen,"gui.done");
            }
            case 23 -> {
                check(screen instanceof TitleScreen, "return to title");
                log("PASS journaltitle: Mods > ourscraft > Config, owner-only options locked, local display, help, native config and back");
                return true;
            }
            default -> throw new AssertionError(step);
        }
        after = tick + (step == 0 ? 48 : 8);
        step++;
        return false;
    }

    /** NeoForge nests the buttons in an OptionsList. Reacquire rows after each return, never rely on file order. */
    private Button clientButton(Minecraft mc, ClientPage page) {
        check(mc.screen == nativeMenu, "expected original native menu before " + page);
        var list = nativeMenu.children().stream().filter(OptionsList.class::isInstance)
                .map(OptionsList.class::cast).findFirst().orElseThrow(() -> new AssertionError("missing native options list"));
        // The SDK protects OptionsList.Entry; the list and its rows expose the public event-container API.
        ContainerEventHandler rows = list;
        var buttons = rows.children().stream().filter(ContainerEventHandler.class::isInstance)
                .map(ContainerEventHandler.class::cast).flatMap(entry -> entry.children().stream())
                .filter(Button.class::isInstance).map(Button.class::cast).filter(b -> b.active && b.visible).toList();
        var labels = buttons.stream().map(b -> b.getMessage().getString()).toList();
        check(buttons.size() == 2, "expected two enabled client sections before joining a world: " + labels);
        String caption = Component.translatable("neoforge.configuration.uitext.section", page.name(mc)).getString();
        var button = buttons.stream().filter(b -> caption.equals(b.getMessage().getString())).findFirst()
                .orElseThrow(() -> new AssertionError("missing native button " + caption + " in " + labels));
        // OptionsList.Entry.render assigns the row coordinates. Never click the initial (0, 0).
        if (button.getX() == 0 && button.getY() == 0) return null;
        check(button.getX() >= 0 && button.getRight() <= nativeMenu.width && button.getY() >= list.getY()
                && button.getBottom() <= list.getBottom(), "native button outside viewport: " + caption);
        return button;
    }

    private static void capture(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), msg -> {});
    }
}
