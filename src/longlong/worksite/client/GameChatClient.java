package longlong.worksite.client;

import com.mojang.blaze3d.platform.InputConstants;
import longlong.gamechat.Conversation;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Called solely by the client-distribution @Mod entrypoint. Dedicated servers never load this. */
public final class GameChatClient {
    private static final String CATEGORY = "key.categories.craftai";
    private static final KeyMapping OPEN = new KeyMapping("key.craftai.open_chat", InputConstants.Type.KEYSYM,
            InputConstants.KEY_F8, CATEGORY);
    private static final KeyMapping VOICE = new KeyMapping("key.craftai.voice_ptt", InputConstants.Type.KEYSYM,
            InputConstants.KEY_F9, CATEGORY);
    private static final KeyMapping STOP_TOGETHER = new KeyMapping("key.craftai.together_stop", InputConstants.Type.KEYSYM,
            InputConstants.KEY_END, CATEGORY);
    private static final GameChatRuntime RUNTIME = new GameChatRuntime();

    private GameChatClient() {}

    public static void register(IEventBus modBus) {
        modBus.addListener(GameChatClient::registerKeys);
        NeoForge.EVENT_BUS.addListener(GameChatClient::onTick);
        NeoForge.EVENT_BUS.addListener(GameChatClient::onKey);
        NeoForge.EVENT_BUS.addListener(GameChatClient::onMouse);
        NeoForge.EVENT_BUS.addListener(GameChatClient::onLogout);
        NeoForge.EVENT_BUS.addListener(GameChatClient::onScreen);
        NeoForge.EVENT_BUS.addListener(GameChatClient::onHud);
        NeoForge.EVENT_BUS.addListener(GameChatClient::onLevel);
    }

    private static void registerKeys(RegisterKeyMappingsEvent event) {
        event.register(OPEN);
        event.register(VOICE);
        event.register(STOP_TOGETHER);
    }

    static boolean openKey(int key, int scan) { return OPEN.matches(key, scan); }
    static void openFromJournal(Minecraft mc) {
        RUNTIME.together().stop(mc, "interrupted");
        mc.setScreen(new GameChatScreen(RUNTIME, crosshair(mc)));
    }
    static boolean voiceKey(int key, int scan) { return VOICE.matches(key, scan); }
    static boolean voiceMouse(int button) { return VOICE.matchesMouse(button); }
    static boolean stopKey(int key, int scan) { return STOP_TOGETHER.matches(key, scan); }
    static boolean stopMouse(int button) { return STOP_TOGETHER.matchesMouse(button); }
    static net.minecraft.network.chat.Component voiceKeyLabel() { return VOICE.getTranslatedKeyMessage(); }
    static net.minecraft.network.chat.Component stopKeyLabel() { return STOP_TOGETHER.getTranslatedKeyMessage(); }

    private static void onScreen(ScreenEvent.Opening event) {
        if (event.getNewScreen() != null)
            RUNTIME.together().stop(Minecraft.getInstance(), "interrupted");
    }

    private static void onHud(RenderGuiEvent.Post event) {
        RUNTIME.together().draw(Minecraft.getInstance(), event.getGuiGraphics());
    }

    private static void onLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_LEVEL) return;
        var mc = Minecraft.getInstance();
        if (event.getCamera() != mc.gameRenderer.getMainCamera()) return;
        if (mc.screen instanceof TogetherScreen picker) picker.previewFrame();
        else if (mc.screen == null) RUNTIME.together().worldFrame(mc);
    }

    private static void stopTogether(Minecraft mc) {
        if (mc.screen instanceof TogetherScreen picker) picker.clearSelection();
        else RUNTIME.together().stop(mc, "stopped");
    }

    private static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        while (STOP_TOGETHER.consumeClick()) stopTogether(mc);
        boolean open = false, voice = false;
        while (OPEN.consumeClick()) open = true;
        while (VOICE.consumeClick()) voice = true;
        if (open || voice) RUNTIME.together().stop(mc, "interrupted");
        RUNTIME.tick(mc, mc.screen instanceof GameChatScreen || mc.screen instanceof WavImportScreen
                || mc.screen instanceof TogetherScreen);
        if (mc.level != null && mc.player != null && mc.screen == null && (open || voice)) {
            // Read before the screen changes the player's input; never derive a target from model text.
            boolean held = VOICE.isDown();
            GameChatScreen screen = new GameChatScreen(RUNTIME, crosshair(mc));
            mc.setScreen(screen);
            if (voice && held && mc.isWindowActive()) {
                screen.adoptVoiceHold();
                RUNTIME.beginVoice(mc, GameChatRuntime.VoiceSource.KEY);
            }
        }
        // Keyboard release still ends capture if a GUI consumed its key event.
        if (RUNTIME.voiceSource() == GameChatRuntime.VoiceSource.KEY) {
            var key = InputConstants.getKey(VOICE.saveString());
            if (key.getType() == InputConstants.Type.KEYSYM
                    && !InputConstants.isKeyDown(mc.getWindow().getWindow(), key.getValue())) {
                if (mc.screen instanceof GameChatScreen panel) panel.releaseBoundHold();
                RUNTIME.releaseVoice(mc, GameChatRuntime.VoiceSource.KEY);
            }
        }
    }

    private static void onKey(InputEvent.Key event) {
        if (event.getAction() == InputConstants.PRESS && stopKey(event.getKey(), event.getScanCode()))
            stopTogether(Minecraft.getInstance());
        if (event.getAction() == InputConstants.RELEASE && voiceKey(event.getKey(), event.getScanCode())) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen instanceof GameChatScreen panel) panel.releaseBoundHold();
            RUNTIME.releaseVoice(mc, GameChatRuntime.VoiceSource.KEY);
        }
    }

    private static void onMouse(InputEvent.MouseButton.Post event) {
        if (event.getAction() == InputConstants.RELEASE && voiceMouse(event.getButton()))
            RUNTIME.releaseVoice(Minecraft.getInstance(), GameChatRuntime.VoiceSource.KEY);
    }

    private static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        RUNTIME.resetWorld();
    }

    private static Conversation.Context crosshair(Minecraft mc) {
        if (mc.level == null || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK)
            return null;
        var pos = hit.getBlockPos();
        var block = BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(pos).getBlock());
        return new Conversation.Context(mc.level.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ(),
                block.toString());
    }
}
