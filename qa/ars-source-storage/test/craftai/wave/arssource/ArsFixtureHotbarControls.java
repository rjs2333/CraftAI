package craftai.wave.arssource;

import java.util.Arrays;

public final class ArsFixtureHotbarControls {
    private static final class Fixture {
        final String[] inventory=new String[36];
        int selected,touches,calls;
        boolean creative=true,offhandEmpty=true,crouching=false,using=false;

        void run(int expected,boolean error){
            ArsFixtureHotbar.withEmpty(9,()->selected,i->{selected=i;touches++;},i->inventory[i]==null,
                    creative,offhandEmpty,crouching,using,()->{
                check(selected==expected&&inventory[selected]==null);
                calls++;
                if(error)throw new IllegalArgumentException("native_click_rejected");
            });
        }
    }

    private static void check(boolean okay){if(!okay)throw new AssertionError("ars_hotbar_control");}
    private static void rejected(Fixture f,String code){
        try{f.run(-1,false);}
        catch(IllegalStateException failure){check(failure.getMessage().equals(code)&&f.calls==0&&f.touches==0);return;}
        throw new AssertionError("ars_hotbar_unexpected_mutation");
    }

    public static void main(String[] args){
        var f=new Fixture();
        f.inventory[0]="worn_notebook";
        var prior=f.inventory.clone();
        f.run(1,false);
        check(f.selected==0&&f.touches==2&&f.calls==1&&Arrays.equals(prior,f.inventory));
        try{f.run(1,true);throw new AssertionError("ars_hotbar_expected_native_failure");}
        catch(IllegalArgumentException ok){check(ok.getMessage().equals("native_click_rejected"));}
        check(f.selected==0&&f.touches==4&&f.calls==2&&Arrays.equals(prior,f.inventory));

        f=new Fixture();f.selected=5;f.run(5,false);
        check(f.touches==0&&f.calls==1&&f.selected==5);
        f=new Fixture();
        Arrays.fill(f.inventory,0,9,"occupied");
        rejected(f,"ars_prefill_no_empty_hotbar");
        check(f.selected==0&&f.inventory[9]==null);
        f=new Fixture();f.selected=9;
        rejected(f,"ars_prefill_selection_invalid");
        f=new Fixture();f.offhandEmpty=false;
        rejected(f,"ars_standard_creative_empty_hand");
        f=new Fixture();f.crouching=true;
        rejected(f,"ars_standard_creative_empty_hand");
        f=new Fixture();f.creative=false;
        rejected(f,"ars_standard_creative_empty_hand");
        f=new Fixture();f.using=true;
        rejected(f,"ars_standard_creative_empty_hand");
        System.out.println("PASS Ars hotbar: notebook preserved, current empty kept, restore on success and failed action; full hotbar, offhand, crouch, survival, active item and invalid selection refused");
    }
}
