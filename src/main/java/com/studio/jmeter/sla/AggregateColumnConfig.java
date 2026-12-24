package com.studio.jmeter.sla;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.prefs.Preferences;
import org.apache.jmeter.samplers.SampleEvent;
import org.apache.jmeter.util.JMeterUtils;

/**
 * Configuration and persistence for Aggregate Report custom columns,
 * Success/Fail sample counts, and tracked JMeter variables.
 */
public final class AggregateColumnConfig {
    public static final String COL_LABEL = "label";
    public static final String COL_SAMPLES = "samples";
    public static final String COL_AVERAGE = "average";
    public static final String COL_MEDIAN = "median";
    public static final String COL_PCT1 = "pct1";
    public static final String COL_PCT2 = "pct2";
    public static final String COL_PCT3 = "pct3";
    public static final String COL_MIN = "min";
    public static final String COL_MAX = "max";
    public static final String COL_ERROR_PCT = "error_pct";
    public static final String COL_THROUGHPUT = "throughput";
    public static final String COL_RECEIVED_KB = "received_kb";
    public static final String COL_SENT_KB = "sent_kb";
    public static final String COL_SUCCESS_COUNT = "success_count";
    public static final String COL_FAIL_COUNT = "fail_count";

    private static final String PREF_ROOT = "com/studio/jmeter/sla/columns";
    private static final String KEY_ACTIVE = "active.config";
    private static final String KEY_SYNC_VARS = "active.syncSampleVars";
    private static final String PRESET_PREFIX = "preset.";

    public enum VarAggMode {
        LATEST("Latest"),
        UNIQUE_COUNT("Unique Count"),
        COUNT("Count"),
        AVG("Avg"),
        MIN("Min"),
        MAX("Max"),
        SUM("Sum");

        public final String displayName;

        VarAggMode(String displayName) {
            this.displayName = displayName;
        }

        @Override public String toString() {
            return displayName;
        }

        public static VarAggMode fromString(String s) {
            if (s == null) return LATEST;
            for (VarAggMode m : values()) {
                if (m.name().equalsIgnoreCase(s) || m.displayName.equalsIgnoreCase(s)) return m;
            }
            return LATEST;
        }
    }

    public static final class ColumnEntry {
        public final String key;
        public final String label;
        public final boolean visible;
        public final boolean customVar;
        public final String varName;
        public final VarAggMode aggMode;

        public ColumnEntry(String key, String label, boolean visible) {
            this(key, label, visible, false, "", VarAggMode.LATEST);
        }

        public ColumnEntry(String key, String label, boolean visible, boolean customVar, String varName, VarAggMode aggMode) {
            this.key = key == null ? "" : key.trim();
            this.label = label == null ? "" : label.trim();
            this.visible = visible;
            this.customVar = customVar;
            this.varName = varName == null ? "" : varName.trim();
            this.aggMode = aggMode == null ? VarAggMode.LATEST : aggMode;
        }

        public ColumnEntry withVisible(boolean vis) {
            return new ColumnEntry(key, label, vis, customVar, varName, aggMode);
        }
    }

    public final List<ColumnEntry> columns;
    public final boolean syncSampleVariables;

    public AggregateColumnConfig(List<ColumnEntry> columns, boolean syncSampleVariables) {
        List<ColumnEntry> copy = new ArrayList<ColumnEntry>();
        boolean hasLabel = false;
        if (columns != null) {
            for (ColumnEntry c : columns) {
                if (c == null || c.key.isEmpty()) continue;
                if (COL_LABEL.equals(c.key)) {
                    hasLabel = true;
                    copy.add(c.withVisible(true));
                } else {
                    copy.add(c);
                }
            }
        }
        if (!hasLabel) {
            copy.add(0, new ColumnEntry(COL_LABEL, "Label", true));
        }
        this.columns = Collections.unmodifiableList(copy);
        this.syncSampleVariables = syncSampleVariables;
    }

    public static AggregateColumnConfig defaultConfig() {
        List<ColumnEntry> list = new ArrayList<ColumnEntry>();
        list.add(new ColumnEntry(COL_LABEL, "Label", true));
        list.add(new ColumnEntry(COL_SAMPLES, "# Samples", true));
        list.add(new ColumnEntry(COL_AVERAGE, "Average", true));
        list.add(new ColumnEntry(COL_MEDIAN, "Median", true));
        list.add(new ColumnEntry(COL_PCT1, "90% Line", true));
        list.add(new ColumnEntry(COL_PCT2, "95% Line", true));
        list.add(new ColumnEntry(COL_PCT3, "99% Line", true));
        list.add(new ColumnEntry(COL_MIN, "Min", true));
        list.add(new ColumnEntry(COL_MAX, "Max", true));
        list.add(new ColumnEntry(COL_ERROR_PCT, "Error %", true));
        list.add(new ColumnEntry(COL_SUCCESS_COUNT, "Success Count", false));
        list.add(new ColumnEntry(COL_FAIL_COUNT, "Fail Count", false));
        list.add(new ColumnEntry(COL_THROUGHPUT, "Throughput", true));
        list.add(new ColumnEntry(COL_RECEIVED_KB, "Received KB/sec", true));
        list.add(new ColumnEntry(COL_SENT_KB, "Sent KB/sec", true));
        return new AggregateColumnConfig(list, false);
    }

