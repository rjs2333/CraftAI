package craftai.wave.mekheat;

import com.google.gson.Gson;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Real fixture admission comparator, testable without loading game or network classes. */
final class MekHeatScope {
    private static final Gson JSON=new Gson();
    private MekHeatScope(){}

    static void verify(byte[] captured,boolean enabled,UUID owner,UUID body,List<Map<String,Object>> expectedSites){
        // Match the whole scope and every typed station row; no wildcard, fallback or membership-only check.
        // Fixed caller supplies the original Mek stations and, only for the integrated profile, the exact Ars scene.
        need(expectedSites.size()==new java.util.HashSet<>(expectedSites).size(),"mek_heat_policy_expected_duplicate");
        var expected=JSON.toJsonTree(Map.of("isolated_fixture",true,"enabled",enabled,"owner",owner.toString(),
                "dimension","minecraft:overworld","companions",List.of(body.toString()),"radius",10,
                "sites",expectedSites,"layout_preview_plots",List.of()));
        final com.google.gson.JsonElement live;
        try{live=JsonParser.parseString(new String(captured,StandardCharsets.UTF_8));}
        catch(RuntimeException bad){throw new IllegalStateException("mek_heat_policy_decode");}
        need(expected.equals(live),"mek_heat_policy_exact_scope");
    }
    private static void need(boolean valid,String code){if(!valid)throw new IllegalStateException(code);}
}
