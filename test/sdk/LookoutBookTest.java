package longlong.worksite;

import com.mojang.brigadier.CommandDispatcher;
import java.util.Set;
import longlong.learning.LookoutRhythm.Pace;
import longlong.worksite.JournalCare.Preferences;
import longlong.worksite.JournalCare.Topic;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;

public final class LookoutBookTest {
    public static void main(String[] args) {
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        dispatcher.register(Lookout.command());
        for (String sub : new String[]{"", " status", " on", " quiet", " resume", " off"}) {
            var result = dispatcher.parse("lookout" + sub, (CommandSourceStack)null);
            assert !result.getReader().canRead() && result.getContext().getCommand() != null;
        }
        var book = new LookoutBook();
        assert !book.enabled && !book.quiet;
        assert book.preferences().equals(Preferences.DEFAULTS);
        book.start();
        book.observeBag(10, Set.of("coal", "apple"));
        assert book.rhythm.next(10, false) == null; // old stock is not news
        book.observeBag(15, Set.of());
        book.observeBag(20, Set.of("coal", "apple"));
        assert book.rhythm.next(20, false) == null;
        book.observeBag(25, Set.of("diamond", "redstone"));
        assert book.rhythm.next(25, false).key().equals("diamond");
        book.observeBag(30, Set.of("quartz"));
        book.silence(false);
        assert book.enabled && book.quiet && book.rhythm.next(425, false) == null;
        var stored = book.save(new CompoundTag(), null);
        assert stored.getAllKeys().equals(Set.of("version", "enabled", "seen"));
        assert stored.getCompound("seen").getAllKeys().equals(Set.of("coal", "diamond", "redstone", "quartz"));
        var rejoined = LookoutBook.load(stored, null);
        assert rejoined.enabled && !rejoined.quiet && !rejoined.sampled;
        assert rejoined.preferences().equals(Preferences.DEFAULTS);
        rejoined.observeBag(0, Set.of("iron_ingot"));
        rejoined.observeBag(5, Set.of("redstone", "diamond", "quartz"));
        assert rejoined.rhythm.next(5, false) == null;
        rejoined.silence(true);
        var off = rejoined.save(new CompoundTag(), null);
        assert off.getCompound("seen").isEmpty() && !LookoutBook.load(off, null).enabled;
        stored.putInt("version", 2);
        assert !LookoutBook.load(stored, null).enabled;
        preferencesAndConsent();
    }

    private static void preferencesAndConsent() {
        assert JournalCare.validName("小船长");
        assert !JournalCare.validName("§a") && !JournalCare.validName("a\nb");
        assert !JournalCare.validName("a".repeat(JournalCare.NAME_LIMIT + 1));
        var prefs = Preferences.DEFAULTS.named(" 小船长 ").paced(Pace.RARE)
                .toggle(Topic.RECIPE).toggle(Topic.SHORTAGE).toggle(Topic.DANGER);
        assert prefs.name().equals("小船长") && !prefs.recipes() && prefs.work();
        assert !prefs.anyTips(false, true);
        assert !prefs.toggle(Topic.MATERIAL).anyTips(true, false);
        assert !prefs.toggle(Topic.TROUBLE).work();
        var book = new LookoutBook();
        book.configure(prefs);
        var restored = LookoutBook.load(book.save(new CompoundTag(), null), null);
        assert !restored.enabled && !restored.quiet && restored.preferences().equals(prefs);
        restored.start();
        restored.observeBag(0, Set.of());
        restored.observeBag(5, Set.of("diamond"));
        restored.configure(prefs.toggle(Topic.MATERIAL));
        assert !restored.sampled && restored.rhythm.next(10, false) == null;
        restored.configure(prefs);
        restored.observeBag(15, Set.of("coal"));
        assert restored.rhythm.next(15, false) == null; // first read after re-enabling is a baseline
        restored.silence(false);
        restored.configure(prefs.named("阿鱼"));
        assert restored.enabled && restored.quiet; // editing cannot resume this visit
        var saved = restored.save(new CompoundTag(), null);
        assert saved.getCompound("seen").getAllKeys().equals(Set.of("diamond", "coal"));
        var again = LookoutBook.load(saved, null);
        assert again.enabled && !again.quiet && again.preferences().name().equals("阿鱼");
        again.silence(true);
        var off = again.save(new CompoundTag(), null);
        assert !off.getBoolean("enabled") && off.getCompound("seen").isEmpty();
        assert LookoutBook.load(off, null).preferences().equals(prefs.named("阿鱼"));
        again.configure(Preferences.DEFAULTS);
        assert !again.save(off, null).contains("care");
    }
}
