package craftai.blindlocal;

import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** Private one-read QA transport. Worker handles blocking FIFO; the integrated server never waits on it. */
final class SingleNativeWire {
    record Actual(long tick,long sinceYesMs,String recipe,String material,int units) {}
    record Revoked(long sinceYesMs) {}
    private final ArrayBlockingQueue<Actual> sdk = new ArrayBlockingQueue<>(1);
    private final ArrayBlockingQueue<Revoked> deny = new ArrayBlockingQueue<>(1);
    private final String run;
    private final CountDownLatch preGrantReady=new CountDownLatch(1);
    volatile boolean requested, release, done, failed;

    SingleNativeWire(String run) {
        if (!run.matches("[0-9a-f]{16}")) throw new IllegalArgumentException("run");
        this.run=run;
        Thread thread=new Thread(this::io,"isolated-read-bridge");
        thread.setDaemon(true);
        thread.start();
    }

    void observeRealPreGrantReady() { preGrantReady.countDown(); }
    boolean publish(Actual actual) { return requested && !failed && sdk.offer(actual); }
    boolean revoked(Revoked event) { return release && !failed && deny.offer(event); }

    private void io() {
        try (PeerWire peer=new PeerWire("/bridge")) {
            if (!preGrantReady.await(130,TimeUnit.SECONDS)) throw PeerWire.invalid();
            peer.send("N1",run,"ready");
            match(peer,"1","read","s1");
            requested=true;
            Actual actual=sdk.poll(180,TimeUnit.SECONDS); // Covers startup; native 20-second active guard stays independent.
            if (actual==null) throw PeerWire.invalid();
            peer.send("N1",run,"1","current",Long.toString(actual.tick()),Long.toString(actual.sinceYesMs()),
                    actual.recipe(),actual.material(),Integer.toString(actual.units()));
            match(peer,"2","release");
            release=true;
            Revoked revoked=deny.poll(30,TimeUnit.SECONDS);
            if (revoked==null) throw PeerWire.invalid();
            peer.send("N1",run,"2","denied",Long.toString(revoked.sinceYesMs()));
            done=true;
        } catch (Exception stopped) { failed=true; }
    }

    private void match(PeerWire peer,String... tail) throws IOException {
        String[] wanted=new String[tail.length+2];
        wanted[0]="N1"; wanted[1]=run;
        System.arraycopy(tail,0,wanted,2,tail.length);
        if (!Arrays.equals(wanted,peer.receive())) throw PeerWire.invalid();
    }
}
