package longlong.worksite;

import java.util.Set;
import java.util.function.Supplier;

/** Fail-closed guard for every read, including indirect shape and visibility reads. */
final class LayoutFence {
    interface Permissions {
        boolean local(LayoutPlanner.Site absolute);
        boolean permitted(LayoutPlanner.Site absolute);
        boolean loaded(LayoutPlanner.Site absolute);
    }
    private final LayoutPlanner.Plot plot;
    private final Set<LayoutPlanner.Site> included;
    private final Permissions permissions;
    private int withheld;

    LayoutFence(LayoutPlanner.Plot plot, Permissions permissions) {
        this.plot=plot;this.included=LayoutPlanner.observationCells(plot);this.permissions=permissions;
    }

    LayoutPlanner.Access access(LayoutPlanner.Site absolute) {
        var relative=absolute.minus(plot.anchor());
        if(plot.keepOut().contains(relative))return LayoutPlanner.Access.DENIED;
        if(!included.contains(relative) || !absolute.validAbsolute() || !permissions.local(absolute))return LayoutPlanner.Access.OUTSIDE;
        if(!permissions.permitted(absolute))return LayoutPlanner.Access.DENIED;
        if(!permissions.loaded(absolute))return LayoutPlanner.Access.UNLOADED;
        return LayoutPlanner.Access.SEEN;
    }

    <T> T read(LayoutPlanner.Site at,Supplier<T> actual,Supplier<T> opaqueFallback) {
        if(access(at)==LayoutPlanner.Access.SEEN){
            T observed=actual.get();
            if(observed!=null)return observed;
        }
        withhold();
        return opaqueFallback.get();
    }
    void withhold(){withheld++;}

    /** Withhold derived facts if any attempted intermediate read was unavailable. */
    <T> T guarded(Supplier<T> calc) {
        int before=withheld;
        T result=calc.get();
        return before==withheld?result:null;
    }
}
