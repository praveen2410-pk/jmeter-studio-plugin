package com.studio.jmeter.sla;

import com.studio.jmeter.ui.GlassPalette;
import com.studio.jmeter.ui.Gui;
import com.studio.jmeter.ui.Toast;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/**
 * Editable preview dialog for Aggregate / Summary Report content:
 * allows choosing ms/sec units (with 3-decimal conversion for sec), selecting columns,
 * editing cell labels/values, removing rows, and copying the formatted table to clipboard.
 */
final class EditTableContentDialog extends JDialog {

    private final List<String> displayHeaders;
    private final List<String> rawHeaders;
    private final List<Boolean> isTimeCol;
    private final List<Boolean> secColumns;
    private final List<List<String>> allRows;
    private final List<List<String>> originalMsTexts;
    private final List<List<Double>> msValues;
    private final SlaRule slaRule;

    private final JRadioButton msRadio = new JRadioButton("ms");
    private final JRadioButton secRadio = new JRadioButton("sec");
    private final List<JCheckBox> colChecks = new ArrayList<JCheckBox>();
    private final List<Integer> visibleCols = new ArrayList<Integer>();
    private final EditableModel tableModel = new EditableModel();
    private final JTable editTable = new JTable(tableModel);
    private final JLabel statusLabel = new JLabel(" ");
    private final Component toastAnchor;

    static void open(JTable sourceTable, String listenerName, Component toastAnchor) {
        if (sourceTable == null || sourceTable.getRowCount() == 0) {
            Gui.info(Gui.frame(), "No rows available to edit or copy.");
            return;
        }
        new EditTableContentDialog(sourceTable, listenerName, toastAnchor).setVisible(true);
    }

