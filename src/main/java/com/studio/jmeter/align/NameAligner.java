package com.studio.jmeter.align;

import com.studio.jmeter.ui.Gui;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.swing.tree.TreeNode;
import org.apache.jmeter.control.TransactionController;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.threads.AbstractThreadGroup;

/**
 * Computes and applies sequential name alignment to JMeter tree elements
 * (Thread Groups, Transaction Controllers, Samplers) while respecting disabled state.
 */
public final class NameAligner {
    public enum Scope {
        AUTO("Auto (from selected node)"),
        TRANSACTIONS_IN_SELECTED_TG("Transactions in selected Thread Group"),
        SAMPLERS_IN_SELECTED_TX("Samplers in selected Transaction"),
        ALL_TRANSACTIONS("All Transactions in Test Plan"),
        ALL_SAMPLERS("All Samplers in Test Plan"),
        THREAD_GROUPS("Thread Groups in Test Plan"),
        DIRECT_CHILDREN("Direct children of selected node");

        public final String label;
        Scope(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    /** Pure data input for planning renames (unit-testable without JMeter GUI). */
    public static final class NodeEntry {
        public final JMeterTreeNode node;
        public final String typeLabel;
        public final boolean enabled;
        public final String originalName;
        public final String parentName;
        public final Object groupKey;

        public NodeEntry(JMeterTreeNode node, String typeLabel, boolean enabled,
                         String originalName, String parentName, Object groupKey) {
            this.node = node;
            this.typeLabel = typeLabel;
            this.enabled = enabled;
            this.originalName = originalName == null ? "" : originalName;
            this.parentName = parentName == null ? "" : parentName;
            this.groupKey = groupKey;
        }
    }

    /** Planned rename row displayed in the preview table. */
    public static final class AlignRow {
        public final JMeterTreeNode node;
        public final String typeLabel;
        public final boolean enabled;
        public final String originalName;
        public final String newName;
        public boolean apply;

        public AlignRow(JMeterTreeNode node, String typeLabel, boolean enabled,
                        String originalName, String newName, boolean apply) {
            this.node = node;
            this.typeLabel = typeLabel;
            this.enabled = enabled;
            this.originalName = originalName;
            this.newName = newName;
            this.apply = apply;
        }

        public boolean isChanged() {
            return !originalName.equals(newName);
        }
    }

    /** Combined rename plan for a Thread Group containing Transactions and/or Samplers. */
    public static final class ThreadGroupPlan {
        public final List<AlignRow> transactionRows;
        public final List<AlignRow> samplerRows;
        public final List<AlignRow> allRows;
        public final int totalEntries;
        public final int disabledEntries;

        ThreadGroupPlan(List<AlignRow> transactionRows, List<AlignRow> samplerRows,
                        int totalEntries, int disabledEntries) {
            this.transactionRows = transactionRows;
            this.samplerRows = samplerRows;
            List<AlignRow> combined = new ArrayList<AlignRow>(transactionRows.size() + samplerRows.size());
            combined.addAll(transactionRows);
            combined.addAll(samplerRows);
            this.allRows = combined;
            this.totalEntries = totalEntries;
            this.disabledEntries = disabledEntries;
        }
    }

    /**
     * Plans sequential name alignment for a Thread Group that may contain
     * Transaction Controllers, Samplers inside transactions, and/or direct Samplers.
     * Transactions are planned first; samplers inside each Transaction inherit the
     * newly aligned parent Transaction name if a parent-prefix pattern is detected.
     */
    public static ThreadGroupPlan planThreadGroup(JMeterTreeNode tg) {
        if (tg == null) {
            return new ThreadGroupPlan(new ArrayList<AlignRow>(), new ArrayList<AlignRow>(), 0, 0);
        }
        List<NodeEntry> txEntries = new ArrayList<NodeEntry>();
        collectTransactions(tg, tg, txEntries);

        List<AlignRow> txRows;
        Map<JMeterTreeNode, AlignRow> txRowByNode = new IdentityHashMap<JMeterTreeNode, AlignRow>();
        if (!txEntries.isEmpty()) {
            AlignPattern txPattern = AlignPattern.detectFrom(namesOf(txEntries));
            txRows = planRenames(txEntries, txPattern);
            for (AlignRow r : txRows) {
                if (r.node != null) txRowByNode.put(r.node, r);
            }
        } else {
            txRows = new ArrayList<AlignRow>();
        }

        List<NodeEntry> samplerEntries = new ArrayList<NodeEntry>();
        collectSamplersInGroup(tg, tg, tg.getName(), true, txRowByNode, samplerEntries);

        List<AlignRow> samplerRows;
        if (!samplerEntries.isEmpty()) {
            AlignPattern samplerPattern = AlignPattern.detectFrom(namesOf(samplerEntries));
            samplerRows = planRenames(samplerEntries, samplerPattern);
        } else {
            samplerRows = new ArrayList<AlignRow>();
        }

        int disabled = 0;
        for (NodeEntry e : txEntries) if (!e.enabled) disabled++;
        for (NodeEntry e : samplerEntries) if (!e.enabled) disabled++;
        return new ThreadGroupPlan(txRows, samplerRows, txEntries.size() + samplerEntries.size(), disabled);
    }

    private static List<String> namesOf(List<NodeEntry> entries) {
        List<String> names = new ArrayList<String>(entries.size());
        for (NodeEntry e : entries) names.add(e.originalName);
        return names;
    }

    private static void collectSamplersInGroup(JMeterTreeNode node, JMeterTreeNode groupParent,
                                               String groupName, boolean parentEnabled,
                                               Map<JMeterTreeNode, AlignRow> txRowByNode,
                                               List<NodeEntry> out) {
        for (int i = 0; i < node.getChildCount(); i++) {
            JMeterTreeNode child = (JMeterTreeNode) node.getChildAt(i);
            TestElement el = child.getTestElement();
            boolean childEnabled = child.isEnabled() && parentEnabled;
            if (el instanceof TransactionController) {
                AlignRow txRow = txRowByNode.get(child);
                String nextGroupName = txRow != null ? txRow.newName : child.getName();
                collectSamplersInGroup(child, child, nextGroupName, childEnabled, txRowByNode, out);
            } else if (el instanceof Sampler) {
                out.add(new NodeEntry(child, "Sampler", childEnabled, child.getName(), groupName, groupParent));
            } else {
                collectSamplersInGroup(child, groupParent, groupName, childEnabled, txRowByNode, out);
            }
        }
    }

    private static final Map<JMeterTreeNode, String> lastUndoSnapshot = new LinkedHashMap<JMeterTreeNode, String>();

    private NameAligner() { }

    /** Resolves AUTO scope to a concrete scope based on the currently selected tree node. */
    public static Scope resolveScope(Scope requested, JMeterTreeNode selected) {
        if (requested != null && requested != Scope.AUTO) return requested;
        if (selected != null && selected.getTestElement() != null) {
            TestElement el = selected.getTestElement();
            if (el instanceof TransactionController) return Scope.SAMPLERS_IN_SELECTED_TX;
            if (el instanceof AbstractThreadGroup) return Scope.TRANSACTIONS_IN_SELECTED_TG;
            if (el instanceof TestPlan) return Scope.ALL_TRANSACTIONS;
            if (selected.getChildCount() > 0) return Scope.DIRECT_CHILDREN;
        }
        return Scope.ALL_TRANSACTIONS;
    }

    public static String describeTarget(Scope resolved, JMeterTreeNode selected) {
        if (selected != null && (resolved == Scope.TRANSACTIONS_IN_SELECTED_TG
                || resolved == Scope.SAMPLERS_IN_SELECTED_TX
                || resolved == Scope.DIRECT_CHILDREN)) {
            return typeOf(selected.getTestElement()) + ": " + selected.getName();
        }
        return "Test Plan";
    }

    /** Collects target nodes from the open JMeter test plan for the given scope. */
    public static List<NodeEntry> collectEntries(Scope scope) {
        List<NodeEntry> out = new ArrayList<NodeEntry>();
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTreeModel() == null) return out;
        JMeterTreeNode selected = gp.getCurrentNode();
        Scope effective = resolveScope(scope, selected);

        switch (effective) {
            case TRANSACTIONS_IN_SELECTED_TG: {
                JMeterTreeNode tg = findAncestorOrSelf(selected, AbstractThreadGroup.class);
                if (tg != null) collectTransactions(tg, tg, out);
                break;
            }
            case SAMPLERS_IN_SELECTED_TX: {
                JMeterTreeNode tx = findAncestorOrSelf(selected, TransactionController.class);
                if (tx != null) collectSamplers(tx, tx, out);
                break;
            }
            case DIRECT_CHILDREN: {
                if (selected != null) {
                    for (int i = 0; i < selected.getChildCount(); i++) {
                        JMeterTreeNode child = (JMeterTreeNode) selected.getChildAt(i);
                        out.add(toEntry(child, selected));
                    }
                }
                break;
            }
            case THREAD_GROUPS: {
                JMeterTreeNode root = (JMeterTreeNode) gp.getTreeModel().getRoot();
                collectByType(root, AbstractThreadGroup.class, root, out);
                break;
            }
            case ALL_SAMPLERS: {
                JMeterTreeNode root = (JMeterTreeNode) gp.getTreeModel().getRoot();
                collectSamplers(root, root, out);
                break;
            }
            case ALL_TRANSACTIONS:
            default: {
                JMeterTreeNode root = (JMeterTreeNode) gp.getTreeModel().getRoot();
                collectTransactions(root, root, out);
                break;
            }
        }
        return out;
    }