    public static AggregateColumnConfig latencyAndPassFailPreset() {
        List<ColumnEntry> list = new ArrayList<ColumnEntry>();
        list.add(new ColumnEntry(COL_LABEL, "Label", true));
        list.add(new ColumnEntry(COL_SAMPLES, "# Samples", true));
        list.add(new ColumnEntry(COL_AVERAGE, "Average", true));
        list.add(new ColumnEntry(COL_MEDIAN, "Median", false));
        list.add(new ColumnEntry(COL_PCT1, "90% Line", true));
        list.add(new ColumnEntry(COL_PCT2, "95% Line", true));
        list.add(new ColumnEntry(COL_PCT3, "99% Line", false));
        list.add(new ColumnEntry(COL_MIN, "Min", false));
        list.add(new ColumnEntry(COL_MAX, "Max", true));
        list.add(new ColumnEntry(COL_ERROR_PCT, "Error %", true));
        list.add(new ColumnEntry(COL_SUCCESS_COUNT, "Success Count", true));
        list.add(new ColumnEntry(COL_FAIL_COUNT, "Fail Count", true));
        list.add(new ColumnEntry(COL_THROUGHPUT, "Throughput", true));
        list.add(new ColumnEntry(COL_RECEIVED_KB, "Received KB/sec", false));
        list.add(new ColumnEntry(COL_SENT_KB, "Sent KB/sec", false));
        return new AggregateColumnConfig(list, false);
    }

    public List<ColumnEntry> visibleColumns() {
        List<ColumnEntry> out = new ArrayList<ColumnEntry>();
        for (ColumnEntry c : columns) {
            if (c.visible) out.add(c);
        }
        return out;
    }

    public List<ColumnEntry> customVarColumns() {
        List<ColumnEntry> out = new ArrayList<ColumnEntry>();
        for (ColumnEntry c : columns) {
            if (c.customVar && c.visible && !c.varName.isEmpty()) out.add(c);
        }
        return out;
    }

    public boolean isCustomized() {
        AggregateColumnConfig def = defaultConfig();
        if (columns.size() != def.columns.size()) return true;
        for (int i = 0; i < columns.size(); i++) {
            ColumnEntry a = columns.get(i);
            ColumnEntry b = def.columns.get(i);
            if (!a.key.equals(b.key) || a.visible != b.visible || a.customVar != b.customVar) {
                return true;
            }
        }
        return false;
    }

    /** Maps a canonical key to JMeter's base StatVisualizer 13-column index, or -1 if plugin-computed. */
    public static int baseColumnIndex(String key) {
        if (COL_LABEL.equals(key)) return 0;
        if (COL_SAMPLES.equals(key)) return 1;
        if (COL_AVERAGE.equals(key)) return 2;
        if (COL_MEDIAN.equals(key)) return 3;
        if (COL_PCT1.equals(key)) return 4;
        if (COL_PCT2.equals(key)) return 5;
        if (COL_PCT3.equals(key)) return 6;
        if (COL_MIN.equals(key)) return 7;
        if (COL_MAX.equals(key)) return 8;
        if (COL_ERROR_PCT.equals(key)) return 9;
        if (COL_THROUGHPUT.equals(key)) return 10;
        if (COL_RECEIVED_KB.equals(key)) return 11;
        if (COL_SENT_KB.equals(key)) return 12;
        return -1;
    }

