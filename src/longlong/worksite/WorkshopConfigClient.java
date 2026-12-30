package longlong.worksite;

import longlong.worksite.client.GameChatClient;
import longlong.worksite.client.CampScreen;
import longlong.worksite.client.GameChatClientConfig;
import longlong.worksite.client.PlaybookScreen;
import longlong.worksite.client.JournalController;
import longlong.worksite.client.JournalItemsClient;
import longlong.worksite.client.JournalPickerScreen;
import longlong.worksite.client.JournalSettingsScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/** This class is loaded on the client only; dedicated servers never resolve the native screen. */
@Mod(value = WorkshopConfig.MOD_ID, dist = Dist.CLIENT)
public final class WorkshopConfigClient {
    public WorkshopConfigClient(ModContainer container, IEventBus modBus) {
        container.registerExtensionPoint(IConfigScreenFactory.class,
                (owner, parent) -> JournalSettingsScreen.create(parent, JournalController::visit));
        GameChatClientConfig.register(container);
        GameChatClient.register(modBus);
        JournalController.register(modBus);
        JournalItemsClient.register(modBus, JournalController::visit);
        JournalPickerScreen.register(JournalController::visit);
        Blueprint.journalView = BlueprintScreen::show;
        WorkshopCommands.showPlaybook = PlaybookScreen::open;
        WorkshopCommands.showCamp = CampScreen::open;
    }
}
