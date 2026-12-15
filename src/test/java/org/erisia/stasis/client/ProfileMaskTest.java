package org.erisia.stasis.client;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The GPU profiler's masks (StasisPost.applyMask): each zeroes only its feature class's counts, and stasis.fsh really
 * tests those slots (a slot renamed in the shader would leave a mask measuring nothing).
 */
class ProfileMaskTest {
    static final int[][] SLOTS = {
        {StasisPost.MASK_RIFTS, 218, 250, 1596},
        {StasisPost.MASK_FIELDS, 24},
        {StasisPost.MASK_LIGHTNING, 256, 4799},
        {StasisPost.MASK_DEEPS, 31, 1900, 1312, 187}};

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
        float[] d = new float[StasisPost.SLOTS];
        Arrays.fill(d, 3f);
        StasisPost.applyMask(d, 0);
        for (float v : d) assertEquals(3f, v);
    }

    @Test
    void theShaderTestsTheMaskedSlots() throws IOException {
        String s = DataSlotsTest.shader();
        for (int[] m : SLOTS)
            for (int k = 1; k < m.length; k++) assertTrue(s.contains("data(" + m[k] + ")"), "stasis.fsh reads data(" + m[k] + ")");
    }
}
