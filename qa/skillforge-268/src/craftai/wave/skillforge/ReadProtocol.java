package craftai.wave.skillforge;

import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Fail closed. Network/SDK receipt parsing does not grant world permission. */
final class ReadProtocol {
    private ReadProtocol(){}
    static final int MAX_REPLY=2048;
    static final String ID="[a-z0-9_.-]+:[a-z0-9_./-]+";
    static final Pattern SIGHT=Pattern.compile("FORGEQA\\|seen\\|("+ID+")\\|(-?\\d{1,8})\\|(-?\\d{1,4})\\|(-?\\d{1,8})\\|END");
    static final Pattern ORB=Pattern.compile("FORGEQA\\|observed\\|matched_station\\|("+ID+")\\|("+ID+
            ")\\|(\\d{1,7})\\|(\\d{1,7})\\|(\\d{1,16})\\|(\\d{1,16})\\|END");
    static final Pattern WITHHELD=Pattern.compile("FORGEQA\\|withheld\\|END");

    record Frame(String status,String block,int x,int y,int z,String recipe,String item,int amount,int batches,long left,long tick){}
    static void need(boolean ok,String code){if(!ok)throw new IllegalStateException(code);}

    static Frame frame(Pattern shape,String wire){
        need(wire!=null && wire.length()<=MAX_REPLY && wire.chars().filter(c->c=='\0').count()==0,"forge_wire_size");
        int first=wire.indexOf("FORGEQA|");
        need(first>=0 && wire.indexOf("FORGEQA|",first+8)<0,"forge_wire_marker");
        var m=shape.matcher(wire);
        need(m.find()&&m.start()==first,"forge_wire_shape");
        var f=shape==SIGHT?new Frame("seen",m.group(1),Integer.parseInt(m.group(2)),Integer.parseInt(m.group(3)),Integer.parseInt(m.group(4)),
                "","",0,0,0,-1):
            shape==ORB?new Frame("observed","",0,0,0,m.group(1),m.group(2),Integer.parseInt(m.group(3)),Integer.parseInt(m.group(4)),
                Long.parseLong(m.group(5)),Long.parseLong(m.group(6))):new Frame("withheld","",0,0,0,"","",0,0,0,-1);
        need(!m.find(),"forge_wire_repeat");
        return f;
    }

    /** Verified against locked MineAI SerialCalls: called() is replayed AFTER finished(), not a pre-read hook. */
    enum Point { STARTED, ENDED, FINISHED, CALLED, SETTLED }
    static final class Sequence{
        private int cursor;
        void accept(Point p){
            need(cursor<Point.values().length && Point.values()[cursor]==p,"forge_protocol_order");
            cursor++;
        }
        boolean complete(){return cursor==Point.values().length;}
    }

    record Check(boolean eligible,String epoch){}
    record Access<T>(T value,boolean allowedBefore,boolean allowedAfter,boolean scopeStable,int nativeReads) {
        boolean released(){return value!=null&&allowedBefore&&allowedAfter&&scopeStable&&nativeReads==1;}
    }

    /** Both calls to sample() happen ON the logical server thread, around one bounded native read. */
    static <T> Access<T> read(Supplier<Check> sample,Supplier<T> nativeRead){
        var before=sample.get();
        T data;
        Check after;
        try{data=before.eligible()?nativeRead.get():null;}
        finally{after=sample.get();}
        boolean same=before.epoch().equals(after.epoch()) && before.eligible()==after.eligible();
        if(!same || !after.eligible())data=null;
        return new Access<>(data,before.eligible(),after.eligible(),same,before.eligible()?1:0);
    }

    static String guardedSource(String generated,String original,String route,String token){
        need(token!=null&&token.matches("[a-f0-9]{32}")&&
                (route.equals("craftaiqa.skillforge.probe")||route.equals("craftaiqa.skillforge.orb")),"forge_route");
        need(generated.length()<=4096&&original.indexOf('\n')<0,"forge_source_size");
        int a=generated.indexOf(original);
        need(a>=0 && generated.indexOf(original,a+original.length())<0,"forge_single_call");
        return generated.substring(0,a)+route+"('"+token+"')"+generated.substring(a+original.length());
    }
}
