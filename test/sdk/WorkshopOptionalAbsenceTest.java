package longlong.worksite;

import com.dwinovo.numen.sdk.ApiRegistry;
import com.dwinovo.numen.sdk.ApiTester;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** SDK-only: no optional mod JAR and no boot. Verify registration and signatures in that classpath. */
public final class WorkshopOptionalAbsenceTest {
    public static void main(String[] args) {
        for(String type:List.of("appeng.me.GridNode","mekanism.common.tile.interfaces.ISideConfiguration",
                "owmii.powah.block.energizing.EnergizingOrbTile","com.hollingsworth.arsnouveau.common.block.tile.ArcanePedestalTile",
                "com.stal111.forbidden_arcanus.common.block.entity.forge.HephaestusForgeBlockEntity",
                "org.cyclops.evilcraft.blockentity.BlockEntityBloodInfuser", "org.cyclops.cyclopscore.fluid.SingleUseTank",
                "com.blakebr0.mysticalagriculture.tileentity.AwakeningAltarTileEntity", "com.blakebr0.cucumber.inventory.BaseItemStackHandler")) {
            boolean absent=false;
            try{Class.forName(type,false,Observer.class.getClassLoader());}
            catch(ClassNotFoundException expected){absent=true;}
            assert absent : type;
        }
        new Observer();
        var names=ApiRegistry.functions().stream().map(f->f.fullName()).toList();
        var pkg=Set.of("workshop.layout.preview","workshop.layout.ae2_link","workshop.mekanism_machine.sides",
                "workshop.evilcraft.blood_infuser","workshop.evilcraft.blood_recipe","workshop.evilcraft.dark_tank",
                "workshop.forbidden_forge.inspect",
                "workshop.mystical.awakening_plan","workshop.mystical.awakening_recipe",
                "workshop.mekanism_sidecheck.preflight_side","workshop.mekanism_configurator.preflight_item");
        assert names.containsAll(pkg) && new TreeSet<>(names).size()==names.size();
        assert names.stream().noneMatch(n -> n.contains("advance_item") || n.contains("lease_") || n.contains("qa_"));
        assert ApiTester.lint().isEmpty();
        for(var name:pkg){
            assert ApiRegistry.function(name)!=null : name;
        }
        var ae=Ae2LayoutLink.read(null,new Ae2LayoutLink.LinkRequest(10,64,10,"east"));
        assert ae.status().equals("unavailable") && ae.tick()==-1 && ae.edge_channels()==-1;
        var check=MekanismConfiguratorApi.preflight_item(null,
                new MekanismConfiguratorApi.MekanismItemPreflightRequest(10,64,10,"left","west","output_1","output_2"));
        assert check.status().equals("unavailable") && !check.applied() && check.observed_mode().isEmpty();
        System.out.println("PASS absent optional AE2, Mekanism, Powah, Ars SDK startup and catalog: no optional installations, no game");
    }
}
