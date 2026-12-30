package longlong.worksite.client;

import java.util.List;
import longlong.gamechat.TogetherSession;
import longlong.gamechat.TogetherSession.Limits;

/** Name selection only. No Java Sound device enumeration or recording. */
public final class JournalMediaPreferencesTest {
    public static void main(String[] args) {
        var defaults = JournalMediaPreferences.DEFAULT;
        assert defaults.speakReplies() && defaults.microphone().isEmpty();
        assert defaults.preferredIndex(List.of()) == -1;
        assert defaults.preferredIndex(List.of("Desk", "Headset")) == 0;
        var preference = new JournalMediaPreferences(false, "Headset", new Limits(60,3,5,4,8));
        assert preference.preferredIndex(List.of("Desk", "Headset")) == 1;
        assert preference.preferredIndex(List.of("Headset", "Desk")) == 0;
        assert preference.preferredIndex(List.of("Desk")) == -1;
        assert preference.preferredIndex(List.of("Headset", "Headset")) == -1;
        assert preference.preferredIndex(List.of()) == -1;
        var viewOnly = new TogetherSession(true,true,false,0,preference.limits());
        assert viewOnly.views() == 3 && !viewOnly.listen(0);
        assert defaults.limits().equals(Limits.DEFAULT);
        System.out.println("PASS media settings: preferred input, missing/ambiguous names, explicit voice opt-in");
    }
}
