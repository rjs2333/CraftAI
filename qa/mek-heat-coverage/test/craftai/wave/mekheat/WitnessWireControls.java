package craftai.wave.mekheat;

final class WitnessWireControls {
    public static void main(String[] args){
        var p="MEKHEAT|observed|mekanism:quantum_entangloporter|west|23|front=west=heat,input_output,enabled,allowed,blocked,input_output~none|END";
        var n="MEKHEAT|unsupported_machine|||-1||END";
        var d="MEKHEAT|unavailable|||-1||END";
        for (var v:new String[]{p,n,d}) if (MekHeatWire.parse(v)==null)throw new AssertionError("valid_frame");
        for (var v:new String[]{p+p,p.replace("observed","private_path"),n+"x".repeat(8192),d.replace("unavailable","partial"),
                p.replace("heat,input_output","private/url?fake=input_output"),d.replace("-1","-99999999999999999999")})
            try {MekHeatWire.parse(v);throw new AssertionError("bad_frame");}
            catch (RuntimeException expected){/* fixed rejection */}
    }
}
