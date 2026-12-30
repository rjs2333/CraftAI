package longlong.worksite;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Items;

/** Local form state. Search text never enters a route, and invalid quantities stay visible for correction. */
public final class JournalPickerDraft {
    public enum Mode { RECIPE, BAG, PLAN, CHEST, QUOTE, STALL }
    public static final int SLOTS = Pantry.MAX_TARGETS;
    // The journal accepts up to 1024 characters including the longer of the two fixed prefixes.
    private static final String DIAGRAM = "pantry recipe ";
    public static final int MAX_RECIPE_ID = 1024 - DIAGRAM.length();
    private final LinkedHashMap<ResourceLocation, String> goals = new LinkedHashMap<>();
    private final Mode mode;
    private ResourceLocation selected;

    public JournalPickerDraft(String mode) {
        this.mode = Mode.valueOf(mode.toUpperCase(Locale.ROOT));
    }

    public Mode mode() { return mode; }
    public boolean multiple() { return mode == Mode.PLAN || mode == Mode.CHEST; }
    public int limit() {
        return switch (mode) {
            case RECIPE, STALL -> 1;
            case BAG -> 36_000_000;
            case PLAN, CHEST -> SLOTS * Pantry.MAX_COUNT;
            case QUOTE -> Checkup.MAX_QUOTE;
        };
    }

    public ResourceLocation selected() { return selected; }
    public List<ResourceLocation> items() { return List.copyOf(goals.keySet()); }
    public boolean contains(ResourceLocation id) { return goals.containsKey(id); }
    public String number() { return goals.getOrDefault(selected, ""); }

    public static boolean stallItem(ResourceLocation id) {
        return Policy.registryId(id.toString()) && BuiltInRegistries.ITEM.getOptional(id).orElse(Items.AIR) != Items.AIR;
    }

    public boolean select(ResourceLocation id) {
        if (mode == Mode.STALL && !stallItem(id)) return false;
        if (!goals.containsKey(id)) {
            if (multiple() && rows() >= SLOTS) return false;
            if (!multiple()) goals.clear();
            goals.put(id, "1");
        }
        selected = id;
        return true;
    }

    public void remove() {
        goals.remove(selected);
        selected = goals.isEmpty() ? null : goals.lastEntry().getKey();
    }

    public void clear() {
        goals.clear();
        selected = null;
    }

    public void number(String value) {
        if (selected != null && mode != Mode.RECIPE && mode != Mode.STALL) goals.put(selected, value);
    }

    /** Zero is an incomplete input, not a request for zero items. */
    public int amount(ResourceLocation id) {
        try {
            int count = Integer.parseInt(goals.getOrDefault(id, ""));
            return count >= 1 && count <= limit() ? count : 0;
        } catch (NumberFormatException invalid) {
            return 0;
        }
    }

    private int rowsFor(ResourceLocation id) {
        // A temporarily blank quantity still reserves the item's editable row.
        return Math.max(1, Math.ceilDiv(amount(id), Pantry.MAX_COUNT));
    }

    public int rows() {
        int used = 0;
        for (var id : goals.keySet()) used += rowsFor(id);
        return used;
    }

    /** The other products keep their rows, even when the active quantity is being edited. */
    public int capacity() {
        if (!multiple()) return limit();
        int free = SLOTS;
        for (var id : goals.keySet()) if (!id.equals(selected)) free -= rowsFor(id);
        return Math.max(0, free) * Pantry.MAX_COUNT;
    }

    public boolean invalid() {
        return multiple() && rows() > SLOTS || goals.keySet().stream().anyMatch(id -> amount(id) == 0);
    }

    public void adjust(int delta) {
        int max = delta > 0 ? capacity() : limit();
        if (max > 0) number(Integer.toString(Math.clamp((long) amount(selected) + delta, 1, max)));
    }

    /** Require the whole field to be a canonical namespace:path. Never read a command prefix or suffix. */
    public static ResourceLocation recipeId(String input) {
        if (input.isEmpty() || input.length() > MAX_RECIPE_ID) return null;
        var id = ResourceLocation.tryParse(input);
        return id != null && !id.getPath().isEmpty() && id.toString().equals(input) ? id : null;
    }

    public String summary(JournalPicker.Choice choice) {
        return mode == Mode.RECIPE && choice != null && choice.product().equals(selected)
                ? "recipe " + choice.recipe() : null;
    }

    /** Null means that the action cannot be submitted. All route words are fixed by the mode. */
    public String route(JournalPicker.Choice choice) {
        if (selected == null || invalid()) return null;
        return switch (mode) {
            case RECIPE -> choice != null && selected.equals(choice.product()) ? DIAGRAM + choice.recipe() : null;
            case STALL -> "shop open " + selected + " 3";
            case BAG -> "bag " + selected + " " + amount(selected);
            case QUOTE -> "checkup quote " + selected + " " + amount(selected);
            case PLAN, CHEST -> plan();
        };
    }

    private String plan() {
        var path = new StringBuilder(mode == Mode.CHEST ? "pantry chest plan" : "pantry plan");
        // Pantry merges repeated IDs. Keep one editable total, but honour the existing per-row parser bound.
        for (var id : goals.keySet()) {
            for (int left = amount(id); left > 0; left -= Pantry.MAX_COUNT)
                path.append(' ').append(id).append(' ').append(Math.min(left, Pantry.MAX_COUNT));
        }
        return path.toString();
    }

    /** Search translated names and registry paths locally. Ordered gaps allow 橡牌 to find 橡木告示牌. */
    public static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replace(" ", "").replace("　", "").replace("_", "");
    }

    public static boolean matches(String normalized, String needle) {
        int matched = 0;
        for (int i = 0; i < normalized.length() && matched < needle.length(); i++) {
            if (normalized.charAt(i) == needle.charAt(matched)) matched++;
        }
        return matched == needle.length();
    }
}