    EditTableContentDialog(JTable sourceTable, String listenerName, Component toastAnchor) {
        super(Gui.frame(), "Edit & Copy Content" + (listenerName != null ? " - " + listenerName : ""), ModalityType.APPLICATION_MODAL);
        this.toastAnchor = toastAnchor;
        this.slaRule = SlaTableHighlighter.getRule(sourceTable);

        // Extract base ms snapshot first so toggling ms <-> sec never loses precision
        ListenerTableCopier.TableSnapshot autoSnap = ListenerTableCopier.extract(sourceTable, ListenerTableCopier.TimeUnitMode.AUTO);
        ListenerTableCopier.TableSnapshot msSnap = ListenerTableCopier.extract(sourceTable, ListenerTableCopier.TimeUnitMode.MS);
        boolean startInSec = true;
        boolean hasTimeCol = false;
        for (int c = 0; c < autoSnap.rawHeaders.size(); c++) {
            if (ListenerTableCopier.isTimeMsColumn(autoSnap.rawHeaders.get(c))) {
                hasTimeCol = true;
                if (!Boolean.TRUE.equals(autoSnap.secColumns.get(c))) {
                    startInSec = false;
                    break;
                }
            }
        }
        if (!hasTimeCol) startInSec = false;

        this.rawHeaders = new ArrayList<String>(msSnap.rawHeaders);
        this.displayHeaders = new ArrayList<String>(msSnap.headers);
        this.isTimeCol = new ArrayList<Boolean>(rawHeaders.size());
        this.secColumns = new ArrayList<Boolean>(rawHeaders.size());
        for (int c = 0; c < rawHeaders.size(); c++) {
            boolean tc = ListenerTableCopier.isTimeMsColumn(rawHeaders.get(c));
            isTimeCol.add(Boolean.valueOf(tc));
            secColumns.add(Boolean.FALSE);
        }

        this.allRows = new ArrayList<List<String>>(msSnap.rows.size());
        this.originalMsTexts = new ArrayList<List<String>>(msSnap.rows.size());
        this.msValues = new ArrayList<List<Double>>(msSnap.rows.size());
        for (int r = 0; r < msSnap.rows.size(); r++) {
            List<ListenerTableCopier.CellData> srcRow = msSnap.rows.get(r);
            List<String> rowVals = new ArrayList<String>(srcRow.size());
            List<String> origVals = new ArrayList<String>(srcRow.size());
            List<Double> msRow = new ArrayList<Double>(srcRow.size());
            for (int c = 0; c < srcRow.size(); c++) {
                String txt = srcRow.get(c).text;
                rowVals.add(txt);
                origVals.add(txt);
                msRow.add(Boolean.TRUE.equals(isTimeCol.get(c))
                        ? SlaRule.parseNumericValue(sourceTable.getValueAt(r, c), rawHeaders.get(c))
                        : null);
            }
            allRows.add(rowVals);
            originalMsTexts.add(origVals);
            msValues.add(msRow);
        }

        // Top controls: ms/sec radio buttons + column checkboxes
        ButtonGroup unitGroup = new ButtonGroup();
        unitGroup.add(msRadio);
        unitGroup.add(secRadio);
        msRadio.setSelected(!startInSec);
        secRadio.setSelected(startInSec);
        msRadio.setEnabled(hasTimeCol);
        secRadio.setEnabled(hasTimeCol);
        msRadio.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { applyTimeUnit(false); }
        });
        secRadio.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { applyTimeUnit(true); }
        });

        JPanel unitPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
        unitPanel.add(new JLabel("Time unit:"));
        unitPanel.add(msRadio);
        unitPanel.add(secRadio);

        JPanel colPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        colPanel.setBorder(BorderFactory.createTitledBorder("Select columns to include"));
        for (int i = 0; i < displayHeaders.size(); i++) {
            JCheckBox cb = new JCheckBox(displayHeaders.get(i), true);
            cb.addActionListener(new ActionListener() {
                @Override public void actionPerformed(ActionEvent e) { rebuildVisibleCols(); }
            });
            colChecks.add(cb);
            colPanel.add(cb);
            visibleCols.add(i);
        }

        JButton selectAllBtn = new JButton("All");
        selectAllBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                for (JCheckBox cb : colChecks) cb.setSelected(true);
                rebuildVisibleCols();
            }
        });
        colPanel.add(selectAllBtn);
        colPanel.setPreferredSize(new Dimension(940, 82));

        JPanel northPanel = new JPanel(new BorderLayout(4, 4));
        northPanel.add(unitPanel, BorderLayout.NORTH);
        northPanel.add(colPanel, BorderLayout.CENTER);

        // Editable JTable
        editTable.setRowHeight(24);
        editTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        editTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        editTable.setDefaultRenderer(Object.class, new SlaPreviewRenderer());

        // Bottom controls
        JButton removeRowBtn = new JButton("Remove Selected Row(s)");
        removeRowBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { removeSelectedRows(); }
        });

        JButton copyBtn = new JButton("Copy to Clipboard");
        copyBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { copyEdited(); }
        });
        JButton cancelBtn = new JButton("Cancel");
        cancelBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) { dispose(); }
        });

        JPanel leftBtns = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        leftBtns.add(removeRowBtn);
        leftBtns.add(statusLabel);

        JPanel rightBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        rightBtns.add(copyBtn);
        rightBtns.add(cancelBtn);

        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(leftBtns, BorderLayout.WEST);
        bottom.add(rightBtns, BorderLayout.EAST);

        JPanel root = new JPanel(new BorderLayout(8, 8));
        root.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        root.add(northPanel, BorderLayout.NORTH);
        root.add(new JScrollPane(editTable), BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);
        setContentPane(root);

        setSize(980, 560);
        setLocationRelativeTo(Gui.frame());

        if (startInSec) {
            applyTimeUnit(true);
        } else {
            updateStatus();
        }
    }

    void applyTimeUnit(boolean toSec) {
        if (editTable.isEditing() && editTable.getCellEditor() != null) {
            editTable.getCellEditor().stopCellEditing();
        }
        msRadio.setSelected(!toSec);
        secRadio.setSelected(toSec);

        for (int c = 0; c < rawHeaders.size(); c++) {
            if (!Boolean.TRUE.equals(isTimeCol.get(c))) continue;
            secColumns.set(c, Boolean.valueOf(toSec));
            String baseHeader = stripUnit(rawHeaders.get(c));
            String newHeader = baseHeader + (toSec ? " (sec)" : " (ms)");
            displayHeaders.set(c, newHeader);
            if (c < colChecks.size()) {
                colChecks.get(c).setText(newHeader);
            }

            for (int r = 0; r < allRows.size(); r++) {
                Double msVal = msValues.get(r).get(c);
                if (msVal != null) {
                    if (toSec) {
                        allRows.get(r).set(c, String.format(Locale.ROOT, "%.3f", msVal.doubleValue() / 1000.0));
                    } else {
                        String origMs = originalMsTexts.get(r).get(c);
                        allRows.get(r).set(c, origMs != null ? origMs : formatMs(msVal.doubleValue()));
                    }
                }
            }
        }
        tableModel.fireTableStructureChanged();
        updateStatus();
    }

    private static String stripUnit(String header) {
        if (header == null) return "";
        String t = header.trim();
        String lower = t.toLowerCase(Locale.ROOT);
        if (lower.endsWith(" (ms)")) return t.substring(0, t.length() - 5).trim();
        if (lower.endsWith(" (sec)")) return t.substring(0, t.length() - 6).trim();
        return t;
    }

    private static String formatMs(double ms) {
        if (Math.abs(ms - Math.rint(ms)) < 1e-6) {
            return Long.toString(Math.round(ms));
        }
        return String.format(Locale.ROOT, "%.2f", ms);
    }

    private void rebuildVisibleCols() {
        if (editTable.isEditing() && editTable.getCellEditor() != null) {
            editTable.getCellEditor().stopCellEditing();
        }
        visibleCols.clear();
        for (int i = 0; i < colChecks.size(); i++) {
            if (colChecks.get(i).isSelected()) visibleCols.add(i);
        }
        tableModel.fireTableStructureChanged();
        updateStatus();
    }

    private void removeSelectedRows() {
        if (editTable.isEditing() && editTable.getCellEditor() != null) {
            editTable.getCellEditor().stopCellEditing();
        }
        int[] sel = editTable.getSelectedRows();
        if (sel.length == 0) {
            Gui.info(this, "Select one or more rows to remove.");
            return;
        }
        for (int i = sel.length - 1; i >= 0; i--) {
            int r = sel[i];
            if (r >= 0 && r < allRows.size()) {
                allRows.remove(r);
                originalMsTexts.remove(r);
                msValues.remove(r);
            }
        }
        tableModel.fireTableDataChanged();
        updateStatus();
    }

    private void updateStatus() {
        statusLabel.setText("  " + allRows.size() + " row(s), " + visibleCols.size() + " column(s) selected");
    }

    private void copyEdited() {
        if (editTable.isEditing() && editTable.getCellEditor() != null) {
            editTable.getCellEditor().stopCellEditing();
        }
        if (visibleCols.isEmpty()) {
            Gui.error(this, "Select at least one column to copy.");
            return;
        }
        if (allRows.isEmpty()) {
            Gui.error(this, "No rows to copy.");
            return;
        }

        ListenerTableCopier.TableSnapshot snap = buildFilteredSnapshot();
        int copied = ListenerTableCopier.copySnapshotToClipboard(snap);
        dispose();
        if (toastAnchor != null && toastAnchor.isShowing()) {
            Toast.show(toastAnchor, "Copied " + copied + " edited row(s) to clipboard");
        } else {
            Gui.info(Gui.frame(), "Copied " + copied + " edited row(s) (" + visibleCols.size() + " columns) to clipboard.");
        }
    }

    ListenerTableCopier.TableSnapshot buildFilteredSnapshot() {
        List<String> hdrs = new ArrayList<String>(visibleCols.size());
        List<String> rHdrs = new ArrayList<String>(visibleCols.size());
        List<Boolean> secs = new ArrayList<Boolean>(visibleCols.size());
        for (int colIdx : visibleCols) {
            hdrs.add(displayHeaders.get(colIdx));
            rHdrs.add(rawHeaders.get(colIdx));
            secs.add(secColumns.get(colIdx));
        }

        List<List<ListenerTableCopier.CellData>> rows = new ArrayList<List<ListenerTableCopier.CellData>>(allRows.size());
        for (int r = 0; r < allRows.size(); r++) {
            List<String> srcRow = allRows.get(r);
            List<ListenerTableCopier.CellData> outRow = new ArrayList<ListenerTableCopier.CellData>(visibleCols.size());
            for (int colIdx : visibleCols) {
                String txt = srcRow.get(colIdx);
                SlaRule.Status status = evaluateEditedCell(r, colIdx, txt);
                outRow.add(new ListenerTableCopier.CellData(txt, status));
            }
            rows.add(outRow);
        }
        return new ListenerTableCopier.TableSnapshot(hdrs, rHdrs, secs, rows);
    }

    private SlaRule.Status evaluateEditedCell(int row, int origCol, String text) {
        if (slaRule == null) return SlaRule.Status.NONE;
        String origHeader = rawHeaders.get(origCol);
        boolean isSec = Boolean.TRUE.equals(secColumns.get(origCol));
        if (isSec) {
            Double secVal = SlaRule.parseNumericValue(text, origHeader);
            if (secVal == null) return SlaRule.Status.NONE;
            return slaRule.evaluate(origHeader, Double.toString(secVal.doubleValue() * 1000.0));
        }
        return slaRule.evaluate(origHeader, text);
    }

    private final class EditableModel extends AbstractTableModel {
        @Override public int getRowCount() { return allRows.size(); }
        @Override public int getColumnCount() { return visibleCols.size(); }
        @Override public String getColumnName(int c) { return displayHeaders.get(visibleCols.get(c)); }
        @Override public boolean isCellEditable(int r, int c) { return true; }

        @Override public Object getValueAt(int r, int c) {
            return allRows.get(r).get(visibleCols.get(c));
        }

        @Override public void setValueAt(Object val, int r, int c) {
            int origCol = visibleCols.get(c);
            String txt = val == null ? "" : val.toString();
            allRows.get(r).set(origCol, txt);
            if (Boolean.TRUE.equals(isTimeCol.get(origCol))) {
                Double parsed = SlaRule.parseNumericValue(txt, rawHeaders.get(origCol));
                if (parsed != null) {
                    double ms = Boolean.TRUE.equals(secColumns.get(origCol))
                            ? parsed.doubleValue() * 1000.0
                            : parsed.doubleValue();
                    msValues.get(r).set(origCol, Double.valueOf(ms));
                    originalMsTexts.get(r).set(origCol, formatMs(ms));
                } else {
                    msValues.get(r).set(origCol, null);
                }
            }
            fireTableCellUpdated(r, c);
        }
    }

    private final class SlaPreviewRenderer extends DefaultTableCellRenderer {
        @Override public Component getTableCellRendererComponent(JTable table, Object value,
                boolean isSelected, boolean hasFocus, int row, int column) {
            Component c = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            int origCol = visibleCols.get(column);
            setHorizontalAlignment(origCol == 0 ? SwingConstants.LEFT : SwingConstants.CENTER);

            if (!isSelected) {
                SlaRule.Status status = evaluateEditedCell(row, origCol, value == null ? "" : value.toString());
                boolean dark = GlassPalette.isDarkTheme();
                switch (status) {
                    case BREACH_RED:
                        c.setBackground(dark ? new Color(115, 38, 42) : new Color(255, 218, 218));
                        c.setForeground(dark ? new Color(255, 195, 195) : new Color(170, 20, 20));
                        break;
                    case WARN_YELLOW:
                        c.setBackground(dark ? new Color(110, 88, 28) : new Color(255, 243, 196));
                        c.setForeground(dark ? new Color(255, 228, 145) : new Color(145, 95, 0));
                        break;
                    case PASS_GREEN:
                        c.setBackground(dark ? new Color(32, 92, 52) : new Color(220, 248, 226));
                        c.setForeground(dark ? new Color(180, 245, 195) : new Color(20, 115, 45));
                        break;
                    default:
                        c.setBackground(table.getBackground());
                        c.setForeground(table.getForeground());
                        break;
                }
                if (c instanceof JComponent) ((JComponent) c).setOpaque(true);
            }
            return c;
        }
    }
}
