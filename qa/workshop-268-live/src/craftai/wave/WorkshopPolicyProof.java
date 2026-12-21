package craftai.wave;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** QA-only same-site global revocation and no reopening on disabled scope rotation. */
public final class WorkshopPolicyProof {
    private static void need(boolean valid) {
        if (!valid) throw new IllegalStateException("workshop_scope_transition");
    }

    private static JsonObject policy(String value) {
        need(value != null && value.length() > 0 && value.length() <= 8192);
        return JsonParser.parseString(value).getAsJsonObject();
    }

    private static boolean enabled(JsonObject policy) {
        var enabled = policy.get("enabled");
        need(enabled != null && enabled.isJsonPrimitive() && enabled.getAsJsonPrimitive().isBoolean());
        return enabled.getAsBoolean();
    }

    public static void check(String prior, String next, String disk, boolean revoked, boolean denied) {
        need(prior != null && prior.equals(disk)); // reject stale or externally edited live scope
        var previous=policy(prior);
        var replacement=policy(next);
        need(enabled(previous)==!revoked && enabled(replacement)==!denied && (!revoked || denied));
        if (!revoked && denied) {
            previous.addProperty("enabled", false);
            need(previous.equals(replacement)); // the only change allowed at the global revocation
        }
    }

    private static void refused(String a,String b,String disk,boolean r,boolean d) {
        try {check(a,b,disk,r,d);}
        catch(IllegalStateException expected){return;}
        throw new AssertionError("wrong transition accepted");
    }

    public static void main(String[] args) {
        String forgeOn="{\"enabled\":true,\"sites\":[1,2]}", oldOn="{\"enabled\":true,\"sites\":[3,4,5]}";
        String forgeOff=forgeOn.replace("true","false"), oldOff=oldOn.replace("true","false");
        check(forgeOn,oldOn,forgeOn,false,false);
        check(oldOn,oldOff,oldOn,false,true);
        check(oldOff,forgeOff,oldOff,true,true);
        refused(forgeOn,oldOff,forgeOn,false,true);
        refused(oldOff,forgeOn,oldOff,true,false);
        refused(oldOff,forgeOff,oldOn,true,true);
        refused(oldOn,oldOff.replace("false","\"false\""),oldOn,false,true);
        System.out.println("PASS QA policy: same-site close once, disabled scope rotation, scope-drift and reopen refused");
    }
}
