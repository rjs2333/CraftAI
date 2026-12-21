package craftai.wave.ae2;

import java.util.Objects;

/** All external diagnostics are fixed, allowlisted fixture labels, never data from exception messages. */
public final class Ae2Diagnostics {
    private Ae2Diagnostics(){}
    public enum Step { STARTUP,WORLD,BIND,SELECT,POLICY,STABILIZE,ARM,DISPATCH,VERIFY,SAVE }
    public enum Code {
        ASSERTION,UNEXPECTED,LINKAGE,PROGRAM_CUT,CASE_TIMEOUT,PARKING_UNAVAILABLE,PARKING_LANDING,
        COLOR_PRECONDITION,COLOR_NATIVE_REFUSED,COLOR_NOT_APPLIED,NONLOCAL_PART,
        NODE_PENDING,BOOT_PENDING,ANCHOR_POWER_PENDING,CONTROLLER_PENDING,LINK_STILL_PRESENT,
        GRID_NOT_SPLIT,LINK_NOT_PRESENT,LINK_ASYMMETRIC,NETWORK_NOT_JOINED,NEIGHBOR_POWER_PENDING,
        DRIVE_PENDING,DRIVE_STILL_ACTIVE,CHANNEL_PENDING,UNCHANGED_TICKS_PENDING,SETTLE_DRIFT,
        LUA_NO_RECEIPT,LUA_FACING_UNOBSERVED,LUA_ANCHOR_UNOBSERVED,LUA_NATIVE_UNOBSERVED,
        LUA_STATUS_MISMATCH,LUA_EDGE_MISMATCH,LUA_CHANNEL_MISMATCH,LUA_REASON_MISMATCH,LUA_TICK,
        BLOCK_DRIFT,NATIVE_DRIFT,POLICY_DRIFT
    }
    public static final class Failure extends IllegalStateException {
        private static final long serialVersionUID=1L;
        public final Code code;
        public Failure(Code code){super(code.name());this.code=code;}
    }
    public static void need(boolean okay,Code code){if(!okay)throw new Failure(code);}
    public static Code code(Throwable error){
        if(error instanceof Failure f)return f.code;
        if(error instanceof LinkageError)return Code.LINKAGE;
        if(error instanceof IllegalStateException || error instanceof AssertionError)return Code.ASSERTION;
        return Code.UNEXPECTED;
    }

    // A false boot flag can be stale until AE2 processes its pending re-path at server end tick.
    // Require a post-transition barrier and consecutive identical, fully qualified local proofs.
    public static final class Stable<T> {
        private final long changed;
        private long previousTick;
        private T previous;
        private int same;
        public Stable(long changed){this.changed=changed;this.previousTick=changed;}
        public boolean accept(long tick,T sample){
            if(tick<=previousTick)return false;
            same=sample==null?0:(previous!=null&&Objects.equals(previous,sample)&&tick==previousTick+1?same+1:1);
            previous=sample;
            previousTick=tick;
            return tick-changed>=4 && same>=3;
        }
    }

    public static void main(String[] args){
        var s=new Stable<String>(100);
        need(!s.accept(100,"pre-repath"),Code.ASSERTION);
        need(!s.accept(101,"old")&&!s.accept(101,"old"),Code.ASSERTION);
        need(!s.accept(102,"fresh")&&!s.accept(103,"fresh")&&s.accept(104,"fresh"),Code.ASSERTION);
        var missing=new Stable<String>(300);
        need(!missing.accept(301,"ok")&&!missing.accept(302,null)&&!missing.accept(303,"ok")
             &&!missing.accept(305,"ok")&&!missing.accept(306,"ok")&&missing.accept(307,"ok"),Code.ASSERTION);
        need(code(new Failure(Code.NATIVE_DRIFT))==Code.NATIVE_DRIFT,Code.ASSERTION);
        need(code(new IllegalStateException("ignored caller content"))==Code.ASSERTION,Code.ASSERTION);
        System.out.println("PASS AE2 fail-closed post-tick stabilization and diagnostic vocabulary");
    }
}
