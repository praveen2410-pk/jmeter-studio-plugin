package com.studio.jmeter.sla;

import com.studio.jmeter.sla.AggregateColumnConfig.ColumnEntry;
import com.studio.jmeter.sla.AggregateColumnConfig.VarAggMode;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.threads.JMeterContext;
import org.apache.jmeter.threads.JMeterContextService;
import org.apache.jmeter.threads.JMeterVariables;
import org.apache.jmeter.visualizers.SamplingStatCalculator;
import org.apache.jmeter.visualizers.StatVisualizer;

/**
 * Tracks per-label (and TOTAL) Success/Fail sample counts and custom JMeter variable
 * aggregations during live test runs without altering JMeter's .jmx TestElement schema.
 */
public final class CustomVarAggregator {
    public static final String TOTAL_LABEL = "TOTAL";
    private static final int MAX_UNIQUE_TRACKED = 5000;

    private static Field statTableRowsField;
    private static boolean statTableRowsResolved;

    private static final class VarStats {
        String latest = "";
        long nonEmptyCount;
        final Set<String> unique = new HashSet<String>();
        boolean uniqueOverflow;
        long numericCount;
        double sum;
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;

        synchronized void record(String raw) {
            if (raw == null) return;
            String val = raw.trim();
            if (val.isEmpty()) return;
            latest = val;
            nonEmptyCount++;
            if (!uniqueOverflow) {
                if (unique.size() < MAX_UNIQUE_TRACKED) {
                    unique.add(val);
                } else if (!unique.contains(val)) {
                    uniqueOverflow = true;
                }
            }
            try {
                double d = Double.parseDouble(val);
                if (!Double.isNaN(d) && !Double.isInfinite(d)) {
                    numericCount++;
                    sum += d;
                    if (d < min) min = d;
                    if (d > max) max = d;
                }
            } catch (NumberFormatException ignore) { }
        }

        synchronized String format(VarAggMode mode) {
            switch (mode) {
                case LATEST:
                    return latest;
                case COUNT:
                    return String.valueOf(nonEmptyCount);
                case UNIQUE_COUNT:
                    return uniqueOverflow ? (unique.size() + "+") : String.valueOf(unique.size());
                case SUM:
                    return numericCount > 0 ? formatNum(sum) : "";
                case AVG:
                    return numericCount > 0 ? formatNum(sum / numericCount) : "";
                case MIN:
                    return numericCount > 0 ? formatNum(min) : "";
                case MAX:
                    return numericCount > 0 ? formatNum(max) : "";
                default:
                    return latest;
            }
        }

        private static String formatNum(double d) {
            if (Math.abs(d - Math.rint(d)) < 1e-9 && Math.abs(d) < 1e15) {
                return String.valueOf((long) Math.rint(d));
            }
            return String.format(Locale.ROOT, "%.2f", d);
        }
    }

    private static final class SampleCounts {
        long success;
        long fail;

        synchronized void add(boolean ok) {
            if (ok) success++;
            else fail++;
        }

        synchronized long getSuccess() { return success; }
        synchronized long getFail() { return fail; }
    }

    // label -> (varName -> stats)
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, VarStats>> varsByLabel =
            new ConcurrentHashMap<String, ConcurrentHashMap<String, VarStats>>();
    private final ConcurrentHashMap<String, SampleCounts> countsByLabel =
            new ConcurrentHashMap<String, SampleCounts>();

    public void recordSample(String label, SampleResult res, List<ColumnEntry> customVars) {
        if (res == null) return;
        String effectiveLabel = label != null ? label : res.getSampleLabel();
        boolean ok = res.isSuccessful();
        countsFor(effectiveLabel).add(ok);
        countsFor(TOTAL_LABEL).add(ok);

        if (customVars == null || customVars.isEmpty()) return;
        JMeterVariables vars = currentVariables();
        if (vars == null) return;

        for (ColumnEntry entry : customVars) {
            if (entry == null || entry.varName.isEmpty()) continue;
            String val = vars.get(entry.varName);
            if (val != null) {
                statsFor(effectiveLabel, entry.varName).record(val);
                statsFor(TOTAL_LABEL, entry.varName).record(val);
            }
        }
    }

