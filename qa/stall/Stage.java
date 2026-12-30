package ourscraft.trial;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;

/** Test-only callback on the integrated server thread, once per server tick until complete. */
interface Stage {
    boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception;
}
