package com.studio.jmeter.pacing;

import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import org.apache.jmeter.JMeter;
import org.apache.jmeter.control.Controller;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.engine.JMeterEngineException;
import org.apache.jmeter.engine.StandardJMeterEngine;
import org.apache.jmeter.engine.TreeCloner;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.reporters.ResultCollector;
import org.apache.jmeter.sampler.TestAction;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.timers.Timer;
import org.apache.jmeter.visualizers.Visualizer;
import org.apache.jmeter.visualizers.backend.Backend;
import org.apache.jorphan.collections.HashTree;
import org.apache.jorphan.collections.ListedHashTree;

/**
 * Runs JMeter Thread Group validation (1 thread, 1 iteration, timers/pauses and external listeners skipped)
 * against only the selected Thread Group to measure real server Response Time (R) for Little's Law pacing.
 */
public final class ThreadGroupValidator {
    private ThreadGroupValidator() { }

    public static final class SampleRow {
        public final String label;
        public final long timeMs;
        public final String responseCode;
        public final boolean success;
        public final boolean transactionSummary;

        SampleRow(String label, long timeMs, String responseCode, boolean success, boolean transactionSummary) {
            this.label = label == null ? "" : label;
            this.timeMs = Math.max(0L, timeMs);
            this.responseCode = responseCode == null ? "" : responseCode;
            this.success = success;
            this.transactionSummary = transactionSummary;
        }
    }

    public static final class Summary {
        public final List<SampleRow> rows;
        public final long totalResponseTimeMs;
        public final int samplerCount;
        public final int errorCount;
        public final boolean stopped;
        public final String errorMessage;

        Summary(List<SampleRow> rows, long totalResponseTimeMs, int samplerCount,
                int errorCount, boolean stopped, String errorMessage) {
            this.rows = rows;
            this.totalResponseTimeMs = totalResponseTimeMs;
            this.samplerCount = samplerCount;
            this.errorCount = errorCount;
            this.stopped = stopped;
            this.errorMessage = errorMessage;
        }
    }

    public interface Callback {
        void onSample(SampleRow row, long runningTotalMs);
        void onComplete(Summary summary);
    }

    public static final class RunHandle {
        private final StandardJMeterEngine engine;
        private volatile boolean stopRequested;

        RunHandle(StandardJMeterEngine engine) {
            this.engine = engine;
        }

        public void stop() {
            stopRequested = true;
            if (engine != null) {
                try { engine.stopTest(false); } catch (Exception ignore) { }
            }
        }

        boolean isStopRequested() {
            return stopRequested;
        }
    }

    public static RunHandle startValidation(JMeterTreeNode tgNode, final Callback cb) throws JMeterEngineException {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || tgNode == null || !(tgNode.getTestElement() instanceof AbstractThreadGroup)) {
            throw new IllegalStateException("Select a valid Thread Group in an open Test Plan.");
        }
        try { gp.updateCurrentGui(); } catch (Exception ignore) { }

        HashTree subTree = JMeter.convertSubTree(gp.getTreeModel().getTestPlan(), false);
        AbstractThreadGroup targetTg = (AbstractThreadGroup) tgNode.getTestElement();
        keepOnlyThreadGroup(subTree, targetTg);

        ValidationTreeCloner cloner = new ValidationTreeCloner();
        subTree.traverse(cloner);
        ListedHashTree cloned = cloner.getClonedTree();

        final StandardJMeterEngine engine = new StandardJMeterEngine();
        final RunHandle handle = new RunHandle(engine);
        final ValidationCollector collector = new ValidationCollector(handle, cb);

        Object[] top = cloned.getArray();
        if (top.length > 0) {
            cloned.add(top[0], collector);
        }

