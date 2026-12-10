package com.studio.jmeter.ui;

import com.studio.jmeter.vars.CsvColumns;
import java.awt.BorderLayout;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.tree.TreeNode;
import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.services.FileServer;
import org.apache.jmeter.testelement.TestElement;
import org.apache.jmeter.testelement.TestPlan;
import org.apache.jmeter.testelement.property.JMeterProperty;
import org.apache.jmeter.testelement.property.PropertyIterator;
import org.apache.jmeter.threads.AbstractThreadGroup;
import org.apache.jmeter.util.JMeterUtils;

/**
 * Parameterization storage. Elements are created once per Thread Group (at the top) and then UPDATED when more
 * variables are added - never one new element per variable.
 */
final class VariableStore {
    static final String CSV_FILE = "studio_testdata.csv";

    enum Store {
        USER_DEFINED("User Defined Variables"), CSV("CSV Data Set Config"), PROPERTIES("JMeter properties (user.properties)");
        final String label;
        Store(String l) { label = l; }
        @Override public String toString() { return label; }
    }

    static final class Var {
        String name; List<String> values = new ArrayList<String>();
        Var(String n) { name = n; }
    }

    private VariableStore() { }

    static String expression(Store s, String name) { return "${" + name + "}"; }

    /** The Thread Group that contains the element being edited (or the Test Plan when there is none). */
    static JMeterTreeNode anchor(JMeterTreeNode from) {
        GuiPackage gp = GuiPackage.getInstance();
        JMeterTreeNode n = from != null ? from : (gp != null ? gp.getCurrentNode() : null);
        for (TreeNode t = n; t instanceof JMeterTreeNode; t = t.getParent()) {
            TestElement te = ((JMeterTreeNode) t).getTestElement();
            if (te instanceof AbstractThreadGroup) return (JMeterTreeNode) t;
        }
        return Gui.testPlanNode();
    }

    interface Match { boolean ok(TestElement te); }

    private static JMeterTreeNode child(JMeterTreeNode parent, Match m) {
        for (int i = 0; i < parent.getChildCount(); i++) {
            JMeterTreeNode ch = (JMeterTreeNode) parent.getChildAt(i);
            if (ch.getTestElement() != null && m.ok(ch.getTestElement())) return ch;
        }
        return null;
    }

    private static void toTop(JMeterTreeNode node) {
        JMeterTreeNode parent = (JMeterTreeNode) node.getParent();
        if (parent == null || parent.getIndex(node) <= 0) return;
        JMeterTreeModel m = GuiPackage.getInstance().getTreeModel();
        m.removeNodeFromParent(node);
        m.insertNodeInto(node, parent, 0);
    }

    static String describe(JMeterTreeNode anchor) {
        return anchor.getTestElement() instanceof TestPlan ? "the Test Plan" : "Thread Group '" + anchor.getName() + "'";
    }

    /** @return a human readable result message, or null if the user cancelled a selection prompt. */
    static String store(Store s, List<Var> vars, boolean overwriteCsv, JMeterTreeNode anchor, JMeterTreeNode fromNode) throws Exception {
        String msg;
        switch (s) {
            case USER_DEFINED: msg = storeUdv(vars, anchor); break;
            case CSV: msg = storeCsv(vars, overwriteCsv, anchor, fromNode); break;
            default: msg = storeProps(vars); break;
        }
        if (msg != null) Gui.refreshAfterModel();
        return msg;
    }

    private static String storeUdv(List<Var> vars, JMeterTreeNode anchor) throws Exception {
        JMeterTreeNode node = child(anchor, new Match() { public boolean ok(TestElement te) { return te instanceof Arguments; } });
        boolean created = node == null;
        Arguments args;
        if (created) {
            args = (Arguments) Gui.create("org.apache.jmeter.config.Arguments", "org.apache.jmeter.config.gui.ArgumentsPanel", "User Defined Variables");
            node = Gui.add(args, anchor);
            toTop(node);
        } else args = (Arguments) node.getTestElement();
        int added = 0, updated = 0;
        for (Var v : vars) {
            String value = v.values.isEmpty() ? "" : v.values.get(0);
            boolean found = false;
            PropertyIterator it = args.getArguments().iterator();
            while (it.hasNext()) {
                JMeterProperty p = it.next();
                Object o = p.getObjectValue();
                if (o instanceof Argument && v.name.equals(((Argument) o).getName())) { ((Argument) o).setValue(value); found = true; updated++; }
            }
            if (!found) { args.addArgument(new Argument(v.name, value, "=")); added++; }
        }
        GuiPackage.getInstance().getTreeModel().nodeChanged(node);
        return (created ? "Created 'User Defined Variables' at the top of " : "Updated the existing 'User Defined Variables' in ") + describe((JMeterTreeNode) node.getParent())
                + ": " + added + " added, " + updated + " updated.";
    }

