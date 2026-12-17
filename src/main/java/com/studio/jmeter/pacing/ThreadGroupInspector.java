package com.studio.jmeter.pacing;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.apache.jmeter.control.Controller;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.sampler.TestAction;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.timers.ConstantThroughputTimer;
import org.apache.jmeter.timers.ConstantTimer;
import org.apache.jmeter.timers.GaussianRandomTimer;
import org.apache.jmeter.timers.PoissonRandomTimer;
import org.apache.jmeter.timers.RandomTimer;
import org.apache.jmeter.timers.SyncTimer;
import org.apache.jmeter.timers.Timer;
import org.apache.jmeter.timers.UniformRandomTimer;
import org.apache.jmeter.timers.poissonarrivals.PreciseThroughputTimer;

/**
 * Inspects a Thread Group to count enabled samplers, transaction controllers, thread settings,
 * existing Studio pacing elements, and all timers with accurate JMeter scoping.
 */
public final class ThreadGroupInspector {
    public static final String STUDIO_PREFIX = "Studio Pacing";

    private ThreadGroupInspector() { }

    public static final class TimerInfo {
        public final String name;
        public final String type;
        public final String configText;
        public final String scopeText;
        public final double singleDelayMeanMs;
        public final int hitsPerIteration;
        public final long effectiveMs;
        public final boolean thinkTimeTimer;
        public final boolean dynamicOrScripted;

        TimerInfo(String name, String type, String configText, String scopeText,
                  double singleDelayMeanMs, int hitsPerIteration, boolean thinkTimeTimer, boolean dynamicOrScripted) {
            this.name = name;
            this.type = type;
            this.configText = configText;
            this.scopeText = scopeText;
            this.singleDelayMeanMs = singleDelayMeanMs;
            this.hitsPerIteration = hitsPerIteration;
            this.effectiveMs = thinkTimeTimer ? Math.round(singleDelayMeanMs * hitsPerIteration) : 0L;
            this.thinkTimeTimer = thinkTimeTimer;
            this.dynamicOrScripted = dynamicOrScripted;
        }
    }

    public static final class TransactionSummary {
        public final String name;
        public final int samplerCount;
        public final long timerDelayMs;

        TransactionSummary(String name, int samplerCount, long timerDelayMs) {
            this.name = name;
            this.samplerCount = samplerCount;
            this.timerDelayMs = timerDelayMs;
        }
    }

    public static final class Snapshot {
        public final String threadGroupName;
        public final int threads;
        public final int rampUpSec;
        public final boolean scheduler;
        public final long durationSec;
        public final int loops;
        public final int enabledSamplers;
        public final int enabledTransactions;
        public final List<TimerInfo> timers;
        public final List<TransactionSummary> transactions;
        public final long totalThinkTimeMs;
        public final boolean hasDynamicTimers;
        public final boolean hasExistingStudioPacing;
        public final boolean hasThroughputTimer;

        Snapshot(String threadGroupName, int threads, int rampUpSec, boolean scheduler, long durationSec, int loops,
                 int enabledSamplers, int enabledTransactions, List<TimerInfo> timers,
                 List<TransactionSummary> transactions, long totalThinkTimeMs,
                 boolean hasDynamicTimers, boolean hasExistingStudioPacing, boolean hasThroughputTimer) {
            this.threadGroupName = threadGroupName;
            this.threads = threads;
            this.rampUpSec = rampUpSec;
            this.scheduler = scheduler;
            this.durationSec = durationSec;
            this.loops = loops;
            this.enabledSamplers = enabledSamplers;
            this.enabledTransactions = enabledTransactions;
            this.timers = timers;
            this.transactions = transactions;
            this.totalThinkTimeMs = totalThinkTimeMs;
            this.hasDynamicTimers = hasDynamicTimers;
            this.hasExistingStudioPacing = hasExistingStudioPacing;
            this.hasThroughputTimer = hasThroughputTimer;
        }
    }

    private static final class AccumulatedTimer {
        final JMeterTreeNode node;
        final String parentName;
        final String type;
        final String configText;
        final double meanMs;
        final boolean thinkTime;
        final boolean dynamic;
        final int samplerHits;
        int hits = 0;