        engine.configure(cloned);
        engine.runTest();
        return handle;
    }

    static void keepOnlyThreadGroup(HashTree tree, AbstractThreadGroup target) {
        if (tree == null || target == null) return;
        for (Object key : tree.list()) {
            if (key instanceof TestPlan) {
                HashTree planChildren = tree.getTree(key);
                if (planChildren == null) continue;
                for (Object child : new ArrayList<Object>(planChildren.list())) {
                    if (child instanceof AbstractThreadGroup && child != target) {
                        planChildren.remove(child);
                    }
                }
            } else if (key instanceof AbstractThreadGroup && key != target) {
                tree.remove(key);
            }
        }
    }

    /** Clones tree like JMeter TreeClonerForValidation: 1 thread, 1 loop, no timers, no pauses, no existing listeners. */
    static final class ValidationTreeCloner extends TreeCloner {
        ValidationTreeCloner() {
            super(false);
        }

        @Override protected Object addNodeToTree(Object node) {
            if (node instanceof Timer
                    || node instanceof Backend
                    || node instanceof ResultCollector) {
                return node;
            }
            if (node instanceof TestAction && ((TestAction) node).getAction() == TestAction.PAUSE) {
                return node;
            }
            Object cloned = super.addNodeToTree(node);
            if (cloned instanceof ThreadGroup) {
                ThreadGroup tg = (ThreadGroup) cloned;
                tg.setNumThreads(1);
                tg.setRampUp(0);
                tg.setScheduler(false);
                tg.setDelay(0L);
            } else if (cloned instanceof AbstractThreadGroup) {
                ((AbstractThreadGroup) cloned).setNumThreads(1);
            }
            if (cloned instanceof AbstractThreadGroup) {
                Controller ctrl = ((AbstractThreadGroup) cloned).getSamplerController();
                if (ctrl instanceof LoopController) {
                    ((LoopController) ctrl).setLoops(1);
                }
            }
            return cloned;
        }
    }

    static final class ValidationCollector extends ResultCollector {
        private static final long serialVersionUID = 1L;
        private final transient RunHandle handle;
        private final transient Callback callback;
        private final transient Visualizer visualizerRef;
        private final transient List<SampleRow> rows = Collections.synchronizedList(new ArrayList<SampleRow>());
        private transient long totalMs;
        private transient int samplerCount;
        private transient int errorCount;
        private transient boolean completed;

        ValidationCollector(RunHandle handle, final Callback callback) {
            super();
            this.handle = handle;
            this.callback = callback;
            setName("Studio Validation Collector");
            setEnabled(true);
            this.visualizerRef = new Visualizer() {
                @Override public void add(final SampleResult sr) {
                    recordSample(sr);
                }
                @Override public boolean isStats() { return false; }
            };
            setListener(visualizerRef);
        }

        private synchronized void recordSample(SampleResult sr) {
            if (sr == null) return;
            boolean isTxSummary = isTransactionRollup(sr);
            final SampleRow row = new SampleRow(sr.getSampleLabel(), sr.getTime(),
                    sr.getResponseCode(), sr.isSuccessful(), isTxSummary);
            rows.add(row);
            if (!isTxSummary) {
                totalMs += row.timeMs;
                samplerCount++;
                if (!row.success) errorCount++;
            }
            final long snapshotTotal = totalMs;
            if (callback != null) {
                SwingUtilities.invokeLater(new Runnable() {
                    @Override public void run() { callback.onSample(row, snapshotTotal); }
                });
            }
        }

        @Override public void testEnded() {
            finish();
            super.testEnded();
        }

        @Override public void testEnded(String host) {
            finish();
            super.testEnded(host);
        }

        private synchronized void finish() {
            if (completed) return;
            completed = true;
            final List<SampleRow> copy;
            synchronized (rows) {
                copy = new ArrayList<SampleRow>(rows);
            }
            final Summary summary = new Summary(
                    copy, totalMs, samplerCount, errorCount,
                    handle != null && handle.isStopRequested(), null);
            if (callback != null) {
                SwingUtilities.invokeLater(new Runnable() {
                    @Override public void run() { callback.onComplete(summary); }
                });
            }
        }
    }

    static boolean isTransactionRollup(SampleResult sr) {
        String msg = sr.getResponseMessage();
        return msg != null && msg.startsWith("Number of samples in transaction :");
    }

    /**
     * Optional fallback: inspects loaded View Results Tree SampleResults in the open plan
     * matching samplers inside this Thread Group and averages one iteration's Response Time.
     */
    public static Summary collectLoadedResultsFallback(JMeterTreeNode tgNode) {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || tgNode == null) {
            return new Summary(Collections.<SampleRow>emptyList(), 0L, 0, 0, false, null);
        }

        Set<String> samplerNames = new java.util.LinkedHashSet<String>();
        Enumeration<?> en = tgNode.preorderEnumeration();
        while (en.hasMoreElements()) {
            Object o = en.nextElement();
            if (o instanceof JMeterTreeNode) {
                JMeterTreeNode n = (JMeterTreeNode) o;
                if (!n.isEnabled() || ThreadGroupInspector.isStudioPacingNode(n)) continue;
                TestElement el = n.getTestElement();
                if (el instanceof org.apache.jmeter.samplers.Sampler && !(el instanceof TestAction)) {
                    samplerNames.add(n.getName());
                }
            }
        }

        List<SampleResult> found = new ArrayList<SampleResult>();
        Set<SampleResult> seen = Collections.newSetFromMap(new IdentityHashMap<SampleResult, Boolean>());
        JMeterTreeNode root = (JMeterTreeNode) gp.getTreeModel().getRoot();
        Enumeration<?> allNodes = root.preorderEnumeration();
        while (allNodes.hasMoreElements()) {
            Object o = allNodes.nextElement();
            if (!(o instanceof JMeterTreeNode)) continue;
            JMeterTreeNode ln = (JMeterTreeNode) o;
            if (!(ln.getTestElement() instanceof ResultCollector)) continue;
            try {
                Component gui = (Component) gp.getGui(ln.getTestElement());
                JTree jt = findJTree(gui);
                if (jt == null) continue;
                Object treeRoot = jt.getModel().getRoot();
                if (treeRoot instanceof DefaultMutableTreeNode) {
                    collectResultsFromTree((DefaultMutableTreeNode) treeRoot, found, seen);
                }
            } catch (Exception ignore) { }
        }

        // Average per sampler label in tgNode
        java.util.Map<String, long[]> stats = new java.util.LinkedHashMap<String, long[]>(); // [sumMs, count, err, lastCode]
        java.util.Map<String, String> codes = new java.util.LinkedHashMap<String, String>();
        for (SampleResult sr : found) {
            if (isTransactionRollup(sr)) continue;
            String lbl = sr.getSampleLabel();
            if (!samplerNames.contains(lbl)) continue;
            long[] st = stats.get(lbl);
            if (st == null) stats.put(lbl, st = new long[3]);
            st[0] += sr.getTime();
            st[1] += 1;
            if (!sr.isSuccessful()) st[2] += 1;
            codes.put(lbl, sr.getResponseCode());
        }

        List<SampleRow> rows = new ArrayList<SampleRow>();
        long total = 0L;
        int errs = 0;
        for (java.util.Map.Entry<String, long[]> me : stats.entrySet()) {
            long[] st = me.getValue();
            long avg = Math.round((double) st[0] / st[1]);
            boolean ok = st[2] == 0;
            rows.add(new SampleRow(me.getKey(), avg, codes.get(me.getKey()), ok, false));
            total += avg;
            if (!ok) errs++;
        }
        return new Summary(rows, total, rows.size(), errs, false, null);
    }

    private static JTree findJTree(Component c) {
        if (c instanceof JTree) return (JTree) c;
        if (c instanceof Container) {
            for (Component ch : ((Container) c).getComponents()) {
                JTree t = findJTree(ch);
                if (t != null) return t;
            }
        }
        return null;
    }

    private static void collectResultsFromTree(DefaultMutableTreeNode node, List<SampleResult> out, Set<SampleResult> seen) {
        Object uo = node.getUserObject();
        if (uo instanceof SampleResult) {
            SampleResult sr = (SampleResult) uo;
            if (seen.add(sr)) out.add(sr);
            for (SampleResult sub : sr.getSubResults()) {
                if (seen.add(sub)) out.add(sub);
            }
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            collectResultsFromTree((DefaultMutableTreeNode) node.getChildAt(i), out, seen);
        }
    }
}
