package org.erisia.stasis.client;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The GPU profile's scene section (StasisPost.scene): what the slots held, by kind. */
class ProfileSceneTest {
    static int field(float[] d, int i, float x, float y, float z, float r, float kind) {
        int o = StasisPost.FIELD_BASE + StasisPost.FIELD_STRIDE * i;
        d[o] = x;
        d[o + 1] = y;
        d[o + 2] = z;
        d[o + 3] = r;
        d[o + 6] = kind;
        for (int k = 0; k < 4; k++) d[o + StasisPost.STRETCH_OFF + k] = 1;
        return o;
    }

    @Test
    void countsByKind() {
        assertTrue(StasisPost.scene(null).isEmpty());
        float[] d = new float[StasisPost.SLOTS];
        d[19] = d[20] = d[21] = 0.5f;
        field(d, 0, 0, 0, 0, 10, 0);                                    // round, the camera inside
        int o = field(d, 1, 100, 0, 0, 10, 1);                          // a column, failing past 0.25
        d[o + 5] = 0.5f;
        o = field(d, 2, 0, 0, 100, 10, 0);                              // collapsing, stretched east
        d[o + 4] = 0.3f;
        d[o + StasisPost.STRETCH_OFF] = 2;
        field(d, 3, -50, 0, 0, 5, -1);                                  // a lull
        o = field(d, 4, 0, 0, -60, 8, 2);                               // a remnant (failing 1)
        d[o + 5] = 1;
        d[24] = 5;
        d[218] = 2;
        d[220] = 30.5f;    // static deep 0 at 30 blocks
        d[221] = 0.5f;
        d[222] = 0.5f;
        d[223] = 20;
        d[240] = 1;
        d[225] = 0.5f;     // static deep 1 at 10 blocks, half strength
        d[226] = 10.5f;
        d[227] = 0.5f;
        d[228] = 16;
        d[241] = 0.5f;
        d[31] = 3;
        d[256] = 12;
        d[4799] = 2;
        // field 1's box off screen, field 2's a corner of it; the rest unwritten (no cull)
        System.arraycopy(FieldBounds.NONE, 0, d, FieldBounds.BASE + 4, 4);
        System.arraycopy(new float[]{0.5f, 0.5f, 0.9f, 0.9f}, 0, d, FieldBounds.BASE + 8, 4);
        Map<String, Object> s = StasisPost.scene(d);
        assertEquals(3, s.get("fields"));
        assertEquals(1, s.get("fields_column"));
        assertEquals(1, s.get("fields_stretched"));
        assertEquals(1, s.get("fields_failing"));
        assertEquals(1, s.get("fields_collapsing"));
        assertEquals(3, s.get("fields_eddy_mist"));   // (the failing column, the collapse and the remnant)
        assertEquals(1, s.get("lulls"));
        assertEquals(1, s.get("remnants"));
        assertEquals(4, s.get("field_slots_on_screen"));
        assertEquals(3, s.get("field_slots_full_screen"));
        assertEquals(true, s.get("camera_in_field"));
        assertEquals(2, s.get("static_deeps"));
        assertEquals(10.0, s.get("static_deep_nearest_m"));
        assertEquals(8.0, s.get("static_deep_nearest_radius"));
        assertEquals(3, s.get("drifting_deeps"));
        assertEquals(true, s.get("bolts_active"));
        // outside every field
        d[StasisPost.FIELD_BASE + 3] = 0.5f;
        assertEquals(false, StasisPost.scene(d).get("camera_in_field"));
    }
}