        AccumulatedTimer(JMeterTreeNode node, String parentName, String type, String configText,
                         double meanMs, boolean thinkTime, boolean dynamic, int initialHits) {
            this.node = node;
            this.parentName = parentName;
            this.type = type;
            this.configText = configText;
            this.meanMs = meanMs;
            this.thinkTime = thinkTime;
            this.dynamic = dynamic;
            this.samplerHits = initialHits;
            this.hits = initialHits;
        }
    }

    public static boolean isStudioPacingNode(JMeterTreeNode node) {
        if (node == null) return false;
        String name = node.getName();
        return name != null && name.startsWith(STUDIO_PREFIX);
    }

    public static Snapshot inspect(JMeterTreeNode tgNode) {
        if (tgNode == null || !(tgNode.getTestElement() instanceof AbstractThreadGroup)) {
            throw new IllegalArgumentException("Expected an AbstractThreadGroup node.");
        }
        AbstractThreadGroup tg = (AbstractThreadGroup) tgNode.getTestElement();
        int threads = Math.max(1, tg.getPropertyAsInt(AbstractThreadGroup.NUM_THREADS, tg.getNumThreads()));
        int rampUp = Math.max(0, tg.getPropertyAsInt("ThreadGroup.ramp_time", 1));
        boolean scheduler = tg.getPropertyAsBoolean("ThreadGroup.scheduler", false);
        long duration = Math.max(0L, tg.getPropertyAsLong("ThreadGroup.duration", 0L));
        int loops = 1;
        Controller mainCtrl = tg.getSamplerController();
        if (mainCtrl instanceof LoopController) {
            loops = ((LoopController) mainCtrl).getLoops();
        }

        State st = new State(tgNode.getName());
        walk(tgNode, new ArrayList<AccumulatedTimer>(), st, 1, null);

        List<TimerInfo> timerInfos = new ArrayList<TimerInfo>(st.allTimers.size());
        long totalThink = 0L;
        boolean anyDynamic = false;
        for (AccumulatedTimer at : st.allTimers.values()) {
            String scopeDesc = buildScopeText(at);
            TimerInfo ti = new TimerInfo(at.node.getName(), at.type, at.configText, scopeDesc,
                    at.meanMs, at.hits, at.thinkTime, at.dynamic);
            timerInfos.add(ti);
            totalThink += ti.effectiveMs;
            if (ti.dynamicOrScripted) anyDynamic = true;
        }

        List<TransactionSummary> txSummaries = new ArrayList<TransactionSummary>();
        for (TxAccumulator ta : st.txList) {
            txSummaries.add(new TransactionSummary(ta.name, ta.samplers, Math.round(ta.timerMs)));
        }
        if (st.directGroup.samplers > 0 || st.directGroup.timerMs > 0.0) {
            txSummaries.add(new TransactionSummary(
                    "(Thread Group Direct)", st.directGroup.samplers, Math.round(st.directGroup.timerMs)));
        }

        return new Snapshot(
                tgNode.getName(), threads, rampUp, scheduler, duration, loops,
                st.enabledSamplers, st.enabledTransactions, timerInfos, txSummaries, totalThink,
                anyDynamic, st.hasExistingStudioPacing, st.hasThroughputTimer);
    }

    private static final class TxAccumulator {
        final String name;
        int samplers;
        double timerMs;
        TxAccumulator(String name) { this.name = name; }
    }

    private static final class State {
        int enabledSamplers;
        int enabledTransactions;
        boolean hasExistingStudioPacing;
        boolean hasThroughputTimer;
        final Map<JMeterTreeNode, AccumulatedTimer> allTimers = new LinkedHashMap<JMeterTreeNode, AccumulatedTimer>();
        final List<TxAccumulator> txList = new ArrayList<TxAccumulator>();
        final TxAccumulator directGroup;
        State(String tgName) { this.directGroup = new TxAccumulator(tgName); }
    }

