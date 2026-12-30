package longlong.worksite;

import com.google.gson.Gson;
import com.google.gson.JsonParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

/** A companion's live collection. Stable slots protect accepted pages when the following scenes change. */
final class StarSerial {
    private StarSerial() {}
    private static final Gson JSON = new Gson();
    private record Submission(String name, String title, List<Spec> scenes, boolean append, Integer revision) {}
    private record Spec(String title, String body, String goal, String target, Integer count, List<Integer> next) {}
    record Scene(String title, String body, StarDeck.Goal goal, List<Integer> next) {}
    record Edition(UUID author, String title, List<Scene> scenes, List<Integer> open, int revision) {}

    static String publish(StarBook b, UUID author, String json) {
        try {
            var source = JSON.fromJson(json, Submission.class);
            if (source == null || !text(source.name) || !source.name.matches("[a-z][a-z0-9_-]{0,39}")
                    || !text(source.title) || source.scenes == null || source.scenes.isEmpty()) return "check_theme";
            String id = "book/" + author + "/" + source.name;
            var current = b.data.serials.get(id);
            if (source.revision != null && source.revision != (current == null ? 0 : current.revision)) return "revised";
            var scenes = new ArrayList<Scene>();
            if (source.append && current != null) scenes.addAll(current.scenes);
            int previous = scenes.size();
            int last = previous + source.scenes.size();
            for (var scene : source.scenes) {
                if (scene == null || !text(scene.title) || !text(scene.body) || !text(scene.goal)) return "missing_text";
                String target = StarStudio.target(scene.goal, scene.target);
                int count = scene.count == null ? 1 : scene.count;
                if (!StarStudio.validGoal(scene.goal, target, count)) return "check_goal";
                int slot = scenes.size() + 1;
                var branches = scene.next == null ? List.of(slot + 1) : scene.next;
                if (branches.stream().anyMatch(n -> n == null || n <= slot || n > last + 1))
                    return "check_branches";
                scenes.add(new Scene(scene.title, scene.body, new StarDeck.Goal(scene.goal, target, count),
                        List.copyOf(new LinkedHashSet<>(branches))));
            }
            var open = current == null ? List.of(1) : current.open;
            if (previous > 0 && open.isEmpty()) open = List.of(previous + 1);
            if (current != null && current.scenes.equals(scenes) && current.title.equals(source.title)) return "on_page";
            var edition = new Edition(author, source.title, List.copyOf(scenes), open,
                    current == null ? 1 : current.revision + 1);
            b.data.serials.put(id, edition);
            refresh(b.data, id, edition);
            b.changed();
            return current == null ? "offered" : "updated";
        } catch (JsonParseException invalid) { return "check_json"; }
    }

    private static boolean text(String s) { return s != null && !s.isBlank(); }

    static String collection(String id) {
        return id.startsWith("book/") ? id.substring(0, id.lastIndexOf('/')) : "";
    }

    static boolean anotherHeld(StarBook.Data d, String id) {
        String key = collection(id);
        return !key.isEmpty() && (d.trip != null && key.equals(collection(d.trip.id))
                || d.resting.keySet().stream().anyMatch(k -> key.equals(collection(k))));
    }

    static void advance(StarBook.Data d, String done) {
        String id = collection(done);
        var edition = d.serials.get(id);
        if (edition == null) return;
        int slot = Integer.parseInt(done.substring(done.lastIndexOf('/') + 1));
        var next = slot > edition.scenes.size() ? List.of(slot + 1) : edition.scenes.get(slot - 1).next;
        var updated = new Edition(edition.author, edition.title, edition.scenes, next, edition.revision);
        d.serials.put(id, updated);
        for (int old : edition.open) if (old != slot) d.drafts.remove(id + "/" + old);
        refresh(d, id, updated);
    }

    private static void refresh(StarBook.Data data, String id, Edition edition) {
        for (int n : edition.open) {
            String key = id + "/" + n;
            if (data.trip != null && data.trip.id.equals(key) || data.resting.containsKey(key)) continue;
            if (n > edition.scenes.size()) {
                data.drafts.remove(key);
                continue;
            }
            var scene = edition.scenes.get(n - 1);
            data.drafts.put(key, new StarBook.Draft(key, scene.title, scene.body, scene.goal, edition.author));
        }
        data.hand = List.of();
    }
}
