import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Bounded JDK 21 FIFO frames. The witness calls this from a worker, never Minecraft's tick thread. */
final class PeerWire implements AutoCloseable {
    private static final Pattern ROW = Pattern.compile("[a-zA-Z0-9_./: -]{1,382}");
    private final InputStream in;
    private final OutputStream out;

    PeerWire(String fifoDirectory) throws IOException {
        Path root = Path.of(fifoDirectory);
        in = new BufferedInputStream(Files.newInputStream(root.resolve("to_game"), LinkOption.NOFOLLOW_LINKS));
        try {
            out = Files.newOutputStream(root.resolve("from_game"), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | RuntimeException ex) {
            in.close();
            throw ex;
        }
    }

    String[] receive() throws IOException {
        ByteArrayOutputStream row = new ByteArrayOutputStream(128);
        for (int b; (b = in.read()) != '\n'; ) {
            if (b < 32 || b > 126 || row.size() == 382) throw invalid();
            row.write(b);
        }
        String result = row.toString(StandardCharsets.US_ASCII);
        if (!ROW.matcher(result).matches() || result.startsWith(" ") || result.endsWith(" ")
                || result.contains("  ")) throw invalid();
        return result.split(" ", -1);
    }

    void send(String... fields) throws IOException {
        String row = String.join(" ", fields);
        if (!ROW.matcher(row).matches()) throw invalid();
        out.write((row + "\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();
    }

    static IOException invalid() { return new IOException("invalid_bridge"); }
    @Override public void close() throws IOException { try { in.close(); } finally { out.close(); } }
}
