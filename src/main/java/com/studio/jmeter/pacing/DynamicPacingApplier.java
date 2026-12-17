package com.studio.jmeter.pacing;

import com.studio.jmeter.pacing.PacingModel.PacingMode;
import com.studio.jmeter.pacing.PacingModel.Result;
import com.studio.jmeter.ui.Gui;
import org.apache.jmeter.config.ConfigElement;
import org.apache.jmeter.control.Controller;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.exceptions.IllegalUserActionException;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.modifiers.JSR223PreProcessor;
import org.apache.jmeter.sampler.TestAction;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.property.DoubleProperty;
import org.apache.jmeter.testelement.property.IntegerProperty;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.timers.ConstantThroughputTimer;
import org.apache.jmeter.timers.poissonarrivals.PreciseThroughputTimer;

/**
 * Applies or removes Little's Law dynamic pacing elements on a Thread Group cleanly and idempotently.
 */
public final class DynamicPacingApplier {
    private static final String TEST_BEAN_GUI = "org.apache.jmeter.testbeans.gui.TestBeanGUI";

    private DynamicPacingApplier() { }

    public static final class ApplyOptions {
        public final PacingMode mode;
        public final int threads;
        public final int rampUpSec;
        public final long durationSec;
        public final boolean updateThreadGroupSettings;

        public ApplyOptions(PacingMode mode, int threads, int rampUpSec, long durationSec, boolean updateThreadGroupSettings) {
            this.mode = mode;
            this.threads = Math.max(1, threads);
            this.rampUpSec = Math.max(0, rampUpSec);
            this.durationSec = Math.max(0L, durationSec);
            this.updateThreadGroupSettings = updateThreadGroupSettings;
        }
    }

    public static String apply(JMeterTreeNode tgNode, Result calc, ApplyOptions opts) throws Exception {
        GuiPackage gp = GuiPackage.getInstance();
        JMeterTreeModel model = gp != null ? gp.getTreeModel() : null;
        return apply(tgNode, model, calc, opts);
    }

