package org.erisia.stasis.client.report;

import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What players wrote and other players' names stay out of an F7 report (the rules themselves: EA's PrivacyTest). */
class ReportPrivacyTest {
    @Test
    void savedDataLosesItsTextsButDoesNotTakeWordsFromTheRest() {
        ReportPrivacy p = new ReportPrivacy("Alice");
        CompoundTag sign = new CompoundTag();
        sign.putString("line", "my secret base");
        sign.putString("facing", "north");
        sign.putInt("n", 4);
        String s = p.tag(sign).toString();
        assertFalse(s.contains("secret"), s);
        assertTrue(s.contains("4"), s);
        assertEquals("Facing: north", p.scrub("Facing: north"));
        assertTrue(p.text("hunter2").startsWith("~"));
        assertEquals("", p.text(""));
    }

    @Test
    void othersNamesGoAndTheReportersOwnStays() {
        ReportPrivacy p = new ReportPrivacy("Alice");
        p.name("Alice");
        p.name("Bob_7");
        p.name(null);
        JsonObject o = new JsonObject();
        o.addProperty("a", "Alice stood by Bob_7");
        String s = p.scrub(o).toString() + p.scrub("[12:34:56] Bob_7 fell near 100, 64, -2000 (26.3.0.119-beta)");
        assertFalse(s.contains("Bob_7"), s);
        assertTrue(s.contains("Alice stood by ~"), s);
        assertTrue(s.contains("[12:34:56]") && s.contains("100, 64, -2000 (26.3.0.119-beta)"), s);
    }
}
