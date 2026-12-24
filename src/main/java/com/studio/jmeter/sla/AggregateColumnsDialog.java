package com.studio.jmeter.sla;

import com.studio.jmeter.sla.AggregateColumnConfig.ColumnEntry;
import com.studio.jmeter.ui.Gui;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Insets;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.DragSource;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DropMode;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.TransferHandler;
import javax.swing.table.AbstractTableModel;

/**
 * Simple checklist dialog to select and arrange Aggregate Report columns (including
 * Success Count and Fail Count), with Reset Default and Apply actions.
 */
public final class AggregateColumnsDialog {

    public interface ApplyCallback {
        void onApply(AggregateColumnConfig config);
    }

    private AggregateColumnsDialog() { }

    public static void open(Component anchor, AggregateColumnConfig initialConfig, final ApplyCallback callback) {
        Frame owner = Gui.frame();
        final JDialog dlg = new JDialog(owner, "Custom Columns", true);
        dlg.setLayout(new BorderLayout(8, 8));

        AggregateColumnConfig start = initialConfig != null ? initialConfig : AggregateColumnConfig.loadActive();
        final ColumnsModel colModel = new ColumnsModel(start);

        final JTable colTable = new JTable(colModel);
        colTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        colTable.setRowHeight(24);
        colTable.getColumnModel().getColumn(0).setMaxWidth(55);
        colTable.setTableHeader(null);
        colTable.setDragEnabled(true);
        colTable.setDropMode(DropMode.INSERT_ROWS);
        colTable.setTransferHandler(new TableRowMoveHandler(colTable, colModel));

        JScrollPane scroll = new JScrollPane(colTable);
        scroll.setBorder(BorderFactory.createTitledBorder("Select & Arrange Columns (drag or use arrows)"));

        final JButton upArrowBtn = new JButton("\u25B2");
        upArrowBtn.setToolTipText("Move selected column up");
        upArrowBtn.setMargin(new Insets(4, 6, 4, 6));
        upArrowBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                int r = colTable.getSelectedRow();
                int next = colModel.moveStep(r, -1);
                if (next >= 0) colTable.setRowSelectionInterval(next, next);
            }
        });

        final JButton downArrowBtn = new JButton("\u25BC");
        downArrowBtn.setToolTipText("Move selected column down");
        downArrowBtn.setMargin(new Insets(4, 6, 4, 6));
        downArrowBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                int r = colTable.getSelectedRow();
                int next = colModel.moveStep(r, 1);
                if (next >= 0) colTable.setRowSelectionInterval(next, next);
            }
        });

        JPanel arrowCol = new JPanel();
        arrowCol.setLayout(new BoxLayout(arrowCol, BoxLayout.Y_AXIS));
        arrowCol.setBorder(BorderFactory.createEmptyBorder(16, 6, 0, 0));
        arrowCol.add(Box.createVerticalGlue());
        arrowCol.add(upArrowBtn);
        arrowCol.add(Box.createVerticalStrut(6));
        arrowCol.add(downArrowBtn);
        arrowCol.add(Box.createVerticalGlue());

        JPanel center = new JPanel(new BorderLayout(4, 0));
        center.setBorder(BorderFactory.createEmptyBorder(8, 10, 0, 10));
        center.add(scroll, BorderLayout.CENTER);
        center.add(arrowCol, BorderLayout.EAST);

        final JButton resetBtn = new JButton("Reset Default");
        final JButton applyBtn = new JButton("Apply");
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 8));
        bottom.add(resetBtn);
        bottom.add(applyBtn);

        dlg.add(center, BorderLayout.CENTER);
        dlg.add(bottom, BorderLayout.SOUTH);

        resetBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                AggregateColumnConfig def = AggregateColumnConfig.defaultConfig();
                colModel.loadFrom(def);
                AggregateColumnConfig.saveActive(def);
                if (callback != null) callback.onApply(def);
            }
        });

        applyBtn.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                if (colTable.isEditing() && colTable.getCellEditor() != null) {
                    colTable.getCellEditor().stopCellEditing();
                }
                AggregateColumnConfig cfg = new AggregateColumnConfig(
                        new ArrayList<ColumnEntry>(colModel.entries), false);
                AggregateColumnConfig.saveActive(cfg);
                if (callback != null) callback.onApply(cfg);
                dlg.dispose();
            }
        });

        dlg.getRootPane().setDefaultButton(applyBtn);
        dlg.setSize(new Dimension(380, 460));
        dlg.setLocationRelativeTo(anchor != null ? anchor : owner);
        dlg.setVisible(true);
    }

    static final class ColumnsModel extends AbstractTableModel {
        final List<ColumnEntry> entries = new ArrayList<ColumnEntry>();

        ColumnsModel(AggregateColumnConfig cfg) {
            loadFrom(cfg);
        }

        void loadFrom(AggregateColumnConfig cfg) {
            entries.clear();
            for (ColumnEntry c : cfg.columns) {
                if (!c.customVar) entries.add(c);
            }
            fireTableDataChanged();
        }

        int moveStep(int row, int delta) {
            if (row <= 0 || row >= entries.size()) return -1;
            int target = row + delta;
            if (target <= 0 || target >= entries.size()) return -1; // keep Label pinned at 0
            ColumnEntry item = entries.remove(row);
            entries.add(target, item);
            fireTableDataChanged();
            return target;
        }

        int moveToInsertIndex(int fromRow, int insertRow) {
            if (fromRow <= 0 || fromRow >= entries.size()) return -1;
            int target = Math.max(1, Math.min(entries.size(), insertRow));
            if (target > fromRow) target--;
            target = Math.max(1, Math.min(entries.size() - 1, target));
            if (target == fromRow) return fromRow;
            ColumnEntry item = entries.remove(fromRow);
            entries.add(target, item);
            fireTableDataChanged();
            return target;
        }

        @Override public int getRowCount() { return entries.size(); }
        @Override public int getColumnCount() { return 2; }

        @Override public String getColumnName(int col) {
            return col == 0 ? "Show" : "Column";
        }

        @Override public Class<?> getColumnClass(int col) {
            return col == 0 ? Boolean.class : String.class;
        }

        @Override public boolean isCellEditable(int row, int col) {
            if (col != 0) return false;
            return !AggregateColumnConfig.COL_LABEL.equals(entries.get(row).key);
        }

        @Override public Object getValueAt(int row, int col) {
            ColumnEntry e = entries.get(row);
            return col == 0 ? Boolean.valueOf(e.visible) : e.label;
        }

        @Override public void setValueAt(Object val, int row, int col) {
            if (col == 0 && val instanceof Boolean) {
                entries.set(row, entries.get(row).withVisible(((Boolean) val).booleanValue()));
                fireTableCellUpdated(row, col);
            }
        }
    }

    private static final class TableRowMoveHandler extends TransferHandler {
        private static final DataFlavor ROW_FLAVOR = new DataFlavor(Integer.class, "ColumnRowIndex");
        private final JTable table;
        private final ColumnsModel model;

        TableRowMoveHandler(JTable table, ColumnsModel model) {
            this.table = table;
            this.model = model;
        }

        @Override public int getSourceActions(JComponent c) {
            return MOVE;
        }

        @Override protected Transferable createTransferable(JComponent c) {
            final int row = table.getSelectedRow();
            if (row <= 0) return null; // Label row stays pinned at 0
            table.setCursor(DragSource.DefaultMoveDrop);
            return new Transferable() {
                @Override public DataFlavor[] getTransferDataFlavors() {
                    return new DataFlavor[]{ROW_FLAVOR};
                }
                @Override public boolean isDataFlavorSupported(DataFlavor flavor) {
                    return ROW_FLAVOR.equals(flavor);
                }
                @Override public Object getTransferData(DataFlavor flavor) {
                    return Integer.valueOf(row);
                }
            };
        }

        @Override public boolean canImport(TransferSupport info) {
            if (!info.isDrop() || !info.isDataFlavorSupported(ROW_FLAVOR)) return false;
            JTable.DropLocation dl = (JTable.DropLocation) info.getDropLocation();
            return dl.getRow() >= 1;
        }

        @Override public boolean importData(TransferSupport info) {
            if (!canImport(info)) return false;
            JTable.DropLocation dl = (JTable.DropLocation) info.getDropLocation();
            try {
                int fromRow = ((Integer) info.getTransferable().getTransferData(ROW_FLAVOR)).intValue();
                int next = model.moveToInsertIndex(fromRow, dl.getRow());
                if (next >= 0) {
                    table.setRowSelectionInterval(next, next);
                    return true;
                }
            } catch (Exception ignore) { }
            return false;
        }

        @Override protected void exportDone(JComponent c, Transferable data, int action) {
            table.setCursor(Cursor.getDefaultCursor());
        }
    }
}
