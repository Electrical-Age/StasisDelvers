package org.erisia.stasis.client.report;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * log.txt without chat: the client log carries every chat line, whispers too (review of 2026-11-09).
 */
class PackagerTest {
    static final Redactor RED = new Redactor(List.of("/opt/game/instance"), "play.example.org:25565", null);
    static final List<String> HEAD = List.of(
        "[10Nov2026 12:00:00.000] [main/INFO] [ne.fm.lo.FMLLoader/]: Starting FancyModLoader",
        "[10Nov2026 12:00:01.000] [Render thread/INFO] [mi.cl.gu.co.ChatComponent/]: [System] [CHAT] Welcome to the server");
    static final List<String> TAIL = List.of(
        "[10Nov2026 12:01:00.000] [Render thread/INFO] [mi.cl.gu.co.ChatComponent/]: [CHAT] <Alice> my secret plans",
        "[10Nov2026 12:01:01.000] [Render thread/INFO] [mi.cl.gu.co.ChatComponent/]: [System] [CHAT] Bob whispers to you: meet at spawn",
        "[10Nov2026 12:01:02.000] [Render thread/INFO] [mi.cl.gu.co.ChatComponent/]: [Not Secure] [CHAT] <Carol> unsigned",
        "[10Nov2026 12:01:03.000] [Server thread/INFO] [ne.mi.se.MinecraftServer/]: <Alice> my secret plans",
        "[10Nov2026 12:01:04.000] [Server thread/INFO] [ne.mi.se.MinecraftServer/]: [Not Secure] <Carol> unsigned",
        "[10Nov2026 12:01:04.100] [Server thread/INFO] [ne.mi.se.MinecraftServer/]: [[Red] Carol] said secret plans",
        "[10Nov2026 12:01:04.200] [Server thread/INFO] [ne.mi.se.MinecraftServer/]: * Carol hides secret plans",
        "[10Nov2026 12:01:05.000] [Server thread/WARN] [ne.mi.se.MinecraftServer/]: Can't keep up! Is the server overloaded?",
        "[10Nov2026 12:01:06.000] [Render thread/ERROR] [stasisdelvers/]: Stasis post chain failed <java.io.IOException>");

    @Test
    void theLogHasNoChat() {
        String log = Packager.logText(HEAD, TAIL, RED);
        for (String secret : List.of("Welcome to the server", "secret plans", "meet at spawn", "unsigned"))
            assertFalse(log.contains(secret), "chat left in the log: " + secret + "\n" + log);
        assertTrue(log.contains("Starting FancyModLoader") && log.contains("Can't keep up") && log.contains("Stasis post chain failed"),
            "the rest of the log stays\n" + log);
        assertTrue(log.contains("8 chat lines left out"), log);
    }

    @Test
    void reportsOfTheOldKindAreNotUploaded(@org.junit.jupiter.api.io.TempDir java.nio.file.Path root) throws Exception {
        java.nio.file.Path pending = java.nio.file.Files.createDirectories(Packager.pending(root));
        for (String n : List.of("incognito-20261230-120000-Alice-0001.zip", "stasis-20270101-120000-Alice-0002.zip")) java.nio.file.Files.writeString(pending.resolve(n), "x");
        org.junit.jupiter.api.Assertions.assertEquals(List.of("stasis-20270101-120000-Alice-0002.zip"), Packager.sendable(root));
        org.junit.jupiter.api.Assertions.assertEquals(2, Packager.pendingNames(root).size());
    }

    @Test
    void aSentReportKeepsItsReceiptUntilItGoes(@org.junit.jupiter.api.io.TempDir java.nio.file.Path root) throws Exception {
        java.nio.file.Path pending = java.nio.file.Files.createDirectories(Packager.pending(root)), sent = Packager.sent(root);
        java.nio.file.Files.writeString(pending.resolve("a.zip"), "x");
        Packager.markSent(root, "a.zip");
        Packager.receipt(root, "a.zip", "STASIS-7K3FQ2X9");
        assertTrue(java.nio.file.Files.readString(sent.resolve("a.receipt.txt")).startsWith("STASIS-7K3FQ2X9"));
        Packager.deleteWithReceipt(sent.resolve("a.zip"));
        try (var left = java.nio.file.Files.list(sent)) {
            assertTrue(left.findAny().isEmpty());
        }
    }
}
