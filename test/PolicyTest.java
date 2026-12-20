import longlong.worksite.Policy;
import longlong.worksite.Policy.Stack;
import java.util.*;
import static longlong.worksite.Policy.*;
public final class PolicyTest {
  static final Cell ORIGIN=new Cell(0,64,0);
  static Cell pos(int x){return new Cell(x,64,0);}
  static Site stock(int x){return new Site(pos(x),Kind.STOCK,"minecraft:chest");}
  static Site station(int x){return new Site(pos(x),Kind.STATION,"example:workstation");}
  static void ok(boolean b,String s){if(!b)throw new AssertionError(s);}
  static final class View implements ReadOnlyView {
    Set<Cell> loaded=new HashSet<>(),permit=new HashSet<>(),visible=new HashSet<>();
    Map<Cell,String> blocks=new HashMap<>();
    Map<Cell,List<Stack>> stocks=new HashMap<>();
    Map<Cell,Approach> routes=new HashMap<>();
    Set<Cell> inspected= new LinkedHashSet<>();
    public boolean loaded(Cell c){return loaded.contains(c);}
    public boolean permitted(Cell c){return permit.contains(c);}
    public boolean visible(Cell c){return visible.contains(c);}
    public String identity(Cell c){return blocks.get(c);}
    public List<Stack> stored(Cell c){inspected.add(c);return stocks.get(c);}
    public Approach approach(Cell c){return routes.get(c);}
    void add(Site s,List<Stack> x){
       loaded.add(s.at());permit.add(s.at());visible.add(s.at());blocks.put(s.at(),s.expectedBlock());
       if(x!=null)stocks.put(s.at(),x);routes.put(s.at(),Approach.IN_REACH);
    }
  }
  public static void main(String[] args){
    var yes=stock(1);var occluded=stock(2);var unapproved=stock(3);var reachable=station(4);var far=stock(15);
    View v=new View();v.add(yes,List.of(new Stack("fixture:approved",1),new Stack("fixture:approved",2)));
    v.add(occluded,List.of(new Stack("fixture:occluded_secret",5)));v.visible.remove(occluded.at());
    v.add(unapproved,List.of(new Stack("fixture:private_secret",6)));v.add(far,List.of(new Stack("fixture:far_secret",7)));
    v.add(reachable,null);v.routes.put(reachable.at(),Approach.OBSERVED_FLAT_APPROACH);
    var got=observe(ORIGIN,new Scope(8,List.of(yes,occluded,reachable,far)),v);
    ok(got.visibleStock()==1&&got.visibleStations()==1&&got.unknown()==1,"counts");
    ok(got.xml().contains("fixture:approved\" count=\"3")&&got.xml().contains("observed_flat_approach")&&got.xml().contains("not_visible"),"positive items and reason");
    ok(got.xml().indexOf("secret")==-1,"deny and beyond scope can't leak");
    ok(v.inspected.equals(Set.of(yes.at())),"only permitted visible approved slot actually read");
    System.out.println("PASS capped exact positive stock and workstation; occluded, unapproved and out-of-radius inventories never read");
    var noOutline=station(1);var neighbor=stock(2);var otherStation=station(3);
    var outlineView=new View();
    outlineView.add(noOutline,null);outlineView.visible.remove(noOutline.at());outlineView.routes.remove(noOutline.at());
    outlineView.add(neighbor,List.of(new Stack("fixture:still_visible",2)));
    outlineView.add(otherStation,null);
    var partial=observe(ORIGIN,new Scope(8,List.of(noOutline,neighbor,otherStation)),outlineView);
    ok(partial.unknown()==1&&partial.visibleStock()==1&&partial.visibleStations()==1
        &&partial.withheld().equals(List.of(new WithheldRow("not_visible",1))),
        "one empty outline is withheld without dropping the rest of the survey");
    ok(partial.stocks().getFirst().x()==2&&partial.stations().getFirst().x()==3
        && outlineView.inspected.equals(Set.of(neighbor.at())), "do not disclose or inspect the absent outline");
    System.out.println("PASS missing outline is hidden and unrelated observations survive");
    var blocked=stock(-1);var gone=stock(-2);var notLoaded=stock(-3);
    var v2=new View();v2.add(blocked,List.of(new Stack("fixture:unreachable",1)));v2.routes.put(blocked.at(),Approach.UNKNOWN);
    v2.add(gone,List.of(new Stack("fixture:changed",1)));v2.blocks.put(gone.at(),"minecraft:barrel");
    v2.add(notLoaded,List.of(new Stack("fixture:unloaded",1)));v2.loaded.remove(notLoaded.at());
    var res=observe(ORIGIN,new Scope(8,List.of(blocked,gone,notLoaded)),v2);
    ok(res.xml().contains("approach_unknown")&&res.xml().contains("changed")&&res.xml().contains("unloaded")&&v2.inspected.isEmpty(),"fail closed causes");
    System.out.println("PASS unknown approach, block replacement and chunk unload are distinct withheld states; no stocks read");
    var denied=stock(1);var empty=stock(2);var noApi=stock(3);
    var v3=new View();v3.add(denied,List.of(new Stack("fixture:denied",8)));v3.permit.remove(denied.at());
    v3.add(empty,List.of());v3.add(noApi,null);
    var res2=observe(ORIGIN,new Scope(8,List.of(denied,empty,noApi)),v3);
    ok(res2.xml().contains("not_permitted")&&res2.xml().contains("observed_empty")&&res2.xml().contains("storage_unavailable"),"empty vs unknown");
    ok(!v3.inspected.contains(denied.at())&&!res2.xml().contains("fixture:denied"),"permission first");
    System.out.println("PASS permission denial before inventory, observed empty distinct from unsupported storage");
    var v4=new View();var list=new ArrayList<Site>();
    for(int i=1;i<=6;i++){var s=stock(i);list.add(s);v4.add(s,List.of(new Stack("fixture:allowed",1)));}
    var r4=observe(ORIGIN,new Scope(8,list),v4);
    ok(r4.visibleStock()==3&&r4.evidenceLimited()==3&&v4.inspected.size()==3,"limit");
    try{new Scope(11,List.of(yes));throw new AssertionError("radius accepted");}catch(IllegalArgumentException good){}
    try{new Scope(8,List.of(yes,yes));throw new AssertionError("duplicate accepted");}catch(IllegalArgumentException good){}
    try{new Stack("\"/>rogue",1);throw new AssertionError("injection accepted");}catch(IllegalArgumentException good){}
    System.out.println("PASS per-kind/radius bounds, duplicate manifest cell and invalid registry string rejected");
  }
}
