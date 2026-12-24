package com.studio.jmeter.align;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JCheckBox;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.event.TreeSelectionEvent;
import javax.swing.event.TreeSelectionListener;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;

/**
 * Adds a 3rd option inside JMeter's Transaction Controller UI:
 * "Prefix sampler names with transaction name".
 * Disabled and inactive whenever "Generate parent sample" is enabled.
 */
public final class TransactionSamplerPrefixer {
    public static final String PROP_PREFIX_ENABLED = "studio.tx.prefix_samplers";
    public static final String PROP_APPLIED_PREFIX = "studio.tx.applied_prefix";
    static final String OPTION_LABEL = "Prefix sampler names with transaction name";
    private static final String CHECKBOX_KEY = "studio.tx.prefix.checkbox";
    private static final String PARENT_HOOKED_KEY = "studio.tx.parent.hooked";

    private static boolean installed;
    private static JMeterTreeNode activeTxNode;

    private TransactionSamplerPrefixer() { }

    public static synchronized void install() {
        if (installed) return;
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getMainFrame() == null || gp.getMainFrame().getTree() == null) return;
        installed = true;

        JTree tree = gp.getMainFrame().getTree();
        tree.addTreeSelectionListener(new TreeSelectionListener() {
            @Override public void valueChanged(TreeSelectionEvent e) {
                SwingUtilities.invokeLater(new Runnable() {
                    @Override public void run() {
                        attachToCurrentTransactionGui();
                    }
                });
            }
        });
        SwingUtilities.invokeLater(new Runnable() {
            @Override public void run() {
                attachToCurrentTransactionGui();
            }
        });
    }

    private static void attachToCurrentTransactionGui() {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null) return;
        JMeterTreeNode node = gp.getCurrentNode();
        if (node == null || !(node.getTestElement() instanceof TransactionController)) return;

        activeTxNode = node;
        JMeterGUIComponent gui = gp.getCurrentGui();
        if (!(gui instanceof Container)) return;

        Container container = (Container) gui;
        TransactionController tx = (TransactionController) node.getTestElement();
        List<JCheckBox> boxes = collectCheckBoxes(container);
        JCheckBox generateParentBox = boxes.isEmpty() ? null : boxes.get(0);
        JCheckBox prefixBox = getOrCreatePrefixBox(container, generateParentBox);
        syncPrefixBoxState(tx, generateParentBox, prefixBox);
    }

    private static JCheckBox getOrCreatePrefixBox(Container container, final JCheckBox generateParentBox) {
        Object existing = (container instanceof javax.swing.JComponent)
                ? ((javax.swing.JComponent) container).getClientProperty(CHECKBOX_KEY)
                : null;
        if (existing instanceof JCheckBox) {
            return (JCheckBox) existing;
        }

        final JCheckBox prefixBox = new JCheckBox(OPTION_LABEL);
        prefixBox.setName(PROP_PREFIX_ENABLED);
        prefixBox.setToolTipText("Add transaction name prefix to child samplers (unavailable when Generate parent sample is enabled)");

        if (generateParentBox != null) {
            prefixBox.setFont(generateParentBox.getFont());
            prefixBox.setOpaque(generateParentBox.isOpaque());
            if (!Boolean.TRUE.equals(generateParentBox.getClientProperty(PARENT_HOOKED_KEY))) {
                generateParentBox.putClientProperty(PARENT_HOOKED_KEY, Boolean.TRUE);
                generateParentBox.addItemListener(new ItemListener() {
                    @Override public void itemStateChanged(ItemEvent e) {
                        onGenerateParentChanged(generateParentBox, prefixBox);
                    }
                });
            }
        }

        prefixBox.addActionListener(new ActionListener() {
            @Override public void actionPerformed(ActionEvent e) {
                onPrefixCheckboxClicked(generateParentBox, prefixBox);
            }
        });

        container.add(prefixBox);
        if (container instanceof javax.swing.JComponent) {
            ((javax.swing.JComponent) container).putClientProperty(CHECKBOX_KEY, prefixBox);
        }
        container.revalidate();
        container.repaint();
        return prefixBox;
    }

    private static void syncPrefixBoxState(TransactionController tx, JCheckBox generateParentBox, JCheckBox prefixBox) {
        boolean genParent = generateParentBox != null
                ? generateParentBox.isSelected()
                : tx.isGenerateParentSample();
        if (genParent) {
            prefixBox.setSelected(false);
            prefixBox.setEnabled(false);
            tx.setProperty(PROP_PREFIX_ENABLED, false);
        } else {
            prefixBox.setEnabled(true);
            prefixBox.setSelected(tx.getPropertyAsBoolean(PROP_PREFIX_ENABLED, false));
        }
    }

    private static void onGenerateParentChanged(JCheckBox generateParentBox, JCheckBox prefixBox) {
        GuiPackage gp = GuiPackage.getInstance();
        JMeterTreeNode node = activeTxNode != null ? activeTxNode : (gp != null ? gp.getCurrentNode() : null);
        if (node == null || !(node.getTestElement() instanceof TransactionController)) return;

        TransactionController tx = (TransactionController) node.getTestElement();
        if (generateParentBox.isSelected()) {
            boolean wasEnabled = tx.getPropertyAsBoolean(PROP_PREFIX_ENABLED, false) || prefixBox.isSelected();
            prefixBox.setSelected(false);
            prefixBox.setEnabled(false);
            tx.setProperty(PROP_PREFIX_ENABLED, false);
            if (wasEnabled && gp != null) {
                int changed = removePrefixFromSamplers(node, gp.getTreeModel());
                if (changed > 0) {
                    markTreeChanged(gp);
                }
            }
        } else {
            prefixBox.setEnabled(true);
        }
    }

    private static void onPrefixCheckboxClicked(JCheckBox generateParentBox, JCheckBox prefixBox) {
        GuiPackage gp = GuiPackage.getInstance();
        JMeterTreeNode node = activeTxNode != null ? activeTxNode : (gp != null ? gp.getCurrentNode() : null);
        if (node == null || !(node.getTestElement() instanceof TransactionController)) return;

        TransactionController tx = (TransactionController) node.getTestElement();
        boolean genParent = (generateParentBox != null && generateParentBox.isSelected()) || tx.isGenerateParentSample();
        if (genParent) {
            prefixBox.setSelected(false);
            prefixBox.setEnabled(false);
            tx.setProperty(PROP_PREFIX_ENABLED, false);
            return;
        }

        if (gp != null) {
            gp.updateCurrentNode();
        }
        boolean enable = prefixBox.isSelected();
        tx.setProperty(PROP_PREFIX_ENABLED, enable);

        JMeterTreeModel treeModel = gp != null ? gp.getTreeModel() : null;
        int changed = enable
                ? applyPrefixToSamplers(node, treeModel)
                : removePrefixFromSamplers(node, treeModel);
        if (gp != null && changed > 0) {
            markTreeChanged(gp);
        }
    }

    private static void markTreeChanged(GuiPackage gp) {
        gp.setDirty(true);
        if (gp.getMainFrame() != null && gp.getMainFrame().getTree() != null) {
            gp.getMainFrame().getTree().revalidate();
            gp.getMainFrame().getTree().repaint();
        }
    }

    /**
     * Prefixes all direct/non-nested Sampler children of {@code txNode} with the transaction prefix,
     * unless {@code Generate parent sample} is enabled.
     */
    public static int applyPrefixToSamplers(JMeterTreeNode txNode, JMeterTreeModel treeModel) {
        if (txNode == null || !(txNode.getTestElement() instanceof TransactionController)) return 0;
        TransactionController tx = (TransactionController) txNode.getTestElement();
        if (tx.isGenerateParentSample()) return 0;

        String prefix = computePrefix(tx.getName());
        if (prefix.isEmpty()) return 0;

        tx.setProperty(PROP_APPLIED_PREFIX, prefix);
        return updateSamplerNames(txNode, treeModel, prefix, true);
    }

    /**
     * Strips the applied transaction prefix from child Sampler names inside {@code txNode}.
     */
    public static int removePrefixFromSamplers(JMeterTreeNode txNode, JMeterTreeModel treeModel) {
        if (txNode == null || !(txNode.getTestElement() instanceof TransactionController)) return 0;
        TransactionController tx = (TransactionController) txNode.getTestElement();
        String prefix = tx.getPropertyAsString(PROP_APPLIED_PREFIX, "");
        if (prefix.isEmpty()) {
            prefix = computePrefix(tx.getName());
        }
        tx.removeProperty(PROP_APPLIED_PREFIX);
        if (prefix.isEmpty()) return 0;

        return updateSamplerNames(txNode, treeModel, prefix, false);
    }

    private static int updateSamplerNames(JMeterTreeNode parent, JMeterTreeModel treeModel, String prefix, boolean add) {
        int changed = 0;
        for (int i = 0; i < parent.getChildCount(); i++) {
            Object childObj = parent.getChildAt(i);
            if (!(childObj instanceof JMeterTreeNode)) continue;
            JMeterTreeNode child = (JMeterTreeNode) childObj;
            TestElement el = child.getTestElement();
            if (el instanceof TransactionController) {
                continue;
            }
            if (el instanceof Sampler) {
                String current = el.getName();
                String updated = add ? applyPrefix(current, prefix) : stripPrefix(current, prefix);
                if (updated != null && !updated.equals(current)) {
                    el.setName(updated);
                    if (treeModel != null) {
                        treeModel.nodeChanged(child);
                    }
                    changed++;
                }
            } else {
                changed += updateSamplerNames(child, treeModel, prefix, add);
            }
        }
        if (changed > 0) {
            com.studio.jmeter.ui.JmxTreeUndoManager.instance().recordNowIfChanged(true);
        }
        return changed;
    }

    /**
     * Derives the sampler prefix from a Transaction Controller name.
     * Strips a trailing "_Summary" / "-Summary" / " Summary" suffix when present
     * (e.g. "T02_Login_Summary" -> "T02_Login_").
     */
    static String computePrefix(String transactionName) {
        if (transactionName == null) return "";
        String base = transactionName.trim();
        if (base.isEmpty()) return "";

        String lower = base.toLowerCase(java.util.Locale.ROOT);
        for (String suffix : new String[]{"_summary", "-summary", " summary"}) {
            if (lower.endsWith(suffix) && base.length() > suffix.length()) {
                base = base.substring(0, base.length() - suffix.length()).trim();
                break;
            }
        }
        if (base.isEmpty()) return "";
        return base.endsWith("_") ? base : base + "_";
    }

    static String applyPrefix(String samplerName, String prefix) {
        if (samplerName == null || prefix == null || prefix.isEmpty()) return samplerName;
        if (samplerName.startsWith(prefix)) return samplerName;
        return prefix + samplerName;
    }

    static String stripPrefix(String samplerName, String prefix) {
        if (samplerName == null || prefix == null || prefix.isEmpty()) return samplerName;
        if (samplerName.startsWith(prefix)) {
            return samplerName.substring(prefix.length());
        }
        return samplerName;
    }

    private static List<JCheckBox> collectCheckBoxes(Container root) {
        List<JCheckBox> out = new ArrayList<JCheckBox>();
        for (Component c : root.getComponents()) {
            if (c instanceof JCheckBox) {
                out.add((JCheckBox) c);
            } else if (c instanceof Container) {
                out.addAll(collectCheckBoxes((Container) c));
            }
        }
        return out;
    }
}
