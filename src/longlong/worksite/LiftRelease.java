package longlong.worksite;

import java.util.function.BooleanSupplier;

/** Keep the post-detach occupancy check immediately before relocation. */
final class LiftRelease {
    private LiftRelease() {}
    static boolean detachThen(Runnable detach, BooleanSupplier returnableNow, Runnable returnToPad) {
        detach.run();
        if(!returnableNow.getAsBoolean())return false;
        returnToPad.run();
        return true;
    }
}
