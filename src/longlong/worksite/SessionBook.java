package longlong.worksite;

import longlong.learning.TrialMemory;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Server-thread only. Never keep a disconnected player, body or level alive. */
final class SessionBook {
    private record Binding(WeakReference<Object> body, WeakReference<Object> owner,
                           Observer.Settings settings, TrialMemory memory) {}

    private final Map<Object, Map<UUID, Binding>> worlds = new WeakHashMap<>();

    TrialMemory access(Object world, UUID id, Object body, Object owner,
                       Observer.Settings settings, boolean replay) {
        var companions = worlds.computeIfAbsent(world, ignored -> new HashMap<>());
        if (owner == null || settings == null || !settings.review() || replay
                || !settings.companions().contains(id)) {
            companions.remove(id);
            return null;
        }
        companions.entrySet().removeIf(e -> !settings.equals(e.getValue().settings()));
        var binding = companions.get(id);
        if (binding == null || binding.body().get() != body || binding.owner().get() != owner) {
            binding = new Binding(new WeakReference<>(body), new WeakReference<>(owner), settings, new TrialMemory());
            companions.put(id, binding);
        }
        return binding.memory();
    }

    void forget(Object world, UUID id) {
        var companions = worlds.get(world);
        if (companions != null) companions.remove(id);
    }
}
