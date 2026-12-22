package org.erisia.stasis;

import org.erisia.stasis.towergen.Layout;
import org.erisia.stasis.towergen.Library;
import org.erisia.stasis.towergen.RefusedException;
import org.erisia.stasis.towergen.TowerGen;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Refused and disallowed towers as the console says them: which boom, what to change, in poles (wording review 2026-12-18). */
class TowerRefusalTextTest {
    @Test
    void aStayRefusalNamesTheBoomAndTheOneAboveIt() {
        // StayRuleTest's layout: E booms at y10 (L16) and y13, the first's stays have no room under the second
        Layout l = new Layout(40, List.of(new Layout.Boom(10, 0, 16), new Layout.Boom(13, 0, 6)));
        RefusedException ex = assertThrows(RefusedException.class, () -> new TowerGen(Library.shared()).build(l, 1.0));
        assertEquals("the east boom at height 9 is too close under the one at 12 for its stays: shorten it to 5, or move them apart.",
            TowerStructure.refusalText(ex.refusal));
    }

    @Test
    void ruleBreaksInPoles() {
        assertEquals("the mast needs at least 2 poles.", TowerStructure.invalidText(new Layout(3, List.of()), "raw"));
        assertEquals("the mast can have at most 98 poles.", TowerStructure.invalidText(new Layout(101, List.of()), "raw"));
        assertEquals("the north boom at height 4 needs at least 2 poles.",
            TowerStructure.invalidText(new Layout(10, List.of(new Layout.Boom(5, 3, 1))), "raw"));
        assertEquals("the north boom at height 8 needs at least 2 mast poles above it.",
            TowerStructure.invalidText(new Layout(10, List.of(new Layout.Boom(9, 3, 1))), "raw"));
        assertEquals("the west boom at height 3 is too long: at most 6 poles there.",
            TowerStructure.invalidText(new Layout(10, List.of(new Layout.Boom(4, 2, 7))), "raw"));
    }
}