    /** Pure rename planner: computes Before/After names for a list of entries. */
    public static List<AlignRow> planRenames(List<NodeEntry> entries, AlignPattern pattern) {
        List<AlignRow> rows = new ArrayList<AlignRow>(entries.size());
        if (entries.isEmpty()) return rows;

        // Compute max count per group for Auto padding width
        Map<Object, Integer> groupActiveCounts = new LinkedHashMap<Object, Integer>();
        for (NodeEntry e : entries) {
            if (!pattern.skipDisabled || e.enabled) {
                Integer cur = groupActiveCounts.get(e.groupKey);
                groupActiveCounts.put(e.groupKey, cur == null ? 1 : cur + 1);
            }
        }

        Map<Object, Integer> groupNextNumber = new LinkedHashMap<Object, Integer>();
        for (NodeEntry e : entries) {
            boolean skipped = pattern.skipDisabled && !e.enabled;
            if (skipped) {
                rows.add(new AlignRow(e.node, e.typeLabel, e.enabled, e.originalName, e.originalName, false));
                continue;
            }
            Integer next = groupNextNumber.get(e.groupKey);
            int num = next == null ? pattern.startAt : next;
            groupNextNumber.put(e.groupKey, num + pattern.step);

            int activeCount = groupActiveCounts.containsKey(e.groupKey) ? groupActiveCounts.get(e.groupKey) : entries.size();
            int maxNum = pattern.startAt + Math.max(0, activeCount - 1) * pattern.step;
            int autoWidth = Math.max(2, String.valueOf(maxNum).length());

            String parentToken = AlignPattern.extractLeadingToken(e.parentName);
            String newName = pattern.formatName(e.originalName, num, autoWidth, parentToken);
            boolean changed = !e.originalName.equals(newName);
            rows.add(new AlignRow(e.node, e.typeLabel, e.enabled, e.originalName, newName, changed));
        }
        return rows;
    }

