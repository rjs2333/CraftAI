package longlong.worksite.client;

import com.dwinovo.numen.client.agent.Conversations;
import com.dwinovo.numen.client.chat.CompanionChatScreen;
import com.dwinovo.numen.client.chat.SelectedCompanion;
import net.minecraft.client.Minecraft;

/** Hand off to the original MineAI conversation. Its existing configured provider,
 * persona, model/tool loop, history, and voice behavior remain authoritative. */
final class NativeGameChat {
    private NativeGameChat() {}

    static boolean open(Minecraft mc) {
        var target = SelectedCompanion.resolveTarget();
        if (target == null) return false;
        SelectedCompanion.set(target);
        mc.setScreen(new CompanionChatScreen(target));
        return true;
    }

    static boolean submit(Minecraft mc, String text) {
        var target = SelectedCompanion.resolveTarget();
        if (target == null) return false;
        var said = Conversations.instance().say(target, text);
        if (!said.reached()) return false;
        SelectedCompanion.set(said.conversation());
        mc.setScreen(new CompanionChatScreen(said.conversation()));
        return true;
    }
}
