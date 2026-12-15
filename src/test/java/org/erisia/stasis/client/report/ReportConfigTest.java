package org.erisia.stasis.client.report;

import com.electronwill.nightconfig.core.CommentedConfig;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The client config loads from nothing and from an old file (a null in a validator crashed every client: AdventurAgent 2026-12-15). */
class ReportConfigTest {
    @Test
    void dataPathValidatorTakesNull() {
        assertFalse(ReportConfig.validDataPath(null));
        assertFalse(ReportConfig.validDataPath("vulkan"));
        assertTrue(ReportConfig.validDataPath("ubo"));
        assertTrue(ReportConfig.validDataPath("texture"));
    }

    @Test
    void emptyConfigIsCorrectedToTheDefaults() {
        CommentedConfig c = CommentedConfig.inMemory();
        assertDoesNotThrow(() -> ReportConfig.SPEC.correct(c));
        assertEquals("ubo", c.get("view.postDataPath"));
    }

    @Test
    void anOldFileWithoutTheKeyIsCorrected() {
        CommentedConfig c = CommentedConfig.inMemory();
        c.set("bugReport.includeChat", false);
        assertDoesNotThrow(() -> ReportConfig.SPEC.correct(c));
        assertEquals("ubo", c.get("view.postDataPath"));
    }
}
