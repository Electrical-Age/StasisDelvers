package org.erisia.stasis;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ProfileStore: chunk assembly and every refusal (plan "Upload security"), with a fake clock and a temp directory. */
class ProfileStoreTest {
    @TempDir
    Path dir;
    long now;
    ProfileStore store;
    static final UUID A = UUID.fromString("0123abcd-0000-0000-0000-000000000001");

    @BeforeEach
    void setUp() {
        now = 1_765_800_000_000L;   // 2025-12-15 12:00:00 UTC
        store = new ProfileStore(dir, () -> now);
    }

    static byte[] gz(int n, int seed) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) b[i] = (byte) (i * 31 + seed);
        b[0] = 0x1f;
        b[1] = (byte) 0x8b;
        return b;
    }

    /** Send every chunk; the last reply (null if none). */
    ProfileStore.Reply upload(UUID p, int id, byte[] all) {
        ProfileStore.Reply last = null;
        for (var c : StasisNet.ProfileChunk.split(id, all)) {
            last = store.accept(p, "alice", c);
            if (last != null) break;
        }
        return last;
    }

    List<Path> stored() throws IOException {
        try (Stream<Path> s = Files.list(dir)) {
            return s.sorted().toList();
        }
    }

    @Test
    void completeUploadLandsAsOneFileWithAServerName() throws IOException {
        byte[] all = gz(75_000, 1);   // 3 chunks
        var r = upload(A, 7, all);
        assertNotNull(r);
        assertEquals(ProfileStore.OK, r.status());
        assertEquals("20251215-120000-0123abcd", r.id());
        var files = stored();
        assertEquals(List.of(dir.resolve("20251215-120000-0123abcd.json.gz")), files, "one file, no tmp left");
        assertArrayEquals(all, Files.readAllBytes(files.get(0)));
        assertEquals(0, store.inFlight());
    }

    @Test
    void midUploadChunksGetNoReply() {
        var cs = StasisNet.ProfileChunk.split(1, gz(70_000, 2));
        assertNull(store.accept(A, "alice", cs.get(0)));
        assertNull(store.accept(A, "alice", cs.get(1)));
        assertEquals(1, store.inFlight());
    }

    @Test
    void outOfOrderChunkIsRefusedAndDropsTheUpload() throws IOException {
        var cs = StasisNet.ProfileChunk.split(1, gz(70_000, 2));
        assertNull(store.accept(A, "alice", cs.get(0)));
        assertEquals(ProfileStore.BAD_ORDER, store.accept(A, "alice", cs.get(2)).status());
        assertEquals(0, store.inFlight());
        assertNull(store.accept(A, "alice", cs.get(1)), "stragglers after a refusal are ignored");
        assertTrue(stored().isEmpty());
    }

    @Test
    void repeatedChunkIsRefused() {
        var cs = StasisNet.ProfileChunk.split(1, gz(70_000, 2));
        store.accept(A, "alice", cs.get(0));
        store.accept(A, "alice", cs.get(1));
        assertEquals(ProfileStore.BAD_ORDER, store.accept(A, "alice", cs.get(1)).status());
    }

    @Test
    void inconsistentCountOrTotalIsRefused() {
        var cs = StasisNet.ProfileChunk.split(1, gz(70_000, 2));
        store.accept(A, "alice", cs.get(0));
        var c1 = cs.get(1);
        assertEquals(ProfileStore.BAD_ORDER, store.accept(A, "alice", new StasisNet.ProfileChunk(1, 1, 4, c1.total(), c1.data())).status());
        now += ProfileStore.START_INTERVAL_MS;
        store.accept(A, "alice", cs.get(0));
        assertEquals(ProfileStore.BAD_ORDER, store.accept(A, "alice", new StasisNet.ProfileChunk(1, 1, 3, c1.total() + 1, c1.data())).status());
    }

    /** Each start a START_INTERVAL_MS after the last (the start limit isn't what these test). */
    ProfileStore.Reply start(StasisNet.ProfileChunk c) {
        now += ProfileStore.START_INTERVAL_MS;
        return store.accept(A, "a", c);
    }

    @Test
    void sizesAreChecked() {
        byte[] d = gz(100, 3), full = gz(StasisNet.ProfileChunk.CHUNK_MAX, 3);
        // total over the cap, count over the cap, a count that isn't what split makes of total (both ways), empty
        assertEquals(ProfileStore.BAD_SIZE, start(new StasisNet.ProfileChunk(1, 0, 80, StasisNet.ProfileChunk.TOTAL_MAX + 1, d)).status());
        assertEquals(ProfileStore.BAD_SIZE, start(new StasisNet.ProfileChunk(1, 0, 81, 100_000, d)).status());
        assertEquals(ProfileStore.BAD_SIZE, start(new StasisNet.ProfileChunk(1, 0, 1, 30_001, d)).status());
        assertEquals(ProfileStore.BAD_SIZE, start(new StasisNet.ProfileChunk(1, 0, 3, 200, d)).status());
        assertEquals(ProfileStore.BAD_SIZE, start(new StasisNet.ProfileChunk(1, 0, 0, 0, new byte[0])).status());
        // a single chunk shorter than its declared total
        assertEquals(ProfileStore.BAD_SIZE, start(new StasisNet.ProfileChunk(1, 0, 1, 200, d)).status());
        // a last chunk that doesn't bring the length to total
        assertNull(start(new StasisNet.ProfileChunk(1, 0, 2, 30_100, full)));
        assertEquals(ProfileStore.BAD_SIZE, store.accept(A, "a", new StasisNet.ProfileChunk(1, 1, 2, 30_100, gz(50, 3))).status());
        assertEquals(0, store.inFlight());
    }

    /** Review of 040b9f6: a 20-byte first chunk declaring 2 MiB made the server allocate the 2 MiB. */
    @Test
    void aShortNonLastChunkIsRefusedSoMemoryOnlyGrowsByFullChunks() {
        int total = 69 * StasisNet.ProfileChunk.CHUNK_MAX + 10;
        assertEquals(ProfileStore.BAD_SIZE, start(new StasisNet.ProfileChunk(1, 0, 70, total, gz(20, 3))).status());
        assertEquals(0, store.inFlight());
        // a middle chunk short of CHUNK_MAX too
        var cs = StasisNet.ProfileChunk.split(2, gz(70_000, 2));
        assertNull(start(cs.get(0)));
        assertEquals(ProfileStore.BAD_SIZE, store.accept(A, "a", new StasisNet.ProfileChunk(2, 1, 3, 70_000, gz(100, 2))).status());
        assertEquals(0, store.inFlight());
    }

    @Test
    void startsAreRateLimitedRefusedOnesIncluded() {
        byte[] notGz = gz(500, 4);
        notGz[0] = 0;
        assertEquals(ProfileStore.NOT_GZIP, upload(A, 1, notGz).status());
        now += ProfileStore.START_INTERVAL_MS - 1;
        assertEquals(ProfileStore.RATE_LIMITED, upload(A, 2, gz(500, 1)).status(), "too soon after a refused start");
        now += 1;
        assertEquals(ProfileStore.NOT_GZIP, upload(A, 3, notGz).status(), "the refused start above wasn't recorded");
        // the hour's budget: STARTS_PER_HOUR in all, then refused until the oldest is an hour old
        for (int i = 2; i < ProfileStore.STARTS_PER_HOUR; i++) {
            now += ProfileStore.START_INTERVAL_MS;
            assertEquals(ProfileStore.NOT_GZIP, upload(A, 10 + i, notGz).status());
        }
        now += ProfileStore.START_INTERVAL_MS;
        assertEquals(ProfileStore.RATE_LIMITED, upload(A, 99, gz(500, 1)).status(), "21st start in an hour");
        assertEquals(ProfileStore.OK, upload(UUID.randomUUID(), 6, gz(500, 1)).status(), "other players aren't limited by A");
        now += 3600_000L;
        assertEquals(ProfileStore.OK, upload(A, 100, gz(500, 1)).status(), "an hour later");
    }

    @Test
    void startLimitOutlivesALogout() {
        store.accept(A, "alice", StasisNet.ProfileChunk.split(1, gz(70_000, 2)).get(0));
        store.drop(A);
        assertEquals(ProfileStore.RATE_LIMITED, store.accept(A, "alice", StasisNet.ProfileChunk.split(2, gz(70_000, 2)).get(0)).status());
    }

    /** Review of 040b9f6: restarting reset the timeout, so a few accounts restarting could hold every slot. */
    @Test
    void aRestartKeepsTheFirstStartsClock() {
        store.accept(A, "alice", StasisNet.ProfileChunk.split(1, gz(70_000, 1)).get(0));
        now += 30_000;
        var second = StasisNet.ProfileChunk.split(2, gz(70_000, 2));
        assertNull(store.accept(A, "alice", second.get(0)));
        now += ProfileStore.TIMEOUT_MS - 30_000 + 1;
        assertEquals(ProfileStore.TIMED_OUT, store.accept(A, "alice", second.get(1)).status());
        assertEquals(0, store.inFlight());
    }

    @Test
    void aFailedWriteCountsTowardsTheRate() throws IOException {
        Path f = dir.resolve("not-a-dir");
        Files.write(f, new byte[]{1});
        store = new ProfileStore(f.resolve("profiles"), () -> now);   // (under a regular file: fails even as root)
        assertEquals(ProfileStore.WRITE_FAILED, upload(A, 1, gz(500, 1)).status());
        now += ProfileStore.START_INTERVAL_MS;
        assertEquals(ProfileStore.RATE_LIMITED, upload(A, 2, gz(500, 1)).status());
    }

    @Test
    void notGzipIsRefused() {
        byte[] b = gz(1000, 4);
        b[1] = 0;
        assertEquals(ProfileStore.NOT_GZIP, upload(A, 1, b).status());
        assertEquals(0, store.inFlight());
    }

    @Test
    void rateLimitPerIntervalAndPerDay() {
        assertEquals(ProfileStore.OK, upload(A, 1, gz(500, 1)).status());
        now += ProfileStore.RATE_INTERVAL_MS - ProfileStore.START_INTERVAL_MS;
        assertEquals(ProfileStore.RATE_LIMITED, upload(A, 2, gz(500, 1)).status());
        now += ProfileStore.START_INTERVAL_MS;
        int id = 3;
        for (int i = 1; i < ProfileStore.PER_DAY; i++) {
            assertEquals(ProfileStore.OK, upload(A, id++, gz(500, 1)).status(), "upload " + (i + 1) + " of the day");
            now += ProfileStore.RATE_INTERVAL_MS;
        }
        assertEquals(ProfileStore.RATE_LIMITED, upload(A, id++, gz(500, 1)).status(), "one over the day's limit");
        assertEquals(ProfileStore.OK, upload(UUID.randomUUID(), id++, gz(500, 1)).status(), "other players aren't limited by A");
        now += ProfileStore.DAY_MS;
        assertEquals(ProfileStore.OK, upload(A, id, gz(500, 1)).status(), "a day later");
    }

    @Test
    void refusedUploadsDontCountTowardsTheStoredRate() {
        byte[] b = gz(1000, 4);
        b[0] = 0;
        upload(A, 1, b);
        now += ProfileStore.START_INTERVAL_MS;
        assertEquals(ProfileStore.OK, upload(A, 2, gz(500, 1)).status());
    }

    @Test
    void timeoutRunsFromTheFirstChunk() throws IOException {
        var cs = StasisNet.ProfileChunk.split(1, gz(70_000, 2));
        store.accept(A, "alice", cs.get(0));
        now += 30_000;
        assertNull(store.accept(A, "alice", cs.get(1)));
        now += ProfileStore.TIMEOUT_MS - 30_000 + 1;
        assertEquals(ProfileStore.TIMED_OUT, store.accept(A, "alice", cs.get(2)).status());
        assertEquals(0, store.inFlight());
        assertTrue(stored().isEmpty());
    }

    @Test
    void expireReportsDroppedUploads() {
        var cs = StasisNet.ProfileChunk.split(9, gz(70_000, 2));
        store.accept(A, "alice", cs.get(0));
        assertTrue(store.expire().isEmpty());
        now += ProfileStore.TIMEOUT_MS + 1;
        assertEquals(List.of(new ProfileStore.Expired(A, 9)), store.expire());
        assertEquals(0, store.inFlight());
    }

    @Test
    void inFlightCapIsServerWide() {
        for (int i = 0; i < ProfileStore.MAX_IN_FLIGHT; i++)
            assertNull(store.accept(UUID.randomUUID(), "p" + i, StasisNet.ProfileChunk.split(i, gz(70_000, i)).get(0)));
        assertEquals(ProfileStore.BUSY, store.accept(A, "alice", StasisNet.ProfileChunk.split(1, gz(70_000, 1)).get(0)).status());
        now += ProfileStore.TIMEOUT_MS + 1;   // the stale ones make room
        assertNull(store.accept(A, "alice", StasisNet.ProfileChunk.split(1, gz(70_000, 1)).get(0)));
    }

    @Test
    void oneAssemblyPerPlayerANewStartReplacesIt() {
        var first = StasisNet.ProfileChunk.split(1, gz(70_000, 1));
        var second = StasisNet.ProfileChunk.split(2, gz(70_000, 2));
        store.accept(A, "alice", first.get(0));
        now += ProfileStore.START_INTERVAL_MS;
        store.accept(A, "alice", second.get(0));
        assertEquals(1, store.inFlight());
        assertNull(store.accept(A, "alice", first.get(1)), "the old upload's chunks are ignored");
        assertNull(store.accept(A, "alice", second.get(1)));
        assertEquals(ProfileStore.OK, store.accept(A, "alice", second.get(2)).status());
    }

    @Test
    void logoutDropsTheAssembly() {
        var cs = StasisNet.ProfileChunk.split(1, gz(70_000, 2));
        store.accept(A, "alice", cs.get(0));
        store.drop(A);
        assertEquals(0, store.inFlight());
        assertNull(store.accept(A, "alice", cs.get(1)));
    }

    @Test
    void sameSecondNamesDontOverwrite() throws IOException {
        Files.write(dir.resolve("20251215-120000-0123abcd.json.gz"), new byte[]{1});
        var r = upload(A, 1, gz(500, 1));
        assertEquals("20251215-120000-0123abcd-1", r.id());
        assertArrayEquals(new byte[]{1}, Files.readAllBytes(dir.resolve("20251215-120000-0123abcd.json.gz")));
    }

    @Test
    void directoryCapDeletesOldestStoredFilesOnly() throws IOException {
        // 500 old profiles plus a file of someone else's: the new one pushes the oldest out, the other file stays
        for (int i = 0; i < ProfileStore.DIR_MAX_FILES; i++) {
            Path p = dir.resolve(String.format("20240101-%06d-deadbeef.json.gz", i));
            Files.write(p, new byte[]{1});
            Files.setLastModifiedTime(p, java.nio.file.attribute.FileTime.fromMillis(1_700_000_000_000L + i * 1000L));
        }
        Files.write(dir.resolve("notes.txt"), new byte[]{1});
        Path staleTmp = dir.resolve("upload-123.tmp");
        Files.write(staleTmp, new byte[]{1});
        Files.setLastModifiedTime(staleTmp, java.nio.file.attribute.FileTime.fromMillis(1_700_000_000_000L));
        assertEquals(ProfileStore.OK, upload(A, 1, gz(500, 1)).status());
        assertTrue(Files.exists(dir.resolve("notes.txt")));
        assertTrue(!Files.exists(dir.resolve("20240101-000000-deadbeef.json.gz")), "oldest out");
        assertTrue(Files.exists(dir.resolve("20240101-000001-deadbeef.json.gz")));
        assertTrue(Files.exists(dir.resolve("20251215-120000-0123abcd.json.gz")));
        assertTrue(!Files.exists(staleTmp), "stale tmp out");
    }

    /** A directory the store can't list (pruning fails) still stores and counts the upload. */
    @Test
    void pruneFailureStillStores() throws IOException {
        Path d = dir.resolve("p");
        Files.createDirectories(d);
        store = new ProfileStore(d, () -> now);
        var perms = java.nio.file.attribute.PosixFilePermissions.fromString("-wx------");
        Files.setPosixFilePermissions(d, perms);   // (write and enter, no listing)
        try {
            var r = upload(A, 1, gz(500, 1));
            assertEquals(ProfileStore.OK, r.status());
            now += ProfileStore.START_INTERVAL_MS;
            assertEquals(ProfileStore.RATE_LIMITED, upload(A, 2, gz(500, 1)).status(), "counted towards the rate");
        } finally {
            Files.setPosixFilePermissions(d, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        }
        assertTrue(Files.exists(d.resolve("20251215-120000-0123abcd.json.gz")));
    }

    @Test
    void directoryByteCap() throws IOException {
        // two old 100 MiB-ish profiles (sparse) and a new one: over 200 MiB, so the oldest goes
        for (int i = 0; i < 2; i++) {
            Path p = dir.resolve(String.format("20240101-00000%d-deadbeef.json.gz", i));
            try (var f = new java.io.RandomAccessFile(p.toFile(), "rw")) {
                f.setLength(100L * 1024 * 1024);
            }
            Files.setLastModifiedTime(p, java.nio.file.attribute.FileTime.fromMillis(1_700_000_000_000L + i * 1000L));
        }
        assertEquals(ProfileStore.OK, upload(A, 1, gz(500, 1)).status());
        assertTrue(!Files.exists(dir.resolve("20240101-000000-deadbeef.json.gz")));
        assertTrue(Files.exists(dir.resolve("20240101-000001-deadbeef.json.gz")));
    }
}
