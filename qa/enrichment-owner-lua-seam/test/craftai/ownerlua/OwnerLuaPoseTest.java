package craftai.ownerlua;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import craftai.ownerlua.OwnerLuaFixture.Pose;

final class OwnerLuaPoseTest {
    private static void need(boolean okay){ if (!okay) throw new AssertionError("owner_pose_test"); }
    public static void main(String[] args) {
        final var hostFeet=new BlockPos(0,65,0);
        final var station=hostFeet.offset(1,0,3);
        final var spot=Pose.standAt(station);
        final var stand=Vec3.atBottomCenterOf(spot);
        final var ownerEye=Vec3.atBottomCenterOf(hostFeet).add(0,1.62,0);
        final var exactEye=stand.add(0,1.62,0);
        final var pose=new Pose(station,stand);
        need(!spot.equals(hostFeet));
        need(pose.inStand(ownerEye,stand,exactEye));
        need(Pose.otherInRange(ownerEye,exactEye,station.offset(1,0,0)));
        need(!Pose.otherInRange(ownerEye,exactEye,station.offset(10,0,0)));
        need(pose.matchesLive(ownerEye,stand,exactEye,stand,exactEye));
        // This legal SafeSpawn random draw is already outside before the eye-height term.
        final var farFeet=Vec3.atBottomCenterOf(hostFeet.offset(-3,0,-3));
        final var farEye=farFeet.add(0,1.62,0);
        need(farEye.distanceToSqr(pose.center)>25 && !pose.inStand(ownerEye,farFeet,farEye));
        need(!pose.matchesLive(ownerEye,stand.add(.1,0,0),exactEye,stand,exactEye));
        need(!pose.matchesLive(ownerEye,stand,exactEye.add(0,.2,0),stand,exactEye));
        need(!pose.inStand(ownerEye.add(0,-5,0),stand,exactEye));
        need(!pose.inStand(ownerEye,stand,new Vec3(Double.NaN,0,0)));
        need(pose.inStand(ownerEye,stand,exactEye.add(0,.02,0)));
        System.out.println("PASS real Vec3 math: near, legal far draw, per-body/eye drift, owner and non-finite negatives");
    }
}
