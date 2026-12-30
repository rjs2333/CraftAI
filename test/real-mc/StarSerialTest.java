package longlong.worksite;

import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Registry keys use the actual Minecraft parser, including its runtime network codecs. */
public final class StarSerialTest {
    private static final UUID WRITER = new UUID(7, 5);
    private static final String KEY = "book/" + WRITER + "/tide";
    private static final StarBook.Site HOME = new StarBook.Site("minecraft:overworld", 1L);

    static StarBook again(StarBook book) {
        var result = StarBook.load(book.save(new CompoundTag(), null), null);
        assert result.readable;
        return result;
    }

    static String edition(int n, String prefix) {
        var parts = new java.util.ArrayList<String>();
        for (int i = 1; i <= n; i++)
            parts.add("{\"title\":\"" + prefix + i + "\",\"body\":\"The tide\",\"goal\":\"dream\"}");
        return "{\"name\":\"tide\",\"title\":\"At sea\",\"scenes\":[" + String.join(",", parts) + "]}";
    }

    private static StarBook finish(StarBook b, int slot) {
        var id = KEY + "/" + slot;
        b.data.trip = null;
        b.data.resting.remove(id);
        b.data.history.add(new StarBook.Finish(++b.data.number, id, "", 3, HOME));
        StarSerial.advance(b.data, id);
        return again(b);
    }

    public static void main(String[] args) {
        var b = new StarBook();
        String shelf = b.shelf(WRITER);
        assert shelf.matches("oc[a-f0-9]{16}") && shelf.equals(again(b).shelf(WRITER));
        assert !shelf.equals(new StarBook().shelf(WRITER)) && !shelf.equals(b.shelf(new UUID(5, 7)));
        var one = KEY + "/1";
        var two = KEY + "/2";
        assert StarSerial.publish(b, WRITER, edition(1, "A")).equals("offered");
        assert StarSerial.publish(b, WRITER, edition(1, "A")).equals("on_page");
        b.data.trip = new StarBook.Trip(one, "eat", HOME, 0);
        assert StarSerial.publish(b, WRITER, edition(3, "B")).equals("updated");
        assert b.data.drafts.get(one).title().equals("A1");
        assert !b.data.drafts.containsKey(two);
        b.data.resting.put(one, b.data.trip);
        b.data.trip = null;
        b = again(b);
        assert StarSerial.publish(b, WRITER, edition(3, "C")).equals("updated");
        assert b.data.drafts.get(one).title().equals("A1");
        assert StarSerial.anotherHeld(b.data, two);
        assert b.data.resting.get(one).ending.equals("eat");
        assert StarSerial.publish(b, WRITER, edition(3, "X").replace("\"dream\"", "\"dream\",\"next\":[1]"))
                .equals("check_branches");
        assert b.data.serials.get(KEY).revision() == 3;
        for (int n = 1; n <= 3; n++) b = finish(b, n);
        assert b.data.serials.get(KEY).open().equals(List.of(4)) && b.data.drafts.size() == 3;
        assert StarSerial.publish(b, WRITER, edition(9, "D")).equals("updated");
        for (int n = 4; n <= 9; n++) {
            assert b.data.serials.get(KEY).open().equals(List.of(n));
            assert b.data.drafts.get(KEY + "/" + n).title().equals("D" + n);
            b = finish(b, n);
        }
        assert b.data.drafts.get(one).title().equals("A1");
        assert b.data.drafts.get(two).title().equals("C2");
        assert b.data.history.size() == 9;
        assert b.data.serials.get(KEY).open().equals(List.of(10));

        var fork = new StarBook();
        String source = """
                {"name":"tide","title":"潮水","scenes":[
                {"title":"开头","body":"海边","goal":"craft","target":"torch","next":[2,3,2]},
                {"title":"去海边","body":"第一次","goal":"visit","target":"the_nether","next":[]},
                {"title":"留在家","body":"点灯","goal":"station","target":"torch","next":[]}]}
                """;
        assert StarSerial.publish(fork, WRITER, source).equals("offered");
        assert fork.data.drafts.get(one).goal().matches("craft", "minecraft:torch");
        fork = finish(fork, 1);
        assert fork.data.serials.get(KEY).open().equals(List.of(2,3));
        assert fork.data.drafts.get(two).goal().target().equals("minecraft:the_nether");
        fork = finish(fork, 3);
        assert !fork.data.drafts.containsKey(two) && fork.data.serials.get(KEY).open().isEmpty();
        String next = """
                {"name":"tide","title":"潮水","append":true,"revision":1,"scenes":[
                {"title":"星材","body":"这就去找齐","goal":"materials"},
                {"title":"星火","body":"一起见证","goal":"star_forged"},
                {"title":"带回家","body":"带回家","goal":"carry_star"}]}
                """;
        assert StarSerial.publish(fork, WRITER, next).equals("updated");
        assert fork.data.serials.get(KEY).open().equals(List.of(4));
        assert StarSerial.publish(fork, WRITER, next).equals("revised");
        fork = finish(fork, 4);
        assert fork.data.drafts.get(KEY + "/5").goal().matches("star_forged", StarProgress.STAR_ITEM);
        assert fork.data.serials.get(KEY).scenes().size() == 6;
        assert !fork.data.drafts.containsKey(two);
        assert StarSerial.publish(fork, new UUID(8, 6), source).equals("offered");
        assert fork.data.serials.size() == 2;
        assert StarSerial.publish(fork, WRITER, source.replace("torch", "bad key!")).equals("check_goal");
        assert !StarBook.load(new CompoundTag(), null).readable;
        var invalid = new CompoundTag();
        invalid.putInt("format", 1);
        invalid.putByteArray("journal", "{\"serials\":null}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assert !StarBook.load(invalid, null).readable;
        System.out.println("PASS story serials: accepted, paused, offline, revised, continued through 9, branches, keys and authors");
    }
}
