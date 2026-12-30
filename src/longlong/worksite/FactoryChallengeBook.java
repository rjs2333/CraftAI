package longlong.worksite;

import longlong.worksite.FactoryChallengeRound.Subject;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** Only comparable personal bests persist. No inventory, station, or permission is saved. */
final class FactoryChallengeBook extends SavedData {
    private static final Factory<FactoryChallengeBook> FACTORY =
            new Factory<>(FactoryChallengeBook::new, FactoryChallengeBook::load, DataFixTypes.LEVEL);

    record Result(Subject subject, int ticks, long energy) {}

    Subject card = Subject.STOCK;
    Result last;
    int sprint;
    long energy;

    static FactoryChallengeBook of(ServerPlayer player) {
        return player.serverLevel().getServer().overworld().getDataStorage()
                .computeIfAbsent(FACTORY, "craftai_factory_" + player.getUUID());
    }

    static FactoryChallengeBook existing(ServerPlayer player) {
        return player.serverLevel().getServer().overworld().getDataStorage()
                .get(FACTORY, "craftai_factory_" + player.getUUID());
    }

    void finish(FactoryChallengeRound round, long now) {
        if (round.step != FactoryChallengeRound.Step.DONE) return;
        last = new Result(round.subject, (int)(now - round.start), round.energy);
        if (round.subject == Subject.SPRINT && (sprint == 0 || last.ticks < sprint)) {
            sprint = last.ticks;
            setDirty();
        }
        if (round.subject == Subject.ENERGY && (energy == 0 || last.energy < energy)) {
            energy = last.energy;
            setDirty();
        }
    }

    static FactoryChallengeBook load(CompoundTag data, HolderLookup.Provider lookup) {
        var book = new FactoryChallengeBook();
        int time = data.getInt("sprintTicks");
        if (time >= 600 && time <= Subject.SPRINT.limit) book.sprint = time;
        book.energy = Math.max(0, data.getLong("energy"));
        return book;
    }

    @Override public CompoundTag save(CompoundTag data, HolderLookup.Provider lookup) {
        data.putInt("sprintTicks", sprint);
        data.putLong("energy", energy);
        return data;
    }
}