    public void recordDirectVariables(String label, boolean successful, Map<String, String> values) {
        countsFor(label).add(successful);
        countsFor(TOTAL_LABEL).add(successful);
        if (values == null) return;
        for (Map.Entry<String, String> e : values.entrySet()) {
            if (e.getKey() == null || e.getValue() == null) continue;
            statsFor(label, e.getKey()).record(e.getValue());
            statsFor(TOTAL_LABEL, e.getKey()).record(e.getValue());
        }
    }

    public String getVarValue(String label, ColumnEntry entry) {
        if (label == null || entry == null || entry.varName.isEmpty()) return "";
        ConcurrentHashMap<String, VarStats> perLabel = varsByLabel.get(label);
        if (perLabel == null) return "";
        VarStats stats = perLabel.get(entry.varName);
        return stats == null ? "" : stats.format(entry.aggMode);
    }

    public long getSuccessCount(Object visualizer, String label) {
        SamplingStatCalculator calc = lookupCalculator(visualizer, label);
        if (calc != null) {
            return Math.max(0L, calc.getCount() - calc.getErrorCount());
        }
        SampleCounts c = countsByLabel.get(label);
        return c != null ? c.getSuccess() : 0L;
    }

    public long getFailCount(Object visualizer, String label) {
        SamplingStatCalculator calc = lookupCalculator(visualizer, label);
        if (calc != null) {
            return calc.getErrorCount();
        }
        SampleCounts c = countsByLabel.get(label);
        return c != null ? c.getFail() : 0L;
    }

    public void clear() {
        varsByLabel.clear();
        countsByLabel.clear();
    }

    private SampleCounts countsFor(String label) {
        String key = label == null ? "" : label;
        SampleCounts c = countsByLabel.get(key);
        if (c == null) {
            SampleCounts created = new SampleCounts();
            SampleCounts prev = countsByLabel.putIfAbsent(key, created);
            c = prev != null ? prev : created;
        }
        return c;
    }

    private VarStats statsFor(String label, String varName) {
        String lKey = label == null ? "" : label;
        ConcurrentHashMap<String, VarStats> map = varsByLabel.get(lKey);
        if (map == null) {
            ConcurrentHashMap<String, VarStats> created = new ConcurrentHashMap<String, VarStats>();
            ConcurrentHashMap<String, VarStats> prev = varsByLabel.putIfAbsent(lKey, created);
            map = prev != null ? prev : created;
        }
        VarStats vs = map.get(varName);
        if (vs == null) {
            VarStats created = new VarStats();
            VarStats prev = map.putIfAbsent(varName, created);
            vs = prev != null ? prev : created;
        }
        return vs;
    }

    private static JMeterVariables currentVariables() {
        try {
            JMeterContext ctx = JMeterContextService.getContext();
            return ctx != null ? ctx.getVariables() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static SamplingStatCalculator lookupCalculator(Object visualizer, String label) {
        if (!(visualizer instanceof StatVisualizer) || label == null) return null;
        try {
            Field f = getStatTableRowsField();
            if (f == null) return null;
            Object obj = f.get(visualizer);
            if (obj instanceof Map) {
                Object val = ((Map<String, ?>) obj).get(label);
                if (val instanceof SamplingStatCalculator) {
                    return (SamplingStatCalculator) val;
                }
            }
        } catch (Throwable ignore) { }
        return null;
    }

    private static synchronized Field getStatTableRowsField() {
        if (statTableRowsResolved) return statTableRowsField;
        statTableRowsResolved = true;
        try {
            Field f = StatVisualizer.class.getDeclaredField("tableRows");
            f.setAccessible(true);
            statTableRowsField = f;
        } catch (Throwable ignore) { }
        return statTableRowsField;
    }
}
