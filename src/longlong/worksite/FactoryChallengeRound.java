package longlong.worksite;

import java.util.Locale;

/** One timed attempt. Only the server-side station adapter supplies observations. */
final class FactoryChallengeRound {
    enum Subject {
        STOCK(2400, 5, "半箱补货", "普通单箱放6块圆石"),
        SPRINT(900, 1, "石头冲刺", "冷的普通熔炉放3块圆石，先不放燃料"),
        JAM(2400, 1, "玻璃堵口", "普通熔炉烧1块玻璃，留在出料格，进料格清空"),
        POWER(4800, 5, "断电重启", "让标准富集室开始处理铁矿石"),
        ENERGY(2400, 5, "一炉能耗", "给空的标准富集室预充电，再切断外部供电");

        final int limit, interval;
        final String title, setup;

        Subject(int limit, int interval, String title, String setup) {
            this.limit = limit;
            this.interval = interval;
            this.title = title;
            this.setup = setup;
        }

        String key() { return name().toLowerCase(Locale.ROOT); }
        boolean electric() { return this == POWER || this == ENERGY; }
        Subject next(boolean electric) {
            return switch (this) {
                case STOCK -> SPRINT;
                case SPRINT -> JAM;
                case JAM -> electric ? POWER : STOCK;
                case POWER -> electric ? ENERGY : STOCK;
                case ENERGY -> STOCK;
            };
        }
    }

    enum Step {
        TAKE("取到只剩3块圆石，保持1秒"),
        REFILL("已见缺货，把圆石补回6块"),
        BLOCK("保留玻璃，放1块圆石，确保有火或煤，保持1秒"),
        CLEAR("已见堵塞，只取走玻璃，熄火就补煤"),
        LIGHT("放1块煤点火，别动原料和成品"),
        COOK("加工中，等我报成绩再取货"),
        WARM("保持供电，等进度开始推进"),
        CUT("已见运行，亲手停供，等储能不足并停机1秒"),
        RESTART("已见缺电停机，恢复供电，等进度重新推进"),
        FEED("保持断开外电，放1块铁矿石"),
        METER("正在核对储能和进度，别供电或取货"),
        DONE("已通过"), INVALID("证据中断，请重新开始");

        final String hint;
        Step(String hint) { this.hint = hint; }
        String key() { return name().toLowerCase(Locale.ROOT); }
    }

    // Negative counts are incompatible stacks. The glass is the old, obstructing output.
    record Furnace(int cobble, int stone, boolean glass, boolean lit, boolean coal,
                   boolean emptyFuel, int progress, int used) {}
    record Chamber(int ore, int dust, int progress, int required, long stored, long rate) {}

    final Subject subject;
    final long start;
    Step step;
    private long last, since = -1;
    private int uses, cook;
    private Chamber initial, previous;
    int stock;
    int made;
    long energy;

    FactoryChallengeRound(Subject subject, long start) {
        this.subject = subject;
        this.start = last = start;
    }

    boolean expired(long now) { return now < last || now - start > subject.limit; }
    int secondsLeft(long now) { return (int)((subject.limit - (now - start) + 19) / 20); }
    boolean due(long now) { return now - last >= subject.interval; }
    int progress() { return cook; }
    Chamber reading() { return previous; }

    // Do not bridge missing ticks or re-use a reading to satisfy a hold time.
    private boolean accept(long now) {
        if (step == Step.INVALID || step == Step.DONE) return false;
        if (expired(now) || (step == null ? now != start : now - last != subject.interval)) {
            step = Step.INVALID;
            return false;
        }
        last = now;
        return true;
    }

    private boolean held(boolean condition) {
        if (!condition) since = -1;
        else if (since < 0) since = last;
        return since >= 0 && last - since >= 20;
    }

    void stock(long now, int count) {
        if (!accept(now)) return;
        stock = count;
        if (count < 0) step = Step.INVALID;
        else if (step == null) step = count == 6 ? Step.TAKE : Step.INVALID;
        else if (step == Step.TAKE && held(count == 3)) step = Step.REFILL;
        else if (step == Step.REFILL && count == 6) step = Step.DONE;
    }

