package craftai.wave.arssource;

import java.util.function.IntConsumer;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;

/** Select only an already empty hotbar cell, for one synchronous owner fixture action. */
final class ArsFixtureHotbar {
    private ArsFixtureHotbar(){}

    static void withEmpty(int slots, IntSupplier selected, IntConsumer select, IntPredicate empty,
                          boolean creative, boolean emptyOffhand, boolean crouching, boolean usingItem, Runnable nativeAction){
        need(creative&&emptyOffhand&&!crouching&&!usingItem,"ars_standard_creative_empty_hand");
        int prior=selected.getAsInt();
        need(slots==9&&prior>=0&&prior<slots,"ars_prefill_selection_invalid");
        int chosen=prior;
        if(!empty.test(prior)){
            chosen=-1;
            for(int i=0;i<slots;i++)if(empty.test(i)){chosen=i;break;}
        }
        need(chosen>=0,"ars_prefill_no_empty_hotbar");
        try {
            if(chosen!=prior)select.accept(chosen);
            need(selected.getAsInt()==chosen&&empty.test(chosen),"ars_prefill_selection_invalid");
            nativeAction.run();
        } finally {
            if(selected.getAsInt()!=prior)select.accept(prior);
            need(selected.getAsInt()==prior,"ars_prefill_selection_restore");
        }
    }

    private static void need(boolean safe,String code){if(!safe)throw new IllegalStateException(code);}
}
