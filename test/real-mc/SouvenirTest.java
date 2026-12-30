package longlong.worksite;

import com.mojang.brigadier.CommandDispatcher;
import java.util.List;
import java.util.UUID;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.Bootstrap;

public final class SouvenirTest {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        dispatcher.register(Souvenir.command());
        for (var cmd : List.of("souvenir", "souvenir opening", "souvenir lamps")) {
            var parsed = dispatcher.parse(cmd, (CommandSourceStack) null);
            assert !parsed.getReader().canRead() && parsed.getContext().getCommand() != null;
        }
        for (var cmd : List.of("souvenir save", "souvenir export", "souvenir lamps ../outside.png")) {
            assert dispatcher.parse(cmd, (CommandSourceStack) null).getReader().canRead();
        }

        var shop = new ShopBook();
        var base = new BaseBook();
        assert Souvenir.sources(null, null).isEmpty();
        shop.open(null, "minecraft:paper", 4);
        base.record(1, "trade", "minecraft:paper", 24, 1, "minecraft:cartographer");
        base.record(1, "torches", "minecraft:torch", 4, 0, "");
        for (int i = 0; i < 3; i++) base.record(1, "lamp", "minecraft:torch", 1, 0, "");
        assert Souvenir.sources(shop, base).isEmpty() : "No shop first sale, no inspection";

        var buyer = new UUID(0, 5);
        shop.recordSale(buyer, 24, 1, "minecraft:cartographer", 7);
        shop.recordSale(buyer, 23, 2, "minecraft:cartographer", 8);
        shop.close();
        var saved = shop.save(new CompoundTag(), null);
        var first = Souvenir.sources(ShopBook.load(saved, null), base).getFirst();
        assert first.ticket().equals(new SouvenirDesign.Ticket(7, 24, 1));
        assert first.caption().getString().startsWith("S1 · ");
        saved.remove("opening");
        var legacy = ShopBook.load(saved, null);
        legacy.recordSale(buyer, 23, 2, "minecraft:cartographer", 10);
        assert Souvenir.sources(legacy, base).isEmpty() : "No retrofit to a legacy ledger";

        base.record(0, "inspect", "minecraft:torch", 3, 0, "");
        base.record(9, "inspect", "minecraft:torch", 2, 0, "");
        base.record(9, "inspect", "minecraft:stick", 3, 0, "");
        assert Souvenir.sources(legacy, base).isEmpty();
        base.record(9, "inspect", "minecraft:torch", 3, 0, "");
        var choices = Souvenir.sources(shop, base);
        assert choices.size() == 2 && choices.getFirst().equals(first);
        var road = choices.getLast();
        assert road.receipt() == base.serial;
        assert road.ticket().equals(new SouvenirDesign.Ticket(9, 3, 0));
        assert road.caption().getContents() instanceof TranslatableContents label
                && label.getArgs()[0].equals("B" + road.receipt());
        base.record(9, "inspect", "minecraft:torch", 3, 0, "");
        assert !Souvenir.sources(shop, base).contains(road) : "Receipt number must match on recheck";
        for (int i = 0; i < 32; i++) base.record(11, "made", "minecraft:paper", 3, 0, "");
        assert Souvenir.sources(shop, base).equals(List.of(first));

        // The current path keeps its real inspection even when the normal ledger rolls.
        var busy = new BaseBook();
        busy.road = net.minecraft.core.BlockPos.ZERO;
        busy.serial = 12;
        for (int i = 0; i < 3; i++) busy.record(12, "lamp", "minecraft:torch", 1, 0, "");
        busy.record(12, "inspect", "minecraft:torch", 3, 0, "");
        for (int i = 0; i < 32; i++) busy.record(13, "made", "minecraft:paper", 3, 0, "");
        assert busy.receipts.getFirst().number() == 17 && busy.serial == 48;
        var tickets = Souvenir.sources(null, busy);
        assert tickets.size() == 1;
        var kept = tickets.getFirst();
        assert kept.receipt() == 16 && kept.ticket().equals(new SouvenirDesign.Ticket(12, 3, 0));
        busy.revoke();
        assert Souvenir.sources(null, busy).isEmpty();
        System.out.println("PASS souvenir: real ledger round trip, legacy, inspection, stale proofs, no export command");
    }
}
