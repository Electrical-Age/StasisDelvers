package org.erisia.stasis;

import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/**
 * GPU profiles, server side (notes/stasis/profile/plan.md, docs/gpu-profile.md): assembles a player's chunked upload
 * (StasisNet.ProfileChunk) and stores it as it came, in {@code <server dir>/stasis-profiles/}, for LabAssistant to read
 * from a clone of the server (Baughn asked for the profile command after Isaarlk's old GPU got slower, 2026-12-14).
 * <p>
 * Network-facing code that writes to the production disk, so it stays small and strict (plan "Upload security"):
 * the file name is made here only (UTC time + the player's UUID prefix), never from client text; the bytes are never
 * decompressed or parsed (only the gzip magic 1f 8b is checked); one assembly per player, MAX_IN_FLIGHT server-wide,
 * each dropped TIMEOUT_MS after its first chunk or when the player leaves (a restart keeps the first start's clock);
 * chunks in order with the same count and total, every chunk but the last exactly CHUNK_MAX, kept as they come (memory
 * grows with the bytes received, never with the declared total); START_INTERVAL_MS between a player's starts and
 * STARTS_PER_HOUR an hour, refused starts included; RATE_INTERVAL_MS between a player's stored (or failed) uploads and
 * PER_DAY a day; the directory capped at DIR_MAX_FILES / DIR_MAX_BYTES, oldest out first. Rate limits are memory-only:
 * a restart forgets them.
 * <p>
 * Runs on the server thread (the payload handler and the tick); the methods are synchronized anyway. The write and the
 * prune stay on it too: the ack carries the stored id, and the rate limits bound them to a few 2 MiB writes a player a
 * day (a directory listing of at most DIR_MAX_FILES), so moving them to Util.ioPool() isn't worth the async ack.
 */
public final class ProfileStore {
    public static final long TIMEOUT_MS = 60_000;
    public static final long RATE_INTERVAL_MS = 2 * 60_000;   // (a GL and a Vulkan run in a row: AdventurAgent 2026-12-15)
    public static final long DAY_MS = 24 * 3600_000L;
    public static final int PER_DAY = 6;
    public static final int MAX_IN_FLIGHT = 4;
    /** Starts (index-0 chunks, refused or not): at least this long apart per player, and at most STARTS_PER_HOUR. */
    public static final long START_INTERVAL_MS = 5_000;
    public static final int STARTS_PER_HOUR = 20;
    static final long HOUR_MS = 3600_000L;
    public static final int DIR_MAX_FILES = 500;
    public static final long DIR_MAX_BYTES = 200L * 1024 * 1024;
    /** Stale tmp files (a crash between write and move) are deleted after this. */
    static final long TMP_MAX_AGE_MS = 3600_000;

    // ack statuses (StasisNet.ProfileAck.status; client/profile/ProfileUpload turns them into chat text)
    public static final String OK = "ok";
    public static final String RATE_LIMITED = "rate_limited";
    public static final String BUSY = "busy";
    public static final String BAD_SIZE = "bad_size";
    public static final String BAD_ORDER = "bad_order";
    public static final String NOT_GZIP = "not_gzip";
    public static final String TIMED_OUT = "timed_out";
    public static final String WRITE_FAILED = "write_failed";

    /** Stored names: yyyyMMdd-HHmmss-<uuid8>[-n].json.gz. Pruning only ever touches these (and our tmp files). */
    static final Pattern NAME = Pattern.compile("\\d{8}-\\d{6}-[0-9a-f]{8}(-\\d{1,2})?\\.json\\.gz");
    static final String TMP_PREFIX = "upload-";
    static final String TMP_SUFFIX = ".tmp";
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    /** status: one of the constants above; id: the stored name (without .json.gz) when OK, else "". */
    public record Reply(String status, String id) {
        static Reply of(String status) {
            return new Reply(status, "");
        }
    }

    /**
     * An upload being assembled; started: the time of its first chunk (the timeout runs from there). The chunks are kept
     * as they came and joined on the last one, so a client declaring a big total and sending one small chunk costs that
     * chunk, not total bytes.
     */
    private static final class Assembly {
        final int uploadId;
        final int count;
        final int total;
        final List<byte[]> chunks = new ArrayList<>();
        final long started;
        int next;
        int len;

        Assembly(int uploadId, int count, int total, long started) {
            this.uploadId = uploadId;
            this.count = count;
            this.total = total;
            this.started = started;
        }

        byte[] join() {
            byte[] all = new byte[total];
            int at = 0;
            for (byte[] c : chunks) {
                System.arraycopy(c, 0, all, at, c.length);
                at += c.length;
            }
            return all;
        }
    }

    /** A dropped upload whose player should hear it (from expire). */
    public record Expired(UUID player, int uploadId) {
    }

