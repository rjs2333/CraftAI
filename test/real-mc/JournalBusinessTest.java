package longlong.worksite;

import java.util.UUID;
import longlong.worksite.JournalBusiness.Preferences;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

/** Saved terms, shift accounting, one-way restrictions and construction choices; no world or containers. */
public final class JournalBusinessTest {
    private static final Preferences COUNTER = new Preferences(true, true, "counter");
    private static final Preferences ARCH = new Preferences(true, true, "arch");

    public static void main(String[] args) {
        legacyAndDamage();
        sharedReserves();
        narrowAndReopen();
        revokedGrants();
        fixedFootprint();
        batches();
    }

    private static BaseBook shop() {
        var b = new BaseBook();
        b.grant = new UUID(8, 3);
        b.dimension = "minecraft:overworld";
        b.goods = new BlockPos(2, 67, 3);
        b.till = b.goods.east();
        b.bench = b.goods.west();
        b.product = "minecraft:paper";
        b.price = 24;
        b.reserve = 3;
        b.stallItem = b.product;
        b.stallReserve = 6;
        b.shift = 12;
        b.limit = 4;
        b.trades = 2;
        b.autoMade = 9;
        b.orderNumber = 19;
        b.requested = 8;
        b.delivered = 3;
        b.open = true;
        return b;
    }

    private static void legacyAndDamage() {
        var original = shop();
        var old = original.save(new CompoundTag(), null);
        old.remove("business");
        var b = BaseBook.load(old, null);
        assert b.preferences.equals(Preferences.DEFAULT);
        assert b.open && original.grant.equals(b.grant) && b.till.equals(original.till);
        assert b.price == 24 && b.reserve == 3 && b.stallReserve == 6 && b.pending();
        assert b.shift == 12 && b.limit == 4 && b.trades == 2 && b.autoMade == 9;

        b.prefer(new Preferences(false, true, "auto"));
        var stored = b.save(new CompoundTag(), null);
        var restored = BaseBook.load(stored, null);
        assert restored.open && restored.preferences.equals(b.preferences);
        assert !restored.preferences.autoStock() && restored.preferences.autoTorches();
        assert !restored.revision.equals(b.revision);
        assert !restored.reviewRevision.equals(b.reviewRevision);
        stored.getCompound("business").putString("annex", "unexpected");
        var broken = BaseBook.load(stored, null);
        assert !broken.open && broken.preferences.equals(Preferences.RESTRICTED);
        assert broken.trades == 2 && broken.requested == 8 && broken.delivered == 3;
        var partial = b.save(new CompoundTag(), null);
        partial.getCompound("business").remove("torches");
        assert !BaseBook.load(partial, null).open;
    }

    private static void sharedReserves() {
        var b = shop();
        b.stallReserve = 10;
        assert b.reducedFloor(b.product, 10) == null && b.reducedFloor(b.product, 12) == null;
        assert b.reducedFloor(b.product, 1).equals(new BaseBook.ReducedFloor(b.product, 10, 3, false));
        assert b.reducedFloor("minecraft:stick", 12).equals(new BaseBook.ReducedFloor(b.product, 10, 3, true));
        b.reserve = 10;
        assert b.reducedFloor("minecraft:stick", 1) == null;
        b.stallItem = "minecraft:coal";
        assert b.reducedFloor(b.product, 10).equals(new BaseBook.ReducedFloor(b.stallItem, 10, 0, true));
        b.pause();
        assert !b.reducedFloor(b.product, 10).pause();
    }

