package longlong.worksite;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import static longlong.worksite.BuildRelayPlan.*;

/** One live opt-in. No preview, ticket or undo permission survives the session. */
final class BuildRelayGame {
    interface View {
        boolean free(Cell cell);
        boolean same(Cell cell, Paint paint);
    }

    interface Board extends View {
        boolean place(Cell cell, Paint paint);
        boolean erase(Cell cell, Paint paint);
    }

    static final int MAX_ROUNDS = 6;
    enum Preview { PREVIEW, AGAIN, SIMPLE }
    enum Result { PLACED, PARTIAL, CONFLICT, EXPIRED, PREVIEW_ONLY, BUSY }
    // mine: opening blocks; placed/undone: partner activity; followed: owner-built from the plan.
    record Turn(int mine, Idea idea, int placed, int undone, int followed) {}
    record Work(String title, Mode mode, String goal, Idea guess, List<Turn> turns) {}
    record Removal(int removed, int skipped) {}

    final Mode mode;
    final boolean creative;
    private final String goal;
    private final Idea brief;
    private final Set<Cell> used = new HashSet<>();
    private final Map<Cell, Paint> hand = new LinkedHashMap<>();
    private final Map<Cell, Paint> undoHand = new LinkedHashMap<>();
    private final Map<Cell, Paint> undo = new LinkedHashMap<>();
    private final Set<Cell> matched = new HashSet<>();
    private final List<Turn> turns = new ArrayList<>();
    private Idea firstGuess;
    private Draft draft, first, remaining;
    private int ticket, variant;
    private boolean busy, canUndo;

    BuildRelayGame(Mode mode, String goal, Idea brief, boolean creative) {
        this.mode = mode;
        this.goal = goal;
        this.brief = brief;
        this.creative = creative;
    }

    int rounds() { return turns.size(); }
    int mine() { return hand.size(); }
    boolean busy() { return busy; }
    boolean canUndo() { return canUndo && draft == null && !busy; }
    boolean full() { return rounds() == MAX_ROUNDS; }
    Draft draft() { return draft; }
    boolean following() { return remaining != null; }
    Draft outline() { return following() ? remaining : draft; }
    int ticket() { return ticket; }
    Turn last() { return turns.getLast(); }

    // Only the owner's opening and the reviewed design, never a scan of neighbouring creations.
    BlueprintPlan sketch() {
        if (draft == null || busy) return null;
        var blocks = new LinkedHashMap<>(hand);
        blocks.putAll(draft.blocks());
        return BlueprintPlan.fromRelay(blocks);
    }

    /** Only a witnessed owner placement into air supplies paint. Every other edit retires the cell,
     * even if the replacement would have exactly the same block state. */
    boolean edit(Cell cell, Paint paint) {
        if (!cell.inside()) return false;
        boolean fresh = used.add(cell);
        undo.remove(cell);
        undoHand.remove(cell);
        boolean changed = hand.remove(cell) != null;
        if (busy) return false;
        if (following()) {
            if (changed || cell.equals(draft.joint())) {
                expire();
                return false;
            }
            var expected = draft.blocks().get(cell);
            if (expected == null) return false; // Out-of-plan blocks are not another opening move.
            // A corrected target may be placed again, but only a witnessed new placement earns credit.
            boolean updated = paint == expected ? matched.add(cell) : matched.remove(cell);
            if (updated) remaining = draft.without(matched);
            return paint != null;
        }
        boolean accepted = fresh && paint != null && !full() && hand.size() < LIMIT - 1;
        if (accepted) hand.put(cell, paint);
        if (changed || accepted || draft != null && (draft.blocks().containsKey(cell) || cell.equals(draft.joint())))
            expire();
        return accepted;
    }

    // Commands and piston changes need not raise a player break/place event. Retire the
    // claim as soon as a notification exposes a mismatch, even before the next audit.
    void observed(Cell cell, Paint current) {
        if (following() && cell.equals(draft.joint()) && current != first.blocks().get(cell)) {
            expire();
            return;
        }
        if (following() && draft.blocks().containsKey(cell)) {
            if (current != draft.blocks().get(cell)) edit(cell, null);
            return; // A matching world notification alone is never evidence of who built it.
        }
        var expected = hand.get(cell);
        if (expected == null) expected = undo.get(cell);
        if (expected == null) expected = undoHand.get(cell);
        if (expected != null && current != expected || draft != null && draft.blocks().containsKey(cell))
            edit(cell, null);
    }

    void audit(View board) {
        if (busy) return;
        if (hand.entrySet().removeIf(e -> !board.same(e.getKey(), e.getValue()))
                || draft != null && !attached(board, draft)) expire();
        if (following() && matched.removeIf(c -> !board.same(c, draft.blocks().get(c))))
            remaining = draft.without(matched);
        undo.entrySet().removeIf(e -> !board.same(e.getKey(), e.getValue()));
        undoHand.entrySet().removeIf(e -> !board.same(e.getKey(), e.getValue()));
    }

    void expire() {
        draft = null;
        remaining = null;
        matched.clear();
    }

    private boolean attached(View board, Draft plan) {
        return plan.joint() == null || board.same(plan.joint(), first.blocks().get(plan.joint()));
    }

    void pass() {
        if (busy) return;
        expire();
        variant = 0;
        hand.clear();
    }

