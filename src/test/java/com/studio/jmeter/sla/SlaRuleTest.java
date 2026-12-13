package com.studio.jmeter.sla;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SlaRuleTest {

    @Test
    void identifiesMetricColumnsAndUnits() {
        assertFalse(SlaRule.isMetricColumn("Label"));
        assertTrue(SlaRule.isMetricColumn("Average"));
        assertTrue(SlaRule.isMetricColumn("90% Line"));
        assertTrue(SlaRule.isMetricColumn("Error %"));
        assertEquals("ms", SlaRule.unitForColumn("90% Line"));
        assertEquals("%", SlaRule.unitForColumn("Error %"));
        assertEquals("/sec", SlaRule.unitForColumn("Throughput"));
    }

    @Test
    void evaluatesGreaterOrEqualAndRedOnlyMode() {
        Map<String, Double> map = new LinkedHashMap<String, Double>();
        map.put("Average", 500.0);
        map.put("90% Line", 5000.0);
        map.put("Error %", 1.0);

        SlaRule redOnly = new SlaRule(map, false);
        assertEquals(SlaRule.Status.BREACH_RED, redOnly.evaluate("Average", 500L)); // >= works
        assertEquals(SlaRule.Status.BREACH_RED, redOnly.evaluate("90% Line", "5,000 ms"));
        assertEquals(SlaRule.Status.NONE, redOnly.evaluate("90% Line", 4999L));
        assertEquals(SlaRule.Status.BREACH_RED, redOnly.evaluate("Error %", 0.01)); // 1.0% >= 1.0%
        assertEquals(SlaRule.Status.NONE, redOnly.evaluate("Error %", "0.50%"));
        assertEquals(SlaRule.Status.NONE, redOnly.evaluate("Max", 9999L)); // not configured
    }

    @Test
    void evaluatesGreenYellowRedWhenEnabled() {
        Map<String, Double> map = new LinkedHashMap<String, Double>();
        map.put("90% Line", 5000.0);

        SlaRule gvr = new SlaRule(map, true);
        assertEquals(SlaRule.Status.PASS_GREEN, gvr.evaluate("90% Line", 4700L));   // < 95% (4750)
        assertEquals(SlaRule.Status.WARN_YELLOW, gvr.evaluate("90% Line", 4750L));  // == 95%
        assertEquals(SlaRule.Status.WARN_YELLOW, gvr.evaluate("90% Line", 4999L));  // 95%..99.9%
        assertEquals(SlaRule.Status.BREACH_RED, gvr.evaluate("90% Line", 5000L));   // >= 100%
    }
}
