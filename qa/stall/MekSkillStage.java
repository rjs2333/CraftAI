package ourscraft.trial;

import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import net.neoforged.neoforgespi.language.IModInfo;
import static ourscraft.trial.Trial.*;

/** Optional Mekanism 10.7.14.79 / 10.7.19.85 exercise. Only this fixture changes side settings. */
final class MekSkillStage implements Stage {
    private int step, next;
    private String receipt, card, otherCard;
    private Chamber a, b, c;

    @Override public boolean tick(ServerPlayer player, BlockPos origin, Villager customer, int tick) throws Exception {
        check(tick < 550, "mekskill timeout at step " + step);
        if (tick < next) return false;
        if (receipt != null && !heard(receipt)) {
            check(tick < next + 60, "missing mekskill chat: " + receipt);
            return false;
        }
        receipt = null;
        next = tick + 10;
        var camera = origin.offset(-8, 0, 6);
        var first = camera.east(4).north();
        var second = camera.east(4).south();
        var third = camera.east(4).south(3);
        switch (step++) {
            case 0 -> {
                check(player.isCreative(), "creative fixture required");
                var mod = ModList.get().getModContainerById("mekanism").orElseThrow();
                String version = IModInfo.class.getMethod("getVersion").invoke(mod.getModInfo()).toString();
                check(version.equals("10.7.14") || version.equals("10.7.19"), "unsupported Mekanism " + version);
                card = "oc1.mc1211mek" + version.replace(".", "") + ".enrichment.input.left.input.port";
                otherCard = version.equals("10.7.14") ? card.replace("10714", "10719") : card.replace("10719", "10714");
                log("mekskill FML " + version + ", expected " + card);
                stand(player, first.south(3));
            }
            case 1 -> {
                place(player, first);
                stand(player, second.west(3));
            }
            case 2 -> {
                place(player, second);
                stand(player, camera);
            }
            case 3 -> {
                a = new Chamber(player, first, Direction.SOUTH, Direction.WEST);
                b = new Chamber(player, second, Direction.WEST, Direction.NORTH);
                a.configure("NONE");
                b.configure("NONE");
            }
            case 4 -> {
                a.configure("INPUT");
                b.configure("INPUT");
                sightWest(player, first);
                reject(player, "skill teach output sort");
                receipt = SkillStage.skillText("blocked", SkillStage.skillText("side.left"),
                        SkillStage.skillText("direction.west"), SkillStage.skillText("mode.input"),
                        SkillStage.skillText("task.output"));
            }
            case 5 -> {
                sightWest(player, first);
                command(player, "skill teach input service");
                receipt = "习惯在左侧（西）进料，因为要方便检修";
            }
            case 6 -> {
                check(heard("#1 mekanism:enrichment_chamber"), "first lesson must be the standard chamber");
                sightWest(player, second); // Point at the new front. Its learned left face is NORTH.
                command(player, "skill review 1");
                receipt = "现场读数：物品输入";
            }
            case 7 -> {
                check(heard("正面：南 → 西") && heard("左侧对应的方位：西 → 北"), "wrong ITEM rotation");
                b.verify("INPUT");
                photo("mekskill-rotation");
                next = tick + 16;
            }
            case 8 -> {
                b.configure("OUTPUT");
                sightWest(player, second);
                reject(player, "skill review 1");
                receipt = SkillStage.conflict("left", "north", "input", "output", "input", 1);
            }
            case 9 -> {
                a.verify("INPUT");
                b.verify("OUTPUT");
                photo("mekskill-conflict");
                next = tick + 16;
            }
            case 10 -> {
                sightWest(player, second);
                command(player, "skill counter 1 留给取货管");
                command(player, "skill show 1");
                receipt = "当时左侧为物品输出，与示范冲突";
            }
            case 11 -> {
                a.configure("OUTPUT");
                sightWest(player, first);
                command(player, "skill teach output sort");
                receipt = "习惯在左侧（西）取货";
            }
            case 12 -> {
                sightWest(player, second);
                command(player, "skill review 2");
                receipt = "现场读数：物品输出";
            }
            case 13 -> {
                b.configure("NONE");
                sightWest(player, second);
                reject(player, "skill review 1");
                receipt = SkillStage.conflict("left", "north", "input", "none", "input", 1);
            }
            case 14 -> {
                b.verify("NONE");
                b.configure("INPUT");
                sightWest(player, second);
                reject(player, "skill review 1");
                receipt = "虽然左侧（北）读数相符，但你说过「留给取货管」";
            }
            case 15 -> {
                command(player, "skill restore 1 1");
                sightWest(player, second);
                command(player, "skill review 1");
                reject(player, "skill review 2");
                receipt = SkillStage.conflict("left", "north", "output", "input", "output", 2);
            }
            case 16 -> {
                check(heard(SkillStage.skillText("restored", 1)), "missing restoration feedback");
                a.verify("OUTPUT");
                b.verify("INPUT");
                command(player, "skill forget 2");
                a.configure("NONE");
                a.configure("INPUT");
                stand(player, third.west(3));
                receipt = "已忘记第 2 页";
            }
            case 17 -> {
                place(player, third);
            }
            case 18 -> {
                c = new Chamber(player, third, Direction.WEST, Direction.NORTH);
                c.configure("NONE");
                c.configure("INPUT");
                sightWest(player, third);
                command(player, "skill review 1");
                var proof = SkillCardStage.saved(player).getCompound("proof");
                var rows = proof.getList("supports", Tag.TAG_COMPOUND);
                check(proof.getString("signature").startsWith(card + ":") && !proof.getBoolean("demonstrated")
                        && rows.size() == 2 && rows.getCompound(0).getLong("pos") == second.asLong()
                        && rows.getCompound(1).getLong("pos") == third.asLong(), "current environment and two port witnesses");
                command(player, "skill export 1");
                command(player, "skill export 1 confirm");
                receipt = card;
            }
            case 19 -> {
                command(player, "skill forget 1");
                stand(player, camera);
            }
            case 20 -> {
                sightWest(player, first);
                reject(player, "skill import " + otherCard);
                command(player, "skill import " + card);
                reject(player, "skill export 1");
                var proof = SkillCardStage.saved(player).getCompound("proof");
                check(proof.getBoolean("imported") && proof.getString("signature").startsWith(card + ":")
                        && proof.getList("supports", Tag.TAG_COMPOUND).isEmpty(), "import must start with zero evidence");
                command(player, "skill forget 1");
                reject(player, "skill show 1");
                receipt = "找不到第 1 页";
            }
            case 21 -> {
                stand(player, origin);
                a.remove();
                b.remove();
                c.remove();
                log("PASS mekskill: three owner-placed chambers, ITEM left WEST -> NORTH, INPUT / OUTPUT / NONE,"
                        + " conflicts, counterexample, recovery, local signature, cross-version refusal and 0/2 import");
                return true;
            }
            default -> throw new AssertionError("invalid mekskill step");
        }
        return false;
    }