    private static boolean isEnabledCsv(JMeterTreeNode node) {
        if (node == null || !node.isEnabled()) return false;
        TestElement te = node.getTestElement();
        return te != null && te.getClass().getName().endsWith("CSVDataSet");
    }

    /**
     * Finds enabled CSV Data Set Config elements scoped to the current sampler / Thread Group:
     * 1. Direct CSV child of {@code fromNode} (sampler)
     * 2. CSV siblings above {@code fromNode} inside its controllers up to its Thread Group
     * Never considers CSV configs outside a Thread Group.
     */
    static List<JMeterTreeNode> findScopedCsvConfigs(JMeterTreeNode fromNode, JMeterTreeNode anchor) {
        List<JMeterTreeNode> out = new ArrayList<JMeterTreeNode>();
        Set<JMeterTreeNode> seen = Collections.newSetFromMap(new IdentityHashMap<JMeterTreeNode, Boolean>());

        if (fromNode != null && anchor != null && anchor.getTestElement() instanceof AbstractThreadGroup) {
            if (isEnabledCsv(fromNode) && seen.add(fromNode)) out.add(fromNode);
            for (int i = 0; i < fromNode.getChildCount(); i++) {
                JMeterTreeNode ch = (JMeterTreeNode) fromNode.getChildAt(i);
                if (isEnabledCsv(ch) && seen.add(ch)) out.add(ch);
            }
            JMeterTreeNode curr = fromNode;
            while (curr != anchor && curr.getParent() instanceof JMeterTreeNode) {
                JMeterTreeNode parent = (JMeterTreeNode) curr.getParent();
                int idx = parent.getIndex(curr);
                for (int i = 0; i < idx; i++) {
                    JMeterTreeNode sib = (JMeterTreeNode) parent.getChildAt(i);
                    if (isEnabledCsv(sib) && seen.add(sib)) out.add(sib);
                }
                curr = parent;
            }
            return out;
        }

        // Opened without a specific sampler (e.g. from Variable Inspector): collect CSVs inside Thread Groups only
        if (anchor != null && anchor.getTestElement() instanceof AbstractThreadGroup) {
            collectCsvInSubtree(anchor, out, seen);
        } else {
            JMeterTreeNode root = Gui.testPlanNode();
            if (root != null) {
                for (int i = 0; i < root.getChildCount(); i++) {
                    JMeterTreeNode ch = (JMeterTreeNode) root.getChildAt(i);
                    if (ch.getTestElement() instanceof AbstractThreadGroup) {
                        collectCsvInSubtree(ch, out, seen);
                    }
                }
            }
        }
        return out;
    }

    private static void collectCsvInSubtree(JMeterTreeNode root, List<JMeterTreeNode> out, Set<JMeterTreeNode> seen) {
        Enumeration<?> en = root.preorderEnumeration();
        while (en.hasMoreElements()) {
            Object o = en.nextElement();
            if (o instanceof JMeterTreeNode) {
                JMeterTreeNode n = (JMeterTreeNode) o;
                if (isEnabledCsv(n) && seen.add(n)) out.add(n);
            }
        }
    }

    private static JMeterTreeNode chooseCsvTarget(List<JMeterTreeNode> candidates) {
        if (candidates.size() == 1) return candidates.get(0);
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            JMeterTreeNode n = candidates.get(i);
            String fn = n.getTestElement().getPropertyAsString("filename").trim();
            labels[i] = n.getName() + (fn.isEmpty() ? "" : "  (" + fn + ")");
        }
        JComboBox<String> box = new JComboBox<String>(labels);
        JPanel p = new JPanel(new BorderLayout(4, 6));
        p.add(new JLabel("Multiple CSV Data Set Config elements found. Choose where to store:"), BorderLayout.NORTH);
        p.add(box, BorderLayout.CENTER);
        int res = JOptionPane.showConfirmDialog(Gui.frame(), p, "Studio - Select CSV Config",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (res != JOptionPane.OK_OPTION) return null;
        return candidates.get(box.getSelectedIndex());
    }

    private static JMeterTreeNode resolveThreadGroupForNewCsv(JMeterTreeNode anchor) {
        if (anchor != null && anchor.getTestElement() instanceof AbstractThreadGroup) return anchor;
        JMeterTreeNode tp = Gui.testPlanNode();
        if (tp != null) {
            for (int i = 0; i < tp.getChildCount(); i++) {
                JMeterTreeNode ch = (JMeterTreeNode) tp.getChildAt(i);
                if (ch.getTestElement() instanceof AbstractThreadGroup) return ch;
            }
        }
        return anchor != null ? anchor : tp;
    }

