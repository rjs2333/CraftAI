package craftai.wave.mekheat;

import com.google.gson.Gson;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class WitnessWireControls {
    private static final UUID OWNER=new UUID(1,3), BODY=new UUID(3,1);
    private static Map<String,Object> at(String block,int x,int y,int z){
        return Map.of("kind","station","block",block,"x",x,"y",y,"z",z);
    }
    private static byte[] policy(boolean enable,List<Map<String,Object>> sites){
        return new Gson().toJson(Map.of("isolated_fixture",true,"enabled",enable,"owner",OWNER.toString(),
            "companions",List.of(BODY.toString()),"dimension","minecraft:overworld",
            "layout_preview_plots",List.of(),"radius",10,"sites",sites)).getBytes(StandardCharsets.UTF_8);
    }
    private static void denyScope(byte[] data,boolean enabled,List<Map<String,Object>> expected,String reason){
        try{MekHeatScope.verify(data,enabled,OWNER,BODY,expected);}
        catch(IllegalStateException bad){if(reason.equals(bad.getMessage()))return;throw bad;}
        throw new AssertionError("unknown scope accepted");
    }
    private static void policyControls(){
        var mek=List.of(at("mekanism:enrichment_chamber",4,39,5),at("mekanism:quantum_entangloporter",5,39,2),
                       at("mekanism:resistive_heater",1,39,4));
        var ars=List.of(at("ars_nouveau:source_jar",4,61,7),at("ars_nouveau:source_jar",7,61,7),
                       at("ars_nouveau:creative_source_jar",10,61,7));
        var forge=List.of(at("powah:energizing_orb",9,69,6),at("minecraft:furnace",11,69,8));
        var exact=new ArrayList<>(mek);exact.addAll(ars);
        // Same six actual stage identities, independently enumerated from the source-defined geometry.
        MekHeatScope.verify(policy(true,mek),true,OWNER,BODY,mek);
        MekHeatScope.verify(policy(true,exact),true,OWNER,BODY,exact);
        MekHeatScope.verify(policy(false,exact),false,OWNER,BODY,exact);
        String mismatch="mek_heat_policy_exact_scope";
        denyScope(policy(true,exact),true,mek,mismatch); // reproduces the old three-sites contract mismatch
        denyScope(policy(true,mek),true,exact,mismatch); // missing all three Ars
        denyScope(policy(true,exact.subList(0,5)),true,exact,mismatch);
        denyScope(policy(false,exact),true,exact,mismatch);
        denyScope(policy(true,exact),false,exact,mismatch);
        var wrong=new ArrayList<>(exact);wrong.set(4,at("ars_nouveau:source_jar",8,61,7));
        denyScope(policy(true,wrong),true,exact,mismatch);
        wrong=new ArrayList<>(exact);wrong.set(5,forge.get(0)); // same count, cross-scope object
        denyScope(policy(true,wrong),true,exact,mismatch);
        wrong=new ArrayList<>(exact);wrong.set(4,exact.get(3)); // duplicate site instead of required jar
        denyScope(policy(true,wrong),true,exact,mismatch);
        denyScope(policy(true,wrong),true,wrong,"mek_heat_policy_expected_duplicate");
        wrong=new ArrayList<>(exact);wrong.addAll(forge); // reject the unauthorized combined eight-site epoch
        denyScope(policy(true,wrong),true,exact,mismatch);
        System.out.println("PASS HEAT exact scope: original three and integrated six; wrong cell, missing, extra, duplicate, wrong mode and mixed Forge rejected");
    }

    public static void main(String[] args){
        var p="MEKHEAT|observed|mekanism:quantum_entangloporter|west|23|front=west=heat,input_output,enabled,allowed,blocked,input_output~none|END";
        var n="MEKHEAT|unsupported_machine|||-1||END";
        var d="MEKHEAT|unavailable|||-1||END";
        for (var v:new String[]{p,n,d}) if (MekHeatWire.parse(v)==null)throw new AssertionError("valid_frame");
        for (var v:new String[]{p+p,p.replace("observed","private_path"),n+"x".repeat(8192),d.replace("unavailable","partial"),
                p.replace("heat,input_output","private/url?fake=input_output"),d.replace("-1","-99999999999999999999")})
            try {MekHeatWire.parse(v);throw new AssertionError("bad_frame");}
            catch (RuntimeException expected){/* fixed rejection */}
        policyControls();
    }
}
