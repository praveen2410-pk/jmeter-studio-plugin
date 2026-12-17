package com.studio.jmeter.pacing;

import com.studio.jmeter.pacing.DynamicPacingApplier.ApplyOptions;
import com.studio.jmeter.pacing.PacingModel.Input;
import com.studio.jmeter.pacing.PacingModel.PacingMode;
import com.studio.jmeter.pacing.PacingModel.Result;
import com.studio.jmeter.pacing.PacingModel.ThroughputUnit;
import com.studio.jmeter.pacing.ThreadGroupInspector.Snapshot;
import java.io.File;
import javax.xml.parsers.DocumentBuilderFactory;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.control.LoopController;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.sampler.TestAction;
import org.apache.jmeter.samplers.AbstractSampler;
import org.apache.jmeter.samplers.Entry;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.ThreadGroup;
import org.apache.jmeter.timers.ConstantThroughputTimer;
import org.apache.jmeter.timers.ConstantTimer;
import org.apache.jmeter.timers.UniformRandomTimer;
import org.apache.jorphan.collections.HashTree;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DynamicPacingTest {

    private static final class DummySampler extends AbstractSampler {
        private static final long serialVersionUID = 1L;
        @Override public SampleResult sample(Entry e) { return new SampleResult(); }
    }

    private static JMeterTreeNode samplerNode(String name, boolean enabled) {
        DummySampler s = new DummySampler();
        s.setName(name);
        JMeterTreeNode n = new JMeterTreeNode(s, null);
        n.setEnabled(enabled);
        return n;
    }

    private static JMeterTreeNode txNode(String name, boolean enabled) {
        TransactionController tc = new TransactionController();
        tc.setName(name);
        JMeterTreeNode n = new JMeterTreeNode(tc, null);
        n.setEnabled(enabled);
        return n;
    }

    private static JMeterTreeNode tgNode(String name, int threads, int rampUp) {
        ThreadGroup tg = new ThreadGroup();
        tg.setName(name);
        tg.setNumThreads(threads);
        tg.setRampUp(rampUp);
        LoopController lc = new LoopController();
        lc.setLoops(1);
        tg.setSamplerController(lc);
        return new JMeterTreeNode(tg, null);
    }

    @Test
    void calculatesLittlesLawFeasibleAndUnderProvisionedWorkloads() {
        // Feasible: 10 threads, 2.0 iter/s => cycle 5000ms. R=1000 + Think=1400 => gap 2600ms
        Result r = PacingModel.calculate(new Input(2.0, ThroughputUnit.ITERATIONS_PER_SEC, 10, 1000L, 1400L, 3, 10.0));
        assertTrue(r.feasible);
        assertEquals(2.0, r.iterationsPerSec, 1e-6);
        assertEquals(6.0, r.hitsPerSec, 1e-6);
        assertEquals(5000L, r.targetCycleMs);
        assertEquals(2600L, r.pacingGapMs);
        assertEquals(4500L, r.jitterMinCycleMs);
        assertEquals(5500L, r.jitterMaxCycleMs);
        assertEquals(5, r.minRequiredThreads);
        assertEquals(360.0, r.constantThroughputRpm, 1e-3);

        // Under-provisioned: 3 threads for 2.0 iter/s with R+Think=2400ms (min threads = ceil(2*2.4)=5)
        Result under = PacingModel.calculate(new Input(2.0, ThroughputUnit.ITERATIONS_PER_SEC, 3, 1000L, 1400L, 3, 0.0));
        assertFalse(under.feasible);
        assertEquals(5, under.minRequiredThreads);
        assertEquals(0L, under.pacingGapMs);
        assertTrue(under.summaryStatus.contains("Increase Threads to >= 5"));

        // Hits/sec conversion across 4 samplers: 8 hits/s == 2 iter/s
        assertEquals(2.0, PacingModel.toIterationsPerSec(8.0, ThroughputUnit.HITS_PER_SEC, 4), 1e-6);
        // Iterations/hr conversion: 3600/hr == 1 iter/s
        assertEquals(1.0, PacingModel.toIterationsPerSec(3600.0, ThroughputUnit.ITERATIONS_PER_HOUR, 1), 1e-6);
    }

    @Test
    void inspectsTimersWithJMeterScopingAndSkipsDisabledElements() {
        JMeterTreeNode tg = tgNode("Order_Flow", 10, 5);

        // Thread group level timer: applies to every enabled sampler (3 enabled samplers -> 3 x 100ms = 300ms)
        ConstantTimer tgTimer = new ConstantTimer();
        tgTimer.setName("Global Pacing Offset");
        tgTimer.setDelay("100");
        tg.add(new JMeterTreeNode(tgTimer, null));

        // Disabled timer should be ignored
        ConstantTimer disabledTimer = new ConstantTimer();
        disabledTimer.setName("Disabled Timer");
        disabledTimer.setDelay("9999");
        JMeterTreeNode disTimerNode = new JMeterTreeNode(disabledTimer, null);
        disTimerNode.setEnabled(false);
        tg.add(disTimerNode);

        // Tx1 with 1 sampler + child UniformRandomTimer (offset 400, range 400 -> mean 600ms)
        JMeterTreeNode tx1 = txNode("T01_Login", true);
        JMeterTreeNode s1 = samplerNode("01_Login", true);
        UniformRandomTimer urt = new UniformRandomTimer();
        urt.setName("Think Login");
        urt.setDelay("400");
        urt.setRange(400.0);
        s1.add(new JMeterTreeNode(urt, null));
        tx1.add(s1);
        tg.add(tx1);

        // Tx2 with 2 enabled samplers and 1 disabled sampler
        JMeterTreeNode tx2 = txNode("T02_Browse", true);
        tx2.add(samplerNode("02_Catalog", true));
        tx2.add(samplerNode("03_Details", true));
        tx2.add(samplerNode("04_Disabled", false));
        tg.add(tx2);

        // Standalone TestAction pause: 250ms once
        TestAction pause = new TestAction();
        pause.setName("Step Pause");
        pause.setAction(TestAction.PAUSE);
        pause.setDuration("250");
        tg.add(new JMeterTreeNode(pause, null));

        // ConstantThroughputTimer inside TG should be listed but excluded from Think Time sum
        ConstantThroughputTimer ctt = new ConstantThroughputTimer();
        ctt.setName("Legacy Throughput");
        ctt.setThroughput(120.0);
        tg.add(new JMeterTreeNode(ctt, null));

        Snapshot snap = ThreadGroupInspector.inspect(tg);
        assertEquals(3, snap.enabledSamplers);
        assertEquals(2, snap.enabledTransactions);
        assertEquals(4, snap.timers.size()); // Global, Think Login, Step Pause, Legacy Throughput (Disabled excluded)
        assertEquals(300L + 600L + 250L, snap.totalThinkTimeMs); // 1150 ms
        assertTrue(snap.hasThroughputTimer);
        assertFalse(snap.hasExistingStudioPacing);

        // Per-transaction breakdown for Details dialog: T01_Login, T02_Browse, (Thread Group Direct)
        assertEquals(3, snap.transactions.size());
        assertEquals("T01_Login", snap.transactions.get(0).name);
        assertEquals(1, snap.transactions.get(0).samplerCount);
        assertEquals(700L, snap.transactions.get(0).timerDelayMs); // 100ms global + 600ms uniform
        assertEquals("T02_Browse", snap.transactions.get(1).name);
        assertEquals(2, snap.transactions.get(1).samplerCount);
        assertEquals(200L, snap.transactions.get(1).timerDelayMs); // 2 * 100ms global
        assertEquals("(Thread Group Direct)", snap.transactions.get(2).name);
        assertEquals(0, snap.transactions.get(2).samplerCount);
        assertEquals(250L, snap.transactions.get(2).timerDelayMs); // 250ms pause
    }

    @Test
    void appliesDynamicFlowControlPacingIdempotentlyAndSupportsRemoval() throws Exception {
        TestPlan plan = new TestPlan("Test Plan");
        JMeterTreeModel model = new JMeterTreeModel(plan);
        JMeterTreeNode root = (JMeterTreeNode) model.getRoot();
        JMeterTreeNode planNode = (JMeterTreeNode) root.getChildAt(0);

        JMeterTreeNode tg = tgNode("Order_Flow", 5, 2);
        model.insertNodeInto(tg, planNode, 0);

        Arguments udv = new Arguments();
        udv.setName("UDV");
        model.insertNodeInto(new JMeterTreeNode(udv, null), tg, 0);
        model.insertNodeInto(samplerNode("S1", true), tg, 1);

        Result calc = PacingModel.calculate(new Input(2.0, ThroughputUnit.ITERATIONS_PER_SEC, 10, 1000L, 500L, 1, 0.0));
        ApplyOptions opts = new ApplyOptions(PacingMode.DYNAMIC_FLOW_CONTROL, 10, 5, 180L, true);
        DynamicPacingApplier.apply(tg, model, calc, opts);

        // Order inside TG: UDV(0), Studio Pacing - Start(1), S1(2), Studio Pacing - Wait(3)
        assertEquals(4, tg.getChildCount());
        assertEquals("UDV", ((JMeterTreeNode) tg.getChildAt(0)).getName());
        assertEquals("Studio Pacing - Start", ((JMeterTreeNode) tg.getChildAt(1)).getName());
        assertEquals("S1", ((JMeterTreeNode) tg.getChildAt(2)).getName());
        assertEquals("Studio Pacing - Wait", ((JMeterTreeNode) tg.getChildAt(3)).getName());
        assertEquals(10, ((ThreadGroup) tg.getTestElement()).getNumThreads());
        assertEquals(180L, ((ThreadGroup) tg.getTestElement()).getDuration());
        assertTrue(((ThreadGroup) tg.getTestElement()).getScheduler());
        assertEquals(-1, ((LoopController) ((ThreadGroup) tg.getTestElement()).getSamplerController()).getLoops());

        // Verify Groovy script targets exact cycle ms (5000ms)
        JMeterTreeNode waitNode = (JMeterTreeNode) tg.getChildAt(3);
        assertEquals(1, waitNode.getChildCount());
        String script = ((JMeterTreeNode) waitNode.getChildAt(0)).getTestElement().getPropertyAsString("script");
        assertTrue(script.contains("5000L"));

        // Re-applying with different throughput must replace cleanly without duplicates
        Result calc2 = PacingModel.calculate(new Input(1.0, ThroughputUnit.ITERATIONS_PER_SEC, 10, 1000L, 500L, 1, 10.0));
        DynamicPacingApplier.apply(tg, model, calc2, new ApplyOptions(PacingMode.CONSTANT_THROUGHPUT, 10, 5, 180L, false));
        assertEquals(3, tg.getChildCount());
        assertEquals("Studio Pacing - Throughput Timer", ((JMeterTreeNode) tg.getChildAt(1)).getName());

        // Removal cleans Studio Pacing nodes only
        int removed = DynamicPacingApplier.removeExistingStudioPacing(tg, model);
        assertEquals(1, removed);
        assertEquals(2, tg.getChildCount());
    }

    @Test
    void keepOnlyThreadGroupStripsUnselectedThreadGroups() {
        HashTree planTree = new HashTree();
        TestPlan tp = new TestPlan("Plan");
        ThreadGroup tg1 = new ThreadGroup(); tg1.setName("TG1");
        ThreadGroup tg2 = new ThreadGroup(); tg2.setName("TG2");
        HashTree children = planTree.add(tp);
        children.add(tg1);
        children.add(tg2);

        ThreadGroupValidator.keepOnlyThreadGroup(planTree, tg1);
        HashTree remaining = planTree.getTree(tp);
        assertEquals(1, remaining.list().size());
        assertTrue(remaining.containsKey(tg1));
        assertFalse(remaining.containsKey(tg2));
    }

    @Test
    void calculatesFromVolumeAndAutoSolvesUsersWhenZero() {
        // 1200 volume in 600s = 2.0 TPS. R=1.0s, Think=1.4s -> min cycle 2.4s -> auto users = ceil(2.0 * 2.4) = 5
        Result autoUsers = PacingModel.calculateFromVolume(0, 1200.0, 600.0, 1.0, 1.4, 3, 0.0);
        assertTrue(autoUsers.feasible);
        assertEquals(2.0, autoUsers.iterationsPerSec, 1e-6);
        assertEquals(5, autoUsers.minRequiredThreads);
        assertEquals(2500L, autoUsers.targetCycleMs); // 5 users / 2.0 TPS = 2.5s
        assertEquals(100L, autoUsers.pacingGapMs);    // 2500 - 2400 = 100ms

        // Explicit 10 users -> 10 / 2.0 = 5000ms cycle -> 2600ms wait
        Result fixedUsers = PacingModel.calculateFromVolume(10, 1200.0, 600.0, 1.0, 1.4, 3, 10.0);
        assertTrue(fixedUsers.feasible);
        assertEquals(5000L, fixedUsers.targetCycleMs);
        assertEquals(2600L, fixedUsers.pacingGapMs);
        assertEquals(4500L, fixedUsers.jitterMinCycleMs);
        assertEquals(5500L, fixedUsers.jitterMaxCycleMs);
    }

    @Test
    void sampleDynamicPacingJmxExistsAndIsValidXml() throws Exception {
        File sample = new File("sample/dynamic-pacing-test.jmx");
        assertTrue(sample.isFile(), "sample/dynamic-pacing-test.jmx should exist");
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(sample);
    }
}
