package longlong.gamechat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Private client-side history. The desktop-pet receipt, not the UI, decides task state. */
public final class Conversation {
    public enum State {
        QUEUED, RUNNING, COMPLETED, STOPPED, ERROR, HANDED_OFF;
        public boolean terminal() { return this == COMPLETED || this == STOPPED || this == ERROR || this == HANDED_OFF; }
    }

    /** A snapshot of the client's actual block hit when the chat window opens. */
    public record Context(String dimension, int x, int y, int z, String block) {
        public Context {
            Objects.requireNonNull(dimension);
            Objects.requireNonNull(block);
        }
    }

    public record Receipt(String id, Long cursor, State state, String reply, List<String> progress, String error) {
        public Receipt {
            Objects.requireNonNull(id);
            Objects.requireNonNull(state);
            reply = Objects.requireNonNullElse(reply, "");
            progress = List.copyOf(Objects.requireNonNullElse(progress, List.of()));
        }
    }

    public record View(String id, String text, Context context, boolean stop, Long cursor,
                       State state, String reply, List<String> progress, String error, String transportNote) {}

    private static final class Turn {
        final String id, text;
        final Context context;
        final boolean stop;
        Long cursor;
        State state = State.QUEUED;
        String reply = "";
        List<String> progress = List.of();
        String error, transportNote;
        boolean speechHandled;

        Turn(String id, String text, Context context, boolean stop) {
            this.id = id;
            this.text = text;
            this.context = context;
            this.stop = stop;
        }

        View view() { return new View(id, text, context, stop, cursor, state, reply, progress, error, transportNote); }
    }

    private final LinkedHashMap<String, Turn> turns = new LinkedHashMap<>();

    public void begin(String id, String text, Context context, boolean stop) {
        Objects.requireNonNull(id);
        Objects.requireNonNull(text);
        if (turns.putIfAbsent(id, new Turn(id, text, context, stop)) != null)
            throw new IllegalArgumentException("Duplicate message ID");
    }

    /** Never regress a completed receipt or attach a receipt for a different message/cursor. */
    public boolean apply(Receipt receipt) {
        Turn turn = turns.get(receipt.id());
        if (turn == null || turn.state.terminal()) return false;
        if (turn.cursor != null && receipt.cursor() != null && !turn.cursor.equals(receipt.cursor())) return false;
        if (turn.state == State.RUNNING && receipt.state() == State.QUEUED) return false;
        if (receipt.cursor() != null) turn.cursor = receipt.cursor();
        turn.state = receipt.state();
        turn.reply = receipt.reply();
        turn.progress = receipt.progress();
        turn.error = receipt.error();
        turn.transportNote = null;
        return true;
    }

    public void transportNote(String id, String note) {
        Turn turn = turns.get(id);
        if (turn != null && !turn.state.terminal()) turn.transportNote = note;
    }

    /** An explicit rejection or an acknowledged lookup proving no such request exists. */
    public void fail(String id, String reason) {
        Turn turn = turns.get(id);
        if (turn != null && !turn.state.terminal()) {
            turn.state = State.ERROR;
            turn.error = reason;
            turn.transportNote = null;
        }
    }

    /** The original native conversation owns this turn and its actual reply. */
    public void handoff(String id) {
        Turn turn = turns.get(id);
        if (turn != null && !turn.state.terminal()) {
            turn.state = State.HANDED_OFF;
            turn.transportNote = null;
        }
    }

    public Optional<String> latestActive() {
        String id = null;
        for (Turn turn : turns.values()) if (!turn.state.terminal()) id = turn.id;
        return Optional.ofNullable(id);
    }

    public Optional<View> get(String id) {
        Turn turn = turns.get(id);
        return turn == null ? Optional.empty() : Optional.of(turn.view());
    }

    public List<View> history() {
        List<View> result = new ArrayList<>(turns.size());
        for (Turn turn : turns.values()) result.add(turn.view());
        return List.copyOf(result);
    }

    /** Only the completed formal reply of each request is spoken, at most once. An off toggle
     * consumes the completion silently (turning it on is not a request to replay old replies). */
    public Optional<String> consumeSpeech(String id, boolean enabled) {
        Turn turn = turns.get(id);
        if (turn == null || turn.state != State.COMPLETED || turn.speechHandled) return Optional.empty();
        turn.speechHandled = true;
        return enabled && !turn.reply.isBlank() ? Optional.of(turn.reply) : Optional.empty();
    }

    public void clear() { turns.clear(); }
}