    private final Path dir;
    private final LongSupplier clock;
    private final Map<UUID, Assembly> inFlight = new HashMap<>();
    private final Map<UUID, Deque<Long>> stored = new HashMap<>();
    /** Each player's recent starts (at most STARTS_PER_HOUR kept; kept over a logout, so a relog doesn't reset them). */
    private final Map<UUID, Deque<Long>> starts = new HashMap<>();

    public ProfileStore(Path dir, LongSupplier clock) {
        this.dir = dir;
        this.clock = clock;
    }

    public Path dir() {
        return dir;
    }

    /**
     * Take one chunk. Returns the reply to send, or null when there's nothing to say (a chunk taken mid-upload, or a
     * stray chunk of an upload that was already refused or dropped). Any refusal drops the player's assembly.
     */
    public synchronized Reply accept(UUID player, String name, StasisNet.ProfileChunk c) {
        long now = clock.getAsLong();
        byte[] data = c.data();
        if (c.index() == 0) {
            // a new upload replaces the player's unfinished one, but keeps its clock: restarting can't hold a slot
            // past TIMEOUT_MS
            Assembly old = inFlight.remove(player);
            long started = old != null && now - old.started <= TIMEOUT_MS ? old.started : now;
            // first, so every start counts, refused ones too (a client can't make us check sizes or magic in a loop)
            if (startLimited(player, now)) return Reply.of(RATE_LIMITED);
            int max = StasisNet.ProfileChunk.CHUNK_MAX;
            // count must be what the client's split makes of total (every chunk but the last exactly CHUNK_MAX)
            if (c.count() < 1 || c.count() > StasisNet.ProfileChunk.COUNT_MAX || c.total() < 2 || c.total() > StasisNet.ProfileChunk.TOTAL_MAX
                || c.count() != (c.total() + max - 1) / max)
                return Reply.of(BAD_SIZE);
            if (data.length < 2 || (data[0] & 0xff) != 0x1f || (data[1] & 0xff) != 0x8b) return Reply.of(NOT_GZIP);
            if (rateLimited(player, now)) return Reply.of(RATE_LIMITED);
            expireOld(now);
            if (inFlight.size() >= MAX_IN_FLIGHT) return Reply.of(BUSY);
            Assembly a = new Assembly(c.uploadId(), c.count(), c.total(), started);
            inFlight.put(player, a);
            return add(player, name, a, data, now);
        }
        Assembly a = inFlight.get(player);
        if (a == null || a.uploadId != c.uploadId()) return null;
        if (now - a.started > TIMEOUT_MS) {
            inFlight.remove(player);
            return Reply.of(TIMED_OUT);
        }
        if (c.index() != a.next || c.count() != a.count || c.total() != a.total) {
            inFlight.remove(player);
            return Reply.of(BAD_ORDER);
        }
        return add(player, name, a, data, now);
    }

    private Reply add(UUID player, String name, Assembly a, byte[] data, long now) {
        boolean last = a.next == a.count - 1;
        // every chunk but the last is exactly CHUNK_MAX (as split makes them), and the last brings the length to total
        // exactly: so the bytes held only ever grow by full chunks the client really sent
        if (last ? a.len + data.length != a.total : data.length != StasisNet.ProfileChunk.CHUNK_MAX) {
            inFlight.remove(player);
            return Reply.of(BAD_SIZE);
        }
        a.chunks.add(data);
        a.len += data.length;
        a.next++;
        if (!last) return null;
        inFlight.remove(player);
        // counted before the write: a failing write (a full disk) is no cheaper for us than a stored one
        stored.computeIfAbsent(player, k -> new ArrayDeque<>()).addLast(now);
        byte[] all = a.join();
        String id;
        try {
            id = write(player, all, now);
        } catch (IOException | RuntimeException e) {
            StasisDelvers.LOG.warn("GPU profile from {} could not be stored", name, e);
            return Reply.of(WRITE_FAILED);
        }
        StasisDelvers.LOG.info("GPU profile {} from {} ({} bytes)", id, name, all.length);
        return new Reply(OK, id);
    }

    private boolean rateLimited(UUID player, long now) {
        Deque<Long> d = stored.get(player);
        if (d == null) return false;
        while (!d.isEmpty() && now - d.peekFirst() >= DAY_MS) d.removeFirst();
        if (d.isEmpty()) {
            stored.remove(player);
            return false;
        }
        return d.size() >= PER_DAY || now - d.peekLast() < RATE_INTERVAL_MS;
    }

    /** Too soon after the player's last start, or STARTS_PER_HOUR in the last hour; else records this start. */
    private boolean startLimited(UUID player, long now) {
        Deque<Long> d = starts.computeIfAbsent(player, k -> new ArrayDeque<>());
        while (!d.isEmpty() && now - d.peekFirst() >= HOUR_MS) d.removeFirst();
        // (a refused start isn't recorded: the deque stays at most STARTS_PER_HOUR long however a client spams)
        if (d.size() >= STARTS_PER_HOUR || (!d.isEmpty() && now - d.peekLast() < START_INTERVAL_MS)) return true;
        d.addLast(now);
        return false;
    }

