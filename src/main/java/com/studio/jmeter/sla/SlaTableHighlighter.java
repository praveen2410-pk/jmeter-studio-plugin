package com.studio.jmeter.sla;

import com.studio.jmeter.ui.GlassPalette;
import java.awt.Color;
import java.awt.Component;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JTable;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;

/**
 * Installs a non-destructive cell renderer wrapper on Aggregate/Summary Report JTables
 * that highlights individual metric cells (Red >= SLA, optional Yellow >= 95% SLA, Green < 95% SLA)
 * without bolding text or altering row-wide styling.
 */
public final class SlaTableHighlighter {
    private static final String RULE_KEY = "studio.sla.rule";

    private SlaTableHighlighter() { }

    public static SlaRule getRule(JTable table) {
        if (table == null) return null;
        Object v = table.getClientProperty(RULE_KEY);
        return v instanceof SlaRule ? (SlaRule) v : null;
    }

    public static void apply(JTable table, SlaRule rule) {
        if (table == null) return;
        table.putClientProperty(RULE_KEY, rule);
        installWrappers(table);
        table.repaint();
    }

    public static void reapplyIfConfigured(JTable table) {
        if (table == null) return;
        SlaRule rule = getRule(table);
        if (rule != null) {
            installWrappers(table);
            table.repaint();
        }
    }

    private static void installWrappers(JTable table) {
        TableColumnModel cm = table.getColumnModel();
        if (cm == null) return;
        for (int i = 0; i < cm.getColumnCount(); i++) {
            TableColumn col = cm.getColumn(i);
            String rawHeader = col.getHeaderValue() != null ? col.getHeaderValue().toString() : "";
            String header = SlaRule.resolveHeader(rawHeader);
            if (!SlaRule.isMetricColumn(header)) continue;

            TableCellRenderer current = col.getCellRenderer();
            if (current instanceof SlaRendererWrapper) continue;
            if (current == null) {
                current = table.getDefaultRenderer(table.getColumnClass(i));
            }
            col.setCellRenderer(new SlaRendererWrapper(current, header));
        }
    }

    private static final class SlaRendererWrapper implements TableCellRenderer {
        private final TableCellRenderer delegate;
        private final String header;

        SlaRendererWrapper(TableCellRenderer delegate, String header) {
            this.delegate = delegate;
            this.header = header;
        }

        @Override public Component getTableCellRendererComponent(JTable table, Object value,
                boolean isSelected, boolean hasFocus, int row, int column) {
            Component c = delegate != null
                    ? delegate.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column)
                    : new JLabel(value == null ? "" : value.toString());

            SlaRule rule = getRule(table);
            SlaRule.Status status = rule != null ? rule.evaluate(header, value) : SlaRule.Status.NONE;

            if (!isSelected && c != null) {
                boolean dark = GlassPalette.isDarkTheme();
                switch (status) {
                    case BREACH_RED:
                        c.setBackground(dark ? new Color(115, 38, 42) : new Color(255, 218, 218));
                        c.setForeground(dark ? new Color(255, 195, 195) : new Color(170, 20, 20));
                        if (c instanceof JComponent) ((JComponent) c).setOpaque(true);
                        break;
                    case WARN_YELLOW:
                        c.setBackground(dark ? new Color(110, 88, 28) : new Color(255, 243, 196));
                        c.setForeground(dark ? new Color(255, 228, 145) : new Color(145, 95, 0));
                        if (c instanceof JComponent) ((JComponent) c).setOpaque(true);
                        break;
                    case PASS_GREEN:
                        c.setBackground(dark ? new Color(32, 92, 52) : new Color(220, 248, 226));
                        c.setForeground(dark ? new Color(180, 245, 195) : new Color(20, 115, 45));
                        if (c instanceof JComponent) ((JComponent) c).setOpaque(true);
                        break;
                    default:
                        c.setBackground(table.getBackground());
                        c.setForeground(table.getForeground());
                        break;
                }
            }
            return c;
        }
    }
}