    public static String apply(JMeterTreeNode tgNode, JMeterTreeModel model, Result calc, ApplyOptions opts) throws Exception {
        if (tgNode == null || !(tgNode.getTestElement() instanceof AbstractThreadGroup)) {
            throw new IllegalArgumentException("Target must be a Thread Group.");
        }
        removeExistingStudioPacing(tgNode, model);

        if (opts.updateThreadGroupSettings) {
            applyThreadGroupSettings(tgNode, opts);
        }

        int afterConfigs = indexAfterLeadingConfigs(tgNode);
        String appliedDesc;

        switch (opts.mode) {
            case CONSTANT_THROUGHPUT: {
                ConstantThroughputTimer ctt = (ConstantThroughputTimer) newElement(
                        ConstantThroughputTimer.class.getName(), TEST_BEAN_GUI,
                        ThreadGroupInspector.STUDIO_PREFIX + " - Throughput Timer");
                ctt.setThroughput(round1(calc.constantThroughputRpm));
                ctt.setCalcMode(ConstantThroughputTimer.Mode.AllActiveThreadsInCurrentThreadGroup_Shared.ordinal());
                ctt.setProperty(new DoubleProperty(ConstantThroughputTimer.THROUGHPUT, round1(calc.constantThroughputRpm)));
                ctt.setProperty(new IntegerProperty(ConstantThroughputTimer.CALC_MODE,
                        ConstantThroughputTimer.Mode.AllActiveThreadsInCurrentThreadGroup_Shared.ordinal()));
                insertNode(model, tgNode, ctt, afterConfigs);
                appliedDesc = String.format("Constant Throughput Timer (%.1f samples/min, shared in Thread Group)",
                        calc.constantThroughputRpm);
                break;
            }
            case PRECISE_THROUGHPUT: {
                long dur = opts.durationSec > 0 ? opts.durationSec : 3600L;
                PreciseThroughputTimer ptt = (PreciseThroughputTimer) newElement(
                        PreciseThroughputTimer.class.getName(), TEST_BEAN_GUI,
                        ThreadGroupInspector.STUDIO_PREFIX + " - Precise Throughput Timer");
                ptt.setThroughput(round1(calc.constantThroughputRpm));
                ptt.setThroughputPeriod(60);
                ptt.setDuration(dur);
                ptt.setAllowedThroughputSurplus(1.0);
                ptt.setProperty(new DoubleProperty("throughput", round1(calc.constantThroughputRpm)));
                ptt.setProperty("throughputPeriod", 60);
                ptt.setProperty("duration", dur);
                ptt.setProperty(new DoubleProperty("allowedThroughputSurplus", 1.0));
                insertNode(model, tgNode, ptt, afterConfigs);
                appliedDesc = String.format("Precise Throughput Timer (%.1f samples / 60s, duration %ds)",
                        calc.constantThroughputRpm, dur);
                break;
            }
            case DYNAMIC_FLOW_CONTROL:
            default: {
                TestAction startPause = (TestAction) newElement(
                        TestAction.class.getName(), "org.apache.jmeter.sampler.gui.TestActionGui",
                        ThreadGroupInspector.STUDIO_PREFIX + " - Start");
                startPause.setTarget(TestAction.THREAD);
                startPause.setAction(TestAction.PAUSE);
                startPause.setDuration("0");

                JSR223PreProcessor recordStart = (JSR223PreProcessor) newElement(
                        JSR223PreProcessor.class.getName(), TEST_BEAN_GUI,
                        ThreadGroupInspector.STUDIO_PREFIX + " - Record Start");
                configureGroovyPreProcessor(recordStart,
                        "vars.put('studio_pacing_start', String.valueOf(System.currentTimeMillis()))");

                JMeterTreeNode startNode = insertNode(model, tgNode, startPause, afterConfigs);
                insertNode(model, startNode, recordStart, 0);

                TestAction endPause = (TestAction) newElement(
                        TestAction.class.getName(), "org.apache.jmeter.sampler.gui.TestActionGui",
                        ThreadGroupInspector.STUDIO_PREFIX + " - Wait");
                endPause.setTarget(TestAction.THREAD);
                endPause.setAction(TestAction.PAUSE);
                endPause.setDuration("${studio_pacing_wait}");

                JSR223PreProcessor computeDelay = (JSR223PreProcessor) newElement(
                        JSR223PreProcessor.class.getName(), TEST_BEAN_GUI,
                        ThreadGroupInspector.STUDIO_PREFIX + " - Compute Delay");
                configureGroovyPreProcessor(computeDelay, buildDynamicPacingScript(calc));

                JMeterTreeNode endNode = insertNode(model, tgNode, endPause, tgNode.getChildCount());
                insertNode(model, endNode, computeDelay, 0);

                appliedDesc = calc.jitterMinCycleMs < calc.jitterMaxCycleMs
                        ? String.format("Dynamic Pacing Flow Control (%d..%d ms jittered cycle)",
                                calc.jitterMinCycleMs, calc.jitterMaxCycleMs)
                        : String.format("Dynamic Pacing Flow Control (%d ms cycle, ~%d ms wait)",
                                calc.targetCycleMs, calc.pacingGapMs);
                break;
            }
        }

        if (model != null) model.nodeChanged(tgNode);
        Gui.refreshAfterModel();
        return appliedDesc;
    }

    public static int removeStudioPacing(JMeterTreeNode tgNode) {
        GuiPackage gp = GuiPackage.getInstance();
        JMeterTreeModel model = gp != null ? gp.getTreeModel() : null;
        int removed = removeExistingStudioPacing(tgNode, model);
        if (removed > 0) {
            if (model != null) model.nodeChanged(tgNode);
            Gui.refreshAfterModel();
        }
        return removed;
    }

    static int removeExistingStudioPacing(JMeterTreeNode tgNode, JMeterTreeModel model) {
        if (tgNode == null) return 0;
        int removed = 0;
        for (int i = tgNode.getChildCount() - 1; i >= 0; i--) {
            JMeterTreeNode ch = (JMeterTreeNode) tgNode.getChildAt(i);
            if (ThreadGroupInspector.isStudioPacingNode(ch)) {
                if (model != null) model.removeNodeFromParent(ch);
                else tgNode.remove(i);
                removed++;
            }
        }
        return removed;
    }