    private void expireOld(long now) {
        inFlight.values().removeIf(a -> now - a.started > TIMEOUT_MS);
    }

    /** Drop assemblies past TIMEOUT_MS (each second, from tick) and forget rate entries older than a day. */
    public synchronized List<Expired> expire() {
        long now = clock.getAsLong();
        List<Expired> out = new ArrayList<>();
        for (Iterator<Map.Entry<UUID, Assembly>> it = inFlight.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (now - e.getValue().started > TIMEOUT_MS) {
                out.add(new Expired(e.getKey(), e.getValue().uploadId));
                it.remove();
            }
        }
        stored.values().removeIf(d -> {
            while (!d.isEmpty() && now - d.peekFirst() >= DAY_MS) d.removeFirst();
            return d.isEmpty();
        });
        starts.values().removeIf(d -> {
            while (!d.isEmpty() && now - d.peekFirst() >= HOUR_MS) d.removeFirst();
            return d.isEmpty();
        });
        return out;
    }

    /** The player left: their unfinished upload goes. */
    public synchronized void drop(UUID player) {
        inFlight.remove(player);
    }

    public synchronized int inFlight() {
        return inFlight.size();
    }

    /** Write tmp + move, so a reader never sees half a file; never over an existing file. Returns the id. */
    private String write(UUID player, byte[] bytes, long now) throws IOException {
        Files.createDirectories(dir);
        String base = STAMP.format(Instant.ofEpochMilli(now)) + "-" + player.toString().substring(0, 8);
        Path tmp = Files.createTempFile(dir, TMP_PREFIX, TMP_SUFFIX);
        try {
            Files.write(tmp, bytes);
            for (int n = 0; n < 100; n++) {
                String id = n == 0 ? base : base + "-" + n;
                Path target = dir.resolve(id + ".json.gz");
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) continue;
                try {
                    Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tmp, target);
                }
                try {
                    prune(target);
                } catch (IOException | RuntimeException e) {
                    // (stored all the same: the upload counts towards the rate and is logged; the next write prunes again)
                    StasisDelvers.LOG.warn("Pruning {} failed", dir, e);
                }
                return id;
            }
            throw new IOException("no free name for " + base);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /** Oldest stored profiles out until the directory is within its caps (never `keep`); stale tmp files out. */
    private void prune(Path keep) throws IOException {
        record F(Path p, long size, long mtime) {
        }
        List<F> files = new ArrayList<>();
        long now = System.currentTimeMillis();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                if (!Files.isRegularFile(p, LinkOption.NOFOLLOW_LINKS)) continue;
                String n = p.getFileName().toString();
                long mtime = Files.getLastModifiedTime(p, LinkOption.NOFOLLOW_LINKS).toMillis();
                if (n.startsWith(TMP_PREFIX) && n.endsWith(TMP_SUFFIX)) {
                    if (now - mtime > TMP_MAX_AGE_MS) Files.deleteIfExists(p);
                } else if (NAME.matcher(n).matches()) files.add(new F(p, Files.size(p), mtime));
            }
        }
        files.sort(Comparator.comparingLong(F::mtime).thenComparing(f -> f.p().getFileName().toString()));
        long bytes = 0;
        for (F f : files) bytes += f.size();
        int count = files.size();
        for (F f : files) {
            if (count <= DIR_MAX_FILES && bytes <= DIR_MAX_BYTES) break;
            if (f.p().equals(keep)) continue;
            Files.deleteIfExists(f.p());
            count--;
            bytes -= f.size();
        }
    }

    // ---- the server's store

    private static ProfileStore server;
    private static MinecraftServer serverOf;

    /** The running server's store, in <server dir>/stasis-profiles (the spec's place: a clone of the server carries it). */
    public static synchronized ProfileStore of(MinecraftServer s) {
        if (server == null || serverOf != s) {
            server = new ProfileStore(s.getServerDirectory().resolve("stasis-profiles"), System::currentTimeMillis);
            serverOf = s;
        }
        return server;
    }

    /** From the payload handler (and the GameTest): see accept. */
    public static Reply receive(MinecraftServer s, UUID player, String name, StasisNet.ProfileChunk c) {
        return of(s).accept(player, name, c);
    }

    static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post e) {
        MinecraftServer s = e.getServer();
        if (s.getTickCount() % 20 != 0) return;
        ProfileStore st;
        synchronized (ProfileStore.class) {
            if (server == null || serverOf != s) return;
            st = server;
        }
        for (Expired x : st.expire()) {
            var p = s.getPlayerList().getPlayer(x.player());
            if (p != null) StasisNet.send(p, new StasisNet.ProfileAck(x.uploadId(), TIMED_OUT, ""));
        }
    }

    static void logout(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent e) {
        ProfileStore st;
        synchronized (ProfileStore.class) {
            st = server;
        }
        if (st != null) st.drop(e.getEntity().getUUID());
    }

    static synchronized void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent e) {
        server = null;
        serverOf = null;
    }
}