    private static File resolveCsvFile(String rawFilename) {
        String plan = GuiPackage.getInstance() != null ? GuiPackage.getInstance().getTestPlanFile() : null;
        String fn = rawFilename == null ? "" : rawFilename.trim();
        if (fn.isEmpty()) fn = CSV_FILE;
        File candidate = new File(fn);
        if (candidate.isAbsolute()) return candidate;
        if (plan != null) return new File(new File(plan).getAbsoluteFile().getParentFile(), fn);
        try {
            String base = FileServer.getFileServer().getBaseDir();
            if (base != null && !base.isEmpty()) return new File(base, fn);
        } catch (Exception ignore) { }
        throw new IllegalStateException("Save the test plan first (File > Save) so the CSV file can be resolved next to the script.");
    }

    private static String storeCsv(List<Var> vars, boolean overwrite, JMeterTreeNode anchor, JMeterTreeNode fromNode) throws Exception {
        List<JMeterTreeNode> candidates = findScopedCsvConfigs(fromNode, anchor);
        JMeterTreeNode node = null;
        boolean created = false;
        if (!candidates.isEmpty()) {
            node = chooseCsvTarget(candidates);
            if (node == null) return null; // user cancelled
        } else {
            created = true;
            JMeterTreeNode tg = resolveThreadGroupForNewCsv(anchor);
            TestElement ds = Gui.create("org.apache.jmeter.config.CSVDataSet", "org.apache.jmeter.testbeans.gui.TestBeanGUI", "Studio Test Data (CSV)");
            ds.setProperty("filename", CSV_FILE);
            ds.setProperty("delimiter", ",");
            ds.setProperty("fileEncoding", "UTF-8");
            ds.setProperty("ignoreFirstRow", true);
            ds.setProperty("quotedData", true);
            ds.setProperty("recycle", true);
            ds.setProperty("stopThread", false);
            ds.setProperty("shareMode", "shareMode.all");
            node = Gui.add(ds, tg);
            toTop(node);
        }

        TestElement ds = node.getTestElement();
        String delim = ds.getPropertyAsString("delimiter", ",");
        if ("\\t".equals(delim)) delim = "\t";
        if (delim.isEmpty()) delim = ",";
        char delimChar = delim.charAt(0);

        String fnProp = ds.getPropertyAsString("filename").trim();
        if (fnProp.isEmpty()) {
            fnProp = CSV_FILE;
            ds.setProperty("filename", fnProp);
        }
        File f = resolveCsvFile(fnProp);

        boolean ignoreFirstRow = ds.getPropertyAsBoolean("ignoreFirstRow", false);
        String existingVarNames = ds.getPropertyAsString("variableNames").trim();
        List<String> configNames = new ArrayList<String>();
        if (!existingVarNames.isEmpty()) {
            for (String p : existingVarNames.split(Pattern.quote(delim))) {
                String t = p.trim();
                if (!t.isEmpty()) configNames.add(t);
            }
        }

        boolean fileHasContent = f.exists() && f.length() > 0;
        boolean headerInFile = created || ignoreFirstRow || !fileHasContent;
        CsvColumns cc = headerInFile
                ? CsvColumns.load(f, delimChar, null)
                : CsvColumns.load(f, delimChar, configNames.isEmpty() ? null : configNames);

        if (headerInFile) {
            for (String cn : configNames) {
                if (!cc.has(cn)) cc.put(cn, Collections.<String>emptyList(), false);
            }
        }

        for (Var v : vars) cc.put(v.name, v.values, overwrite);
        cc.save(f, delimChar, headerInFile);

        StringBuilder names = new StringBuilder();
        for (String n : cc.names()) { if (names.length() > 0) names.append(delim); names.append(n); }
        ds.setProperty("variableNames", names.toString());
        GuiPackage.getInstance().getTreeModel().nodeChanged(node);
        return (created ? "Created '" + node.getName() + "' at the top of " : "Updated '" + node.getName() + "' in ")
                + describe((JMeterTreeNode) node.getParent()) + ".\nData file: " + f.getAbsolutePath();
    }

    private static String storeProps(List<Var> vars) throws IOException {
        File f = new File(JMeterUtils.getJMeterBinDir(), "user.properties");
        List<String> lines = f.exists() ? new ArrayList<String>(Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) : new ArrayList<String>();
        for (Var v : vars) {
            String value = v.values.isEmpty() ? "" : v.values.get(0);
            String line = v.name + "=" + value.replace("\\", "\\\\");
            boolean found = false;
            for (int i = 0; i < lines.size(); i++) {
                String l = lines.get(i).trim();
                if (!l.startsWith("#") && (l.startsWith(v.name + "=") || l.startsWith(v.name + " ="))) { lines.set(i, line); found = true; }
            }
            if (!found) {
                if (!lines.contains("# --- Studio plugin variables ---")) lines.add("# --- Studio plugin variables ---");
                lines.add(line);
            }
            JMeterUtils.setProperty(v.name, value);      // usable immediately in this JMeter session
        }
        Files.write(f.toPath(), lines, StandardCharsets.UTF_8);
        return "Saved " + vars.size() + " propert" + (vars.size() == 1 ? "y" : "ies") + " to " + f.getAbsolutePath()
                + "\nActive in this JMeter session and saved for the next start.";
    }
}
