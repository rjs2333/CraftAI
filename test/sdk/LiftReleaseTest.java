package longlong.worksite;

import java.util.ArrayList;
import java.util.List;

public final class LiftReleaseTest {
    public static void main(String[] args) {
        var steps=new ArrayList<String>();
        boolean[] sameVehicle={true};
        // A carrier may be excluded by collision filtering while rider and carrier share the ride.
        // Once detached it becomes an occupant; no explicit return-to-pad may occur.
        boolean occupied=LiftRelease.detachThen(()->{steps.add("detach");sameVehicle[0]=false;},
                ()->{steps.add("check");return sameVehicle[0];}, ()->steps.add("teleport"));
        assert !occupied;
        assert steps.equals(List.of("detach","check"));
        steps.clear();
        assert LiftRelease.detachThen(()->steps.add("detach"),()->{steps.add("check");return true;},()->steps.add("teleport"));
        assert steps.equals(List.of("detach","check","teleport"));
        System.out.println("PASS release rechecks after detach and does not relocate into newly occupied pad");
    }
}
