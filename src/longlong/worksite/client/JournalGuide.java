package longlong.worksite.client;

import com.mojang.blaze3d.platform.InputConstants;
import java.lang.reflect.Method;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

/** Entry point for the journal's help buttons. All calls are on the client thread. */
@EventBusSubscriber(modid = "longlong_worksite_observer", value = Dist.CLIENT)
public final class JournalGuide {
    private static final String MOD = "longlong_worksite_observer";
    private static final ResourceLocation BOOK = ResourceLocation.fromNamespaceAndPath(MOD, "world_guide");
    static final List<String> TOPICS = List.of("start", "shop", "orders", "receipts", "village",
            "pantry", "workshop", "build", "friends", "album", "story", "settings", "help");
    static final List<String> STAR_TOPICS = List.of("stars", "lab");
    static final List<List<String>> SECTIONS = List.of(TOPICS, STAR_TOPICS);

    private JournalGuide() {}

    public static void open(Screen parent, String topic) {
        Minecraft mc = Minecraft.getInstance();
        String page = topic != null && SECTIONS.stream().anyMatch(group -> group.contains(topic)) ? topic : "contents";
        returnTo = null;
        if (mc.level != null && mc.player != null && ModList.get().isLoaded("patchouli")
                && openEntry(mc, page)) {
            if (parent != null) returnTo = new ReturnTo(parent, mc.level, mc.player);
            return;
        }
        mc.setScreen(new JournalGuideHelp(parent, page));
    }

    // Patchouli 1.21-88 has a void open call. A missing book is a silent no-op; a bad
    // entry can throw. Do not link Patchouli classes on the no-book path.
    private static boolean openEntry(Minecraft mc, String page) {
        try {
            Class<?> api = Class.forName("vazkii.patchouli.api.PatchouliAPI");
            Method get = api.getMethod("get");
            Object books = get.invoke(null);
            Class<?> service = get.getReturnType();
            if (Boolean.TRUE.equals(service.getMethod("isStub").invoke(books))) return false;
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(MOD, page);
            service.getMethod("openBookEntry", ResourceLocation.class, ResourceLocation.class, int.class)
                    .invoke(books, BOOK, id, 0);
            if (!BOOK.equals(service.getMethod("getOpenBookGui").invoke(books))) return false;

            // The API exposes the open book but not whether all its pages loaded.
            Screen screen = mc.screen;
            if (screen == null) return false;
            Object entry = screen.getClass().getMethod("getEntry").invoke(screen);
            return entry != null && entry.getClass().getMethod("getPages").invoke(entry)
                    instanceof List<?> pages && pages.size() >= requiredPages(page);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
            return false;
        }
    }

    // Check the complete article, not only the visible spread. The last pages
    // explain how to stop work or collect the receipt. Extra translated pages are fine.
    private static int requiredPages(String page) {
        return switch (page) {
            case "start" -> 10;
            case "contents", "lab" -> 8;
            case "shop", "receipts", "stars" -> 6;
            case "album" -> 2;
            default -> 4;
        };
    }

    // Patchouli replaces the calling screen. Only a journal-initiated visit should
    // own Escape; leave hand-held books and other mods' screens alone.
    private record ReturnTo(Screen parent, ClientLevel level, LocalPlayer player) {
        boolean current() {
            Minecraft mc = Minecraft.getInstance();
            return mc.level == level && mc.player == player;
        }
    }
    private static ReturnTo returnTo;

    private static boolean bookScreen(Screen screen) {
        return screen != null && screen.getClass().getName().startsWith("vazkii.patchouli.client.book.gui.GuiBook");
    }

    @SubscribeEvent
    public static void onScreen(ScreenEvent.Opening event) {
        ReturnTo target = returnTo;
        if (target == null || bookScreen(event.getNewScreen())) return;
        returnTo = null;
        if (event.getNewScreen() == null && bookScreen(event.getCurrentScreen()) && target.current())
            event.setNewScreen(target.parent());
    }

    @SubscribeEvent
    public static void onKey(ScreenEvent.KeyPressed.Pre event) {
        ReturnTo target = returnTo;
        if (target == null || event.getKeyCode() != InputConstants.KEY_ESCAPE || !bookScreen(event.getScreen())) return;
        returnTo = null;
        if (!target.current()) return;
        event.setCanceled(true);
        Minecraft.getInstance().setScreen(target.parent());
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        returnTo = null;
    }
}
