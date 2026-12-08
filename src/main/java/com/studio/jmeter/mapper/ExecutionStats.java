package com.studio.jmeter.mapper;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/** Thread-safe live statistics fed by the Studio Execution Mapper listener. */
public final class ExecutionStats {
    public static final ExecutionStats INSTANCE = new ExecutionStats();

    public static final class Snap {
        public String label; public long count, errors, min, max, lastTs; public double avg, p90; public boolean lastOk = true;
    }

    private static final class Stat {
        long count, errors, sum, min = Long.MAX_VALUE, max, lastTs; boolean lastOk = true;
        final ArrayDeque<Long> times = new ArrayDeque<Long>();
    }

    private final Map<String, Stat> stats = new LinkedHashMap<String, Stat>();
    private final LinkedList<String[]> errorLog = new LinkedList<String[]>();
    private long first, last, total, totalErr, totalSum;
    private final ArrayDeque<Long> allTimes = new ArrayDeque<Long>();

    private ExecutionStats() { }

    public synchronized void reset() {
        for (Stat s : stats.values()) { s.count = s.errors = s.sum = s.max = s.lastTs = 0; s.min = Long.MAX_VALUE; s.lastOk = true; s.times.clear(); }
        errorLog.clear(); allTimes.clear();
        first = last = total = totalErr = totalSum = 0;
    }

    /** Pre-registers sampler names in test-plan order so un-run requests show as grey tiles. */
    public synchronized void ensureLabels(List<String> labels) {
        for (String l : labels) if (!stats.containsKey(l)) stats.put(l, new Stat());
    }

    public synchronized void record(String label, boolean ok, long elapsed, long ts, String code, String msg) {
        Stat s = stats.get(label);
        if (s == null) stats.put(label, s = new Stat());
        s.count++; s.sum += elapsed; s.min = Math.min(s.min, elapsed); s.max = Math.max(s.max, elapsed);
        s.lastTs = System.currentTimeMillis(); s.lastOk = ok;
        s.times.add(elapsed); if (s.times.size() > 2000) s.times.poll();
        allTimes.add(elapsed); if (allTimes.size() > 10000) allTimes.poll();
        if (total == 0) first = ts;
        last = ts; total++; totalSum += elapsed;
        if (!ok) {
            s.errors++; totalErr++;
            errorLog.addFirst(new String[]{new java.text.SimpleDateFormat("HH:mm:ss").format(new java.util.Date(ts)), label, code, msg == null ? "" : msg});
            while (errorLog.size() > 200) errorLog.removeLast();
        }
    }

    public synchronized List<Snap> snapshot() {
        List<Snap> out = new ArrayList<Snap>();
        for (Map.Entry<String, Stat> e : stats.entrySet()) {
            Stat s = e.getValue();
            Snap n = new Snap();
            n.label = e.getKey(); n.count = s.count; n.errors = s.errors; n.lastTs = s.lastTs; n.lastOk = s.lastOk;
            n.min = s.count == 0 ? 0 : s.min; n.max = s.max; n.avg = s.count == 0 ? 0 : (double) s.sum / s.count; n.p90 = pct(s.times);
            out.add(n);
        }
        return out;
    }

    public synchronized long[] totals() { return new long[]{total, totalErr, totalSum, first, last}; }

    public synchronized double overallP90() { return pct(allTimes); }

    public synchronized List<String[]> errors() { return new ArrayList<String[]>(errorLog); }

    private static double pct(ArrayDeque<Long> t) {
        if (t.isEmpty()) return 0;
        Long[] a = t.toArray(new Long[0]);
        Arrays.sort(a, Collections.<Long>reverseOrder());
        return a[(int) Math.floor((a.length - 1) * 0.10)];
    }
}