    private static void walk(JMeterTreeNode container, List<AccumulatedTimer> ancestorTimers, State st,
                             int loopMult, TxAccumulator activeTx) {
        if (!container.isEnabled()) return;

        // First collect timer children directly under this container (so sibling order doesn't miss container timers)
        List<AccumulatedTimer> localScopedTimers = new ArrayList<AccumulatedTimer>(ancestorTimers);
        for (int i = 0; i < container.getChildCount(); i++) {
            JMeterTreeNode ch = (JMeterTreeNode) container.getChildAt(i);
            if (!ch.isEnabled()) continue;
            TestElement el = ch.getTestElement();
            if (el == null) continue;

            if (isStudioPacingNode(ch)) {
                st.hasExistingStudioPacing = true;
                continue;
            }
            if (el instanceof ConstantThroughputTimer || el instanceof PreciseThroughputTimer) {
                st.hasThroughputTimer = true;
            }
            if (el instanceof Timer) {
                AccumulatedTimer at = registerTimer(ch, container.getName(), el, st, 0);
                if (at != null && at.thinkTime) localScopedTimers.add(at);
            }
        }

        TxAccumulator bucket = activeTx != null ? activeTx : st.directGroup;

        for (int i = 0; i < container.getChildCount(); i++) {
            JMeterTreeNode ch = (JMeterTreeNode) container.getChildAt(i);
            if (!ch.isEnabled()) continue;
            TestElement el = ch.getTestElement();
            if (el == null || isStudioPacingNode(ch)) continue;

            if (el instanceof TestAction) {
                TestAction ta = (TestAction) el;
                if (ta.getAction() == TestAction.PAUSE) {
                    ParsedVal dur = parsePositiveMillis(ta.getDurationAsString());
                    String cfg = ta.getDurationAsString().trim().isEmpty() ? "0 ms" : ta.getDurationAsString().trim() + " ms";
                    AccumulatedTimer at = new AccumulatedTimer(
                            ch, container.getName(), "Flow Control Pause", cfg,
                            dur.value, true, dur.dynamic, loopMult);
                    st.allTimers.put(ch, at);
                    bucket.timerMs += dur.value * loopMult;
                }
                continue;
            }

            if (el instanceof Sampler) {
                st.enabledSamplers += loopMult;
                bucket.samplers += loopMult;
                for (AccumulatedTimer t : localScopedTimers) {
                    t.hits += loopMult;
                    if (t.thinkTime) bucket.timerMs += t.meanMs * loopMult;
                }
                for (int j = 0; j < ch.getChildCount(); j++) {
                    JMeterTreeNode sub = (JMeterTreeNode) ch.getChildAt(j);
                    if (!sub.isEnabled()) continue;
                    TestElement subEl = sub.getTestElement();
                    if (subEl instanceof Timer) {
                        if (subEl instanceof ConstantThroughputTimer || subEl instanceof PreciseThroughputTimer) {
                            st.hasThroughputTimer = true;
                        }
                        AccumulatedTimer subTimer = registerTimer(sub, ch.getName(), subEl, st, loopMult);
                        if (subTimer != null && subTimer.thinkTime) {
                            bucket.timerMs += subTimer.meanMs * loopMult;
                        }
                    }
                }
            } else if (el instanceof TransactionController) {
                st.enabledTransactions++;
                TxAccumulator tx = activeTx != null ? activeTx : new TxAccumulator(ch.getName());
                if (activeTx == null) st.txList.add(tx);
                walk(ch, localScopedTimers, st, loopMult, tx);
            } else if (el instanceof Controller) {
                int nestedMult = 1;
                if (el instanceof LoopController) {
                    int l = ((LoopController) el).getLoops();
                    if (l > 1 && l <= 100) nestedMult = l;
                }
                walk(ch, localScopedTimers, st, loopMult * nestedMult, activeTx);
            }
        }
    }

