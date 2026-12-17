package com.studio.jmeter.align;

import org.apache.jmeter.config.CSVDataSet;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.AbstractSampler;
import org.apache.jmeter.samplers.Entry;
import org.apache.jmeter.samplers.SampleResult;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TransactionSamplerPrefixerTest {

    private static final class StubSampler extends AbstractSampler {
        StubSampler(String name) { setName(name); }
        @Override public SampleResult sample(Entry e) { return null; }
    }

    @Test
    void computesPrefixStrippingSummarySuffix() {
        assertEquals("T02_Login_", TransactionSamplerPrefixer.computePrefix("T02_Login_Summary"));
        assertEquals("T01_Launch_", TransactionSamplerPrefixer.computePrefix("T01_Launch_Summary"));
        assertEquals("T03_Checkout_", TransactionSamplerPrefixer.computePrefix("T03_Checkout"));
        assertEquals("", TransactionSamplerPrefixer.computePrefix("   "));
    }

    @Test
    void appliesAndStripsPrefixIdempotently() {
        String prefix = "T02_Login_";
        assertEquals("T02_Login_01_/graphql?UserStatus",
                TransactionSamplerPrefixer.applyPrefix("01_/graphql?UserStatus", prefix));
        assertEquals("T02_Login_01_/graphql?UserStatus",
                TransactionSamplerPrefixer.applyPrefix("T02_Login_01_/graphql?UserStatus", prefix));
        assertEquals("01_/graphql?UserStatus",
                TransactionSamplerPrefixer.stripPrefix("T02_Login_01_/graphql?UserStatus", prefix));
    }

    @Test
    void prefixesAndRemovesChildSamplersOnlyAndSkipsConfigElementsAndNestedTransactions() {
        TransactionController tx = new TransactionController();
        tx.setName("T02_Login_Summary");
        tx.setGenerateParentSample(false);
        JMeterTreeNode txNode = new JMeterTreeNode(tx, null);

        CSVDataSet csv = new CSVDataSet();
        csv.setName("CSV Data Set Config");
        txNode.add(new JMeterTreeNode(csv, null));

        StubSampler s1 = new StubSampler("01_/graphql?UserStatus");
        txNode.add(new JMeterTreeNode(s1, null));

        StubSampler s2 = new StubSampler("02_/graphql?CustomerSignIn");
        txNode.add(new JMeterTreeNode(s2, null));

        TransactionController nestedTx = new TransactionController();
        nestedTx.setName("Nested_Tx");
        JMeterTreeNode nestedNode = new JMeterTreeNode(nestedTx, null);
        StubSampler nestedSampler = new StubSampler("01_Nested");
        nestedNode.add(new JMeterTreeNode(nestedSampler, null));
        txNode.add(nestedNode);

        int applied = TransactionSamplerPrefixer.applyPrefixToSamplers(txNode, null);
        assertEquals(2, applied);
        assertEquals("CSV Data Set Config", csv.getName());
        assertEquals("T02_Login_01_/graphql?UserStatus", s1.getName());
        assertEquals("T02_Login_02_/graphql?CustomerSignIn", s2.getName());
        assertEquals("01_Nested", nestedSampler.getName());

        int removed = TransactionSamplerPrefixer.removePrefixFromSamplers(txNode, null);
        assertEquals(2, removed);
        assertEquals("01_/graphql?UserStatus", s1.getName());
        assertEquals("02_/graphql?CustomerSignIn", s2.getName());
    }

    @Test
    void doesNothingWhenGenerateParentSampleIsEnabled() {
        TransactionController tx = new TransactionController();
        tx.setName("T02_Login_Summary");
        tx.setGenerateParentSample(true);
        JMeterTreeNode txNode = new JMeterTreeNode(tx, null);

        StubSampler s1 = new StubSampler("01_/graphql?UserStatus");
        txNode.add(new JMeterTreeNode(s1, null));

        int applied = TransactionSamplerPrefixer.applyPrefixToSamplers(txNode, null);
        assertEquals(0, applied);
        assertEquals("01_/graphql?UserStatus", s1.getName());
    }
}