    private static void stand(ServerPlayer player, BlockPos feet) {
        player.teleportTo(feet.getX() + .5, feet.getY(), feet.getZ() + .5);
    }

    private static void place(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        var id = ResourceLocation.parse("mekanism:enrichment_chamber");
        check(BuiltInRegistries.BLOCK.containsKey(id), "mekskill requires the standard enrichment chamber");
        var block = BuiltInRegistries.BLOCK.get(id);
        check(level.isEmptyBlock(pos), "occupied chamber site");
        player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atBottomCenterOf(pos));
        var picked = player.pick(5, 1, false);
        check(picked instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(pos.below()) && hit.getDirection() == Direction.UP, "aim at platform top");
        var held = player.getMainHandItem();
        var stack = block.asItem().getDefaultInstance();
        try {
            player.setItemInHand(InteractionHand.MAIN_HAND, stack);
            var result = player.gameMode.useItemOn(player, level, stack, InteractionHand.MAIN_HAND, (BlockHitResult) picked);
            check(result.consumesAction() && level.getBlockState(pos).is(block), "chamber placement: " + result);
        } finally {
            player.setItemInHand(InteractionHand.MAIN_HAND, held);
        }
    }

    private static void sightWest(ServerPlayer player, BlockPos pos) {
        aim(player, pos);
        check(player.pick(5, 1, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(pos) && hit.getDirection() == Direction.WEST, "expected visible west face");
    }

    private static void reject(ServerPlayer player, String command) throws Exception {
        check(attempt(player, command) == 0, "unexpected success: " + command);
        log("mekskill refused " + command);
    }

    /** The same clear/advance and sideChanged calls as PacketSideData, not a simulated packet or a GUI click. */
    private static final class Chamber {
        private final Class<?> side = Class.forName("mekanism.api.RelativeSide");
        private final Class<?> channel = Class.forName("mekanism.common.lib.transmitter.TransmissionType");
        private final Class<?> type = Class.forName("mekanism.common.tile.component.config.DataType");
        private final Class<?> slotInfo = Class.forName("mekanism.common.tile.component.config.slot.ISlotInfo");
        private final Class<?> contract = Class.forName("mekanism.common.tile.interfaces.ISideConfiguration");
        private final Object left = side.getField("LEFT").get(null);
        private final Object item = channel.getField("ITEM").get(null);
        private final Object component, config;
        private final BlockEntity tile;
        private final Direction front, world;

        Chamber(ServerPlayer owner, BlockPos pos, Direction front, Direction world) throws Exception {
            tile = owner.serverLevel().getBlockEntity(pos);
            check(tile != null && tile.getClass().getName().equals("mekanism.common.tile.machine.TileEntityEnrichmentChamber"),
                    "standard enrichment chamber required");
            var security = Class.forName("mekanism.common.lib.security.ISecurityTile");
            check(owner.getUUID().equals(security.getMethod("getOwnerUUID").invoke(tile)), "placement owner mismatch");
            this.front = front;
            this.world = world;
            check(side.getMethod("getDirection", Direction.class).invoke(left, front) == world, "native LEFT mapping");
            component = contract.getMethod("getConfig").invoke(tile);
            config = component.getClass().getMethod("getConfig", channel).invoke(component, item);
            check(config != null && Boolean.TRUE.equals(config.getClass().getMethod("isSideEnabled", side).invoke(config, left)),
                    "ITEM LEFT must be configurable");
        }

        private Object mode() throws Exception {
            return config.getClass().getMethod("getDataType", side).invoke(config, left);
        }

        void configure(String expected) throws Exception {
            Object previous = mode();
            if ("NONE".equals(expected)) {
                config.getClass().getMethod("setDataType", type, side).invoke(config, type.getField("NONE").get(null), left);
            } else {
                config.getClass().getMethod("incrementDataType", side).invoke(config, left);
            }
            if (mode() != previous)
                component.getClass().getMethod("sideChanged", channel, side).invoke(component, item, left);
            verify(expected);
        }

        void verify(String expected) throws Exception {
            check(!tile.isRemoved() && tile.getLevel().getBlockEntity(tile.getBlockPos()) == tile
                    && contract.getMethod("getDirection").invoke(tile) == front, "chamber changed or rotated");
            var actual = ((Enum<?>) mode()).name();
            check(actual.equals(expected), "ITEM LEFT expected " + expected + ", got " + actual);
            var slot = component.getClass().getMethod("getSlotInfo", channel, Direction.class).invoke(component, item, world);
            if ("NONE".equals(expected)) {
                check(slot == null, "disabled ITEM face still exposes a slot");
            } else {
                check(slotInfo.isInstance(slot)
                        && slotInfo.getMethod("canInput").invoke(slot).equals(expected.equals("INPUT"))
                        && slotInfo.getMethod("canOutput").invoke(slot).equals(expected.equals("OUTPUT")),
                        "world-direction slot does not match " + expected);
            }
            log("mekskill native front=" + front + " LEFT=" + world + " ITEM=" + actual);
        }

        void remove() {
            var level = tile.getLevel();
            check(!tile.isRemoved() && level.getBlockEntity(tile.getBlockPos()) == tile
                    && level.removeBlock(tile.getBlockPos(), false), "remove only this QA chamber");
        }
    }
}
