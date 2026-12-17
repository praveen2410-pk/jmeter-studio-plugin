package com.studio.jmeter.align;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.AbstractSampler;
import org.apache.jmeter.samplers.Entry;
import org.apache.jmeter.samplers.SampleResult;
import org.apache.jmeter.threads.ThreadGroup;
import org.junit.jupiter.api.Test;

class NameAlignerTest {

    private static NameAligner.NodeEntry entry(String name, boolean enabled, String parentName, Object groupKey) {
        return new NameAligner.NodeEntry(null, "Transaction", enabled, name, parentName, groupKey);
    }

    @Test
    void skipsDisabledAndRenumbersRemainingContiguously() {
        List<NameAligner.NodeEntry> entries = Arrays.asList(
                entry("01_Home", true, "TG", "tg1"),
                entry("02_Login", true, "TG", "tg1"),
                entry("03_Search", false, "TG", "tg1"),
                entry("04_Checkout", true, "TG", "tg1")
        );

        AlignPattern pattern = new AlignPattern("", 2, "_", 1, 1, true, true, false);
        List<NameAligner.AlignRow> rows = NameAligner.planRenames(entries, pattern);

        assertEquals(4, rows.size());
        assertEquals("01_Home", rows.get(0).newName);
        assertFalse(rows.get(0).apply);

        assertEquals("02_Login", rows.get(1).newName);
        assertFalse(rows.get(1).apply);

        assertEquals("03_Search", rows.get(2).newName);
        assertFalse(rows.get(2).enabled);
        assertFalse(rows.get(2).apply);

        assertEquals("03_Checkout", rows.get(3).newName);
        assertTrue(rows.get(3).apply);
    }

    @Test
    void supportsAllCommonPatternsT01T001T1And1() {
        List<NameAligner.NodeEntry> entries = Arrays.asList(
                entry("Home", true, "TG", "tg1"),
                entry("Login", true, "TG", "tg1")
        );

        List<NameAligner.AlignRow> t01 = NameAligner.planRenames(entries, new AlignPattern("T", 2, "_", 1, 1, true, true, false));
        assertEquals("T01_Home", t01.get(0).newName);
        assertEquals("T02_Login", t01.get(1).newName);

        List<NameAligner.AlignRow> t001 = NameAligner.planRenames(entries, new AlignPattern("T", 3, "_", 1, 1, true, true, false));
        assertEquals("T001_Home", t001.get(0).newName);
        assertEquals("T002_Login", t001.get(1).newName);

        List<NameAligner.AlignRow> t1 = NameAligner.planRenames(entries, new AlignPattern("T", 1, "_", 1, 1, true, true, false));
        assertEquals("T1_Home", t1.get(0).newName);
        assertEquals("T2_Login", t1.get(1).newName);

        List<NameAligner.AlignRow> num1 = NameAligner.planRenames(entries, new AlignPattern("", 1, " - ", 1, 1, true, true, false));
        assertEquals("1 - Home", num1.get(0).newName);
        assertEquals("2 - Login", num1.get(1).newName);
    }

    @Test
    void stripsOldPrefixesWithoutDamagingWordDigits() {
        assertEquals("Login", AlignPattern.stripLeadingPrefix("T01_Login"));
        assertEquals("Checkout", AlignPattern.stripLeadingPrefix("03 - Checkout"));
        assertEquals("Pay", AlignPattern.stripLeadingPrefix("T004.Pay"));
        assertEquals("Cart", AlignPattern.stripLeadingPrefix("01_02_Cart"));
        assertEquals("2FA_Verify", AlignPattern.stripLeadingPrefix("2FA_Verify"));
        assertEquals("3DS_Auth", AlignPattern.stripLeadingPrefix("T02_3DS_Auth"));
    }

    @Test
    void includesParentPrefixAndResetsPerParentGroup() {
        List<NameAligner.NodeEntry> entries = Arrays.asList(
                entry("AddItem", true, "T02_Checkout", "tx2"),
                entry("Pay", true, "T02_Checkout", "tx2"),
                entry("Receipt", true, "T03_Confirm", "tx3")
        );

        AlignPattern pattern = new AlignPattern("", 2, "_", 1, 1, true, true, true);
        List<NameAligner.AlignRow> rows = NameAligner.planRenames(entries, pattern);

        assertEquals("T02_01_AddItem", rows.get(0).newName);
        assertEquals("T02_02_Pay", rows.get(1).newName);
        assertEquals("T03_01_Receipt", rows.get(2).newName);
    }

