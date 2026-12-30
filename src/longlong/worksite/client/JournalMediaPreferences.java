package longlong.worksite.client;

import java.util.List;
import longlong.gamechat.TogetherSession.Limits;

/** A local snapshot. The microphone name can suggest an entry, never arm it. */
record JournalMediaPreferences(boolean speakReplies, String microphone, Limits limits) {
    static final JournalMediaPreferences DEFAULT = new JournalMediaPreferences(true, "", Limits.DEFAULT);

    /** Called after an explicit device scan. Never silently substitute another mic. */
    int preferredIndex(List<String> names) {
        if (names.isEmpty()) return -1;
        if (microphone.isEmpty()) return 0;
        int first = names.indexOf(microphone);
        return first == names.lastIndexOf(microphone) ? first : -1;
    }
}