    void furnace(long now, Furnace f) {
        if (!accept(now)) return;
        if (f.used < 0 || f.cobble < 0 || f.stone < 0 || f.progress < 0 || f.progress >= 200) {
            step = Step.INVALID;
            return;
        }
        if (step == null) {
            uses = f.used;
            if (f.stone != 0 || f.progress != 0) step = Step.INVALID;
            else if (subject == Subject.JAM) step = f.glass && f.cobble == 0 ? Step.BLOCK : Step.INVALID;
            else step = !f.glass && !f.lit && f.emptyFuel && f.cobble == 3 ? Step.LIGHT : Step.INVALID;
            return;
        }
        if (step == Step.BLOCK) {
            if (!f.glass || f.progress != 0 || f.cobble > 1) step = Step.INVALID;
            else if (held(f.cobble == 1 && (f.lit || f.coal))) step = Step.CLEAR;
            return;
        }
        if (step == Step.CLEAR) {
            if (f.cobble != 1 || f.stone != 0) { step = Step.INVALID; return; }
            if (f.glass) return;
            // Taking the glass can pay out XP and clear the furnace's previous recipe counts.
            uses = f.used;
            step = Step.LIGHT;
        }
        int goal = subject == Subject.JAM ? 1 : 3;
        boolean finished = cook == 199;
        int expected = made + (finished ? 1 : 0);
        if (f.glass || f.cobble != goal - expected || f.stone != expected
                || (long) f.used != (long) uses + expected) {
            step = Step.INVALID;
            return;
        }
        if (step == Step.LIGHT && f.progress == 0) return;
        if (!f.lit || f.progress != (finished ? 0 : cook + 1)) {
            step = Step.INVALID;
            return;
        }
        cook = f.progress;
        made = expected;
        step = made == goal ? Step.DONE : Step.COOK;
    }

    void chamber(long now, Chamber c) {
        if (!accept(now)) return;
        if (c.ore < 0 || c.dust < 0 || c.stored < 0 || c.rate <= 0 || c.required <= subject.interval
                || c.progress < 0 || c.progress >= c.required || c.rate > Long.MAX_VALUE / c.required
                || initial != null && (c.rate != initial.rate || c.required != initial.required)) {
            step = Step.INVALID;
            return;
        }
        if (initial == null) {
            initial = c;
            if (subject == Subject.POWER) {
                step = c.ore > 0 && c.stored >= c.rate && c.progress > 0 ? Step.WARM : Step.INVALID;
            } else {
                step = c.ore == 0 && c.dust == 0 && c.progress == 0 && c.stored >= c.rate * c.required
                        ? Step.FEED : Step.INVALID;
            }
        } else if (subject == Subject.POWER) power(c);
        else meter(c);
        previous = c;
    }

    private void power(Chamber c) {
        if (c.ore == 0) { step = Step.INVALID; return; }
        boolean powered = c.stored >= c.rate;
        boolean sameBatch = c.ore == previous.ore && c.dust == previous.dust;
        boolean rolled = c.ore == previous.ore - 1 && c.dust == previous.dust + 2
                && c.required - previous.progress + c.progress <= subject.interval;
        if (!sameBatch && !rolled) { step = Step.INVALID; return; }
        boolean moving = sameBatch && c.progress > previous.progress
                && c.progress - previous.progress <= subject.interval;
        if (step == Step.WARM) {
            if (powered && moving) step = Step.CUT;
        } else if (step == Step.CUT) {
            if (held(!powered && sameBatch && c.progress == previous.progress)) step = Step.RESTART;
        } else if (powered && moving) step = Step.DONE;
    }

    private void meter(Chamber c) {
        // A single isolated batch. Net storage must agree with every observed advance,
        // including the completion boundary. A nominal rate alone is never a score.
        boolean complete = c.ore == 0 && c.dust == 2 && c.progress == 0;
        int advance = (complete ? c.required : c.progress) - previous.progress;
        if (advance < 0 || advance > subject.interval || c.stored != previous.stored - c.rate * advance) {
            step = Step.INVALID;
        } else if (step == Step.FEED && c.progress == 0 && c.dust == 0 && c.ore <= 1) {
            return;
        } else if (complete && step == Step.METER) {
            made = 2;
            energy = initial.stored - c.stored;
            step = Step.DONE;
        } else if (c.ore == 1 && c.dust == 0 && c.progress > 0
                && (step == Step.FEED || advance == subject.interval)) {
            step = Step.METER;
        } else step = Step.INVALID;
    }
}
