package longlong.ledger;

import longlong.worksite.Policy;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/** One atomic, bounded last observation for the caller's own 36 main/hotbar slots. */
public final class OwnBag {
    private static final int MAGIC = 0x43414231;
    private static final int LIMIT = 36;
    private static final int MAX_BYTES = 8192;
    private final Path file;
    private final UUID owner;
    private final UUID body;

    public record Snapshot(long tick, Map<String, Long> items) {
        public Snapshot {
            if (tick < 0 || items.size() > LIMIT) throw new IllegalArgumentException("bag bounds");
            items = Map.copyOf(items);
            items.forEach((item, count) -> {
                if (!Policy.registryId(item) || count < 1 || count > 36_000_000)
                    throw new IllegalArgumentException("invalid bag row");
            });
        }
    }

    public OwnBag(Path world, UUID owner, UUID body) throws IOException {
        Path root = world.toAbsolutePath().normalize();
        if (!Files.isDirectory(root, LinkOption.NOFOLLOW_LINKS)) throw new IOException("missing world");
        this.owner = java.util.Objects.requireNonNull(owner);
        this.body = java.util.Objects.requireNonNull(body);
        file = root.resolve("craftai-bag-" + owner + "-" + body + ".bin");
    }

    public Optional<Snapshot> history() throws IOException {
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("unexpected bag file");
        byte[] bytes;
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            bytes = input.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length > MAX_BYTES) throw new IOException("oversize bag");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readInt() != MAGIC || !owner.toString().equals(in.readUTF()) || !body.toString().equals(in.readUTF()))
                throw new IOException("bag identity");
            long tick = in.readLong();
            int n = in.readUnsignedByte();
            if (n > LIMIT) throw new IOException("bag size");
            var totals = new TreeMap<String, Long>();
            for (int i = 0; i < n; i++) {
                if (totals.put(in.readUTF(), in.readLong()) != null) throw new IOException("duplicate item");
            }
            if (in.read() != -1) throw new IOException("unexpected bag data");
            return Optional.of(new Snapshot(tick, totals));
        } catch (IllegalArgumentException bad) {
            throw new IOException("invalid stored bag", bad);
        }
    }

    public Snapshot record(long tick, List<Policy.Stack> stacks) throws IOException {
        if (stacks.size() > LIMIT) throw new IllegalArgumentException("slot limit");
        var totals = new TreeMap<String, Long>();
        for (var stack : stacks) totals.merge(stack.id(), (long) stack.count(), Math::addExact);
        var value = new Snapshot(tick, totals);
        if (Files.isSymbolicLink(file)) throw new IOException("unexpected link");
        Path temp = Files.createTempFile(file.getParent(), ".bag-", ".tmp");
        try {
            try (var out = new DataOutputStream(Files.newOutputStream(temp, StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS))) {
                out.writeInt(MAGIC);
                out.writeUTF(owner.toString());
                out.writeUTF(body.toString());
                out.writeLong(tick);
                out.writeByte(totals.size());
                for (var entry : totals.entrySet()) {
                    out.writeUTF(entry.getKey());
                    out.writeLong(entry.getValue());
                }
            }
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return value;
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