    /** Applies all selected rename rows to the JMeter tree and saves an undo snapshot. */
    public static int apply(List<AlignRow> rows) {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTreeModel() == null) return 0;
        JMeterTreeModel model = gp.getTreeModel();
        Map<JMeterTreeNode, String> snapshot = new LinkedHashMap<JMeterTreeNode, String>();
        int count = 0;
        for (AlignRow row : rows) {
            if (!row.apply || row.node == null || !row.isChanged()) continue;
            snapshot.put(row.node, row.originalName);
            row.node.setName(row.newName);
            if (row.node.getTestElement() != null) {
                row.node.getTestElement().setName(row.newName);
            }
            model.nodeChanged(row.node);
            count++;
        }
        if (count > 0) {
            lastUndoSnapshot.clear();
            lastUndoSnapshot.putAll(snapshot);
            Gui.refreshAfterModel();
            com.studio.jmeter.ui.JmxTreeUndoManager.instance().recordNowIfChanged(true);
        }
        return count;
    }

    public static boolean canUndo() {
        return !lastUndoSnapshot.isEmpty();
    }

    public static int undoLast() {
        if (lastUndoSnapshot.isEmpty()) return 0;
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || gp.getTreeModel() == null) return 0;
        JMeterTreeModel model = gp.getTreeModel();
        int count = 0;
        for (Map.Entry<JMeterTreeNode, String> entry : lastUndoSnapshot.entrySet()) {
            JMeterTreeNode node = entry.getKey();
            String oldName = entry.getValue();
            node.setName(oldName);
            if (node.getTestElement() != null) {
                node.getTestElement().setName(oldName);
            }
            model.nodeChanged(node);
            count++;
        }
        lastUndoSnapshot.clear();
        if (count > 0) Gui.refreshAfterModel();
        return count;
    }

    private static void collectTransactions(JMeterTreeNode node, JMeterTreeNode groupRoot, List<NodeEntry> out) {
        for (int i = 0; i < node.getChildCount(); i++) {
            JMeterTreeNode child = (JMeterTreeNode) node.getChildAt(i);
            TestElement el = child.getTestElement();
            if (el instanceof TransactionController) {
                out.add(toEntry(child, groupRoot));
                // Do not descend into nested transactions unless needed; keep flat per Thread Group
            } else if (el instanceof AbstractThreadGroup) {
                collectTransactions(child, child, out);
            } else {
                collectTransactions(child, groupRoot, out);
            }
        }
    }

    private static void collectSamplers(JMeterTreeNode node, JMeterTreeNode parentTx, List<NodeEntry> out) {
        for (int i = 0; i < node.getChildCount(); i++) {
            JMeterTreeNode child = (JMeterTreeNode) node.getChildAt(i);
            TestElement el = child.getTestElement();
            if (el instanceof Sampler) {
                out.add(toEntry(child, parentTx));
            } else if (el instanceof TransactionController) {
                collectSamplers(child, child, out);
            } else {
                collectSamplers(child, parentTx, out);
            }
        }
    }

    private static void collectByType(JMeterTreeNode node, Class<?> type, JMeterTreeNode groupRoot, List<NodeEntry> out) {
        for (int i = 0; i < node.getChildCount(); i++) {
            JMeterTreeNode child = (JMeterTreeNode) node.getChildAt(i);
            if (type.isInstance(child.getTestElement())) {
                out.add(toEntry(child, groupRoot));
            } else {
                collectByType(child, type, groupRoot, out);
            }
        }
    }

    private static JMeterTreeNode findAncestorOrSelf(JMeterTreeNode node, Class<?> type) {
        JMeterTreeNode cur = node;
        while (cur != null) {
            if (type.isInstance(cur.getTestElement())) return cur;
            TreeNode p = cur.getParent();
            cur = p instanceof JMeterTreeNode ? (JMeterTreeNode) p : null;
        }
        return null;
    }

    private static NodeEntry toEntry(JMeterTreeNode node, JMeterTreeNode groupParent) {
        TestElement el = node.getTestElement();
        String parentName = groupParent != null ? groupParent.getName() : "";
        return new NodeEntry(node, typeOf(el), node.isEnabled(), node.getName(), parentName, groupParent);
    }

    private static String typeOf(TestElement el) {
        if (el instanceof TransactionController) return "Transaction";
        if (el instanceof AbstractThreadGroup) return "Thread Group";
        if (el instanceof Sampler) return "Sampler";
        if (el instanceof TestPlan) return "Test Plan";
        return el == null ? "Element" : el.getClass().getSimpleName();
    }
}