    public static String serialize(AggregateColumnConfig cfg) {
        StringBuilder sb = new StringBuilder();
        for (ColumnEntry c : cfg.columns) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(esc(c.key)).append('\t')
              .append(esc(c.label)).append('\t')
              .append(c.visible ? '1' : '0').append('\t')
              .append(c.customVar ? '1' : '0').append('\t')
              .append(esc(c.varName)).append('\t')
              .append(c.aggMode.name());
        }
        return sb.toString();
    }

    public static AggregateColumnConfig deserialize(String raw, boolean syncSampleVars) {
        if (raw == null || raw.trim().isEmpty()) {
            return defaultConfig();
        }
        List<ColumnEntry> list = new ArrayList<ColumnEntry>();
        Map<String, ColumnEntry> defaultsByKey = new LinkedHashMap<String, ColumnEntry>();
        for (ColumnEntry d : defaultConfig().columns) {
            defaultsByKey.put(d.key, d);
        }
        String[] lines = raw.split("\\r?\\n");
        for (String line : lines) {
            if (line.trim().isEmpty()) continue;
            String[] p = line.split("\t", -1);
            if (p.length < 3) continue;
            String key = unesc(p[0]);
            String label = unesc(p[1]);
            boolean visible = "1".equals(p[2]);
            boolean customVar = p.length >= 4 && "1".equals(p[3]);
            String varName = p.length >= 5 ? unesc(p[4]) : "";
            VarAggMode mode = p.length >= 6 ? VarAggMode.fromString(p[5]) : VarAggMode.LATEST;
            if (key.isEmpty()) continue;
            defaultsByKey.remove(key);
            list.add(new ColumnEntry(key, label, visible, customVar, varName, mode));
        }
        // Ensure any newly introduced built-in columns are present
        for (ColumnEntry missing : defaultsByKey.values()) {
            list.add(missing);
        }
        return new AggregateColumnConfig(list, syncSampleVars);
    }

    public static AggregateColumnConfig loadActive() {
        return loadActive(Preferences.userRoot().node(PREF_ROOT));
    }

    static AggregateColumnConfig loadActive(Preferences prefs) {
        String raw = prefs.get(KEY_ACTIVE, "");
        boolean sync = prefs.getBoolean(KEY_SYNC_VARS, false);
        return deserialize(raw, sync);
    }

    public static void saveActive(AggregateColumnConfig cfg) {
        saveActive(Preferences.userRoot().node(PREF_ROOT), cfg);
    }

    static void saveActive(Preferences prefs, AggregateColumnConfig cfg) {
        if (cfg == null) return;
        prefs.put(KEY_ACTIVE, serialize(cfg));
        prefs.putBoolean(KEY_SYNC_VARS, cfg.syncSampleVariables);
        syncSampleVariablesProperty(cfg);
    }

    public static Map<String, AggregateColumnConfig> loadUserPresets() {
        return loadUserPresets(Preferences.userRoot().node(PREF_ROOT));
    }

    static Map<String, AggregateColumnConfig> loadUserPresets(Preferences prefs) {
        Map<String, AggregateColumnConfig> out = new LinkedHashMap<String, AggregateColumnConfig>();
        try {
            for (String k : prefs.keys()) {
                if (k.startsWith(PRESET_PREFIX)) {
                    String name = k.substring(PRESET_PREFIX.length());
                    String raw = prefs.get(k, "");
                    if (!raw.isEmpty()) {
                        out.put(name, deserialize(raw, false));
                    }
                }
            }
        } catch (Exception ignore) { }
        return out;
    }

    public static void saveUserPreset(String name, AggregateColumnConfig cfg) {
        saveUserPreset(Preferences.userRoot().node(PREF_ROOT), name, cfg);
    }

    static void saveUserPreset(Preferences prefs, String name, AggregateColumnConfig cfg) {
        if (name == null || name.trim().isEmpty() || cfg == null) return;
        prefs.put(PRESET_PREFIX + name.trim(), serialize(cfg));
    }

    public static void deleteUserPreset(String name) {
        deleteUserPreset(Preferences.userRoot().node(PREF_ROOT), name);
    }

    static void deleteUserPreset(Preferences prefs, String name) {
        if (name == null || name.trim().isEmpty()) return;
        prefs.remove(PRESET_PREFIX + name.trim());
    }

    /** Optionally syncs configured custom variable names to JMeter's sample_variables property. */
    public static void syncSampleVariablesProperty(AggregateColumnConfig cfg) {
        if (cfg == null || !cfg.syncSampleVariables) return;
        List<ColumnEntry> vars = cfg.customVarColumns();
        if (vars.isEmpty()) return;
        try {
            String existing = JMeterUtils.getPropDefault("sample_variables", "");
            List<String> merged = new ArrayList<String>();
            if (existing != null && !existing.trim().isEmpty()) {
                for (String token : existing.split(",")) {
                    String t = token.trim();
                    if (!t.isEmpty() && !merged.contains(t)) merged.add(t);
                }
            }
            for (ColumnEntry v : vars) {
                if (!merged.contains(v.varName)) merged.add(v.varName);
            }
            StringBuilder joined = new StringBuilder();
            for (String s : merged) {
                if (joined.length() > 0) joined.append(',');
                joined.append(s);
            }
            JMeterUtils.setProperty("sample_variables", joined.toString());
            SampleEvent.initSampleVariables();
        } catch (Throwable ignore) { }
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "");
    }

    private static String unesc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) {
                char next = s.charAt(i + 1);
                if (next == 't') { sb.append('\t'); i++; continue; }
                if (next == 'n') { sb.append('\n'); i++; continue; }
                if (next == '\\') { sb.append('\\'); i++; continue; }
            }
            sb.append(ch);
        }
        return sb.toString();
    }

    public static String normalizeVarKey(String varName, VarAggMode mode) {
        String clean = varName == null ? "" : varName.trim().toLowerCase(Locale.ROOT);
        return "var:" + clean + ":" + (mode == null ? VarAggMode.LATEST.name() : mode.name());
    }
}
