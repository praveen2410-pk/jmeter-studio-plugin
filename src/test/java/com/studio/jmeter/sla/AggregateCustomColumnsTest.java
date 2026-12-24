package com.studio.jmeter.sla;

import com.studio.jmeter.sla.AggregateColumnConfig.ColumnEntry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.prefs.Preferences;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AggregateCustomColumnsTest {

    @Test
    void configRoundTripPersistsSelectedColumns() throws Exception {
        Preferences prefs = Preferences.userRoot().node("com/studio/jmeter/sla/col-test/" + System.nanoTime());
        try {
            List<ColumnEntry> list = new ArrayList<ColumnEntry>();
            for (ColumnEntry c : AggregateColumnConfig.defaultConfig().columns) {
                if (AggregateColumnConfig.COL_SUCCESS_COUNT.equals(c.key)
                        || AggregateColumnConfig.COL_FAIL_COUNT.equals(c.key)) {
                    list.add(c.withVisible(true));
                } else if (AggregateColumnConfig.COL_SENT_KB.equals(c.key)) {
                    list.add(c.withVisible(false));
                } else {
                    list.add(c);
                }
            }
            AggregateColumnConfig custom = new AggregateColumnConfig(list, false);
            AggregateColumnConfig.saveActive(prefs, custom);

            AggregateColumnConfig loaded = AggregateColumnConfig.loadActive(prefs);
            assertEquals(custom.columns.size(), loaded.columns.size());
            assertTrue(loaded.visibleColumns().stream().anyMatch(
                    c -> AggregateColumnConfig.COL_SUCCESS_COUNT.equals(c.key)));
            assertTrue(loaded.visibleColumns().stream().anyMatch(
                    c -> AggregateColumnConfig.COL_FAIL_COUNT.equals(c.key)));
            assertFalse(loaded.visibleColumns().stream().anyMatch(
                    c -> AggregateColumnConfig.COL_SENT_KB.equals(c.key)));
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    void customTableModelShowsSuccessFailAndHidesIgnoredColumns() {
        String[] baseCols = {
            "Label", "# Samples", "Average", "Median", "90% Line", "95% Line", "99% Line",
            "Min", "Max", "Error %", "Throughput", "Received KB/sec", "Sent KB/sec"
        };
        Object[][] baseRows = {
            {"Login", 10L, 120L, 110L, 200L, 220L, 250L, 80L, 260L, "10.00%", "5.0/sec", "1.2", "0.5"},
            {"TOTAL", 10L, 120L, 110L, 200L, 220L, 250L, 80L, 260L, "10.00%", "5.0/sec", "1.2", "0.5"}
        };
        DefaultTableModel base = new DefaultTableModel(baseRows, baseCols);

        CustomVarAggregator agg = new CustomVarAggregator();
        for (int i = 0; i < 9; i++) {
            agg.recordDirectVariables("Login", true, Collections.<String, String>emptyMap());
        }
        agg.recordDirectVariables("Login", false, Collections.<String, String>emptyMap());

        List<ColumnEntry> entries = new ArrayList<ColumnEntry>();
        entries.add(new ColumnEntry(AggregateColumnConfig.COL_LABEL, "Label", true));
        entries.add(new ColumnEntry(AggregateColumnConfig.COL_SAMPLES, "# Samples", true));
        entries.add(new ColumnEntry(AggregateColumnConfig.COL_SUCCESS_COUNT, "Success Count", true));
        entries.add(new ColumnEntry(AggregateColumnConfig.COL_FAIL_COUNT, "Fail Count", true));
        entries.add(new ColumnEntry(AggregateColumnConfig.COL_AVERAGE, "Average", true));
        entries.add(new ColumnEntry(AggregateColumnConfig.COL_SENT_KB, "Sent KB/sec", false));

        AggregateColumnConfig cfg = new AggregateColumnConfig(entries, false);
        AggregateCustomTableModel model = new AggregateCustomTableModel(base, null, agg, cfg);
        JTable table = new JTable(model);

        assertEquals(5, table.getColumnCount());
        assertEquals(Arrays.asList("Label", "# Samples", "Success Count", "Fail Count", "Average"),
                Arrays.asList(
                        table.getColumnName(0), table.getColumnName(1), table.getColumnName(2),
                        table.getColumnName(3), table.getColumnName(4)));

        assertEquals(9L, table.getValueAt(0, 2));
        assertEquals(1L, table.getValueAt(0, 3));
        assertEquals(9L, table.getValueAt(1, 2));
        assertEquals(1L, table.getValueAt(1, 3));

        agg.clear();
        assertEquals(0L, agg.getSuccessCount(null, "Login"));
        assertEquals(0L, agg.getFailCount(null, "Login"));
    }

    @Test
    void defaultPlacesSuccessFailAfterErrorPctAndSupportsRowReordering() {
        List<ColumnEntry> def = AggregateColumnConfig.defaultConfig().columns;
        int errIdx = -1, okIdx = -1, failIdx = -1;
        for (int i = 0; i < def.size(); i++) {
            String k = def.get(i).key;
            if (AggregateColumnConfig.COL_ERROR_PCT.equals(k)) errIdx = i;
            if (AggregateColumnConfig.COL_SUCCESS_COUNT.equals(k)) okIdx = i;
            if (AggregateColumnConfig.COL_FAIL_COUNT.equals(k)) failIdx = i;
        }
        assertEquals(errIdx + 1, okIdx);
        assertEquals(errIdx + 2, failIdx);

        AggregateColumnsDialog.ColumnsModel cm = new AggregateColumnsDialog.ColumnsModel(AggregateColumnConfig.defaultConfig());
        assertEquals(-1, cm.moveStep(0, 1)); // Label stays pinned
        int moved = cm.moveStep(okIdx, -1);
        assertEquals(okIdx - 1, moved);
        assertEquals(AggregateColumnConfig.COL_SUCCESS_COUNT, cm.entries.get(okIdx - 1).key);

        int dropped = cm.moveToInsertIndex(failIdx, 2);
        assertEquals(2, dropped);
        assertEquals(AggregateColumnConfig.COL_FAIL_COUNT, cm.entries.get(2).key);
    }

    @Test
    void computesSuccessAndFailRelativelyFromSamplesAndErrorPercentFallback() {
        String[] baseCols = {
            "Label", "# Samples", "Average", "Median", "90% Line", "95% Line", "99% Line",
            "Min", "Max", "Error %", "Throughput", "Received KB/sec", "Sent KB/sec"
        };
        Object[][] baseRows = {
            {"API_1", 20L, 120L, 110L, 200L, 220L, 250L, 80L, 260L, Double.valueOf(0.25), "5.0/sec", "1.2", "0.5"},
            {"API_2", 10L, 100L, 95L, 150L, 160L, 170L, 70L, 180L, "10.00%", "2.0/sec", "0.8", "0.4"},
            {"TOTAL", 30L, 113L, 105L, 190L, 210L, 240L, 70L, 260L, Double.valueOf(0.20), "7.0/sec", "2.0", "0.9"}
        };
        DefaultTableModel base = new DefaultTableModel(baseRows, baseCols);

        List<ColumnEntry> entries = new ArrayList<ColumnEntry>(AggregateColumnConfig.latencyAndPassFailPreset().columns);
        AggregateCustomTableModel model = new AggregateCustomTableModel(
                base, null, null, new AggregateColumnConfig(entries, false));
        int okCol = -1, failCol = -1;
        for (int c = 0; c < model.getColumnCount(); c++) {
            if ("Success Count".equals(model.getColumnName(c))) okCol = c;
            if ("Fail Count".equals(model.getColumnName(c))) failCol = c;
        }
        assertTrue(okCol >= 0 && failCol >= 0);
        assertEquals(15L, model.getValueAt(0, okCol));
        assertEquals(5L, model.getValueAt(0, failCol));
        assertEquals(9L, model.getValueAt(1, okCol));
        assertEquals(1L, model.getValueAt(1, failCol));
        assertEquals(24L, model.getValueAt(2, okCol));
        assertEquals(6L, model.getValueAt(2, failCol));
    }
}
