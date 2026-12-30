package ourscraft.trial;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.PoweredRailBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.storage.LevelResource;
import static ourscraft.trial.Trial.*;

/** The other wishes use a separate world so the memory and rail fixtures don't overlap the trip test. */
final class OtherWishesStage implements Stage {
    private static final String RECALL = "选址旁的手记第 1 页写着：「第一次给小屋挑了门牌」";
    private Minecart cart;
    private boolean verified;
    private int end;

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        var level = player.serverLevel();
        var station = origin.east(4);
        switch (tick) {
            case 0 -> {
                check(attempt(player, "wish choose cottage") == 0, "no earlier memories");
                command(player, "journey remember 第一次给小屋挑了门牌");
                command(player, "journey confirm");
                command(player, "wish offer");
                command(player, "wish pass frame");
                command(player, "wish offer");
                command(player, "wish accept cottage");
                check(attempt(player, "wish check") == 0, "empty site isn't home");
                var bed = Blocks.RED_BED.defaultBlockState().setValue(BedBlock.FACING, Direction.WEST);
                var door = Blocks.OAK_DOOR.defaultBlockState();
                level.setBlock(origin.west(3), bed.setValue(BedBlock.PART, BedPart.HEAD), 2);
                level.setBlock(origin.west(2), bed.setValue(BedBlock.PART, BedPart.FOOT), 2);
                level.setBlock(origin.south(2), door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), 2);
                level.setBlock(origin.south(2).above(), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 2);
                level.setBlockAndUpdate(origin.west(2).south(2).above(), Blocks.GLASS_PANE.defaultBlockState());
                check(attempt(player, "wish check") == 0, "bed door window alone lack shelter");
                level.setBlockAndUpdate(origin.above(9), Blocks.STONE.defaultBlockState());
                check(attempt(player, "wish check") == 0, "distant overhang is not a roof");
                for (int x=-3; x<=1; x++) for (int z=-1; z<=2; z++)
                    level.setBlockAndUpdate(origin.offset(x,3,z), Blocks.SPRUCE_PLANKS.defaultBlockState());
                command(player, "wish check cottage");
                aim(player, origin.south(2).above());
            }
            case 15 -> {
                check(heard("听雨") && occurrences(RECALL) == 1, "cottage with a story at the site");
                photo("wish-home");
                command(player, "wish status");
                command(player, "journey forget 1 confirm");
                command(player, "wish status");
                command(player, "wish choose bee");
                command(player, "wish accept");
                var bee = EntityType.BEE.create(level);
                check(bee != null, "bee");
                bee.setNoAi(true);
                bee.moveTo(origin.getX()+1.6, origin.getY()+1, origin.getZ()+1.5, 0, 0);
                check(level.addFreshEntity(bee), "nearby bee");
                check(attempt(player, "wish check") == 0, "not named");
                bee.setCustomName(Component.literal("胖虎"));
                aim(player, bee.blockPosition());
                command(player, "wish check bee");
            }
            case 35 -> {
                check(occurrences(RECALL) == 2, "forgetting the page also retires its cottage story");
                check(heard("也有名字了"), "named bee complete");
                photo("wish-bee");
                command(player, "wish choose rail");
                command(player, "wish accept");
                check(attempt(player, "wish check") == 0, "a ride needs a minecart");
                for (int i = -1; i <= 32; i++) {
                    var rail = station.south(i);
                    level.setBlockAndUpdate(rail.below(), Blocks.REDSTONE_BLOCK.defaultBlockState());
                    level.setBlockAndUpdate(rail, Blocks.POWERED_RAIL.defaultBlockState());
                }
                level.setBlockAndUpdate(station.south(33), Blocks.STONE.defaultBlockState());
                cart = new Minecart(level, station.getX()+.5, station.getY()+.1, station.getZ()+.5);
                check(level.addFreshEntity(cart), "placed minecart");
            }
            case 50 -> {
                check(cart.isOnRails() && level.getBlockState(station).getValue(PoweredRailBlock.POWERED), "powered track");
                check(player.startRiding(cart), "board");
                command(player, "wish check rail");
                player.stopRiding();
            }
            case 75 -> {
                check(heard("没有坐到终点"), "early dismount interrupted the ride");
                check(player.startRiding(cart), "reboard");
                aim(player, station.south(30));
                command(player, "wish check");
                cart.setDeltaMovement(0, 0, .25);
            }
            case 110 -> photo("wish-rail");
        }
        if (!verified && tick > 110 && heard("从车上看却像第一次")) {
            check(player.getVehicle()==cart && player.getZ()-station.getZ()>=24, "real ride of 24+ blocks");
            level.getServer().saveEverything(false, true, true);
            var file=level.getServer().getWorldPath(LevelResource.ROOT).resolve("data/ourscraft_wishes_"+player.getUUID()+".dat");
            var saved=NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getCompound("data");
            for (String k : new String[]{"rail","bee","cottage"})
                check(saved.getCompound(k).getString("state").equals("done"), "saved "+k);
            check(saved.getCompound("frame").getString("state").equals("declined"), "declined not offered again");
            log("PASS cottage, named bee, early dismount and real powered ride at z+"+(player.getZ()-station.getZ()));
            verified=true;
            end=tick+20;
            photo("wish-arrived");
        }
        check(tick < 320, "ride timed out at z+" + (cart == null ? 0 : cart.getZ()-station.getZ()));
        return verified && tick>=end;
    }
}