    static String buildDynamicPacingScript(Result calc) {
        StringBuilder sb = new StringBuilder();
        sb.append("String s = vars.get('studio_pacing_start')\n");
        sb.append("long start = (s != null && !s.isEmpty()) ? Long.parseLong(s) : System.currentTimeMillis()\n");
        sb.append("long elapsed = Math.max(0L, System.currentTimeMillis() - start)\n");
        if (calc.jitterMinCycleMs < calc.jitterMaxCycleMs) {
            sb.append("long target = java.util.concurrent.ThreadLocalRandom.current().nextLong(")
                    .append(calc.jitterMinCycleMs).append("L, ")
                    .append(calc.jitterMaxCycleMs + 1L).append("L)\n");
        } else {
            sb.append("long target = ").append(Math.max(0L, calc.targetCycleMs)).append("L\n");
        }
        sb.append("long waitMs = Math.max(0L, target - elapsed)\n");
        sb.append("vars.put('studio_pacing_wait', String.valueOf(waitMs))");
        return sb.toString();
    }

    private static void configureGroovyPreProcessor(JSR223PreProcessor pp, String script) {
        pp.setScriptLanguage("groovy");
        pp.setCacheKey("true");
        pp.setScript(script);
        pp.setProperty("scriptLanguage", "groovy");
        pp.setProperty("cacheKey", "true");
        pp.setProperty("script", script);
    }

    private static void applyThreadGroupSettings(JMeterTreeNode tgNode, ApplyOptions opts) {
        TestElement el = tgNode.getTestElement();
        if (el instanceof AbstractThreadGroup) {
            AbstractThreadGroup tg = (AbstractThreadGroup) el;
            tg.setNumThreads(opts.threads);
            tg.setProperty(AbstractThreadGroup.NUM_THREADS, opts.threads);
            if (tg instanceof ThreadGroup) {
                ThreadGroup std = (ThreadGroup) tg;
                std.setRampUp(opts.rampUpSec);
                std.setProperty(ThreadGroup.RAMP_TIME, opts.rampUpSec);
                if (opts.durationSec > 0) {
                    std.setScheduler(true);
                    std.setProperty(ThreadGroup.SCHEDULER, true);
                    std.setDuration(opts.durationSec);
                    std.setProperty(ThreadGroup.DURATION, opts.durationSec);
                    std.setDelay(0L);
                    std.setProperty(ThreadGroup.DELAY, 0L);
                    Controller ctrl = std.getSamplerController();
                    if (ctrl instanceof LoopController) {
                        ((LoopController) ctrl).setLoops(-1);
                        ctrl.setProperty(LoopController.LOOPS, -1);
                    }
                }
            }
        }
    }

    private static int indexAfterLeadingConfigs(JMeterTreeNode tgNode) {
        int idx = 0;
        for (int i = 0; i < tgNode.getChildCount(); i++) {
            JMeterTreeNode ch = (JMeterTreeNode) tgNode.getChildAt(i);
            TestElement el = ch.getTestElement();
            if (el instanceof ConfigElement) idx = i + 1;
            else break;
        }
        return idx;
    }

    private static JMeterTreeNode insertNode(JMeterTreeModel model, JMeterTreeNode parent, TestElement el, int index)
            throws IllegalUserActionException {
        if (model != null) {
            JMeterTreeNode created = model.addComponent(el, parent);
            int curIdx = parent.getIndex(created);
            int targetIdx = Math.max(0, Math.min(index, parent.getChildCount() - 1));
            if (curIdx >= 0 && curIdx != targetIdx) {
                model.removeNodeFromParent(created);
                model.insertNodeInto(created, parent, targetIdx);
            }
            return created;
        }
        JMeterTreeNode child = new JMeterTreeNode(el, null);
        int targetIdx = Math.max(0, Math.min(index, parent.getChildCount()));
        parent.insert(child, targetIdx);
        return child;
    }

    private static TestElement newElement(String testClass, String guiClass, String name) throws Exception {
        TestElement el = (TestElement) Class.forName(testClass).getDeclaredConstructor().newInstance();
        el.setProperty(TestElement.TEST_CLASS, testClass);
        el.setProperty(TestElement.GUI_CLASS, guiClass);
        el.setName(name);
        return el;
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
