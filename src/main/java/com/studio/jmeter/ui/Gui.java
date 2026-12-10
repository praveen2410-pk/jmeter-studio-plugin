package com.studio.jmeter.ui;

import java.awt.Component;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JOptionPane;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.TreeNode;
import javax.swing.tree.TreePath;
import org.apache.jmeter.exceptions.IllegalUserActionException;
import org.apache.jmeter.gui.GuiPackage;
import org.apache.jmeter.gui.JMeterGUIComponent;
import org.apache.jmeter.gui.tree.JMeterTreeNode;
import org.apache.jmeter.samplers.Sampler;
import org.apache.jmeter.testelement.TestElement;
import com.studio.jmeter.vars.PropertyWalker;

/** Small helpers around JMeter's GuiPackage. */
public final class Gui {
    private Gui() { }

    public static java.awt.Frame frame() {
        GuiPackage gp = GuiPackage.getInstance();
        return gp == null ? null : gp.getMainFrame();
    }

    public static void copy(String s) { Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(s), null); }

    public static void info(Component parent, String msg) { JOptionPane.showMessageDialog(parent, msg, "Studio", JOptionPane.INFORMATION_MESSAGE); }

    public static void error(Component parent, String msg) { JOptionPane.showMessageDialog(parent, msg, "Studio", JOptionPane.ERROR_MESSAGE); }

    public static String path(JMeterTreeNode n) {
        StringBuilder b = new StringBuilder();
        for (TreeNode t : n.getPath()) {
            if (t instanceof JMeterTreeNode) { if (b.length() > 0) b.append(" > "); b.append(((JMeterTreeNode) t).getName()); }
        }
        return b.toString();
    }

    public static void select(final JMeterTreeNode n) {
        final GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || n == null) return;
        SwingUtilities.invokeLater(new Runnable() {
            @Override public void run() { selectNow(n); }
        });
    }

    public static void selectNow(JMeterTreeNode n) {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null || n == null || gp.getMainFrame() == null) return;
        JTree tree = gp.getMainFrame().getTree();
        TreePath tp = new TreePath(n.getPath());
        tree.setSelectionPath(tp);
        tree.scrollPathToVisible(tp);
    }

    /** Re-reads the element into the visible editor and marks the plan as modified. */
    public static void refreshAfterModel() {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp == null) return;
        try {
            JMeterTreeNode cur = gp.getCurrentNode();
            if (cur != null && cur.getTestElement() != null) {
                JMeterGUIComponent gui = gp.getGui(cur.getTestElement());
                if (gui != null) gui.clearGui();
                gp.refreshCurrentGui();
            }
            gp.setDirty(true);
            if (gp.getMainFrame() != null) gp.getMainFrame().repaint();
        } catch (Exception ignore) { }
    }

    /** Flushes the visible editor into the model without marking the plan as modified. */
    public static void refreshAfterModelQuiet() {
        GuiPackage gp = GuiPackage.getInstance();
        if (gp != null) gp.updateCurrentGui();
    }

    public static List<JMeterTreeNode> samplers() {
        final List<JMeterTreeNode> out = new ArrayList<JMeterTreeNode>();
        PropertyWalker.forEachNode(new PropertyWalker.NodeVisitor() {
            @Override public void visit(JMeterTreeNode node, TestElement el) { if (el instanceof Sampler) out.add(node); }
        });
        return out;
    }

    /** Node to add new elements to: the selected one, else the Test Plan. */
    public static JMeterTreeNode target() {
        GuiPackage gp = GuiPackage.getInstance();
        JMeterTreeNode n = gp.getCurrentNode();
        if (n != null) return n;
        JMeterTreeNode root = (JMeterTreeNode) gp.getTreeModel().getRoot();
        return root.getChildCount() > 0 ? (JMeterTreeNode) root.getChildAt(0) : root;
    }

    public static JMeterTreeNode testPlanNode() {
        JMeterTreeNode root = (JMeterTreeNode) GuiPackage.getInstance().getTreeModel().getRoot();
        return root.getChildCount() > 0 ? (JMeterTreeNode) root.getChildAt(0) : root;
    }

    /** Adds an element under parent (falling back to the Test Plan if JMeter refuses). */
    public static JMeterTreeNode add(TestElement el, JMeterTreeNode parent) throws IllegalUserActionException {
        GuiPackage gp = GuiPackage.getInstance();
        try {
            return gp.getTreeModel().addComponent(el, parent);
        } catch (IllegalUserActionException e) {
            if (parent == testPlanNode()) throw e;
            return gp.getTreeModel().addComponent(el, testPlanNode());
        }
    }

    public static TestElement create(String testClass, String guiClass, String name) throws Exception {
        TestElement el = (TestElement) Class.forName(testClass).getDeclaredConstructor().newInstance();
        el.setProperty(TestElement.TEST_CLASS, testClass);
        el.setProperty(TestElement.GUI_CLASS, guiClass);
        el.setName(name);
        return el;
    }
}
