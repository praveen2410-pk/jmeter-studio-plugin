package com.studio.jmeter.sla;

import com.studio.jmeter.sla.AggregateColumnConfig.ColumnEntry;
import java.util.ArrayList;
import java.util.List;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableModel;

/**
 * Read-through TableModel wrapper for StatVisualizer's JTable.
 * Leaves JMeter's internal ObjectTableModel untouched while presenting only selected
 * built-in columns, Success/Fail sample counts, and tracked custom JMeter variables.
 */
public final class AggregateCustomTableModel extends AbstractTableModel {
    private final TableModel baseModel;
    private final Object visualizer;
    private final CustomVarAggregator aggregator;
    private volatile AggregateColumnConfig config;
    private volatile List<ColumnEntry> activeColumns;

    public AggregateCustomTableModel(TableModel baseModel, Object visualizer,
                                     CustomVarAggregator aggregator, AggregateColumnConfig config) {
        this.baseModel = baseModel;
        this.visualizer = visualizer;
        this.aggregator = aggregator;
        setConfig(config != null ? config : AggregateColumnConfig.defaultConfig());
        if (baseModel != null) {
            baseModel.addTableModelListener(new TableModelListener() {
                @Override public void tableChanged(TableModelEvent e) {
                    fireTableDataChanged();
                }
            });
        }
    }

    public TableModel getBaseModel() {
        return baseModel;
    }

    public AggregateColumnConfig getConfig() {
        return config;
    }

    public void setConfig(AggregateColumnConfig newConfig) {
        this.config = newConfig != null ? newConfig : AggregateColumnConfig.defaultConfig();
        this.activeColumns = new ArrayList<ColumnEntry>(this.config.visibleColumns());
        fireTableStructureChanged();
    }

    @Override public int getRowCount() {
        return baseModel != null ? baseModel.getRowCount() : 0;
    }

    @Override public int getColumnCount() {
        return activeColumns.size();
    }

    @Override public String getColumnName(int columnIndex) {
        if (columnIndex < 0 || columnIndex >= activeColumns.size()) return "";
        ColumnEntry entry = activeColumns.get(columnIndex);
        int baseIdx = AggregateColumnConfig.baseColumnIndex(entry.key);
        if (baseIdx >= 0 && baseModel != null && baseIdx < baseModel.getColumnCount()) {
            return baseModel.getColumnName(baseIdx);
        }
        return entry.label;
    }

    @Override public Class<?> getColumnClass(int columnIndex) {
        if (columnIndex < 0 || columnIndex >= activeColumns.size()) return Object.class;
        ColumnEntry entry = activeColumns.get(columnIndex);
        int baseIdx = AggregateColumnConfig.baseColumnIndex(entry.key);
        if (baseIdx >= 0 && baseModel != null && baseIdx < baseModel.getColumnCount()) {
            return baseModel.getColumnClass(baseIdx);
        }
        if (AggregateColumnConfig.COL_SUCCESS_COUNT.equals(entry.key)
                || AggregateColumnConfig.COL_FAIL_COUNT.equals(entry.key)) {
            return Long.class;
        }
        return String.class;
    }

    @Override public boolean isCellEditable(int rowIndex, int columnIndex) {
        return false;
    }

    public ColumnEntry columnAt(int columnIndex) {
        if (columnIndex < 0 || columnIndex >= activeColumns.size()) return null;
        return activeColumns.get(columnIndex);
    }

    @Override public Object getValueAt(int rowIndex, int columnIndex) {
        if (baseModel == null || rowIndex < 0 || rowIndex >= baseModel.getRowCount()) return "";
        if (columnIndex < 0 || columnIndex >= activeColumns.size()) return "";

        ColumnEntry entry = activeColumns.get(columnIndex);
        int baseIdx = AggregateColumnConfig.baseColumnIndex(entry.key);
        if (baseIdx >= 0) {
            return baseIdx < baseModel.getColumnCount() ? baseModel.getValueAt(rowIndex, baseIdx) : "";
        }

        Object labelObj = baseModel.getColumnCount() > 0 ? baseModel.getValueAt(rowIndex, 0) : "";
        String rowLabel = labelObj == null ? "" : labelObj.toString();

        if (AggregateColumnConfig.COL_SUCCESS_COUNT.equals(entry.key)
                || AggregateColumnConfig.COL_FAIL_COUNT.equals(entry.key)) {
            long[] counts = computeSuccessFail(rowIndex, rowLabel);
            return AggregateColumnConfig.COL_SUCCESS_COUNT.equals(entry.key)
                    ? Long.valueOf(counts[0])
                    : Long.valueOf(counts[1]);
        }
        if (entry.customVar && aggregator != null) {
            return aggregator.getVarValue(rowLabel, entry);
        }
        return "";
    }

    private long[] computeSuccessFail(int rowIndex, String rowLabel) {
        if (aggregator != null) {
            long ok = aggregator.getSuccessCount(visualizer, rowLabel);
            long fail = aggregator.getFailCount(visualizer, rowLabel);
            if (ok > 0 || fail > 0) {
                return new long[]{ok, fail};
            }
        }
        long samples = baseModel.getColumnCount() > 1 ? parseLongVal(baseModel.getValueAt(rowIndex, 1)) : 0L;
        if (samples <= 0L) return new long[]{0L, 0L};
        double errRatio = baseModel.getColumnCount() > 9 ? parseErrorRatio(baseModel.getValueAt(rowIndex, 9)) : 0.0;
        long fail = Math.max(0L, Math.min(samples, Math.round(samples * errRatio)));
        return new long[]{samples - fail, fail};
    }

    private static long parseLongVal(Object raw) {
        if (raw == null) return 0L;
        if (raw instanceof Number) return ((Number) raw).longValue();
        try {
            return Long.parseLong(raw.toString().trim().replace(",", ""));
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private static double parseErrorRatio(Object raw) {
        if (raw == null) return 0.0;
        if (raw instanceof Number) {
            double v = ((Number) raw).doubleValue();
            return Double.isNaN(v) || v < 0.0 ? 0.0 : v;
        }
        String s = raw.toString().trim();
        boolean pct = s.endsWith("%");
        if (pct) s = s.substring(0, s.length() - 1).trim();
        s = s.replace(",", "");
        try {
            double v = Double.parseDouble(s);
            if (Double.isNaN(v) || v < 0.0) return 0.0;
            return pct ? v / 100.0 : v;
        } catch (NumberFormatException ex) {
            return 0.0;
        }
    }
}