    private static void narrowAndReopen() {
        var b = shop();
        var permission = b.revision;
        var before = b.reviewRevision;
        b.prefer(Preferences.RESTRICTED);
        assert b.open && b.pending() && !before.equals(b.reviewRevision);
        assert permission.equals(b.revision);
        assert b.grant != null && b.bench != null;
        var unchanged = b.reviewRevision;
        b.prefer(Preferences.RESTRICTED);
        assert b.reviewRevision.equals(unchanged);
        b.prefer(new Preferences(true, false, "off"));
        assert !b.open && !unchanged.equals(b.reviewRevision) && !permission.equals(b.revision);
        assert b.pending() && b.delivered == 3 && b.trades == 2 && b.autoMade == 9;

        b = shop();
        b.prefer(new Preferences(true, false, "auto"));
        assert b.open;
        b.departure = StoryBook.Route.LIGHTS;
        b.prefer(Preferences.DEFAULT);
        assert !b.open && b.departure == null;
        b.prefer(ARCH);
        assert !b.open;
        assert ARCH.relaxes(COUNTER) && COUNTER.relaxes(ARCH);
        assert !Preferences.RESTRICTED.relaxes(COUNTER);

        var changed = shop();
        var prior = changed.reviewRevision;
        var canStop = changed.revision;
        changed.record(7, "made", changed.product, 3, 0, "minecraft:paper");
        assert !prior.equals(changed.reviewRevision) && canStop.equals(changed.revision);
        changed.prefer(COUNTER);
        assert !changed.open && !canStop.equals(changed.revision);
    }

    private static void revokedGrants() {
        var b = shop();
        b.annex = plot(true, 2);
        b.qq = true;
        b.prefer(Preferences.RESTRICTED);
        b.revoke();
        var restored = BaseBook.load(b.save(new CompoundTag(), null), null);
        assert restored.preferences.equals(Preferences.RESTRICTED);
        assert restored.limit == 4 && restored.trades == 2 && restored.autoMade == 9;
        restored.prefer(Preferences.DEFAULT);
        assert restored.grant == null && !restored.open && !restored.qq;
        assert restored.goods == null && restored.till == null && restored.bench == null;
        assert restored.annex == null && !restored.pending();

        var marked = shop();
        marked.annex = plot(false, 1);
        marked.prefer(Preferences.RESTRICTED);
        var retained = BaseBook.load(marked.save(new CompoundTag(), null), null);
        assert retained.open && !retained.annex.canBuild(retained.preferences);
        retained.prefer(ARCH);
        assert !retained.open && !retained.annex.canBuild(retained.preferences);
        assert retained.annex.built() == 1 && retained.annex.design().equals("counter");
    }

    private static BaseAnnex plot(boolean arch, int built) {
        var tag = new CompoundTag();
        tag.putLong("center", new BlockPos(1, 64, 2).asLong());
        tag.putString("across", "east");
        tag.putBoolean("arch", arch);
        tag.putInt("built", built);
        return BaseAnnex.load(tag);
    }

    private static void fixedFootprint() {
        var free = plot(false, 0);
        assert free.view().from().equals(new BlockPos(0, 65, 2));
        assert free.view().to().equals(new BlockPos(2, 67, 2));
        assert !free.canBuild(Preferences.RESTRICTED);
        assert free.minimumPlanks(Preferences.DEFAULT) == 3;
        assert free.minimumPlanks(ARCH) == 7;
        assert !free.chooseArch(Preferences.DEFAULT, "balance", 6);
        assert free.chooseArch(Preferences.DEFAULT, "balance", 7);
        assert !free.chooseArch(Preferences.DEFAULT, "sales", 7);
        assert !free.chooseArch(COUNTER, "road", 64);
        assert free.chooseArch(ARCH, "sales", 3); // Wait for 7; never downgrade to a counter.

        var partial = BaseAnnex.load(plot(true, 2).save());
        assert !partial.canBuild(COUNTER) && !partial.canBuild(Preferences.RESTRICTED);
        assert partial.canBuild(ARCH) && partial.canBuild(Preferences.DEFAULT);
        assert partial.minimumPlanks(Preferences.DEFAULT) == 5;
        assert partial.chooseArch(Preferences.DEFAULT, "sales", 5);
        assert !plot(false, 1).canBuild(ARCH);
        assert !plot(false, 3).canBuild(Preferences.DEFAULT);
        assert !plot(true, 7).canBuild(ARCH);
        assert plot(true, 8) == null;
    }

    private static void batches() {
        assert BaseWorkshop.batches(1, 4) == 1;
        assert BaseWorkshop.batches(8, 4) == 2;
        assert BaseWorkshop.batches(8, 3) == 3;
        assert BaseWorkshop.batches(8, 1) == 8;
        assert BaseWorkshop.batches(256, 3) == 86;
        assert BaseWorkshop.batches(16, 5) == 4;
    }
}
