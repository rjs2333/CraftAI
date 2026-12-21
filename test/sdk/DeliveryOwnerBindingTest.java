package longlong.worksite;

import com.google.gson.JsonParser;
import java.util.UUID;
import longlong.worksite.DeliveryOrderService.Order;

public final class DeliveryOwnerBindingTest {
    private static final UUID BODY = UUID.fromString("aaaaaaaa-aaaa-4aaa-aaaa-aaaaaaaaaaaa");
    private static final UUID OTHER = UUID.fromString("bbbbbbbb-bbbb-4bbb-bbbb-bbbbbbbbbbbb");
    private static final Policy.Cell CHEST = new Policy.Cell(12,64,-3);
    private static final String ITEM = "mekanism:dust_iron";
    private static final String POLICY = """
      {"isolated_fixture":true,"enabled":true,"owner":"11111111-1111-4111-8111-111111111111",
       "companions":["aaaaaaaa-aaaa-4aaa-aaaa-aaaaaaaaaaaa","bbbbbbbb-bbbb-4bbb-bbbb-bbbbbbbbbbbb"],
       "dimension":"minecraft:overworld","radius":10,
       "sites":[{"x":12,"y":64,"z":-3,"kind":"stock","block":"minecraft:chest"},
                {"x":14,"y":64,"z":-3,"kind":"station","block":"mekanism:enrichment_chamber"}]}
      """;
    private static final String LANE = """
      {"companion":"aaaaaaaa-aaaa-4aaa-aaaa-aaaaaaaaaaaa",
       "chest":[12,64,-3],"machine":[14,64,-3],"item":"mekanism:dust_iron","feed":"minecraft:iron_ore",
       "order_id":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","target":8}
      """;

    private static Observer.Settings settings(String lane) {
        var policy = JsonParser.parseString(POLICY).getAsJsonObject();
        if (lane != null) policy.add("delivery_lane", JsonParser.parseString(lane));
        return Observer.parse(policy.toString());
    }
    private static Order order(Policy.Cell chest,String item) { return new Order("a".repeat(64),chest,item,8); }

    public static void main(String[] args) {
        var allowed = settings(LANE).delivery();
        assert allowed != null && "minecraft:iron_ore".equals(allowed.feed());
        assert allowed.permits(BODY,order(CHEST,ITEM));
        assert !allowed.permits(OTHER,order(CHEST,ITEM));
        assert !allowed.permits(BODY,order(new Policy.Cell(13,64,-3),ITEM));
        assert !allowed.permits(BODY,order(CHEST,"minecraft:iron_ingot"));
        assert !allowed.permits(BODY,new Order("b".repeat(64),CHEST,ITEM,8));
        assert !allowed.permits(BODY,new Order("a".repeat(64),CHEST,ITEM,9));
        assert settings(null).delivery() == null;
        for (String malformed : new String[] {
                LANE.replace("[12,64,-3]", "[12.5,64,-3]"),
                LANE.replace("[14,64,-3]", "[15,64,-3]"),
                LANE.replace("aaaaaaaa-aaaa-4aaa-aaaa-aaaaaaaaaaaa","11111111-1111-4111-8111-111111111111"),
                LANE.replace(ITEM,"Iron dust"), LANE.replace("minecraft:iron_ore",""),
                LANE.replace("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","pending"),
                LANE.replace("\"target\":8","\"target\":8.5"), "null", "\"no\""
        }) {
            var base = settings(malformed);
            assert base != null && base.scope().approved().size() == 2 && base.delivery() == null;
        }
        var shelfPolicy=JsonParser.parseString(POLICY).getAsJsonObject();
        shelfPolicy.getAsJsonArray("sites").add(JsonParser.parseString(
                """
                {"x":13,"y":64,"z":-4,"kind":"stock","block":"minecraft:barrel"}
                """));
        var withShelf=JsonParser.parseString(LANE).getAsJsonObject();
        shelfPolicy.add("delivery_lane",withShelf);
        for (String candidate : new String[]{"[13,64,-4]","[12,64,-3]","[14,64,-3]","[99,64,0]","null"}) {
            withShelf.add("exhibit",JsonParser.parseString(candidate));
            var parsed=Observer.parse(shelfPolicy.toString()).delivery();
            assert parsed!=null;
            if (candidate.equals("[13,64,-4]"))assert parsed.exhibit().equals(new Policy.Cell(13,64,-4));
            else assert parsed.exhibit()==null;
        }
        assert DeliveryOwnerBinding.submit(null,order(CHEST,ITEM),null) == null;
        System.out.println("PASS owner delivery policy selection and unbound default; native lane requires the real owner");
    }
}
