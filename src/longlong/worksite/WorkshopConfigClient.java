package longlong.worksite;

import longlong.worksite.client.GameChatClient;
import longlong.worksite.client.GameChatClientConfig;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/** This class is loaded on the client only; dedicated servers never resolve the native screen. */
@Mod(value = WorkshopConfig.MOD_ID, dist = Dist.CLIENT)
public final class WorkshopConfigClient {
    public WorkshopConfigClient(ModContainer container, IEventBus modBus) {
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
        GameChatClientConfig.register(container);
        GameChatClient.register(modBus);
    }
}
