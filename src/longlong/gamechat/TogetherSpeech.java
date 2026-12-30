package longlong.gamechat;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** One reply's cancellable HTTP preparation. Plan → bank is decided on
 * the client thread, the same thread that revokes permission and stops it. */
public final class TogetherSpeech {
    public record Data(HostSpeech.Plan plan, byte[] wav) {}

    private CompletableFuture<?> pending;

    public CompletableFuture<Data> prepare(CompletableFuture<HostSpeech.Plan> plan,
            Supplier<CompletableFuture<byte[]>> loadBank, Executor client, BooleanSupplier allowed) {
        pending = plan;
        return plan.thenComposeAsync(value -> {
            if (pending != plan || !allowed.getAsBoolean()) throw new CancellationException();
            if (value.units().isEmpty()) return CompletableFuture.completedFuture(new Data(value, new byte[0]));
            // Keep the actual HTTP future, not just a downstream callback.
            var bank = loadBank.get();
            pending = bank;
            return bank.thenApply(bytes -> new Data(value, bytes));
        }, client);
    }

    public void cancel() {
        var request = pending;
        pending = null;
        if (request != null && !request.isDone()) request.cancel(true);
    }
}