    @Test
    void detectsExistingPatternAndDefaultsTo01() {
        AlignPattern pT001 = AlignPattern.detectFrom(Arrays.asList("T001_Home", "T002_Login"));
        assertEquals("T", pT001.prefix);
        assertEquals(3, pT001.padWidth);
        assertEquals("_", pT001.separator);

        AlignPattern pT01 = AlignPattern.detectFrom(Arrays.asList("T01 - Home", "T02 - Login"));
        assertEquals("T", pT01.prefix);
        assertEquals(2, pT01.padWidth);
        assertEquals(" - ", pT01.separator);

        AlignPattern pT1 = AlignPattern.detectFrom(Arrays.asList("T1_Home", "T2_Login"));
        assertEquals("T", pT1.prefix);
        assertEquals(1, pT1.padWidth);

        AlignPattern pFallback = AlignPattern.detectFrom(Arrays.asList("2FA_Verify", "Checkout"));
        assertEquals("", pFallback.prefix);
        assertEquals(2, pFallback.padWidth);
        assertEquals("_", pFallback.separator);

        AlignPattern pTwoLevel = AlignPattern.detectFrom(Arrays.asList("T01_01_Home", "T01_02_Login"));
        assertTrue(pTwoLevel.includeParentPrefix);
        assertEquals("", pTwoLevel.prefix);
        assertEquals(2, pTwoLevel.padWidth);
        assertEquals("_", pTwoLevel.separator);
    }

    private static JMeterTreeNode samplerNode(String name, boolean enabled) {
        AbstractSampler s = new AbstractSampler() {
            @Override public SampleResult sample(Entry e) { return null; }
        };
        s.setName(name);
        s.setEnabled(enabled);
        JMeterTreeNode n = new JMeterTreeNode(s, null);
        n.setEnabled(enabled);
        return n;
    }

    private static JMeterTreeNode txNode(String name, boolean enabled) {
        TransactionController tx = new TransactionController();
        tx.setName(name);
        tx.setEnabled(enabled);
        JMeterTreeNode n = new JMeterTreeNode(tx, null);
        n.setEnabled(enabled);
        return n;
    }

    @Test
    void planThreadGroupAlignsBothTransactionsAndSamplersAndRespectsDisabled() {
        ThreadGroup tg = new ThreadGroup();
        tg.setName("TG_Main");
        JMeterTreeNode tgNode = new JMeterTreeNode(tg, null);

        JMeterTreeNode tx1 = txNode("T01_Home", true);
        tx1.add(samplerNode("T01_01_Landing", true));
        tx1.add(samplerNode("T01_02_Assets", true));

        JMeterTreeNode txDisabled = txNode("T02_SkippedTx", false);
        txDisabled.add(samplerNode("T02_01_Hidden", true)); // inside disabled TX -> skipped

        JMeterTreeNode tx3 = txNode("T03_Login", true);
        tx3.add(samplerNode("T03_01_GetToken", true));
        tx3.add(samplerNode("T03_02_DisabledCall", false));
        tx3.add(samplerNode("T03_03_PostLogin", true));

        tgNode.add(tx1);
        tgNode.add(txDisabled);
        tgNode.add(tx3);
        tgNode.add(samplerNode("StandalonePing", true));

        NameAligner.ThreadGroupPlan plan = NameAligner.planThreadGroup(tgNode);

        // Transactions: T01_Home (kept), T02_SkippedTx (skipped), T03_Login -> T02_Login
        assertEquals(3, plan.transactionRows.size());
        assertEquals("T01_Home", plan.transactionRows.get(0).newName);
        assertFalse(plan.transactionRows.get(0).apply);
        assertFalse(plan.transactionRows.get(1).apply);
        assertEquals("T02_Login", plan.transactionRows.get(2).newName);
        assertTrue(plan.transactionRows.get(2).apply);

        // Samplers: tx1 unchanged; txDisabled child skipped; tx3 children re-aligned to T02_01_GetToken, T02_02_PostLogin; plus StandalonePing -> 01_StandalonePing
        assertEquals(7, plan.samplerRows.size());
        assertEquals("T01_01_Landing", plan.samplerRows.get(0).newName);
        assertEquals("T01_02_Assets", plan.samplerRows.get(1).newName);
        assertFalse(plan.samplerRows.get(2).apply); // inside disabled tx
        assertEquals("T02_01_GetToken", plan.samplerRows.get(3).newName);
        assertFalse(plan.samplerRows.get(4).apply); // disabled sampler
        assertEquals("T02_02_PostLogin", plan.samplerRows.get(5).newName);
        assertEquals("01_StandalonePing", plan.samplerRows.get(6).newName);
    }

    @Test
    void planThreadGroupAlignsDirectSamplersWhenNoTransactionsExist() {
        ThreadGroup tg = new ThreadGroup();
        tg.setName("TG_SamplersOnly");
        JMeterTreeNode tgNode = new JMeterTreeNode(tg, null);

        tgNode.add(samplerNode("OpenHome", true));
        tgNode.add(samplerNode("PostLogin", true));

        NameAligner.ThreadGroupPlan plan = NameAligner.planThreadGroup(tgNode);
        assertTrue(plan.transactionRows.isEmpty());
        assertEquals(2, plan.samplerRows.size());
        assertEquals("01_OpenHome", plan.samplerRows.get(0).newName);
        assertEquals("02_PostLogin", plan.samplerRows.get(1).newName);
    }
}
