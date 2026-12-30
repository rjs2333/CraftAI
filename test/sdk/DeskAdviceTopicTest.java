package longlong.worksite;

import static longlong.worksite.DeskAdvicePantry.Query;

/** The topic is echoed by activity(), so a rejected topic must not receive even a refusal packet. */
public final class DeskAdviceTopicTest {
    public static void main(String[] args) {
        for (var topic : new String[] {null, "", "new", "coach ", "machine|recipe", "machine\n",
                "leftovers:chest", "recipe:torch", "recipe:minecraft:", "recipe::stone", "recipe:Foo:bar",
                "recipe:pack:/path", "recipe:pack:../etc", "recipe:minecraft:torch|owner",
                "recipe:minecraft:torch\n", "recipe:pack:id /say hi", "recipe:minecraft:torch:23",
                "recipe:pack:12345678-aaaa-aaaa-aaaa-aaaaaaaaaaaa", "recipe:pack:" + "x".repeat(96),
                "plan:+1:pack:y", "plan:01:pack:y", "plan:0:pack:y", "plan:257:pack:y",
                "plan:999999999999:pack:y", "plan:１:pack:y", "plan:2:torch", "plan:12:pack:y\u200b",
                "recipe-name:", "recipe-name:海晶灯 ", "recipe-name:海晶灯1", "recipe-name:茶、茶",
                "recipe-name:" + "木".repeat(29), "recipe-name:火把\n", "plan-name:1:铁|石",
                "plan-name:0:火把", "plan-name:001:火把", "plan-name:256:火 把", "plan-name:257:火把",
                "recipe-name:12:火把", "recipe-name:火把/kill", "plan-name:12:minecraft:torch"}) {
            assert DeskAdvice.read(null, topic).isEmpty() : topic;
        }
        assert Query.parse("recipe:other_mod:parts/plate.basic").equals(
                new Query("other_mod:parts/plate.basic", false, 0));
        assert Query.parse("plan:1:12:torch").equals(new Query("12:torch", false, 1));
        assert Query.parse("plan:256:pack:" + "x".repeat(95)).count() == 256;
        assert Query.parse("recipe-name:海晶灯").equals(new Query("海晶灯", true, 0));
        assert Query.parse("plan-name:12:火把").equals(new Query("火把", true, 12));
        assert Query.parse("plan-name:256:" + "𠮷".repeat(28)).count() == 256;
        for (var topic : new String[]{"machine", "coach", "leftovers", "recipe:minecraft:torch",
                "plan:256:pack:thing", "recipe-name:海晶灯", "plan-name:12:火把"}) {
            var refusal = DeskAdvice.read(null, topic);
            assert refusal.contains("主人") && !refusal.contains("|") && refusal.length() <= 230 : refusal;
        }
        System.out.println("PASS DeskAdvice topics: explicit IDs, Han names, quantities, malformed and missing owner");
    }
}
