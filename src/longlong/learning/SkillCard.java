package longlong.learning;

import java.util.Set;

/**
 * The entire public wire format. Each symbol is from a finite vocabulary, including the
 * environment and the test. A matching card is a hypothesis, never a capability or a receipt.
 */
public record SkillCard(String block, String task, String side, String mode, String environment) {
    private static final String FORMAT = "oc1";
    private static final String FURNACE = "minecraft:furnace";
    private static final String CHAMBER = "mekanism:enrichment_chamber";
    private static final String VANILLA = "mc1211";
    public static final String MEKANISM_14 = "mc1211mek10714";
    public static final String MEKANISM_19 = "mc1211mek10719";
    private static final Set<String> HORIZONTAL = Set.of("front", "back", "left", "right");
    private static final Set<String> INPUT = Set.of("input", "input_1", "input_2", "input_output");
    private static final Set<String> OUTPUT = Set.of("output", "output_1", "output_2", "input_output");

    public SkillCard {
        if (!supported(block, task, side, mode) || !compatible(block, environment))
            throw new IllegalArgumentException("Unsupported skill rule");
    }

    /** Preserve the original oc1 constructor for callers describing a 10.7.19 or vanilla rule. */
    public SkillCard(String block, String task, String side, String mode) {
        this(block, task, side, mode, FURNACE.equals(block) ? VANILLA : MEKANISM_19);
    }

    private static boolean compatible(String block, String environment) {
        return FURNACE.equals(block) ? VANILLA.equals(environment)
                : MEKANISM_14.equals(environment) || MEKANISM_19.equals(environment);
    }

    public static boolean supported(String block, String task, String side, String mode) {
        if (FURNACE.equals(block)) {
            return switch (task) {
                case "fuel" -> HORIZONTAL.contains(side) && mode.equals("fuel");
                case "input" -> side.equals("top") && mode.equals("ingredient");
                case "output" -> side.equals("bottom") && mode.equals("result");
                default -> false;
            };
        }
        return CHAMBER.equals(block) && (HORIZONTAL.contains(side) || side.equals("top") || side.equals("bottom"))
                && (task.equals("input") && INPUT.contains(mode) || task.equals("output") && OUTPUT.contains(mode));
    }

    public boolean smelting() { return task.equals("fuel"); }

    public String token() {
        return String.join(".", FORMAT, environment(), block.equals(FURNACE) ? "furnace" : "enrichment",
                task, side, mode, smelting() ? "stone200" : "port");
    }

    public enum Error { FORMAT, VERSION }
    public record Parsed(SkillCard card, Error error) {}

    public static Parsed parse(String value) {
        if (value == null || value.length() > 80 || !value.matches("[a-z0-9_.]+"))
            return new Parsed(null, Error.FORMAT);
        var s = value.split("\\.", -1);
        if (s.length != 7) return new Parsed(null, Error.FORMAT);
        var block = switch (s[2]) {
            case "furnace" -> FURNACE;
            case "enrichment" -> CHAMBER;
            default -> null;
        };
        if (!supported(block, s[3], s[4], s[5])) return new Parsed(null, Error.FORMAT);
        if (!FORMAT.equals(s[0]) || !compatible(block, s[1])) return new Parsed(null, Error.VERSION);
        var card = new SkillCard(block, s[3], s[4], s[5], s[1]);
        return card.token().equals(value) ? new Parsed(card, null) : new Parsed(null, Error.FORMAT);
    }
}
