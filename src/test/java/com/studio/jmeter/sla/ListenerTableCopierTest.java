package com.studio.jmeter.sla;

import java.awt.Component;
import java.awt.datatransfer.DataFlavor;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ListenerTableCopierTest {

    @Test
    void extractsHeadersLabelUnitsAndSlaColoredHtmlAndTsv() {
        DefaultTableModel model = new DefaultTableModel(
                new Object[][]{
                    {"GET /api/login", 10, 420, 1500, 0.0},
                    {"POST /api/orders", 10, 480, 2250, 0.025},
                    {"TOTAL", 20, 450, 2250, 0.0125}
                },
                new Object[]{"Label", "# Samples", "Average", "Max", "Error %"}
        );
        JTable table = new JTable(model);
        // Simulate JMeter's percentage renderer on Error % column
        table.getColumnModel().getColumn(4).setCellRenderer(new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object val,
                    boolean isSelected, boolean hasFocus, int row, int col) {
                JLabel lbl = (JLabel) super.getTableCellRendererComponent(t, val, isSelected, hasFocus, row, col);
                if (val instanceof Number) {
                    lbl.setText(String.format("%.2f%%", ((Number) val).doubleValue() * 100.0));
                }
                return lbl;
            }
        });

        Map<String, Double> thresholds = new LinkedHashMap<String, Double>();
        thresholds.put("Average", 500.0); // 420 -> green, 480 -> yellow (96% of 500), 450 -> green
        thresholds.put("Max", 1800.0);    // 1500 -> green, 2250 -> red (evaluated in ms even when displayed as sec!)
        thresholds.put("Error %", 1.0);   // 0.0% -> green, 2.50% -> red
        SlaTableHighlighter.apply(table, new SlaRule(thresholds, true));

        ListenerTableCopier.TableSnapshot snap = ListenerTableCopier.extract(table);
        String html = ListenerTableCopier.toHtml(snap);
        String tsv = ListenerTableCopier.toTsv(snap);

        // Average has <1000 values -> (ms); Max has all >=1000 values -> (sec) with 3 decimals
        assertTrue(tsv.startsWith("Label\t# Samples\tAverage (ms)\tMax (sec)\tError %\n"));
        assertTrue(tsv.contains("GET /api/login\t10\t420\t1.500\t0.00%\n"));
        assertTrue(tsv.contains("POST /api/orders\t10\t480\t2.250\t2.50%\n"));
        assertTrue(tsv.contains("TOTAL\t20\t450\t2.250\t1.25%\n"));

        // Verify HTML table contains blue centered headers, All Borders, centered numeric cells, and SLA colors
        assertTrue(html.contains("bgcolor=\"#1F4E78\""));
        assertTrue(html.contains("mso-border-alt:solid windowtext .5pt;"));
        assertTrue(html.contains("<th align=\"center\""));
        assertTrue(html.contains(">Label</th>"));
        assertTrue(html.contains(">Average (ms)</th>"));
        assertTrue(html.contains(">Max (sec)</th>"));
        assertTrue(html.contains("<td align=\"center\""));
        assertTrue(html.contains("POST /api/orders"));
        assertTrue(html.contains("bgcolor=\"#FFDADA\"")); // breach red
        assertTrue(html.contains("bgcolor=\"#FFF3C4\"")); // warn yellow
        assertTrue(html.contains("bgcolor=\"#DCF8E2\"")); // pass green
    }

    @Test
    void escapesHtmlCharactersInLabels() {
        DefaultTableModel model = new DefaultTableModel(
                new Object[][]{{"GET /search?q=a&b=<1>"}},
                new Object[]{"Label"}
        );
        JTable table = new JTable(model);
        ListenerTableCopier.TableSnapshot snap = ListenerTableCopier.extract(table);
        String html = ListenerTableCopier.toHtml(snap);
        assertTrue(html.contains("GET /search?q=a&amp;b=&lt;1&gt;"));
        assertTrue(html.startsWith("<!--StartFragment-->"));
        assertTrue(html.endsWith("<!--EndFragment-->"));
    }

    @Test
    void transferableUsesFragmentHtmlFlavorForWindowsCfHtmlCompatibility() throws Exception {
        ListenerTableCopier.HtmlAndTextTransferable t =
                new ListenerTableCopier.HtmlAndTextTransferable("<!--StartFragment--><table></table><!--EndFragment-->", "a\tb");
        assertTrue(t.isDataFlavorSupported(DataFlavor.fragmentHtmlFlavor));
        assertTrue(t.isDataFlavorSupported(DataFlavor.stringFlavor));
        assertFalse(t.isDataFlavorSupported(DataFlavor.allHtmlFlavor));
        assertFalse(t.isDataFlavorSupported(DataFlavor.selectionHtmlFlavor));
        assertEquals("a\tb", t.getTransferData(DataFlavor.stringFlavor));
        assertFalse(SlaHighlighterInstaller.isTestRunning());
    }

    @Test
    void editDialogTogglesBetweenMsAndSecWithThreeDecimalsAndPreservesSla() {
        DefaultTableModel model = new DefaultTableModel(
                new Object[][]{
                    {"Login", 1, 5001},
                    {"Health", 1, 937}
                },
                new Object[]{"Label", "# Samples", "Average"}
        );
        JTable table = new JTable(model);
        Map<String, Double> thresholds = new LinkedHashMap<String, Double>();
        thresholds.put("Average", 1500.0);
        SlaTableHighlighter.apply(table, new SlaRule(thresholds, true));

        EditTableContentDialog dlg = new EditTableContentDialog(table, "Aggregate Report", null);
        // Starts in ms because row 2 (937) is < 1000
        ListenerTableCopier.TableSnapshot msSnap = dlg.buildFilteredSnapshot();
        assertEquals("Average (ms)", msSnap.headers.get(2));
        assertEquals("5001", msSnap.rows.get(0).get(2).text);
        assertEquals("937", msSnap.rows.get(1).get(2).text);

        // Switch radio to sec -> header becomes (sec) and values are /1000 with 3 decimals
        dlg.applyTimeUnit(true);
        ListenerTableCopier.TableSnapshot secSnap = dlg.buildFilteredSnapshot();
        assertEquals("Average (sec)", secSnap.headers.get(2));
        assertEquals("5.001", secSnap.rows.get(0).get(2).text);
        assertEquals(SlaRule.Status.BREACH_RED, secSnap.rows.get(0).get(2).status);
        assertEquals("0.937", secSnap.rows.get(1).get(2).text);
        assertEquals(SlaRule.Status.PASS_GREEN, secSnap.rows.get(1).get(2).status);

        // Switch back to ms -> restores exact ms values
        dlg.applyTimeUnit(false);
        ListenerTableCopier.TableSnapshot backMs = dlg.buildFilteredSnapshot();
        assertEquals("Average (ms)", backMs.headers.get(2));
        assertEquals("5001", backMs.rows.get(0).get(2).text);
        assertEquals("937", backMs.rows.get(1).get(2).text);
        dlg.dispose();
    }
}
