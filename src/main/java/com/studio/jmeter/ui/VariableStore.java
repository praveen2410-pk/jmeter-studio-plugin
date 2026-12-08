package com.studio.jmeter.ui;

import com.studio.jmeter.vars.CsvColumns;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.swing.tree.TreeNode;
import org.apache.jmeter.config.Argument;
import org.apache.jmeter.config.Arguments;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.tree.JMeterTreeModel;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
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

    static String expression(Store s, String name) { return s == Store.PROPERTIES ? "${__P(" + name + ")}" : "${" + name + "}"; }

    /** The Thread Group that contains the element being edited (or the Test Plan when there is none). */
    static JMeterTreeNode anchor(JMeterTreeNode from) {
        GuiPackage gp = GuiPackage.getInstance();
        JMeterTreeNode n = from != null ? from : gp.getCurrentNode();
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

    /** @return a human readable result message */
    static String store(Store s, List<Var> vars, boolean overwriteCsv, JMeterTreeNode anchor) throws Exception {
        String msg;
        switch (s) {
            case USER_DEFINED: msg = storeUdv(vars, anchor); break;
            case CSV: msg = storeCsv(vars, overwriteCsv, anchor); break;
            default: msg = storeProps(vars); break;
        }
        Gui.refreshAfterModel();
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

    private static String storeCsv(List<Var> vars, boolean overwrite, JMeterTreeNode anchor) throws Exception {
        String plan = GuiPackage.getInstance().getTestPlanFile();
        if (plan == null) throw new IllegalStateException("Save the test plan first (File > Save) so the CSV file can be created next to the script.");
        File f = new File(new File(plan).getAbsoluteFile().getParentFile(), CSV_FILE);
        CsvColumns cc = CsvColumns.load(f);
        for (Var v : vars) cc.put(v.name, v.values, overwrite);
        cc.save(f);
        JMeterTreeNode node = child(anchor, new Match() {
            public boolean ok(TestElement te) { return te.getClass().getName().endsWith("CSVDataSet") && CSV_FILE.equals(te.getPropertyAsString("filename")); }
        });
        boolean created = node == null;
        TestElement ds;
        if (created) {
            ds = Gui.create("org.apache.jmeter.config.CSVDataSet", "org.apache.jmeter.testbeans.gui.TestBeanGUI", "Studio Test Data (CSV)");
            node = Gui.add(ds, anchor);
            toTop(node);
        } else ds = node.getTestElement();
        StringBuilder names = new StringBuilder();
        for (String n : cc.names()) { if (names.length() > 0) names.append(','); names.append(n); }
        ds.setProperty("filename", CSV_FILE);
        ds.setProperty("variableNames", names.toString());
        ds.setProperty("delimiter", ",");
        ds.setProperty("fileEncoding", "UTF-8");
        ds.setProperty("ignoreFirstRow", true);          // row 1 of the file holds the variable names
        ds.setProperty("quotedData", true);
        ds.setProperty("recycle", true);
        ds.setProperty("stopThread", false);
        ds.setProperty("shareMode", "shareMode.all");
        GuiPackage.getInstance().getTreeModel().nodeChanged(node);
        return (created ? "Created 'Studio Test Data (CSV)' at the top of " : "Updated 'Studio Test Data (CSV)' in ") + describe((JMeterTreeNode) node.getParent())
                + ".\nData file: " + f.getAbsolutePath() + "  (row 1 = variable names, rows below = values)"
                + (cc.ragged() ? "\nNote: the variables have different numbers of values - shorter columns are padded with empty cells." : "");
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
                + "\nUse them as ${__P(name)}. They are active now; the file keeps them for the next JMeter start.";
    }
}
