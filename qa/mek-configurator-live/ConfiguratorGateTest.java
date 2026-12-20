package craftai.wave.mekconfig;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class ConfiguratorGateTest {
    private static boolean gate(int calls, boolean tainted, boolean[] slots) {
        return ConfiguratorCase.eligible(calls,tainted,slots[0],slots[1],slots[2],slots[3],slots[4],slots[5],slots[6],slots[7]);
    }
    public static void main(String[] args) {
        var valid=new boolean[]{true,true,true,true,true,true,true,true};
        if (!gate(0,false,valid)) throw new AssertionError("expected single gesture denied");
        if (gate(1,false,valid)||gate(2,false,valid)||gate(0,true,valid)) throw new AssertionError("repeated or sealed gesture");
        for (int i=0;i<valid.length;i++) {
            var altered=valid.clone(); altered[i]=false;
            if (gate(0,false,altered)) throw new AssertionError("invalid native gesture passed");
        }
        requireStep(1,0,0,false,true,true,false);
        requireStep(2,1,0,false,true,false,true);
        requireStep(0,0,0,false,true,false,true); // offhand before main
        requireStep(0,1,0,false,true,true,false); // repeated main
        requireStep(0,1,1,false,true,false,true); // repeated offhand
        requireStep(0,1,0,false,true,false,false); // non-empty offhand
        requireStep(0,1,0,false,false,false,true); // wrong hit/epoch/state
        requireStep(0,1,0,true,true,false,true); // earlier unexpected event
        requireStep(0,1,0,false,true,true,true); // impossible ambiguous hand
        var eye=new Vec3(0.5,65.62,1.5);
        var northFace=new Vec3(0.5,64.5,2.025);
        var behind=new AABB(0.2,64,0.2,0.8,65.8,0.8).inflate(0.10);
        var coLocated=new AABB(0.2,64,1.2,0.8,65.8,1.8).inflate(0.10);
        var ahead=new AABB(0.2,64,1.74,0.8,65.8,2.32).inflate(0.10);
        if (behind.contains(eye)||behind.clip(eye,northFace).isPresent()
                ||!coLocated.contains(eye)||ahead.clip(eye,northFace).isEmpty())
            throw new AssertionError("wrong native box corridor");
        System.out.println("PASS original AABB: separated behind ray clear, eye-overlap and ahead blockers rejected (geometry only)");
        System.out.println("PASS Configurator one-shot condition, wrong gesture fields and duplicate/cancel rejection, exact main FAIL and one empty offhand FAIL fallback (logic only)");
    }
    private static void requireStep(int want,int main,int off,boolean unexpected,boolean exact,boolean properMain,boolean emptyOff) {
        if (ConfiguratorCase.denialStep(main,off,unexpected,exact,properMain,emptyOff)!=want)
            throw new AssertionError("revoked fallback matcher wrong");
    }
}
