package longlong.worksite;

/** A screen-local draft. The print accepts only numbers, our own lettering and an 11×11 ink mask. */
public final class SouvenirDesign {
    public enum Palette { APRICOT, MIDNIGHT, ROSE }
    public enum Motif {
        FISH(0x000, 0x030, 0x078, 0x4fc, 0x6fa, 0x7ff, 0x6fe, 0x4fc, 0x078, 0x030, 0x000),
        HEART(0x000, 0x000, 0x18c, 0x3de, 0x3fe, 0x3fe, 0x1fc, 0x0f8, 0x070, 0x020, 0x000),
        STAR(0x020, 0x020, 0x070, 0x070, 0x1fc, 0x7ff, 0x1fc, 0x070, 0x070, 0x020, 0x020),
        CLEAR(new int[11]);

        private final int[] rows;
        Motif(int... rows) { this.rows = rows; }
    }

    /** Both sources have a game day. Only a sale has proceeds. */
    public record Ticket(long day, int count, int emeralds) {
        public boolean opening() { return emeralds > 0; }
    }

    private static final String FIRST = "月星山云花海";
    private static final String SECOND = "光灯雨鱼火风";
    private static final String[] SHOPS = {"小铺", "小屋", "茶店", ""};
    private static final String[] NOTES = {"好事常来", "一路有光", "等你回家", ""};
    private int first, second, shop, note;
    private Palette palette;
    private int[] stamp = Motif.FISH.rows.clone();

    public SouvenirDesign(boolean opening) {
        palette = opening ? Palette.APRICOT : Palette.MIDNIGHT;
        if (!opening) {
            first = 1;
            second = 4;
            shop = 1;
            note = 2;
        }
    }

    public String prefix() { return FIRST.substring(first, first + 1); }
    public String middle() { return SECOND.substring(second, second + 1); }
    public String suffix() { return SHOPS[shop]; }
    public String name() { return suffix().isEmpty() ? "" : prefix() + middle() + suffix(); }
    public String note() { return NOTES[note]; }
    public Palette palette() { return palette; }
    public void nextFirst() { first = (first + 1) % FIRST.length(); }
    public void nextSecond() { second = (second + 1) % SECOND.length(); }
    public void nextShop() { shop = (shop + 1) % SHOPS.length; }
    public void nextNote() { note = (note + 1) % NOTES.length; }
    public void nextPalette() { palette = Palette.values()[(palette.ordinal() + 1) % Palette.values().length]; }
    public void carve(Motif motif) { stamp = motif.rows.clone(); }
    public boolean ink(int x, int y) { return (stamp[y] & (1 << (10 - x))) != 0; }
    public void toggle(int x, int y) { stamp[y] ^= 1 << (10 - x); }
}
