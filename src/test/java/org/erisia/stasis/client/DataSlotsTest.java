package org.erisia.stasis.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * StasisPost's data-texture slots against stasis.fsh: the static deeps' inhale and the possessed eyes don't share a slot
 * (the fourth rift's inhale was written to 1600, the eye count's slot: review of 2026-11-09), and the shader reads them
 * where Java writes them.
 */
class DataSlotsTest {
    static String shader() throws IOException {
        try (InputStream in = DataSlotsTest.class.getResourceAsStream("/assets/stasisdelvers/shaders/post/stasis.fsh")) {
            assertTrue(in != null, "stasis.fsh on the classpath");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static boolean overlap(int a0, int aLen, int b0, int bLen) {
        return a0 < b0 + bLen && b0 < a0 + aLen;
    }

    @Test
    void inhaleAndEyesDoNotShareSlots() {
        int eyes = 1 + 3 * StasisPost.MAX_EYES;
        assertFalse(overlap(StasisPost.INHALE, 4, StasisPost.POSSESSED, eyes),
            "inhale " + StasisPost.INHALE + "..+3 against the possessed eyes " + StasisPost.POSSESSED + "..+" + (eyes - 1));
        assertFalse(overlap(StasisPost.INHALE, 4, 1596, 1), "the strain on reality (1596)");
        assertFalse(overlap(StasisPost.INHALE, 4, 1808, 4), "the eyes' pitches (1808..1811)");
    }

    @Test
    void theShaderReadsTheSameSlots() throws IOException {
        String s = shader();
        assertTrue(s.contains("data(" + StasisPost.INHALE + " + hk.idx)") && s.contains("data(" + StasisPost.INHALE + " + i)"),
            "stasis.fsh reads the inhale at " + StasisPost.INHALE + " + i");
        assertTrue(s.contains("int(data(" + StasisPost.POSSESSED + "))"), "stasis.fsh reads the eye count at " + StasisPost.POSSESSED);
    }
}
