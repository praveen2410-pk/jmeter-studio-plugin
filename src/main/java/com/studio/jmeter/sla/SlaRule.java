package com.studio.jmeter.sla;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.apache.jmeter.util.JMeterUtils;

/**
 * Dynamic per-column SLA rules for Aggregate Report and Summary Report tables.
 * Supports >= breach (Red), optional >= 95% near-SLA warning (Yellow), and pass (Green).
 */
public final class SlaRule {
    public enum Status {
        NONE, PASS_GREEN, WARN_YELLOW, BREACH_RED
    }

    private final Map<String, Double> thresholds; // normalized header -> threshold
    public final boolean highlightPassAndWarning;

    public SlaRule(Map<String, Double> thresholds, boolean highlightPassAndWarning) {
        Map<String, Double> copy = new LinkedHashMap<String, Double>();
        if (thresholds != null) {
            for (Map.Entry<String, Double> e : thresholds.entrySet()) {
                if (e.getKey() != null && e.getValue() != null) {
                    copy.put(normalizeHeader(e.getKey()), Math.max(0.0, e.getValue().doubleValue()));
                }
            }
        }
        this.thresholds = Collections.unmodifiableMap(copy);
        this.highlightPassAndWarning = highlightPassAndWarning;
    }

    public static SlaRule disabled() {
        return new SlaRule(Collections.<String, Double>emptyMap(), false);
    }

    public static String normalizeHeader(String header) {
        return header == null ? "" : header.trim().toLowerCase(Locale.ROOT);
    }

    /** Translates JMeter i18n column keys (e.g. aggregate_report_min -> Min) safely. */
    public static String resolveHeader(String rawHeader) {
        if (rawHeader == null) return "";
        String trimmed = rawHeader.trim();
        if (trimmed.isEmpty()) return "";
        try {
            String res = JMeterUtils.getResString(trimmed, trimmed);
            if (res != null && !res.startsWith("[res_key=")) {
                return res.trim();
            }
        } catch (Throwable ignore) {
            // Unit tests without JMeter resource bundle
        }
        return trimmed;
    }

    public static boolean isMetricColumn(String header) {
        String h = normalizeHeader(resolveHeader(header));
        return !h.isEmpty() && !"label".equals(h) && !"sampler_label".equals(h);
    }

    public static boolean isPercentColumn(String header) {
        String h = normalizeHeader(header);
        return h.contains("error") && h.contains("%");
    }

    public static String unitForColumn(String header) {
        String h = normalizeHeader(header);
        if (isPercentColumn(h)) return "%";
        if (h.contains("throughput")) return "/sec";
        if (h.contains("kb/sec") || h.contains("kb/s")) return "KB/s";
        if (h.contains("bytes")) return "B";
        if (h.contains("sample") || h.contains("count")) return "count";
        return "ms";
    }

    public static double defaultThresholdFor(String header) {
        String h = normalizeHeader(header);
        if (isPercentColumn(h)) return 1.0;
        if (h.contains("99%")) return 3000.0;
        if (h.contains("95%")) return 2000.0;
        if (h.contains("90%")) return 1500.0;
        if (h.equals("max") || h.startsWith("max ")) return 3000.0;
        if (h.equals("average") || h.equals("avg") || h.equals("median")) return 500.0;
        if (h.contains("throughput")) return 10.0;
        return 1000.0;
    }

    public boolean isAnyEnabled() {
        return !thresholds.isEmpty();
    }

    public Double getThreshold(String header) {
        return thresholds.get(normalizeHeader(header));
    }

    public Map<String, Double> getThresholds() {
        return thresholds;
    }

    /**
     * Parses JTable cell values such as Number, "1,234", "450 ms", "2.50%", "0.00 %".
     * JMeter's TableModel stores Error % as a 0..1 ratio when passed as a Number,
     * whereas formatted Strings like "2.50%" are already in percent.
     */
    public static Double parseNumericValue(Object cellValue, String header) {
        if (cellValue == null) return null;
        boolean pct = isPercentColumn(header);
        if (cellValue instanceof Number) {
            double v = ((Number) cellValue).doubleValue();
            if (Double.isNaN(v) || Double.isInfinite(v)) return null;
            return pct ? v * 100.0 : v;
        }
        String s = cellValue.toString().trim();
        if (s.isEmpty() || "-".equals(s) || "n/a".equalsIgnoreCase(s)) return null;
        s = s.replace("%", "").replace("ms", "").replace("/sec", "").replace("KB/s", "").replace(",", "").trim();
        try {
            double v = Double.parseDouble(s);
            if (Double.isNaN(v) || Double.isInfinite(v)) return null;
            return v;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public Status evaluate(String header, Object cellValue) {
        Double threshold = getThreshold(header);
        if (threshold == null) return Status.NONE;
        Double val = parseNumericValue(cellValue, header);
        if (val == null) return Status.NONE;

        double limit = threshold.doubleValue();
        if (val >= limit) {
            return Status.BREACH_RED;
        }
        if (highlightPassAndWarning) {
            if (limit > 0.0 && val >= limit * 0.95) {
                return Status.WARN_YELLOW;
            }
            return Status.PASS_GREEN;
        }
        return Status.NONE;
    }
}
