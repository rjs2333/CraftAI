package longlong.worksite;

import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingPlan;
import java.util.Map;
import java.util.concurrent.Future;
import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** Optional local-JAR test only: API signatures and decoding real AE2 value types. No grid is created. */
public final class CheckupAe2Test {
    public static void main(String[] args) throws Exception {
        var method = ICraftingService.class.getMethod("beginCraftingCalculation", Level.class,
                ICraftingSimulationRequester.class, AEKey.class, long.class, CalculationStrategy.class);
        assert method.getReturnType() == Future.class;
        assert CalculationStrategy.valueOf("REPORT_MISSING_ITEMS") != null;
        assert IGridNode.class.getMethod("getOwningPlayerProfileId").getReturnType() == java.util.UUID.class;
        assert IActionSource.class.getMethod("ofPlayer", Player.class, IActionHost.class).getReturnType() == IActionSource.class;
        assert ICraftingSimulationRequester.class.getMethod("getGridNode").getReturnType() == IGridNode.class;
        System.out.println("PASS AE2: public simulation and ownership signatures");

        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var target = AEItemKey.of(Items.STONE);
        var input = new ItemStack(Items.COBBLESTONE);
        var key = CheckupAe2.item(input);
        assert key.equals(AEItemKey.of(input));
        var missing = new KeyCounter();
        missing.add((AEKey)key, 4);
        input.set(DataComponents.CUSTOM_NAME, Component.literal("separate"));
        missing.add(AEItemKey.of(input), 2);
        var nativePlan = new CraftingPlan(new GenericStack(target, 6), 512, true, false,
                new KeyCounter(), new KeyCounter(), missing, Map.of());
        var decoded = CheckupAe2.plan(nativePlan, target, 6);
        assert decoded.missing().rows().size() == 2;
        assert decoded.missing().rows().contains(new CheckupAe2.Material("minecraft:cobblestone", false, "item", 4));
        assert decoded.missing().rows().contains(new CheckupAe2.Material("minecraft:cobblestone", true, "item", 2));
        assert decoded.bytes() == 512 && decoded.simulation() && !decoded.emitted();
        assert CheckupQuote.result(decoded, "none").equals("missing");
        try {
            CheckupAe2.plan(nativePlan, target, 5);
            throw new AssertionError("accepted another requested quantity");
        } catch (IllegalStateException expected) { /* Different request. */ }
        System.out.println("PASS AE2: component-specific key counters, plan decoding and output check");
    }
}
