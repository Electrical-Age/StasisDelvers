package org.erisia.stasis.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The GPU profiler's masks (StasisPost.applyMask): each zeroes only its feature class's counts (or sets only its skip
 * flags), and stasis.fsh really tests those slots (a slot renamed in the shader would leave a mask measuring nothing).
 */
class ProfileMaskTest {
    static final int[][] SLOTS = {
        {StasisPost.MASK_RIFTS, 218, 250, 1596},
        {StasisPost.MASK_FIELDS, 24},
        {StasisPost.MASK_LIGHTNING, 256, 4799},
        {StasisPost.MASK_DEEPS, 31, 1900, 1312, 187}};
    /** The skip flags: set to 1 (0 draws). */
    static final int[][] FLAGS = {
        {StasisPost.MASK_SHIELDS, StasisPost.SKIP_SHIELDS},
        {StasisPost.MASK_RIFT_VOL, StasisPost.SKIP_RIFT_VOL}};

    @Test
    void eachMaskZeroesItsSlotsOnly() {
        for (int[] m : SLOTS) {
            float[] d = new float[StasisPost.SLOTS];
            Arrays.fill(d, 3f);
            StasisPost.applyMask(d, m[0]);
            int zeroed = 0;
            for (int i = 0; i < d.length; i++) if (d[i] == 0) zeroed++;
            assertEquals(m.length - 1, zeroed, "mask " + m[0]);
            for (int k = 1; k < m.length; k++) assertEquals(0f, d[m[k]], "mask " + m[0] + " slot " + m[k]);
        }
        for (int[] m : FLAGS) {
            float[] d = new float[StasisPost.SLOTS];
            StasisPost.applyMask(d, m[0]);
            int set = 0;
            for (float v : d) if (v != 0) set++;
            assertEquals(m.length - 1, set, "mask " + m[0]);
            for (int k = 1; k < m.length; k++) assertEquals(1f, d[m[k]], "mask " + m[0] + " slot " + m[k]);
        }
        float[] d = new float[StasisPost.SLOTS];
        Arrays.fill(d, 3f);
        StasisPost.applyMask(d, 0);
        for (float v : d) assertEquals(3f, v);
    }

    @Test
    void theShaderTestsTheMaskedSlots() throws IOException {
        String s = DataSlotsTest.shader();
        for (int[][] all : new int[][][]{SLOTS, FLAGS})
            for (int[] m : all)
                for (int k = 1; k < m.length; k++) assertTrue(s.contains("data(" + m[k] + ")"), "stasis.fsh reads data(" + m[k] + ")");
    }
}
