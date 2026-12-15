package org.erisia.stasis.client.profile;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import net.neoforged.neoforge.common.NeoForge;
import org.erisia.stasis.ProfileStore;
import org.erisia.stasis.StasisDelvers;
import org.erisia.stasis.StasisNet;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * GPU profiles, client side of the upload (docs/gpu-profile.md): sends a finished profile to the server in
 * StasisNet.ProfileChunk pieces and waits for its StasisNet.ProfileAck. The server (ProfileStore) stores the bytes
 * as they are; the profiler (Part B, /stasisprofile) has already saved the same bytes in {@code <game>/stasisprofiles/}.
 */
public final class ProfileUpload {
    private ProfileUpload() {
    }

    /** Chunks sent per client tick (2 x 30 KB: a 2 MiB upload takes ~2 s; a typical 50-200 KB one, a few ticks). */
    static final int CHUNKS_PER_TICK = 2;
    /** How long to wait for the ack after the last chunk went out. */
    static final long ACK_WAIT_MS = 15_000;
    static final String SAVED = "saved in stasisprofiles/";

    private static final class Upload {
        final int id;
        final List<StasisNet.ProfileChunk> chunks;
        final Consumer<String> result;
        int next;
        long lastSent;

        Upload(int id, List<StasisNet.ProfileChunk> chunks, Consumer<String> result) {
            this.id = id;
            this.chunks = chunks;
            this.result = result;
        }
    }

    private static Upload cur;
    private static boolean registered;

    /**
     * Upload one gzipped profile to the server.
     * <ul>
     * <li>Call on the client (render) thread. Never throws.</li>
     * <li>{@code result} is called exactly once, on the client thread, with one line for chat:
     *   "uploaded as &lt;id&gt;"; "server doesn't take profiles; saved in stasisprofiles/, post it in Discord";
     *   "rate limited (...); saved in stasisprofiles/"; or another refusal/error, also ending in "saved in stasisprofiles/".
     *   It may be called before send returns (no connection, no channel, a bad argument, an upload already running).</li>
     * <li>{@code gz}: the gzipped JSON as written to disk, 2 bytes .. 2 MiB (StasisNet.ProfileChunk.TOTAL_MAX), starting
     *   with the gzip magic 1f 8b (the server refuses anything else). The array is not copied; don't change it after.</li>
     * <li>One upload at a time: a second send while one runs is answered at once ("an upload is already running").</li>
     * <li>Chunks go out CHUNKS_PER_TICK a tick; the server's answer is awaited up to 15 s after the last one. Leaving
     *   the server before it answers gives "disconnected ...".</li>
     * </ul>
     */
    public static void send(byte[] gz, Consumer<String> result) {
        try {
            init();
            if (cur != null) {
                safe(result, "an upload is already running; " + SAVED);
                return;
            }
            var conn = Minecraft.getInstance().getConnection();
            if (conn == null) {
                safe(result, "not connected to a server; " + SAVED);
                return;
            }
            if (!conn.hasChannel(StasisNet.ProfileChunk.TYPE)) {
                safe(result, "server doesn't take profiles; " + SAVED + ", post it in Discord");
                return;
            }
            if (gz == null || gz.length < 2 || gz.length > StasisNet.ProfileChunk.TOTAL_MAX) {
                int n = gz == null ? 0 : gz.length;
                safe(result, (n < 2 ? "empty profile" : "too big to upload (" + n / 1024 + " KB, at most " + StasisNet.ProfileChunk.TOTAL_MAX / 1024 + " KB)")
                    + "; " + SAVED);
                return;
            }
            if ((gz[0] & 0xff) != 0x1f || (gz[1] & 0xff) != 0x8b) {
                safe(result, "not a gzip file, not uploaded; " + SAVED);
                return;
            }
            int id = ThreadLocalRandom.current().nextInt();
            cur = new Upload(id, StasisNet.ProfileChunk.split(id, gz), result);
            pump(Minecraft.getInstance());
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError v) throw v;
            StasisDelvers.LOG.warn("GPU profile upload failed to start", t);
            cur = null;
            safe(result, "upload failed: " + t + "; " + SAVED);
        }
    }

    /** The chat text for a server status (ProfileStore's constants). */
    static String text(String status, String id) {
        return switch (status) {
            case ProfileStore.OK -> "uploaded as " + id;
            case ProfileStore.RATE_LIMITED -> "rate limited (the server takes one profile per player per " + ProfileStore.RATE_INTERVAL_MS / 60_000 + " minutes, " + ProfileStore.PER_DAY
                + " a day, and a new upload at most every " + ProfileStore.START_INTERVAL_MS / 1000 + " s and " + ProfileStore.STARTS_PER_HOUR + " an hour); " + SAVED;
            case ProfileStore.BUSY -> "the server is busy with other uploads, try again in a minute; " + SAVED;
            case ProfileStore.TIMED_OUT -> "the server dropped the upload (too slow); " + SAVED;
            case ProfileStore.WRITE_FAILED -> "the server could not store it; " + SAVED;
            default -> "the server refused the upload (" + status + "); " + SAVED;
        };
    }

    private static synchronized void init() {
        if (registered) return;
        registered = true;
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> tick());
        StasisNet.profileSink = a -> Minecraft.getInstance().execute(() -> ack(a));
    }

    static void tick() {
        Upload u = cur;
        if (u == null) return;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.getConnection() == null) {
                finish(u, "disconnected before the server answered; " + SAVED);
                return;
            }
            if (u.next < u.chunks.size()) pump(mc);
            else if (Util.getMillis() - u.lastSent > ACK_WAIT_MS) finish(u, "no answer from the server; " + SAVED);
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError v) throw v;
            StasisDelvers.LOG.warn("GPU profile upload failed", t);
            finish(u, "upload failed: " + t + "; " + SAVED);
        }
    }

    private static void pump(Minecraft mc) {
        Upload u = cur;
        if (u == null || mc.getConnection() == null) return;
        for (int i = 0; i < CHUNKS_PER_TICK && u.next < u.chunks.size(); i++) {
            ClientPacketDistributor.sendToServer(u.chunks.get(u.next++));
            u.lastSent = Util.getMillis();
        }
    }

    static void ack(StasisNet.ProfileAck a) {
        Upload u = cur;
        if (u == null || a.uploadId() != u.id) return;   // (a late or stray ack)
        finish(u, text(a.status(), a.id()));
    }

    private static void finish(Upload u, String text) {
        if (cur != u) return;
        cur = null;
        safe(u.result, text);
    }

    private static void safe(Consumer<String> result, String text) {
        try {
            result.accept(text);
        } catch (Throwable t) {
            if (t instanceof VirtualMachineError v) throw v;
            StasisDelvers.LOG.warn("GPU profile upload callback failed", t);
        }
    }
}
