package longlong.worksite;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.CRC32;

import longlong.worksite.Policy.Cell;
import longlong.worksite.Policy.Site;
import longlong.worksite.Observer.Context;

/** Server-thread only. Bounded, versioned snapshots under the authorized world's serverconfig. */
final class LedgerStore {
    static final int DEPTH = 4;
    private static final int VERSION = 1, MAX_BYTES = 128 * 1024;

    record Revision(Site site, long tick, boolean truncated, SortedMap<String,Long> items) {
        Revision {
            items = Collections.unmodifiableSortedMap(new TreeMap<>(items));
            if (site.kind() != Policy.Kind.STOCK || tick < 0 || items.size() > Policy.MAX_ITEM_TYPES
                    || (truncated && items.size() != Policy.MAX_ITEM_TYPES))
                throw new IllegalArgumentException("invalid stock");
            for (var item : items.entrySet())
                if (!Policy.registryId(item.getKey()) || item.getValue() < 1 || item.getValue() > 54_000_000L)
                    throw new IllegalArgumentException("invalid quantity or id");
        }
    }

    private final String key;
    private final Path file;
    LedgerStore(Context c) {
        key = c.owner() + "|" + c.companion() + "|" + c.dimension();
        // Never interpolate registry paths, queries or player-controlled names into filenames.
        UUID id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
        file = c.root().resolve("serverconfig").resolve("worksite-ledger-" + id + ".bin");
    }

    private void checkPath() throws IOException {
        Path parent = file.getParent();
        if (Files.isSymbolicLink(parent.getParent()) || Files.isSymbolicLink(parent)
                || !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)
                || (!Files.notExists(file, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)))
            throw new IOException("unsafe ledger path");
    }

    List<Revision> read() throws IOException {
        checkPath();
        if (Files.notExists(file, LinkOption.NOFOLLOW_LINKS)) return List.of();
        byte[] bytes;
        try (var stream = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            bytes = stream.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length > MAX_BYTES || bytes.length < 8) throw new IOException("ledger size");
        CRC32 crc = new CRC32();
        crc.update(bytes, 0, bytes.length - 4);
        var in = new DataInputStream(new ByteArrayInputStream(bytes));
        if (in.readInt() != VERSION || !key.equals(in.readUTF())) throw new IOException("ledger header");
        int n = in.readUnsignedByte();
        if (n > Policy.MAX_APPROVED * DEPTH) throw new IOException("revision count");
        var rows = new ArrayList<Revision>();
        var counts = new HashMap<Cell,Integer>();
        long previous = Long.MAX_VALUE;
        for (int i=0; i<n; i++) {
            Cell cell = new Cell(in.readInt(), in.readInt(), in.readInt());
            Site site = new Site(cell, Policy.Kind.STOCK, in.readUTF());
            long tick = in.readLong();
            boolean truncated = in.readBoolean();
            int types = in.readUnsignedByte();
            if (counts.merge(cell, 1, Integer::sum) > DEPTH || counts.size() > Policy.MAX_APPROVED
                    || tick > previous || types > Policy.MAX_ITEM_TYPES) throw new IOException("revision bounds");
            previous = tick;
            var items = new TreeMap<String,Long>();
            for (int j=0; j<types; j++)
                if (items.put(in.readUTF(), in.readLong()) != null) throw new IOException("duplicate item");
            rows.add(new Revision(site,tick,truncated,items));
        }
        if (in.readInt() != (int)crc.getValue() || in.available()!=0) throw new IOException("ledger checksum");
        return rows;
    }

    void write(List<Revision> rows) throws IOException {
        checkPath();
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        out.writeInt(VERSION);
        out.writeUTF(key);
        out.writeByte(rows.size());
        for (Revision row : rows) {
            Cell cell = row.site.at();
            out.writeInt(cell.x()); out.writeInt(cell.y()); out.writeInt(cell.z());
            out.writeUTF(row.site.expectedBlock());
            out.writeLong(row.tick);
            out.writeBoolean(row.truncated);
            out.writeByte(row.items.size());
            for (var item : row.items.entrySet()) {
                out.writeUTF(item.getKey());
                out.writeLong(item.getValue());
            }
        }
        CRC32 crc = new CRC32();
        crc.update(bytes.toByteArray());
        out.writeInt((int)crc.getValue());
        if (bytes.size() > MAX_BYTES) throw new IOException("ledger too large");
        Path temp = Files.createTempFile(file.getParent(), ".worksite-", ".tmp");
        try {
            Files.write(temp, bytes.toByteArray(), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