    private static AccumulatedTimer registerTimer(JMeterTreeNode timerNode, String parentName, TestElement el, State st, int initialHits) {
        if (st.allTimers.containsKey(timerNode)) return st.allTimers.get(timerNode);

        AccumulatedTimer at;
        if (el instanceof ConstantThroughputTimer) {
            double rpm = ((ConstantThroughputTimer) el).getThroughput();
            if (rpm <= 0.0) rpm = el.getPropertyAsDouble(ConstantThroughputTimer.THROUGHPUT);
            at = new AccumulatedTimer(timerNode, parentName, "Constant Throughput Timer",
                    String.format("%.1f / min", rpm), 0.0, false, false, 0);
        } else if (el instanceof PreciseThroughputTimer) {
            double tp = ((PreciseThroughputTimer) el).getThroughput();
            if (tp <= 0.0) tp = el.getPropertyAsDouble("throughput");
            at = new AccumulatedTimer(timerNode, parentName, "Precise Throughput Timer",
                    String.format("%.1f / period", tp), 0.0, false, false, 0);
        } else if (el instanceof SyncTimer) {
            at = new AccumulatedTimer(timerNode, parentName, "Synchronizing Timer",
                    "Users: " + el.getPropertyAsString("groupSize", "0"), 0.0, false, false, 0);
        } else if (el instanceof UniformRandomTimer) {
            ParsedVal offset = parsePositiveMillis(((RandomTimer) el).getDelay());
            ParsedVal range = parsePositiveMillis(el.getPropertyAsString(RandomTimer.RANGE, "0"));
            double mean = offset.value + (range.value / 2.0);
            at = new AccumulatedTimer(timerNode, parentName, "Uniform Random Timer",
                    trimNum(offset.value) + " + U(0.." + trimNum(range.value) + ") ms",
                    mean, true, offset.dynamic || range.dynamic, initialHits);
        } else if (el instanceof GaussianRandomTimer) {
            ParsedVal offset = parsePositiveMillis(((RandomTimer) el).getDelay());
            ParsedVal range = parsePositiveMillis(el.getPropertyAsString(RandomTimer.RANGE, "0"));
            at = new AccumulatedTimer(timerNode, parentName, "Gaussian Random Timer",
                    trimNum(offset.value) + " + N(0," + trimNum(range.value) + ") ms",
                    offset.value, true, offset.dynamic || range.dynamic, initialHits);
        } else if (el instanceof PoissonRandomTimer) {
            ParsedVal offset = parsePositiveMillis(((RandomTimer) el).getDelay());
            ParsedVal lambda = parsePositiveMillis(el.getPropertyAsString(RandomTimer.RANGE, "0"));
            at = new AccumulatedTimer(timerNode, parentName, "Poisson Random Timer",
                    trimNum(offset.value) + " + Poisson(" + trimNum(lambda.value) + ") ms",
                    offset.value + lambda.value, true, offset.dynamic || lambda.dynamic, initialHits);
        } else if (el instanceof ConstantTimer) {
            String raw = ((ConstantTimer) el).getDelay();
            ParsedVal delay = parsePositiveMillis(raw);
            at = new AccumulatedTimer(timerNode, parentName, "Constant Timer",
                    (raw == null || raw.trim().isEmpty() ? "0" : raw.trim()) + " ms",
                    delay.value, true, delay.dynamic, initialHits);
        } else {
            String cls = el.getClass().getSimpleName();
            at = new AccumulatedTimer(timerNode, parentName, cls,
                    "Dynamic / Scripted", 0.0, true, true, initialHits);
        }

        st.allTimers.put(timerNode, at);
        return at;
    }

    private static String buildScopeText(AccumulatedTimer at) {
        if (!at.thinkTime) return "Throughput / Barrier (" + at.parentName + ")";
        if ("Flow Control Pause".equals(at.type)) {
            return at.hits + "x at '" + at.parentName + "'";
        }
        return at.hits == 0
                ? "Under '" + at.parentName + "' (0 samplers in scope)"
                : at.hits + "x across '" + at.parentName + "'";
    }

    private static final class ParsedVal {
        final double value;
        final boolean dynamic;
        ParsedVal(double value, boolean dynamic) { this.value = value; this.dynamic = dynamic; }
    }

    private static ParsedVal parsePositiveMillis(String raw) {
        if (raw == null) return new ParsedVal(0.0, false);
        String s = raw.trim();
        if (s.isEmpty()) return new ParsedVal(0.0, false);
        if (s.contains("${")) return new ParsedVal(0.0, true);
        try {
            return new ParsedVal(Math.max(0.0, Double.parseDouble(s)), false);
        } catch (NumberFormatException ex) {
            return new ParsedVal(0.0, true);
        }
    }

    private static String trimNum(double v) {
        return Math.abs(v - Math.rint(v)) < 1e-6 ? String.valueOf((long) Math.rint(v)) : String.format("%.1f", v);
    }
}
