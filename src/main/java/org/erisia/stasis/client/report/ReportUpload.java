package org.erisia.stasis.client.report;

import mods.eln.api.Meters;
import mods.eln.bugreport.BugReports;
import mods.eln.bugreport.ReportZip;
import mods.eln.bugreport.Upload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.util.Util;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.erisia.stasis.BuildInfo;
import org.erisia.stasis.StasisDelvers;
import org.erisia.stasis.StasisNet;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Sending a saved bug report (docs/bug-reports.md): the message with [Send], the upload to the bug report service with
 * EA's Upload, then the request that the server sends EA's part (its machines nearby), which holds the same code. Nothing
 * is sent before the player presses Send. The address is the client's own setting, never one a server names. Client
 * thread, but for the upload itself.
 */
final class ReportUpload {
    private ReportUpload() {
    }

    /** A report of this session, for the request for EA's part: the server knows for a while where it was made. */
    private record Made(String link, int nonce, String note, String elnHost, long at, ClientPacketListener server) {
    }

    /** By file name: the last few. */
    private static final LinkedHashMap<String, Made> MADE = new LinkedHashMap<>();
    private static boolean uploading;

    static URI address() {
        return Upload.address(ReportConfig.uploadUrl());
    }

    /** The saved report's message. elnHost: where the server would send EA's part, null if it wouldn't. */
    static void offer(Minecraft mc, BugReport.Report r, Path zip, String elnHost) throws IOException {
        String name = zip.getFileName().toString();
        while (MADE.size() >= 10) MADE.pollFirstEntry();
        MADE.put(name, new Made(r.link, r.nonce, r.sentNote, elnHost, Util.getMillis(), mc.getConnection()));
        MutableComponent folder = Component.literal("[Open folder]").withStyle(ChatFormatting.GRAY)
            .withStyle(s -> s.withClickEvent(new ClickEvent.OpenFile(Packager.pending(r.root).toAbsolutePath())));
        BugReport.say(mc, Component.literal("Bug report saved on your PC (" + Meters.of(Files.size(zip), "B") + "): " + (r.shotIncluded ? "screenshot (with any chat on it), " : "")
            + "game log, system messages, inventory, what you look at, mods and settings, your name and coordinates."));
        URI to = address();
        if (to == null) {
            BugReport.say(mc, Component.literal("Uploading is off in your settings. Please post the file in the Discord bug channel. ").append(folder));
            return;
        }
        if (elnHost != null) BugReport.say(mc, Component.literal("Send also makes the server send the Electrical Age machines nearby, their programs and whole networks, with coordinates" + (r.sentNote.isEmpty() ? "" : " and your note")
            + (elnHost.equals(to.getHost()) ? "." : ", to " + elnHost + " (set by this server).")));
        BugReport.say(mc, Component.literal(ReportConfig.uploadUrl().equals(ReportConfig.DEFAULT_URL)
            ? "Uploads to " + to.getHost() + " for Baughn and the mods' maintainers, including AI agents. Deleted within 180 days."
            : "Uploads to " + to.getHost() + " (set in your config)."));
        BugReport.say(mc, Component.literal("[Send]").withStyle(ChatFormatting.GREEN).withStyle(s -> s.withClickEvent(new ClickEvent.RunCommand("/bugreport send " + name)))
            .append(Component.literal("  ")).append(folder));
    }

    /** /bugreport send [name]: null, or why not. */
    static String send(Minecraft mc, String which) {
        URI to = address();
        if (to == null) return "Uploading bug reports is off (bugReport.url in stasisdelvers-client.toml).";
        if (uploading) return "A bug report is being uploaded already.";
        Path root = BugReport.root();
        List<String> pending = Packager.sendable(root);   // (oldest first; only a name in the folder is taken)
        String file = which == null ? pending.isEmpty() ? null : pending.getLast()
            : pending.stream().filter(n -> n.equals(which) || n.equals(which + ".zip")).findFirst().orElse(null);
        if (file == null) return which == null ? "No unsent bug report." : "No unsent bug report named " + which + ".";
        uploading = true;
        BugReport.say(mc, Component.literal("Uploading..."));
        Thread.ofPlatform().daemon().name("stasis-bugreport").start(() -> {
            Upload.Result got = new Upload.Result(null, 0, 0);
            Throwable failed = null;
            try {
                Path zip = Packager.pending(root).resolve(file);
                got = Files.size(zip) > ReportZip.MAX_ZIP ? new Upload.Result(null, 413, 0)
                    : Upload.send(to, Files.readAllBytes(zip), BugReport.version(), BuildInfo.COMMIT, Duration.ofMinutes(5));
            } catch (Throwable t) {   // (whatever it is, the next upload must be possible)
                failed = t;
            }
            Upload.Result r = got;
            Throwable t = failed;
            mc.execute(() -> uploaded(mc, root, file, to, r, t));
        });
        return null;
    }

    private static void uploaded(Minecraft mc, Path root, String file, URI to, Upload.Result r, Throwable failed) {
        uploading = false;
        if (r.id() == null) {
            StasisDelvers.LOG.warn("Bug report {}: upload status {}", file, r.status(), failed);
            BugReport.say(mc, Component.literal("Upload failed (" + (failed == null ? BugReports.why(r, to) : BugReport.why(failed)) + "). The report is still saved; ")
                .withStyle(ChatFormatting.RED).append(Component.literal("[Try again]").withStyle(ChatFormatting.GREEN)
                    .withStyle(s -> s.withClickEvent(new ClickEvent.RunCommand("/bugreport send " + file)))));
            return;
        }
        StasisDelvers.LOG.info("Bug report {} uploaded as {}", file, r.id());
        BugReport.say(mc, Component.literal("Bug report sent as ").append(id(r.id())).append(". Please quote this ID when you tell us about the bug."));
        try {
            Packager.markSent(root, file);
            Packager.receipt(root, file, r.id());
        } catch (IOException | RuntimeException e) {
            StasisDelvers.LOG.warn("Could not mark bug report {} as sent", file, e);
        }
        Made n = MADE.remove(file);
        if (n == null || n.elnHost == null) return;
        if (n.server == null || n.server != mc.getConnection() || !n.server.hasChannel(StasisNet.ReportSend.TYPE) || Util.getMillis() - n.at > StasisNet.ReportSend.WITHIN_MS)
            machines(mc, "it's too long since you made it");
        else ClientPacketDistributor.sendToServer(new StasisNet.ReportSend(n.nonce, n.link, n.note));
    }

    /** The server's answer: EA's part has an ID too, or it wasn't sent. */
    static void part(StasisNet.ReportPart p) {
        Minecraft mc = Minecraft.getInstance();
        if (p.id().isEmpty()) machines(mc, p.problem());
        else BugReport.say(mc, Component.literal("The Electrical Age machines nearby were sent as ").append(id(p.id())).append("."));
    }

    private static void machines(Minecraft mc, String why) {
        BugReport.say(mc, Component.literal("The Electrical Age machines nearby weren't sent: " + why + ". If they matter, look at the machine later and use /eln bugreport.")
            .withStyle(ChatFormatting.YELLOW));
    }

    private static MutableComponent id(String id) {
        return Component.literal(id).withStyle(s -> s.withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent.CopyToClipboard(id))
            .withHoverEvent(new HoverEvent.ShowText(Component.literal("Click to copy " + id))));
    }
}
