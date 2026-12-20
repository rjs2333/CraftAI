package longlong.worksite;

import java.util.*;
import java.util.regex.Pattern;

/** Bounded observation policy. The caller supplies explicitly approved sites, never a world scan. */
public final class Policy {
    private Policy() {}
    public static final int HARD_RADIUS=10, MAX_APPROVED=16, MAX_STOCK=3, MAX_STATIONS=3, MAX_ITEM_TYPES=12;
    private static final Pattern ID=Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    public static boolean registryId(String s){return s!=null && s.length()<=100 && ID.matcher(s).matches();}
    public enum Kind { STOCK, STATION }
    public enum Approach { IN_REACH, OBSERVED_FLAT_APPROACH, UNKNOWN }
    public record Cell(int x, int y, int z) {
        public long distance2(Cell b){
            long x1=(long)x-b.x, y1=(long)y-b.y,z1=(long)z-b.z;
            if(Math.abs(x1)>HARD_RADIUS||Math.abs(y1)>HARD_RADIUS||Math.abs(z1)>HARD_RADIUS)return Long.MAX_VALUE;
            return x1*x1+y1*y1+z1*z1;
        }
    }
    public record Site(Cell at, Kind kind, String expectedBlock) {
        public Site{Objects.requireNonNull(at);Objects.requireNonNull(kind);if(!registryId(expectedBlock))throw new IllegalArgumentException("block id");}
    }
    public record Scope(int radius,List<Site> approved){
        public Scope{
            if(radius<1||radius>HARD_RADIUS||approved==null||approved.size()>MAX_APPROVED)throw new IllegalArgumentException("scope bounds");
            approved=List.copyOf(approved);
            var cells=new HashSet<Cell>();
            for(var s:approved)if(!cells.add(s.at))throw new IllegalArgumentException("duplicate site");
        }
    }
    public record Stack(String id,int count){
        public Stack{if(!registryId(id)||count<1||count>1_000_000)throw new IllegalArgumentException("stack");}
    }
    public interface ReadOnlyView {
        boolean loaded(Cell cell);
        boolean permitted(Cell cell);
        boolean visible(Cell cell);
        String identity(Cell cell);
        /** null = unavailable, not an empty stock assertion. */
        List<Stack> stored(Cell cell);
        Approach approach(Cell cell);
    }
    public record StockRow(int slotGroup,String block,int x,int y,int z,String approach,boolean observedEmpty,boolean truncated){}
    public record ItemRow(int slotGroup,String id,long quantity){}
    public record StationRow(String block,int x,int y,int z,String approach){}
    public record WithheldRow(String reason,int count){}
    public record Snapshot(int visibleStock,int visibleStations,int unknown,int evidenceLimited,String xml,
        List<StockRow> stocks,List<ItemRow> items,List<StationRow> stations,List<WithheldRow> withheld,
        Set<Cell> attemptedStock) {}
    public static Snapshot observe(Cell origin, Scope scope, ReadOnlyView v){
        Objects.requireNonNull(origin);Objects.requireNonNull(scope);Objects.requireNonNull(v);
        var sorted=new ArrayList<>(scope.approved);
        sorted.sort(Comparator.comparingLong(s->origin.distance2(s.at)));
        int admittedStock=0,admittedStations=0,seenS=0,seenW=0,unknown=0,limited=0;
        var why=new TreeMap<String,Integer>();
        // Internal only. A failed attempt invalidates prior stock; skipped cells keep their timestamps.
        var attempted=new HashSet<Cell>();
        var stocks=new ArrayList<StockRow>(); var itemsOut=new ArrayList<ItemRow>();
        var stations=new ArrayList<StationRow>(); var withheld=new ArrayList<WithheldRow>();
        var sb=new StringBuilder();
        for(var s:sorted){
            long dist=origin.distance2(s.at);
            if(dist>(long)scope.radius*scope.radius)continue;
            if(s.kind==Kind.STOCK){ if(admittedStock>=MAX_STOCK){limited++;continue;} admittedStock++; attempted.add(s.at); }
            else { if(admittedStations>=MAX_STATIONS){limited++;continue;}admittedStations++; }
            if(!v.loaded(s.at)){unknown++;note(why,"unloaded");continue;}
            if(!v.permitted(s.at)){unknown++;note(why,"not_permitted");continue;}
            if(!v.visible(s.at)){unknown++;note(why,"not_visible");continue;}
            if(!s.expectedBlock.equals(v.identity(s.at))){unknown++;note(why,"changed");continue;}
            if(s.kind==Kind.STOCK){
                var reach=v.approach(s.at);
                if(reach==null||reach==Approach.UNKNOWN){unknown++;note(why,"approach_unknown");continue;}
                var items=v.stored(s.at);
                if(items==null){unknown++;note(why,"storage_unavailable");continue;}
                var counts=new TreeMap<String,Long>();
                for(var stack:items){counts.merge(stack.id,(long)stack.count,Long::sum);}
                seenS++;
                stocks.add(new StockRow(seenS,s.expectedBlock,s.at.x,s.at.y,s.at.z,reach.name().toLowerCase(Locale.ROOT),counts.isEmpty(),counts.size()>MAX_ITEM_TYPES));
                sb.append("<stock");at(sb,s);
                sb.append(" state=\"observed\" scope=\"local_slots_only\" approach=\"").append(reach.name().toLowerCase(Locale.ROOT)).append("\"");
                if(counts.size()>MAX_ITEM_TYPES)sb.append(" truncated=\"true\"");
                sb.append(">");
                if(counts.isEmpty())sb.append("<observed_empty/>");
                else {
                    int i=0;for(var entry:counts.entrySet()){
                        if(i++>=MAX_ITEM_TYPES)break;
                        itemsOut.add(new ItemRow(seenS,entry.getKey(),entry.getValue()));
                        sb.append("<item id=\"").append(entry.getKey()).append("\" count=\"")
                          .append(entry.getValue()).append("\"/>");
                    }
                }
                sb.append("</stock>");
            }else {
                var a=v.approach(s.at);
                if(a==null)a=Approach.UNKNOWN;
                seenW++;stations.add(new StationRow(s.expectedBlock,s.at.x,s.at.y,s.at.z,a.name().toLowerCase(Locale.ROOT)));sb.append("<station");at(sb,s);
                sb.append(" state=\"visible\" approach=\"").append(a.name().toLowerCase(Locale.ROOT)).append("\"/>");
            }
        }
        why.forEach((reason,n)->{withheld.add(new WithheldRow(reason,n));sb.append("<withheld reason=\"").append(reason).append("\" count=\"").append(n).append("\"/>");});
        var xml="<authorized_worksite_observation radius=\""+scope.radius+"\" unknown=\""+unknown+
            "\" limited=\""+limited+"\">"+sb+"</authorized_worksite_observation>";
        return new Snapshot(seenS,seenW,unknown,limited,xml,List.copyOf(stocks),List.copyOf(itemsOut),List.copyOf(stations),List.copyOf(withheld),Set.copyOf(attempted));
    }
    private static void note(Map<String,Integer> reasons,String reason){reasons.merge(reason,1,Integer::sum);}
    private static void at(StringBuilder b,Site s){
        b.append(" block=\"").append(s.expectedBlock).append("\" x=\"").append(s.at.x)
        .append("\" y=\"").append(s.at.y).append("\" z=\"").append(s.at.z).append("\"");
    }
}
