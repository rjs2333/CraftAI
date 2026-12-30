package longlong.worksite;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** One real placement. The caller authorizes the footprint; the held item and world must both confirm. */
final class BasePlacement {
    private BasePlacement() {}

    static String place(ServerPlayer owner, ServerLevel level, BaseBook b, Container box,
                        BlockPos target, Direction face, Block block) {
        var item = (BlockItem) block.asItem();
        var plan = new BaseStock(box);
        if (!plan.take(item, 1, b.keep(item))) return "material";
        var support = target.relative(face.getOpposite());
        var hit = Vec3.atCenterOf(target).subtract(Vec3.atLowerCornerOf(face.getNormal()).scale(.5));
        var actor = BaseMarket.station(level, hit);
        if (actor.getAbilities().instabuild || !actor.getMainHandItem().isEmpty()
                || !BaseOperations.ticking(level, target) || !BaseOperations.ticking(level, support)
                || !level.getWorldBorder().isWithinBounds(target) || level.isOutsideBuildHeight(target)
                || !level.mayInteract(actor, b.goods) || !level.mayInteract(actor, target)
                || !level.mayInteract(owner, target) || !level.mayInteract(owner, support)
                || !level.mayInteract(actor, support) || !level.getBlockState(target).isAir()
                || !level.getBlockState(support).isFaceSturdy(level, support, face)) return "blocked";
        if (!BaseStock.commit(plan)) return "audit";
        actor.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item));
        try {
            var ray = new BlockHitResult(hit, face, support, false);
            actor.getMainHandItem().useOn(new UseOnContext(actor, InteractionHand.MAIN_HAND, ray));
            var now = level.getBlockState(target);
            if (now.is(block) && actor.getMainHandItem().isEmpty()) return "placed";
            if (now.isAir() && BaseStock.plain(actor.getMainHandItem(), item) && actor.getMainHandItem().getCount() == 1) {
                var refund = new BaseStock(box);
                if (refund.put(actor.getMainHandItem()) && BaseStock.commit(refund)) return "blocked";
            }
            return "audit";
        } finally {
            actor.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
    }
}
