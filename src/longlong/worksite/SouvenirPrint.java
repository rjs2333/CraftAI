package longlong.worksite;

import longlong.worksite.SouvenirDesign.Ticket;
import static longlong.worksite.SouvenirType.sign;
import static longlong.worksite.SouvenirType.small;

/** The native preview and PNG both read this completed impression, never a screenshot. */
public final class SouvenirPrint extends SouvenirCanvas {
    public static final int WIDTH = 248, HEIGHT = 128, SCALE = 6;
    private static final int INK = 0x36203a, PAPER = 0xffe7b4, FOIL = 0xd19248;
    private static final int STUB = 211;
    private final int wax;

    public SouvenirPrint(Ticket ticket, SouvenirDesign design) {
        super(WIDTH, HEIGHT);
        wax = switch (design.palette()) {
            case APRICOT -> 0xb33831;
            case MIDNIGHT -> 0x225575;
            case ROSE -> 0x96365f;
        };
        frame();
        var view = new SouvenirLandscape(design.palette(), ticket.opening());
        for (int y = 0; y < view.height; y++) {
            System.arraycopy(view.pixels, y * view.width, pixels, (y + 7) * WIDTH + 7, view.width);
        }
        inscription(design.name(), design.note());
        small(this, "OURSCRAFT", STUB, 9, wax);
        sparkle(187, 11, 1, FOIL);
        sparkle(235, 11, 1, FOIL);
        sign(this, ticket.opening() ? "开张那天" : "归家灯火", STUB, 20, INK);
        seal(design);
        figures(ticket);
    }

    public int argb(int x, int y) { return pixels[y * WIDTH + x]; }

    private void frame() {
        box(0, 0, WIDTH, HEIGHT, INK);
        box(1, 1, WIDTH - 2, HEIGHT - 2, FOIL);
        box(2, 2, WIDTH - 4, HEIGHT - 4, PAPER);
        box(4, 4, 168, 120, FOIL);
        box(5, 5, 166, 118, PAPER);
        box(6, 6, 164, 100, INK);
        box(179, 4, 65, 120, FOIL);
        box(180, 5, 63, 118, PAPER);
        for (int y = 0; y < HEIGHT; y++) {
            int edge = Math.min(y, HEIGHT - 1 - y);
            int cut = Math.max(0, 6 - edge);
            int notch = Math.abs(y - 63);
            if (notch < 6) cut = 6 - notch / 2;
            for (int x = 0; x < cut; x++) {
                pixels[y * WIDTH + x] = pixels[y * WIDTH + WIDTH - 1 - x] = 0;
            }
            if (edge < 5) {
                for (int x = 175 - 4 + edge; x <= 175 + 4 - edge; x++) pixels[y * WIDTH + x] = 0;
            } else if (y % 6 < 3) dot(175, y, 0xa56e43);
        }
    }

    private void inscription(String name, String note) {
        boolean pair = !name.isEmpty() && !note.isEmpty();
        sign(this, name, pair ? 54 : 88, 109, INK);
        sign(this, note, pair ? 122 : 88, 109, wax);
        if (pair || name.isEmpty() && note.isEmpty()) sparkle(88, 114, 2, FOIL);
        for (int i = 0; i < 2; i++) {
            int x = i == 0 ? 16 : 159;
            sparkle(x, 114, 2, wax);
            for (int j = 0; j < 4; j++) {
                dot(x - 4 + j, 114 - j, FOIL);
                dot(x + 4 - j, 114 + j, FOIL);
            }
            int w = pair ? 5 : 34;
            box(i == 0 ? 21 : 155 - w, 114, w, 1, FOIL);
        }
    }

    private void seal(SouvenirDesign design) {
        for (int s : new int[]{-1, 1}) {
            for (int i = 0; i < 23; i++) {
                int x = STUB + s * (9 + i / 3);
                box(x - 4, 61 + i, 9, 1, mix(INK, wax, .75));
                box(x - 3, 61 + i, 7, 1, wax);
                dot(x - s * 2, 61 + i, FOIL);
                if (i > 18) box(x - i + 19, 61 + i, 2 * (i - 19) + 1, 1, PAPER);
            }
        }
        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8;
            int x = STUB + (int) Math.round(18 * Math.cos(a));
            int y = 56 + (int) Math.round(18 * Math.sin(a));
            oval(x, y, 4, 4, mix(INK, wax, .6));
            oval(x, y, 3, 3, wax);
        }
        oval(STUB, 56, 19, 19, wax);
        oval(STUB, 56, 18, 18, FOIL);
        oval(STUB, 56, 17, 17, wax);
        oval(STUB, 56, 14, 14, mix(INK, wax, .66));
        oval(STUB, 56, 13, 13, wax);
        for (int i = 0; i < 12; i++) {
            double a = i * Math.PI / 6;
            sparkle(STUB + (int) Math.round(16 * Math.cos(a)), 56 + (int) Math.round(16 * Math.sin(a)),
                    i % 3 == 0 ? 1 : 0, PAPER);
        }
        for (int y = 0; y < 11; y++) {
            for (int x = 0; x < 11; x++) {
                if (design.ink(x, y)) box(STUB - 10 + 2 * x, 46 + 2 * y, 2, 2, 0xffe59d);
            }
        }
    }

    private void figures(Ticket ticket) {
        String day = "DAY " + ticket.day();
        if (day.length() <= 15) small(this, day, STUB, 91, INK);
        else {
            small(this, day.substring(0, 13), STUB, 87, INK);
            small(this, day.substring(13), STUB, 94, INK);
        }
        box(186, 101, 51, 1, FOIL);
        if (ticket.opening()) {
            // Generic parcel → faceted gem; no in-game textures or item/provider strings.
            boolean wide = ticket.count() > 99 || ticket.emeralds() > 99;
            int y = wide ? 104 : 107;
            box(187, y, 9, 9, INK);
            box(188, y + 1, 7, 7, FOIL);
            box(191, y + 1, 1, 7, INK);
            box(188, y + 3, 7, 1, INK);
            small(this, "x" + ticket.count(), wide ? 219 : 202, y + 2, INK);
            if (!wide) {
                line(211, 111, 216, 111, wax);
                line(214, 109, 216, 111, wax);
                line(214, 113, 216, 111, wax);
            }
            int gx = wide ? 191 : 224, gy = wide ? 118 : 111;
            oval(gx, gy, 4, wide ? 4 : 5, 0x114b45);
            oval(gx, gy, 3, wide ? 3 : 4, 0x24ab78);
            box(gx - 1, gy - 3, 2, 5, 0x89f3a3);
            box(gx - 2, gy - 2, 2, 1, 0xffffff);
            small(this, Integer.toString(ticket.emeralds()), wide ? 219 : 234, gy - 2, INK);
        } else {
            for (int x = 194; x <= 214; x += 10) {
                box(x - 1, 106, 3, 11, INK);
                box(x - 3, 108, 7, 7, INK);
                box(x - 2, 109, 5, 5, 0xf98937);
                box(x - 1, 109, 3, 4, 0xffef92);
            }
            for (int y = 111; y < 114; y++) {
                line(222, y, 225, y + 3, wax);
                line(225, y + 3, 232, y - 4, wax);
            }
        }
    }
}