    Draft preview(View board, Preview choice, int code) {
        if (busy || full() || following() || creative && choice == Preview.SIMPLE) return null;
        audit(board);
        if (hand.isEmpty()) return null;
        if (choice == Preview.AGAIN) variant = (variant + 1) % 4;
        var next = BuildRelayPlan.draw(hand, mode, brief, variant, first,
                c -> !used.contains(c) && board.free(c), board::same);
        if (choice == Preview.SIMPLE) next = next.timber();
        draft = next.blocks().isEmpty() ? null : next;
        if (draft != null && firstGuess == null) firstGuess = draft.idea();
        ticket = code;
        return draft;
    }

    private boolean ready(View board, Draft plan) {
        return attached(board, plan) && hand.entrySet().stream().allMatch(e -> board.same(e.getKey(), e.getValue()))
                && plan.blocks().keySet().stream().allMatch(c -> !used.contains(c) && board.free(c));
    }

    boolean follow(View board, int code) {
        if (creative || busy || draft == null || following() || code != ticket) return false;
        if (!ready(board, draft)) {
            expire();
            return false;
        }
        remaining = draft;
        return true;
    }

    boolean check(View board, int code) {
        if (creative || busy || !following() || code != ticket) return false;
        audit(board);
        if (!following() || !remaining.blocks().isEmpty()) return false;
        if (turns.isEmpty()) first = draft;
        turns.add(new Turn(mine(), draft.idea(), 0, 0, matched.size()));
        pass();
        return true;
    }

    Result confirm(Board board, int code) {
        if (busy) return Result.BUSY;
        if (!creative) return Result.PREVIEW_ONLY;
        if (draft == null || code != ticket) return Result.EXPIRED;
        var plan = draft;
        expire(); // Consume before any event can re-enter this command.
        busy = true;
        try {
            if (!ready(board, plan)) return Result.CONFLICT;
            int seeds = mine(), placed = 0;
            for (var e : plan.blocks().entrySet()) {
                var cell = e.getKey();
                if (mine() != seeds || used.contains(cell) || !board.free(cell)
                        || !board.place(cell, e.getValue())) break;
                if (placed == 0) {
                    undo.clear();
                    undoHand.clear();
                    undoHand.putAll(hand);
                    canUndo = true;
                }
                placed++;
                // Grant undo immediately so a later placement's event handler can revoke
                // an earlier cell. Never re-grant a claim after an intervening edit.
                if (used.add(cell)) undo.put(cell, e.getValue());
            }
            if (placed == 0) return Result.CONFLICT;
            if (turns.isEmpty() && placed == plan.blocks().size()) first = plan;
            turns.add(new Turn(seeds, plan.idea(), placed, 0, 0));
            hand.clear();
            variant = 0;
            return placed == plan.blocks().size() ? Result.PLACED : Result.PARTIAL;
        } finally {
            busy = false;
        }
    }

    Removal undo(Board board) {
        if (!creative || !canUndo()) return null;
        busy = true;
        canUndo = false;
        try {
            int removed = 0;
            var turn = last();
            for (var cell : List.copyOf(undo.keySet()).reversed()) {
                var paint = undo.get(cell);
                if (paint != null && board.same(cell, paint) && board.erase(cell, paint)) {
                    used.remove(cell);
                    removed++;
                }
            }
            if (removed == turn.placed()) {
                turns.removeLast();
                if (turns.isEmpty()) first = null;
                if (hand.isEmpty()) hand.putAll(undoHand);
            } else {
                turns.set(rounds() - 1, new Turn(turn.mine(), turn.idea(), turn.placed(), removed, 0));
            }
            undo.clear();
            undoHand.clear();
            return new Removal(removed, turn.placed() - removed);
        } finally {
            busy = false;
        }
    }

    Work finish(String title) {
        if (busy || turns.isEmpty() || draft != null || !hand.isEmpty()) return null;
        return new Work(title, mode, goal, firstGuess, List.copyOf(turns));
    }

    String summary() {
        if (!creative) {
            if (following()) return "建筑接龙：生存跟搭第 " + (rounds() + 1) + " 轮，"
                    + (remaining.blocks().isEmpty() ? "轮廓搭齐了。点「看这轮」，再选「核对本轮」。"
                    : "还差 " + remaining.blocks().size() + " 格。点「看这轮」，我告诉你下一格放在哪儿、用什么材料。");
            if (draft != null) return "建筑接龙：本轮图纸有 " + draft.blocks().size()
                    + " 格。点「看这轮」，选「我照着搭」，确认后再亲手放方块。";
            if (mine() > 0) return "建筑接龙：你已起笔 " + mine() + " 格。退几步，点「看轮廓」瞧瞧图纸。";
            if (rounds() > 0) return "建筑接龙：你已亲手跟搭 " + rounds() + " 轮。想揭晓了？点「更多」里的「给作品起名」。";
            return "建筑接龙：在绿线内亲手放几块石头或橡木木板，再点「看轮廓」。";
        }
        String prefix = "建筑接龙：已接完 " + rounds() + " 轮。";
        if (draft != null) return prefix + "本轮你放了 " + mine() + " 格，另有 " + draft.blocks().size()
                + " 格等你确认。点「看这轮」，选「创造代放」或「换种接法」。";
        if (full()) return prefix + "点「更多」里的「给作品起名」，就能揭晓并留档。";
        if (mine() > 0) return prefix + "这手记下了 " + mine() + " 格。点「看轮廓」，看看我打算怎么接。";
        return prefix + "在场内亲手放几块石头或橡木木板，再点「看轮廓」。"
                + (rounds() == 0 ? "" : "也可以在「更多」里选「给作品起名」，现在就揭晓。");
    }
}
